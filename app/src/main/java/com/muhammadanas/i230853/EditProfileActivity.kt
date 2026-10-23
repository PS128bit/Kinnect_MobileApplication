package com.muhammadanas.i230853

import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.database.FirebaseDatabase

/*
  SCREEN 16 · Edit profile
  Pre-fills info from the Sign up page (first name, last name, email) and supports
  first-time user profile setup (unique username and bio) before reaching Home.
 */

class EditProfileActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_NAME = "extra_name"
        const val EXTRA_BIO = "extra_bio"
        const val EXTRA_IS_FIRST_TIME = "extra_is_first_time"
        const val EXTRA_USER_ID = "extra_user_id"
        const val EXTRA_FIRST_NAME = "extra_first_name"
        const val EXTRA_LAST_NAME = "extra_last_name"
        const val EXTRA_EMAIL = "extra_email"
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

        val etName = findViewById<EditText>(R.id.et_edit_name)
        val etUsername = findViewById<EditText>(R.id.et_edit_username)
        val etBio = findViewById<EditText>(R.id.et_edit_bio)
        val etEmail = findViewById<EditText>(R.id.et_edit_email)
        val tvAvatar = findViewById<TextView>(R.id.tv_edit_avatar)

        val isFirstTime = intent.getBooleanExtra(EXTRA_IS_FIRST_TIME, false)
        val userId = intent.getStringExtra(EXTRA_USER_ID)
        val firstName = intent.getStringExtra(EXTRA_FIRST_NAME) ?: ""
        val lastName = intent.getStringExtra(EXTRA_LAST_NAME) ?: ""
        val email = intent.getStringExtra(EXTRA_EMAIL) ?: ""

        // Pre-fill data from Sign up page
        val fullName = if (firstName.isNotEmpty() || lastName.isNotEmpty()) "$firstName $lastName".trim() else ""
        if (fullName.isNotEmpty()) {
            etName.setText(fullName)
            val parts = fullName.split(" ")
            val initials = if (parts.size >= 2) {
                "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
            } else {
                fullName.take(2).uppercase()
            }
            tvAvatar.text = initials
        }

        if (email.isNotEmpty()) {
            etEmail.setText(email)
            // Suggest a default username based on email prefix if username is empty
            val defaultUsername = email.substringBefore("@")
            etUsername.setText(defaultUsername)
        }

        // Cancel: nothing changes, go back or home if first time
        findViewById<TextView>(R.id.tv_edit_cancel).setOnClickListener {
            if (isFirstTime) {
                val homeIntent = Intent(this, HomeActivity::class.java)
                homeIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                startActivity(homeIntent)
                finish()
            } else {
                setResult(RESULT_CANCELED)
                finish()
            }
        }

        // Save
        findViewById<TextView>(R.id.tv_edit_save).setOnClickListener {
            val name = etName.text.toString().trim()
            val username = etUsername.text.toString().trim()
            val bio = etBio.text.toString().trim()
            val savedEmail = etEmail.text.toString().trim()

            if (isFirstTime && userId != null) {
                // Save updated info, unique username, and bio to Realtime Database, then go to Home
                val updates = mapOf(
                    "name" to name,
                    "firstName" to firstName,
                    "lastName" to lastName,
                    "username" to username,
                    "bio" to bio,
                    "email" to savedEmail,
                    "online" to true
                )
                FirebaseDatabase.getInstance().getReference("users").child(userId)
                    .updateChildren(updates)
                    .addOnCompleteListener {
                        val homeIntent = Intent(this, HomeActivity::class.java)
                        homeIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        startActivity(homeIntent)
                        finish()
                    }
            } else {
                val result = Intent()
                if (name.isNotEmpty()) {
                    result.putExtra(EXTRA_NAME, name)
                }
                if (bio.isNotEmpty()) {
                    result.putExtra(EXTRA_BIO, bio)
                }
                setResult(RESULT_OK, result)
                finish()
            }
        }
    }
}
