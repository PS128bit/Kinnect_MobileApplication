package com.teamsupernova.i230853_i230707

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/*
  SCREEN 08 · Photo picker
  The phone's photos in a grid (needs photo permission). Tap = preview; Select multiple = pick several. Next returns them.
 */
class PhotoPickerActivity : AppCompatActivity() {

    companion object {
        // Sent back to Create post: the picked photos
        const val EXTRA_URIS = "extra_uris"
        // Sent in by Create post: how many more photos the post can take
        const val EXTRA_MAX = "extra_max"
        private const val MAX_PHOTOS_IN_GRID = 300
    }

    private val photos = mutableListOf<Uri>()
    private val selected = mutableListOf<Uri>()
    private var previewed: Uri? = null
    private var multiSelect = false
    private var maxPhotos = 10

    private lateinit var adapter: PickerAdapter
    private lateinit var ivPreview: ImageView
    private lateinit var tvNext: TextView
    private lateinit var tvEmpty: TextView

    // Android 14+: full access or "selected photos only"; 13: photos; 12 and older: storage
    private val photoPermissions: Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    // Runtime permission: Android shows the "Allow access to photos?" dialog
    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasPhotoAccess()) loadPhotos() else showEmpty(R.string.picker_need_access)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_photo_picker)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        maxPhotos = intent.getIntExtra(EXTRA_MAX, 10)
        ivPreview = findViewById(R.id.iv_picker_preview)
        tvNext = findViewById(R.id.tv_picker_next)
        tvEmpty = findViewById(R.id.tv_picker_empty)

        adapter = PickerAdapter(
            photos,
            selectedNumber = { uri -> selected.indexOf(uri) + 1 },
            isPreviewed = { uri -> uri == previewed },
            isMultiSelect = { multiSelect },
            onTap = { uri -> onPhotoTapped(uri) }
        )
        val grid = findViewById<RecyclerView>(R.id.rv_picker_grid)
        grid.layoutManager = GridLayoutManager(this, 4)
        grid.adapter = adapter

        findViewById<View>(R.id.tv_picker_cancel).setOnClickListener { finish() }
        tvNext.setOnClickListener { returnSelection() }
        findViewById<View>(R.id.ll_select_multiple).setOnClickListener { toggleMultiSelect() }

        // Expand: switch the preview between filling the box and showing the whole photo
        findViewById<View>(R.id.iv_picker_expand).setOnClickListener {
            ivPreview.scaleType = if (ivPreview.scaleType == ImageView.ScaleType.CENTER_CROP) {
                ImageView.ScaleType.FIT_CENTER
            } else {
                ImageView.ScaleType.CENTER_CROP
            }
        }

        // Tap the message to ask for permission again
        tvEmpty.setOnClickListener { askPermission.launch(photoPermissions) }

        styleSelectMultiple()
        updateNext()

        if (hasPhotoAccess()) loadPhotos() else askPermission.launch(photoPermissions)
    }

    private fun hasPhotoAccess(): Boolean = photoPermissions.any {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    // Newest photos first, from MediaStore (the phone's photo database). Runs on a background thread.
    private fun loadPhotos() {
        Thread {
            val found = mutableListOf<Uri>()
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(MediaStore.Images.Media._ID)
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
            contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                while (cursor.moveToNext() && found.size < MAX_PHOTOS_IN_GRID) {
                    found.add(ContentUris.withAppendedId(collection, cursor.getLong(idColumn)))
                }
            }
            runOnUiThread {
                photos.clear()
                photos.addAll(found)
                adapter.notifyDataSetChanged()
                if (photos.isEmpty()) {
                    showEmpty(R.string.picker_no_photos)
                } else {
                    tvEmpty.visibility = View.GONE
                    if (previewed == null) showPreview(photos[0])
                }
            }
        }.start()
    }

    private fun showEmpty(message: Int) {
        tvEmpty.setText(message)
        tvEmpty.visibility = View.VISIBLE
    }

    // Tap: show it big. One-at-a-time mode picks just this photo; Select multiple adds / removes it.
    private fun onPhotoTapped(uri: Uri) {
        showPreview(uri)
        if (multiSelect) {
            when {
                uri in selected -> selected.remove(uri)
                selected.size < maxPhotos -> selected.add(uri)
                else -> Toast.makeText(this, getString(R.string.create_max_photos, maxPhotos), Toast.LENGTH_SHORT).show()
            }
        } else {
            selected.clear()
            selected.add(uri)
        }
        adapter.notifyDataSetChanged()
        updateNext()
    }

    private fun showPreview(uri: Uri) {
        previewed = uri
        ImageUtils.thumbnail(this, uri, ImageUtils.POST_SIZE) { bitmap ->
            if (previewed == uri) ivPreview.setImageBitmap(bitmap)
        }
    }

    private fun toggleMultiSelect() {
        multiSelect = !multiSelect
        // Back to one at a time: keep only the photo in the preview
        if (!multiSelect) {
            val keep = previewed?.takeIf { it in selected }
            selected.clear()
            keep?.let { selected.add(it) }
        }
        styleSelectMultiple()
        adapter.notifyDataSetChanged()
        updateNext()
    }

    // Teal pill while Select multiple is on, dimmed while off
    private fun styleSelectMultiple() {
        val color = if (multiSelect) R.color.kinnect_teal else R.color.photo_dim
        findViewById<View>(R.id.ll_select_multiple).backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, color))
    }

    // "Next (2)": greyed out until something is picked
    private fun updateNext() {
        tvNext.text = getString(R.string.picker_next_count, selected.size)
        tvNext.isEnabled = selected.isNotEmpty()
        tvNext.alpha = if (selected.isNotEmpty()) 1f else 0.4f
    }

    private fun returnSelection() {
        if (selected.isEmpty()) return
        val result = Intent()
        result.putParcelableArrayListExtra(EXTRA_URIS, ArrayList(selected))
        setResult(RESULT_OK, result)
        finish()
    }
}