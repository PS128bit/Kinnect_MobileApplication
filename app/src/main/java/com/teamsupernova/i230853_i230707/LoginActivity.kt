package com.teamsupernova.i230853_i230707

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.RelativeLayout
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
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 02 · Log in
  Recent login card shows the last account that signed in on the device (name, email, and avatar initials).
  Tapping it pre-fills the email.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_login)

        auth = FirebaseAuth.getInstance()

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val etEmail = findViewById<EditText>(R.id.et_email)
        val etPassword = findViewById<EditText>(R.id.et_password)
        val ivShowPassword = findViewById<ImageView>(R.id.iv_show_password)
        val tvRecentName = findViewById<TextView>(R.id.tv_recent_name)
        val tvRecentTap = findViewById<TextView>(R.id.tv_recent_tap)
        val tvRecentAvatar = findViewById<TextView>(R.id.tv_recent_avatar)
        val rlRecentLogin = findViewById<RelativeLayout>(R.id.rl_recent_login)

        // Show/Hide password toggle
        var isPasswordVisible = false
        ivShowPassword.setOnClickListener {
            isPasswordVisible = !isPasswordVisible
            if (isPasswordVisible) {
                etPassword.transformationMethod = HideReturnsTransformationMethod.getInstance()
            } else {
                etPassword.transformationMethod = PasswordTransformationMethod.getInstance()
            }
            etPassword.setSelection(etPassword.text.length)
        }

        // Load last logged-in account from SharedPreferences and display on Recent Login card
        val prefs = getSharedPreferences("KinnectPrefs", MODE_PRIVATE)
        val lastEmail = prefs.getString("last_login_email", null)
        val lastName = prefs.getString("last_login_name", null)

        if (!lastName.isNullOrEmpty()) {
            tvRecentName.text = lastName
            if (!lastEmail.isNullOrEmpty()) {
                tvRecentTap.text = lastEmail
                etEmail.setText(lastEmail)
            }
            val parts = lastName.split(" ")
            val initials = if (parts.size >= 2) {
                "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
            } else {
                lastName.take(2).uppercase()
            }
            tvRecentAvatar.text = initials
        } else if (!lastEmail.isNullOrEmpty()) {
            tvRecentName.text = lastEmail
            etEmail.setText(lastEmail)
            tvRecentAvatar.text = lastEmail.take(2).uppercase()
        }

        // Tapping recent login card pre-fills email
        rlRecentLogin.setOnClickListener {
            if (!lastEmail.isNullOrEmpty()) {
                etEmail.setText(lastEmail)
                etPassword.requestFocus()
                Toast.makeText(this, "Pre-filled with $lastEmail", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "No recent account found. You need to sign in first.", Toast.LENGTH_SHORT).show()
            }
        }

        // "Log in" -> Check database dataset for name/email and verify password against dataset
        findViewById<Button>(R.id.btn_log_in).setOnClickListener {
            val input = etEmail.text.toString().trim()
            val password = etPassword.text.toString().trim()

            if (input.isEmpty() || password.isEmpty()) {
                Toast.makeText(this, "You need to sign in first by entering your name/email and password", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            val usersRef = FirebaseDatabase.getInstance().getReference("users")
            usersRef.addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    var foundUserKey: String? = null
                    var foundEmail: String? = null
                    var foundName: String? = null

                    for (child in snapshot.children) {
                        val email = child.child("email").getValue(String::class.java) ?: ""
                        val firstName = child.child("firstName").getValue(String::class.java) ?: ""
                        val lastName = child.child("lastName").getValue(String::class.java) ?: ""
                        val username = child.child("username").getValue(String::class.java) ?: ""
                        val fullName = "$firstName $lastName".trim()

                        if (email.equals(input, ignoreCase = true) ||
                            firstName.equals(input, ignoreCase = true) ||
                            lastName.equals(input, ignoreCase = true) ||
                            username.equals(input, ignoreCase = true) ||
                            fullName.equals(input, ignoreCase = true)) {
                            foundUserKey = child.key
                            foundEmail = email
                            foundName = fullName
                            break
                        }
                    }

                    if (foundUserKey != null && !foundEmail.isNullOrEmpty()) {
                        val dbPassword = snapshot.child(foundUserKey).child("password").getValue(String::class.java) ?: ""

                        // Verify password against dataset record
                        if (dbPassword.isNotEmpty() && dbPassword == password) {
                            usersRef.child(foundUserKey).child("online").setValue(true)
                            prefs.edit {
                                putString("last_login_email", foundEmail)
                                if (!foundName.isNullOrEmpty()) {
                                    putString("last_login_name", foundName)
                                }
                            }
                            Toast.makeText(this@LoginActivity, "Login successful", Toast.LENGTH_SHORT).show()
                            openHome()
                        } else if (dbPassword.isEmpty()) {
                            auth.signInWithEmailAndPassword(foundEmail, password).addOnCompleteListener { task ->
                                if (task.isSuccessful) {
                                    usersRef.child(foundUserKey).child("online").setValue(true)
                                    prefs.edit {
                                        putString("last_login_email", foundEmail)
                                        if (!foundName.isNullOrEmpty()) {
                                            putString("last_login_name", foundName)
                                        }
                                    }
                                    Toast.makeText(this@LoginActivity, "Login successful", Toast.LENGTH_SHORT).show()
                                    openHome()
                                } else {
                                    Toast.makeText(
                                        this@LoginActivity,
                                        "Error: Incorrect password. Please check your credentials and try again.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        } else {
                            Toast.makeText(
                                this@LoginActivity,
                                "Error: Incorrect password. Please check your credentials and try again.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } else {
                        Toast.makeText(
                            this@LoginActivity,
                            "Error: No user with that name or email exists in the database. Please sign up first!",
                            Toast.LENGTH_LONG
                        ).show()
                        val intent = Intent(this@LoginActivity, SignupActivity::class.java)
                        startActivity(intent)
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    Toast.makeText(this@LoginActivity, "Database error: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        // "Create new account" -> Sign up
        findViewById<Button>(R.id.btn_create_account).setOnClickListener {
            startActivity(Intent(this, SignupActivity::class.java))
        }
    }

    private fun openHome() {
        val intent = Intent(this, HomeActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }
}
