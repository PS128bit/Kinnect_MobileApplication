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
import org.json.JSONObject

/*
  SCREEN 02 · Log in
  Email + password sign in through auth/login.php; the session token it returns is saved encrypted on the phone.
  Recent login card shows the last account on this device.
 */
class LoginActivity : AppCompatActivity() {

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
        val body = JSONObject().put("email", email).put("password", password)
        Api.post("auth/login.php", body, tag = this) { result ->
            val user = result.json?.optJSONObject("user")
            val token = result.json?.stringOrNull("token")
            if (result.ok && user != null && token != null) {
                onSignedIn(email, token, user)
            } else {
                btnLogIn.isEnabled = true
                toast(if (result.status == 0) Api.connectionError(this, result) else getString(errorMessage(result)))
            }
        }
    }

    // Signed in: save the session, remember the account for the Recent login card, then Home or setup
    private fun onSignedIn(email: String, token: String, user: JSONObject) {
        // A different account than last time: nothing of the old one may show
        if (Account.userId != user.optString("id")) LocalDb.clearAll()
        Account.signIn(token, user)
        LocalDb.saveUser(user)
        prefs.edit {
            putString(Session.KEY_LAST_EMAIL, email)
            putString(Session.KEY_LAST_NAME, user.optString("name"))
        }
        Session.openHomeOrSetup(this)
    }

    // "Forgot password?": there's no email service on our server, so the user is told how to get help
    private fun sendPasswordReset() {
        val email = etEmail.text.toString().trim()
        if (email.isEmpty()) {
            toast(getString(R.string.login_reset_need_email))
            return
        }
        toast(getString(R.string.login_reset_unavailable))
    }

    // Turns the server's error into a message the user understands
    private fun errorMessage(result: Api.Result): Int = when {
        result.status == 0 -> R.string.error_no_internet
        result.error == "wrong_credentials" -> R.string.login_error_wrong
        result.status >= 500 -> R.string.error_server
        else -> R.string.error_generic
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}