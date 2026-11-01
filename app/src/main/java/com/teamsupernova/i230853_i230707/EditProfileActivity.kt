package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 16 · Edit profile
  Pre-fills info from the Sign up page (first name, last name, email) and supports
  first-time user profile setup (unique username and bio) before reaching Home.
  Validates that username, email, and phone number are unique across the database dataset before saving.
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
        val etPhone = findViewById<EditText>(R.id.et_edit_phone)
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

        // Save with uniqueness check for username, email, and phone number across the database dataset
        findViewById<TextView>(R.id.tv_edit_save).setOnClickListener {
            val name = etName.text.toString().trim()
            val username = etUsername.text.toString().trim()
            val bio = etBio.text.toString().trim()
            val savedEmail = etEmail.text.toString().trim()
            val phone = etPhone.text.toString().trim()

            if (username.isEmpty() || savedEmail.isEmpty()) {
                Toast.makeText(this, "Username and email cannot be empty", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val usersRef = FirebaseDatabase.getInstance().getReference("users")
            usersRef.addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    var usernameTaken = false
                    var emailTaken = false
                    var phoneTaken = false

                    for (child in snapshot.children) {
                        val childKey = child.key
                        // Skip current user
                        if (childKey == userId) continue

                        val dbUsername = child.child("username").getValue(String::class.java) ?: ""
                        val dbEmail = child.child("email").getValue(String::class.java) ?: ""
                        val dbPhone = child.child("phone").getValue(String::class.java) ?: ""

                        if (dbUsername.isNotEmpty() && dbUsername.equals(username, ignoreCase = true)) {
                            usernameTaken = true
                        }
                        if (dbEmail.isNotEmpty() && dbEmail.equals(savedEmail, ignoreCase = true)) {
                            emailTaken = true
                        }
                        if (phone.isNotEmpty() && dbPhone.isNotEmpty() && dbPhone == phone) {
                            phoneTaken = true
                        }
                    }

                    when {
                        usernameTaken -> {
                            Toast.makeText(
                                this@EditProfileActivity,
                                "Error: This username is already taken by another user!",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        emailTaken -> {
                            Toast.makeText(
                                this@EditProfileActivity,
                                "Error: This email is already registered by another user!",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        phoneTaken -> {
                            Toast.makeText(
                                this@EditProfileActivity,
                                "Error: This phone number is already in use by another user!",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        else -> {
                            // All fields are unique / valid, proceed with saving update
                            val updates = mapOf(
                                "name" to name,
                                "firstName" to firstName,
                                "lastName" to lastName,
                                "username" to username,
                                "bio" to bio,
                                "email" to savedEmail,
                                "phone" to phone,
                                "online" to true
                            )
                            if (userId != null) {
                                usersRef.child(userId).updateChildren(updates).addOnCompleteListener {
                                    if (isFirstTime) {
                                        val homeIntent = Intent(this@EditProfileActivity, HomeActivity::class.java)
                                        homeIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                        startActivity(homeIntent)
                                        finish()
                                    } else {
                                        val result = Intent()
                                        result.putExtra(EXTRA_NAME, name)
                                        result.putExtra(EXTRA_BIO, bio)
                                        setResult(RESULT_OK, result)
                                        finish()
                                    }
                                }
                            } else {
                                finish()
                            }
                        }
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    Toast.makeText(this@EditProfileActivity, "Database error: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }
    }
}
