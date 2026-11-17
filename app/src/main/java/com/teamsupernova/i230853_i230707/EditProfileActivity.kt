package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.graphics.BitmapFactory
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
import java.io.File

/*
  SCREEN 16 · Edit profile
  Change profile picture, cover photo, name, unique username and bio through users/update.php (the server checks
  the username is free and stores the pictures). Also the first-time setup step after Sign up.
 */
class EditProfileActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_NAME = "extra_name"
        const val EXTRA_BIO = "extra_bio"
        const val EXTRA_IS_FIRST_TIME = "extra_is_first_time"
    }

    // 3–20 characters: lowercase letters, numbers, dot and underscore
    private val usernamePattern = Regex("^[a-z0-9._]{3,20}$")

    private lateinit var uid: String
    private var isFirstTime = false
    private var saving = false

    // New pictures picked on this screen (shrunk JPEG files), uploaded only when the user taps Save
    private var pendingPhoto: File? = null
    private var pendingCover: File? = null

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

        val myId = Account.userId
        if (myId == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        uid = myId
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

        loadProfile()
    }

    // Fills the form from the saved profile (works offline), replacing the design's sample values
    private fun loadProfile() {
        val me = Account.me
        val email = me?.optString("email") ?: ""
        val name = me?.optString("name") ?: ""
        etName.setText(name)
        tvAvatar.text = Session.initialsOf(name)
        Media.showAvatar(ivAvatar, me?.stringOrNull("photo"))
        me?.stringOrNull("cover")?.let { Media.load(ivCover, it, R.drawable.art_cover_me) }

        val username = me?.stringOrNull("username") ?: ""
        // No username yet → suggest one from the email, e.g. "anas.ktk@mail.com" → "anas.ktk"
        etUsername.setText(username.ifEmpty { suggestUsername(email) })
        etBio.setText(me?.stringOrNull("bio") ?: "")
        etWebsite.setText(me?.stringOrNull("website") ?: "")
        etEmail.setText(email)
        etPhone.setText(me?.stringOrNull("phone") ?: "")
        tvGender.text = me?.stringOrNull("gender") ?: ""
    }

    // Shrinks the picked picture into a JPEG file (background thread), then shows it as a preview
    private fun usePickedPicture(uri: Uri, isCover: Boolean) {
        tvSave.isEnabled = false
        val target = File(cacheDir, if (isCover) "edit_cover.jpg" else "edit_photo.jpg")
        Thread {
            val file = if (isCover) {
                ImageUtils.compressToFile(this, uri, ImageUtils.COVER_SIZE, square = false, target)
            } else {
                ImageUtils.compressToFile(this, uri, ImageUtils.AVATAR_SIZE, square = true, target)
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                tvSave.isEnabled = !saving
                if (file == null) {
                    toast(getString(R.string.edit_photo_failed))
                } else if (isCover) {
                    pendingCover = file
                    // Same file name each time: skip Glide's cache so the new picture shows
                    ivCover.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
                } else {
                    pendingPhoto = file
                    ivAvatar.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
                    ivAvatar.visibility = View.VISIBLE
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
        // The username must be checked by the server, so saving needs a connection
        if (!Net.isOnline) {
            toast(getString(R.string.error_no_internet))
            return
        }

        saving = true
        tvSave.isEnabled = false
        val fields = mapOf(
            "name" to name,
            "username" to username,
            "bio" to bio,
            "website" to etWebsite.text.toString().trim(),
            "phone" to etPhone.text.toString().trim()
        )
        val files = mutableListOf<Api.FilePart>()
        pendingPhoto?.let { files.add(Api.FilePart("photo", it)) }
        pendingCover?.let { files.add(Api.FilePart("cover", it)) }

        Api.upload("users/update.php", fields, files, tag = this) { result ->
            val user = result.json?.optJSONObject("user")
            if (result.ok && user != null) {
                Account.updateMe(user)
                pendingPhoto?.delete()
                pendingCover?.delete()
                finishSave(name, bio)
                return@upload
            }
            saving = false
            tvSave.isEnabled = true
            if (result.status == 0) {
                toast(Api.connectionError(this, result))
                return@upload
            }
            toast(getString(when {
                result.error == "username_taken" -> R.string.edit_error_username_taken
                result.error == "bad_username" -> R.string.edit_error_username_format
                result.error == "missing_bio" -> R.string.edit_error_bio
                result.error == "file_too_big" || result.error == "unsupported_file_type" -> R.string.edit_photo_failed
                else -> R.string.error_save_profile
            }))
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

    override fun onDestroy() {
        super.onDestroy()
        Api.cancel(this)
    }
}