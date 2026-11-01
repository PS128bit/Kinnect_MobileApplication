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
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 16 · Edit profile
  Change profile picture, cover photo, name, unique username and bio. Also the first-time setup step after Sign up.
 */
class EditProfileActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_NAME = "extra_name"
        const val EXTRA_BIO = "extra_bio"
        const val EXTRA_IS_FIRST_TIME = "extra_is_first_time"
    }

    // 3–20 characters: lowercase letters, numbers, dot and underscore
    private val usernamePattern = Regex("^[a-z0-9._]{3,20}$")

    private val db = FirebaseDatabase.getInstance()
    private lateinit var uid: String
    private var isFirstTime = false
    private var oldUsername = ""
    private var loaded = false

    // New pictures picked on this screen, saved only when the user taps Save
    private var pendingPhoto: String? = null
    private var pendingCover: String? = null

    private lateinit var etName: EditText
    private lateinit var etUsername: EditText
    private lateinit var etWebsite: EditText
    private lateinit var etBio: EditText
    private lateinit var etEmail: EditText
    private lateinit var etPhone: EditText
    private lateinit var tvGender: TextView
    private lateinit var tvAvatar: TextView
    private lateinit var ivAvatar: ImageView
    private lateinit var ivCover: ImageView
    private lateinit var tvSave: TextView

    // Android's photo picker: no storage permission needed, the user only shares the photo they choose
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) usePickedPicture(uri, isCover = false)
    }
    private val pickCover = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) usePickedPicture(uri, isCover = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_edit_profile)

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
        uid = user.uid
        isFirstTime = intent.getBooleanExtra(EXTRA_IS_FIRST_TIME, false)

        etName = findViewById(R.id.et_edit_name)
        etUsername = findViewById(R.id.et_edit_username)
        etWebsite = findViewById(R.id.et_edit_website)
        etBio = findViewById(R.id.et_edit_bio)
        etEmail = findViewById(R.id.et_edit_email)
        etPhone = findViewById(R.id.et_edit_phone)
        tvGender = findViewById(R.id.tv_edit_gender)
        tvAvatar = findViewById(R.id.tv_edit_avatar)
        ivAvatar = findViewById(R.id.iv_edit_avatar)
        ivCover = findViewById(R.id.iv_edit_cover)
        tvSave = findViewById(R.id.tv_edit_save)

        // Email is the login email, so it can't be edited here
        etEmail.keyListener = null
        etEmail.isFocusable = false

        // First-time setup can't be skipped: no Cancel. (Back closes the app; Splash brings the user back here.)
        val tvCancel = findViewById<TextView>(R.id.tv_edit_cancel)
        if (isFirstTime) {
            tvCancel.visibility = View.INVISIBLE
            Toast.makeText(this, R.string.edit_setup_prompt, Toast.LENGTH_LONG).show()
        }
        tvCancel.setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }

        // "Edit" links and the pictures themselves open the photo picker
        val imagesOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        findViewById<View>(R.id.tv_picture_edit).setOnClickListener { pickPhoto.launch(imagesOnly) }
        findViewById<View>(R.id.rl_edit_avatar).setOnClickListener { pickPhoto.launch(imagesOnly) }
        findViewById<View>(R.id.tv_cover_edit).setOnClickListener { pickCover.launch(imagesOnly) }
        findViewById<View>(R.id.rl_edit_cover).setOnClickListener { pickCover.launch(imagesOnly) }

        tvSave.setOnClickListener { save() }

        loadProfile(user.email ?: "")
    }

    // Fills the form from users/{uid} and covers/{uid}, replacing the design's sample values
    private fun loadProfile(email: String) {
        tvSave.isEnabled = false
        for (field in listOf(etName, etUsername, etWebsite, etBio, etPhone)) field.setText("")
        etEmail.setText(email)
        tvGender.text = ""

        Session.usersRef().child(uid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                etName.setText(name)
                tvAvatar.text = Session.initialsOf(name)
                ImageUtils.showPhoto(ivAvatar, snapshot.child("photo").getValue(String::class.java))

                oldUsername = snapshot.child("username").getValue(String::class.java) ?: ""
                // No username yet → suggest one from the email, e.g. "anas.ktk@mail.com" → "anas.ktk"
                etUsername.setText(oldUsername.ifEmpty { suggestUsername(email) })

                etBio.setText(snapshot.child("bio").getValue(String::class.java) ?: "")
                etWebsite.setText(snapshot.child("website").getValue(String::class.java) ?: "")
                etPhone.setText(snapshot.child("phone").getValue(String::class.java) ?: "")
                tvGender.text = snapshot.child("gender").getValue(String::class.java) ?: ""
                loaded = true
                tvSave.isEnabled = true
            }

            override fun onCancelled(error: DatabaseError) {
                loaded = true
                tvSave.isEnabled = true
                toast(getString(R.string.error_generic))
            }
        })

        // Cover photos are big, so they live in their own place: covers/{uid}
        db.getReference("covers").child(uid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val cover = ImageUtils.decode(snapshot.getValue(String::class.java))
                if (cover != null && pendingCover == null) ivCover.setImageBitmap(cover)
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // Shrinks the picked picture on a background thread, then shows it as a preview
    private fun usePickedPicture(uri: Uri, isCover: Boolean) {
        tvSave.isEnabled = false
        Thread {
            val encoded = if (isCover) {
                ImageUtils.encode(this, uri, ImageUtils.COVER_SIZE, square = false)
            } else {
                ImageUtils.encode(this, uri, ImageUtils.AVATAR_SIZE, square = true)
            }
            runOnUiThread {
                tvSave.isEnabled = loaded
                if (encoded == null) {
                    toast(getString(R.string.edit_photo_failed))
                } else if (isCover) {
                    pendingCover = encoded
                    ivCover.setImageBitmap(ImageUtils.decode(encoded))
                } else {
                    pendingPhoto = encoded
                    ImageUtils.showPhoto(ivAvatar, encoded)
                }
            }
        }.start()
    }

    private fun suggestUsername(email: String): String =
        email.substringBefore("@").lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(20)

    private fun save() {
        val name = etName.text.toString().trim()
        val username = etUsername.text.toString().trim().lowercase()
        val bio = etBio.text.toString().trim()

        val error = when {
            name.isEmpty() -> R.string.edit_error_name
            !usernamePattern.matches(username) -> R.string.edit_error_username_format
            isFirstTime && bio.isEmpty() -> R.string.edit_error_bio
            else -> null
        }
        if (error != null) {
            toast(getString(error))
            return
        }

        tvSave.isEnabled = false
        if (username == oldUsername) {
            saveProfile(name, username, bio)
        } else {
            claimUsername(name, username, bio)
        }
    }

    // usernames/{username} = uid. The transaction only succeeds if nobody else owns that username,
    // so two people can never end up with the same one.
    private fun claimUsername(name: String, username: String, bio: String) {
        val usernamesRef = db.getReference("usernames")
        usernamesRef.child(username).runTransaction(object : Transaction.Handler {
            override fun doTransaction(current: MutableData): Transaction.Result {
                val owner = current.getValue(String::class.java)
                if (owner != null && owner != uid) return Transaction.abort()
                current.value = uid
                return Transaction.success(current)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                if (!committed) {
                    tvSave.isEnabled = true
                    toast(getString(if (error == null) R.string.edit_error_username_taken else R.string.error_generic))
                    return
                }
                // Free the old username so someone else can take it
                if (oldUsername.isNotEmpty()) usernamesRef.child(oldUsername).removeValue()
                oldUsername = username
                saveProfile(name, username, bio)
            }
        })
    }

    private fun saveProfile(name: String, username: String, bio: String) {
        val updates = mutableMapOf<String, Any>(
            "name" to name,
            "nameLower" to name.lowercase(),
            "firstName" to name.substringBefore(" "),
            "lastName" to name.substringAfter(" ", ""),
            "username" to username,
            "bio" to bio,
            "website" to etWebsite.text.toString().trim(),
            "phone" to etPhone.text.toString().trim()
        )
        // Small profile picture is kept on the user, so lists (search, chats, comments) get it for free
        pendingPhoto?.let { updates["photo"] = it }

        Session.usersRef().child(uid).updateChildren(updates).addOnCompleteListener(this) { task ->
            if (!task.isSuccessful) {
                tvSave.isEnabled = true
                toast(getString(R.string.error_save_profile))
                return@addOnCompleteListener
            }
            val cover = pendingCover
            if (cover == null) {
                finishSave(name, bio)
            } else {
                db.getReference("covers").child(uid).setValue(cover).addOnCompleteListener(this) { coverTask ->
                    if (!coverTask.isSuccessful) toast(getString(R.string.error_save_profile))
                    finishSave(name, bio)
                }
            }
        }
    }

    private fun finishSave(name: String, bio: String) {
        // Keep the Recent login card's name up to date
        getSharedPreferences(Session.PREFS, MODE_PRIVATE).edit {
            putString(Session.KEY_LAST_NAME, name)
        }

        if (isFirstTime) {
            Session.openFresh(this, HomeActivity::class.java)
        } else {
            val result = Intent()
            result.putExtra(EXTRA_NAME, name)
            result.putExtra(EXTRA_BIO, bio)
            setResult(RESULT_OK, result)
            finish()
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}