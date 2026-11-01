package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 02 · Log in
  Email + password sign in with Firebase Auth. Recent login card shows the last account on this device.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var prefs: SharedPreferences
    private lateinit var etEmail: EditText
    private lateinit var etPassword: EditText
    private lateinit var btnLogIn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_login)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        auth = FirebaseAuth.getInstance()
        prefs = getSharedPreferences(Session.PREFS, MODE_PRIVATE)
        etEmail = findViewById(R.id.et_email)
        etPassword = findViewById(R.id.et_password)
        btnLogIn = findViewById(R.id.btn_log_in)

        // The design's sample email becomes a grey hint, so both boxes start empty
        etEmail.hint = etEmail.text.toString()
        etEmail.setText("")
        etPassword.setText("")

        showRecentLogin()

        // Eye icon shows / hides the password
        var isPasswordVisible = false
        findViewById<ImageView>(R.id.iv_show_password).setOnClickListener {
            isPasswordVisible = !isPasswordVisible
            etPassword.transformationMethod = if (isPasswordVisible) {
                HideReturnsTransformationMethod.getInstance()
            } else {
                PasswordTransformationMethod.getInstance()
            }
            etPassword.setSelection(etPassword.text.length)
        }

        btnLogIn.setOnClickListener { logIn() }

        findViewById<TextView>(R.id.tv_forgot_password).setOnClickListener { sendPasswordReset() }

        findViewById<Button>(R.id.btn_create_account).setOnClickListener {
            startActivity(Intent(this, SignupActivity::class.java))
        }
    }

    // Recent login card: last account that signed in on this device. Hidden if there is none.
    private fun showRecentLogin() {
        val heading = findViewById<View>(R.id.tv_recent_login)
        val card = findViewById<View>(R.id.rl_recent_login)
        val lastEmail = prefs.getString(Session.KEY_LAST_EMAIL, null)
        val lastName = prefs.getString(Session.KEY_LAST_NAME, null)

        if (lastEmail.isNullOrEmpty()) {
            heading.visibility = View.GONE
            card.visibility = View.GONE
            return
        }

        val name = if (lastName.isNullOrEmpty()) lastEmail else lastName
        findViewById<TextView>(R.id.tv_recent_name).text = name
        findViewById<TextView>(R.id.tv_recent_avatar).text = Session.initialsOf(name)
        findViewById<View>(R.id.tv_recent_badge).visibility = View.GONE

        // Tap the card → email is filled in, cursor jumps to the password
        card.setOnClickListener {
            etEmail.setText(lastEmail)
            etPassword.requestFocus()
        }

        // ⋯ button → forget this account on this device
        findViewById<View>(R.id.iv_recent_more).setOnClickListener {
            prefs.edit {
                remove(Session.KEY_LAST_EMAIL)
                remove(Session.KEY_LAST_NAME)
            }
            heading.visibility = View.GONE
            card.visibility = View.GONE
        }
    }

    private fun logIn() {
        val email = etEmail.text.toString().trim()
        val password = etPassword.text.toString()

        if (email.isEmpty() || password.isEmpty()) {
            toast(getString(R.string.login_error_empty))
            return
        }

        btnLogIn.isEnabled = false
        auth.signInWithEmailAndPassword(email, password).addOnCompleteListener(this) { task ->
            if (task.isSuccessful) {
                onSignedIn(email)
            } else {
                btnLogIn.isEnabled = true
                toast(getString(errorMessage(task.exception)))
            }
        }
    }

    // Signed in: remember the account for the Recent login card, mark online, then Home or setup
    private fun onSignedIn(email: String) {
        val uid = auth.currentUser?.uid ?: return
        val userRef = Session.usersRef().child(uid)

        userRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                prefs.edit {
                    putString(Session.KEY_LAST_EMAIL, email)
                    putString(Session.KEY_LAST_NAME, Session.displayName(snapshot))
                }
                userRef.child("online").setValue(true)
                Session.openHomeOrSetup(this@LoginActivity, snapshot)
            }

            override fun onCancelled(error: DatabaseError) {
                Session.openFresh(this@LoginActivity, HomeActivity::class.java)
            }
        })
    }

    // "Forgot password?" → Firebase emails a reset link to the typed address
    private fun sendPasswordReset() {
        val email = etEmail.text.toString().trim()
        if (email.isEmpty()) {
            toast(getString(R.string.login_reset_need_email))
            return
        }
        auth.sendPasswordResetEmail(email).addOnCompleteListener(this) { task ->
            if (task.isSuccessful) {
                toast(getString(R.string.login_reset_sent, email))
            } else {
                toast(getString(errorMessage(task.exception)))
            }
        }
    }

    // Turns Firebase's error into a message the user understands
    private fun errorMessage(e: Exception?): Int = when (e) {
        is FirebaseAuthInvalidUserException -> R.string.login_error_no_account
        is FirebaseAuthInvalidCredentialsException -> R.string.login_error_wrong
        is FirebaseNetworkException -> R.string.error_no_internet
        is FirebaseTooManyRequestsException -> R.string.login_error_too_many
        else -> R.string.error_generic
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}