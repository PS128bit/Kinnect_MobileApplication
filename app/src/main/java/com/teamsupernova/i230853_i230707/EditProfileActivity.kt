package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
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
  Loads and saves the profile. Also the required first-time setup step (unique username + bio) after Sign up.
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
    private var oldUsername = ""

    private lateinit var etName: EditText
    private lateinit var etUsername: EditText
    private lateinit var etWebsite: EditText
    private lateinit var etBio: EditText
    private lateinit var etEmail: EditText
    private lateinit var etPhone: EditText
    private lateinit var tvGender: TextView
    private lateinit var tvAvatar: TextView
    private lateinit var tvSave: TextView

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

        tvSave.setOnClickListener { save() }

        loadProfile(user.email ?: "")
    }

    // Fills the form from users/{uid}, replacing the design's sample values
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

                oldUsername = snapshot.child("username").getValue(String::class.java) ?: ""
                // No username yet → suggest one from the email, e.g. "anas.ktk@mail.com" → "anas.ktk"
                etUsername.setText(oldUsername.ifEmpty { suggestUsername(email) })

                etBio.setText(snapshot.child("bio").getValue(String::class.java) ?: "")
                etWebsite.setText(snapshot.child("website").getValue(String::class.java) ?: "")
                etPhone.setText(snapshot.child("phone").getValue(String::class.java) ?: "")
                tvGender.text = snapshot.child("gender").getValue(String::class.java) ?: ""
                tvSave.isEnabled = true
            }

            override fun onCancelled(error: DatabaseError) {
                tvSave.isEnabled = true
                toast(getString(R.string.error_generic))
            }
        })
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
        val usernamesRef = FirebaseDatabase.getInstance().getReference("usernames")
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
        val firstName = name.substringBefore(" ")
        val lastName = name.substringAfter(" ", "")
        val updates = mapOf(
            "name" to name,
            "nameLower" to name.lowercase(),
            "firstName" to firstName,
            "lastName" to lastName,
            "username" to username,
            "bio" to bio,
            "website" to etWebsite.text.toString().trim(),
            "phone" to etPhone.text.toString().trim()
        )

        Session.usersRef().child(uid).updateChildren(updates).addOnCompleteListener(this) { task ->
            if (!task.isSuccessful) {
                tvSave.isEnabled = true
                toast(getString(R.string.error_save_profile))
                return@addOnCompleteListener
            }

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
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}