package com.teamsupernova.i230853_i230707

import android.app.DatePickerDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.util.Patterns
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.database.ServerValue
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

/*
  SCREEN 03 · Sign up
  Creates the Firebase Auth account, saves the user to the Realtime Database, then opens profile setup.
 */
class SignupActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var btnCreate: Button
    private lateinit var tvBirthDay: TextView
    private lateinit var tvBirthMonth: TextView
    private lateinit var tvBirthYear: TextView

    // Stays null until the user picks a birthday
    private var birthday: Calendar? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_signup)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        auth = FirebaseAuth.getInstance()
        btnCreate = findViewById(R.id.btn_signup_create)

        findViewById<ImageView>(R.id.iv_signup_back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tv_signup_log_in).setOnClickListener { finish() }

        val etFirstName = findViewById<EditText>(R.id.et_first_name)
        val etLastName = findViewById<EditText>(R.id.et_last_name)
        val etEmail = findViewById<EditText>(R.id.et_signup_email)
        val etPassword = findViewById<EditText>(R.id.et_signup_password)
        val rgGender = findViewById<RadioGroup>(R.id.rg_gender)
        val cbAgree = findViewById<CheckBox>(R.id.cb_agree_terms)

        // The design's sample text becomes grey hints, so the form starts empty
        for (field in listOf(etFirstName, etLastName, etEmail)) {
            field.hint = field.text.toString()
            field.setText("")
        }
        etPassword.setText("")
        updateStrength("")

        // Eye icon shows / hides the password
        var isPasswordVisible = false
        findViewById<ImageView>(R.id.iv_signup_show_password).setOnClickListener {
            isPasswordVisible = !isPasswordVisible
            etPassword.transformationMethod = if (isPasswordVisible) {
                HideReturnsTransformationMethod.getInstance()
            } else {
                PasswordTransformationMethod.getInstance()
            }
            etPassword.setSelection(etPassword.text.length)
        }

        // Password strength updates as the user types
        etPassword.doAfterTextChanged { updateStrength(it?.toString() ?: "") }

        // Birthday: the three boxes open one date picker
        tvBirthDay = findViewById(R.id.tv_birth_day)
        tvBirthMonth = findViewById(R.id.tv_birth_month)
        tvBirthYear = findViewById(R.id.tv_birth_year)
        showBirthday()
        for (tv in listOf(tvBirthDay, tvBirthMonth, tvBirthYear)) {
            (tv.parent.parent as View).setOnClickListener { pickBirthday() }
        }

        // Selected gender option turns bold
        rgGender.setOnCheckedChangeListener { group, checkedId ->
            for (i in 0 until group.childCount) {
                val option = group.getChildAt(i) as RadioButton
                option.setTypeface(null, if (option.id == checkedId) Typeface.BOLD else Typeface.NORMAL)
            }
        }

        btnCreate.setOnClickListener {
            val firstName = etFirstName.text.toString().trim()
            val lastName = etLastName.text.toString().trim()
            val email = etEmail.text.toString().trim()
            val password = etPassword.text.toString()
            val gender = findViewById<RadioButton>(rgGender.checkedRadioButtonId)?.text?.toString() ?: ""

            val error = when {
                firstName.isEmpty() || lastName.isEmpty() -> R.string.signup_error_name
                birthday == null -> R.string.signup_error_birthday
                !Patterns.EMAIL_ADDRESS.matcher(email).matches() -> R.string.signup_error_email
                password.length < 6 -> R.string.signup_error_password_short
                !cbAgree.isChecked -> R.string.signup_error_terms
                else -> null
            }
            if (error != null) {
                toast(getString(error))
                return@setOnClickListener
            }

            createAccount(firstName, lastName, email, password, gender)
        }
    }

    // Firebase Auth creates the account (it also rejects emails that are already registered)
    private fun createAccount(firstName: String, lastName: String, email: String, password: String, gender: String) {
        btnCreate.isEnabled = false
        auth.createUserWithEmailAndPassword(email, password).addOnCompleteListener(this) { task ->
            val uid = auth.currentUser?.uid
            if (!task.isSuccessful || uid == null) {
                btnCreate.isEnabled = true
                toast(getString(errorMessage(task.exception)))
                return@addOnCompleteListener
            }
            saveUser(uid, firstName, lastName, email, gender)
        }
    }

    // Saves the new user under users/{uid}. The password is NOT stored here — Firebase Auth keeps it.
    private fun saveUser(uid: String, firstName: String, lastName: String, email: String, gender: String) {
        val fullName = "$firstName $lastName"
        val b = birthday!!
        val user = mapOf(
            "uid" to uid,
            "firstName" to firstName,
            "lastName" to lastName,
            "name" to fullName,
            "nameLower" to fullName.lowercase(),
            "email" to email,
            "gender" to gender,
            "birthday" to String.format(
                Locale.US, "%04d-%02d-%02d",
                b.get(Calendar.YEAR), b.get(Calendar.MONTH) + 1, b.get(Calendar.DAY_OF_MONTH)
            ),
            "online" to true,
            "createdAt" to ServerValue.TIMESTAMP
        )

        Session.usersRef().child(uid).setValue(user).addOnCompleteListener(this) { task ->
            if (!task.isSuccessful) toast(getString(R.string.error_save_profile))

            getSharedPreferences(Session.PREFS, MODE_PRIVATE).edit {
                putString(Session.KEY_LAST_EMAIL, email)
                putString(Session.KEY_LAST_NAME, fullName)
            }
            toast(getString(R.string.signup_success))

            // First-time users choose a username and bio before reaching Home
            Session.openFresh(this, EditProfileActivity::class.java, firstTimeSetup = true)
        }
    }

    private fun pickBirthday() {
        val start = birthday ?: Calendar.getInstance().apply { set(2004, Calendar.JANUARY, 1) }
        val dialog = DatePickerDialog(
            this,
            { _, year, month, day ->
                birthday = Calendar.getInstance().apply { set(year, month, day) }
                showBirthday()
            },
            start.get(Calendar.YEAR), start.get(Calendar.MONTH), start.get(Calendar.DAY_OF_MONTH)
        )
        dialog.datePicker.maxDate = System.currentTimeMillis()
        dialog.show()
    }

    // Shows the picked date in the three boxes, or grey dashes before one is picked
    private fun showBirthday() {
        val b = birthday
        val color = ContextCompat.getColor(this, if (b == null) R.color.text_muted else R.color.text_primary)
        tvBirthDay.text = b?.get(Calendar.DAY_OF_MONTH)?.toString() ?: "–"
        tvBirthMonth.text = if (b == null) "–" else DateFormatSymbols(Locale.US).shortMonths[b.get(Calendar.MONTH)]
        tvBirthYear.text = b?.get(Calendar.YEAR)?.toString() ?: "–"
        for (tv in listOf(tvBirthDay, tvBirthMonth, tvBirthYear)) tv.setTextColor(color)
    }

    // Three bars + label under the password: Weak (under 6), Medium (6–9), Strong (10+)
    private fun updateStrength(password: String) {
        val tvStrength = findViewById<TextView>(R.id.tv_password_strength)
        val bars = tvStrength.parent as LinearLayout
        val grey = ContextCompat.getColor(this, R.color.input_border)
        val orange = ContextCompat.getColor(this, R.color.accent_orange)
        val teal = ContextCompat.getColor(this, R.color.kinnect_teal)

        val (filled, color, label) = when {
            password.isEmpty() -> Triple(0, grey, "")
            password.length < 6 -> Triple(1, orange, getString(R.string.password_strength_weak))
            password.length < 10 -> Triple(2, orange, getString(R.string.password_strength_medium))
            else -> Triple(3, teal, getString(R.string.password_strength_strong))
        }
        for (i in 0 until 3) {
            bars.getChildAt(i).backgroundTintList = ColorStateList.valueOf(if (i < filled) color else grey)
        }
        tvStrength.text = label
        tvStrength.setTextColor(color)
    }

    private fun errorMessage(e: Exception?): Int = when (e) {
        is FirebaseAuthUserCollisionException -> R.string.signup_error_email_taken
        is FirebaseAuthWeakPasswordException -> R.string.signup_error_password_short
        is FirebaseAuthInvalidCredentialsException -> R.string.signup_error_email
        is FirebaseNetworkException -> R.string.error_no_internet
        else -> R.string.error_generic
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}