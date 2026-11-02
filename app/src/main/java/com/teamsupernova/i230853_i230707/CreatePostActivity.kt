package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import java.io.File

/*
  SCREEN 07 · Create post
  Write a post, pick a text colour, add photos (Photo picker or Camera) and post it to the Realtime Database.
 */
class CreatePostActivity : AppCompatActivity() {

    companion object {
        private const val MAX_PHOTOS = 10
    }

    private lateinit var me: String
    private lateinit var etText: EditText
    private lateinit var tvPost: TextView
    private lateinit var rvPhotos: RecyclerView

    private val photos = mutableListOf<Uri>()
    private lateinit var photoAdapter: SelectedPhotoAdapter
    private var textColor = 0
    private var cameraPhoto: Uri? = null
    private var posting = false

    // Photo picker → returns the picked photos
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val picked = IntentCompat.getParcelableArrayListExtra(result.data!!, PhotoPickerActivity.EXTRA_URIS, Uri::class.java)
            picked?.forEach { if (it !in photos && photos.size < MAX_PHOTOS) photos.add(it) }
            showPhotos()
        }
    }

    // Camera app → saves a full-size photo into the file we give it
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = cameraPhoto
        if (saved && uri != null && photos.size < MAX_PHOTOS) {
            photos.add(uri)
            showPhotos()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_create_post)
        // ime() too, so the screen moves up above the keyboard
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = user.uid

        etText = findViewById(R.id.et_create_text)
        tvPost = findViewById(R.id.tv_create_post_button)
        textColor = ContextCompat.getColor(this, R.color.text_primary)

        // X: close without posting
        findViewById<View>(R.id.iv_create_close).setOnClickListener { finish() }
        tvPost.setOnClickListener { post() }

        // Colour squares: tapping one changes the post text to that colour. "Aa" = normal dark text.
        val swatchIds = intArrayOf(
            R.id.tv_swatch_plain, R.id.v_swatch_1, R.id.v_swatch_2, R.id.v_swatch_3,
            R.id.v_swatch_4, R.id.v_swatch_5, R.id.v_swatch_6, R.id.v_swatch_7
        )
        val swatchColors = intArrayOf(
            R.color.text_primary, R.color.kinnect_teal, R.color.accent_orange, R.color.avatar_indigo,
            R.color.avatar_green, R.color.reaction_yellow, R.color.avatar_purple, R.color.text_primary
        )
        for (i in swatchIds.indices) {
            findViewById<View>(swatchIds[i]).setOnClickListener {
                textColor = ContextCompat.getColor(this, swatchColors[i])
                etText.setTextColor(textColor)
            }
        }

        // Added photos, sideways, with an X on each
        rvPhotos = findViewById(R.id.rv_create_photos)
        rvPhotos.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        photoAdapter = SelectedPhotoAdapter(photos) { index ->
            photos.removeAt(index)
            showPhotos()
        }
        rvPhotos.adapter = photoAdapter

        // Photo/video row opens the Photo picker
        findViewById<View>(R.id.ll_option_photo).setOnClickListener {
            if (photos.size >= MAX_PHOTOS) {
                toast(getString(R.string.create_max_photos, MAX_PHOTOS))
            } else {
                val intent = Intent(this, PhotoPickerActivity::class.java)
                intent.putExtra(PhotoPickerActivity.EXTRA_MAX, MAX_PHOTOS - photos.size)
                pickPhotos.launch(intent)
            }
        }

        // Camera row opens the phone's camera app
        findViewById<View>(R.id.ll_option_camera).setOnClickListener { openCamera() }

        // Options the app doesn't support
        for (id in intArrayOf(R.id.ll_option_tag, R.id.ll_option_feeling, R.id.ll_option_check_in,
            R.id.ll_option_live, R.id.ll_option_event)) {
            findViewById<View>(id).setOnClickListener { toast(getString(R.string.create_option_unavailable)) }
        }

        showAuthor()
        showPhotos()
    }

    // Your name and picture at the top
    private fun showAuthor() {
        Session.usersRef().child(me).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                findViewById<TextView>(R.id.tv_create_name).text = name
                val avatar = findViewById<TextView>(R.id.tv_create_avatar)
                avatar.text = Session.initialsOf(name)
                val photo = findViewById<ImageView>(R.id.iv_create_avatar)
                ImageUtils.showPhoto(photo, snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun showPhotos() {
        photoAdapter.notifyDataSetChanged()
        rvPhotos.visibility = if (photos.isEmpty()) View.GONE else View.VISIBLE
    }

    // The camera app needs a file to save into; FileProvider turns our cache file into a shareable content:// link
    private fun openCamera() {
        if (photos.size >= MAX_PHOTOS) {
            toast(getString(R.string.create_max_photos, MAX_PHOTOS))
            return
        }
        val folder = File(cacheDir, "camera").apply { mkdirs() }
        val file = File(folder, "post_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        cameraPhoto = uri
        takePhoto.launch(uri)
    }

    // Shrinks the photos (background thread), then saves the post and its photos in one update
    private fun post() {
        if (posting) return
        val text = etText.text.toString().trim()
        if (text.isEmpty() && photos.isEmpty()) {
            toast(getString(R.string.create_empty_post))
            return
        }
        posting = true
        tvPost.isEnabled = false
        tvPost.setText(R.string.create_posting)

        val toEncode = photos.toList()
        Thread {
            val encoded = toEncode.mapNotNull { ImageUtils.encode(this, it, ImageUtils.POST_SIZE, square = false, quality = 70) }
            runOnUiThread { save(text, encoded) }
        }.start()
    }

    private fun save(text: String, images: List<String>) {
        val root = FirebaseDatabase.getInstance().reference
        val postId = root.child("posts").push().key ?: return

        // posts/{id} holds the details; postImages/{id}/{0..n} holds the photos
        val updates = mutableMapOf<String, Any>(
            "posts/$postId" to mapOf(
                "authorUid" to me,
                "text" to text,
                "textColor" to textColor,
                "imageCount" to images.size,
                "timestamp" to ServerValue.TIMESTAMP
            )
        )
        images.forEachIndexed { index, image -> updates["postImages/$postId/$index"] = image }

        root.updateChildren(updates).addOnCompleteListener(this) { task ->
            if (task.isSuccessful) {
                toast(getString(R.string.create_posted))
                finish()
            } else {
                posting = false
                tvPost.isEnabled = true
                tvPost.setText(R.string.create_post_button)
                toast(getString(R.string.create_post_failed))
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}