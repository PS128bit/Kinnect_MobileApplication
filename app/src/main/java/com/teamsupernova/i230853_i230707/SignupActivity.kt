package com.teamsupernova.i230853_i230707

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.widget.Button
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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 03 · Sign up
  New account form connected to Firebase Authentication and Realtime Database.
  Checks if the email is already registered in the dataset before creating a new account.
  Passes sign-up info (first name, last name, email) to the Edit Profile setup page.
 */
class SignupActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_signup)

        auth = FirebaseAuth.getInstance()

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        findViewById<ImageView>(R.id.iv_signup_back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tv_signup_log_in).setOnClickListener { finish() }

        val etFirstName = findViewById<EditText>(R.id.et_first_name)
        val etLastName = findViewById<EditText>(R.id.et_last_name)
        val etEmail = findViewById<EditText>(R.id.et_signup_email)
        val etPassword = findViewById<EditText>(R.id.et_signup_password)
        val ivShowPassword = findViewById<ImageView>(R.id.iv_signup_show_password)
        val rgGender = findViewById<RadioGroup>(R.id.rg_gender)
        val tvPasswordStrength = findViewById<TextView>(R.id.tv_password_strength)

        // Show/Hide password toggle for signup
        var isSignupPasswordVisible = false
        ivShowPassword.setOnClickListener {
            isSignupPasswordVisible = !isSignupPasswordVisible
            if (isSignupPasswordVisible) {
                etPassword.transformationMethod = HideReturnsTransformationMethod.getInstance()
            } else {
                etPassword.transformationMethod = PasswordTransformationMethod.getInstance()
            }
            etPassword.setSelection(etPassword.text.length)
        }

        // Password strength updates as the user types
        etPassword.doAfterTextChanged { text ->
            val password = text?.toString() ?: ""
            val strengthLayout = tvPasswordStrength.parent as? LinearLayout
            val bar1 = strengthLayout?.getChildAt(0)
            val bar2 = strengthLayout?.getChildAt(1)
            val bar3 = strengthLayout?.getChildAt(2)

            val inactiveColor = ContextCompat.getColor(this, R.color.input_border)
            val activeColor = ContextCompat.getColor(this, R.color.accent_orange)
            val strongColor = ContextCompat.getColor(this, R.color.kinnect_teal)

            when {
                password.length < 6 -> {
                    bar1?.backgroundTintList = ColorStateList.valueOf(activeColor)
                    bar2?.backgroundTintList = ColorStateList.valueOf(inactiveColor)
                    bar3?.backgroundTintList = ColorStateList.valueOf(inactiveColor)
                    tvPasswordStrength.text = "Weak"
                    tvPasswordStrength.setTextColor(activeColor)
                }
                password.length < 10 -> {
                    bar1?.backgroundTintList = ColorStateList.valueOf(activeColor)
                    bar2?.backgroundTintList = ColorStateList.valueOf(activeColor)
                    bar3?.backgroundTintList = ColorStateList.valueOf(inactiveColor)
                    tvPasswordStrength.text = "Medium"
                    tvPasswordStrength.setTextColor(activeColor)
                }
                else -> {
                    bar1?.backgroundTintList = ColorStateList.valueOf(strongColor)
                    bar2?.backgroundTintList = ColorStateList.valueOf(strongColor)
                    bar3?.backgroundTintList = ColorStateList.valueOf(strongColor)
                    tvPasswordStrength.text = "Strong"
                    tvPasswordStrength.setTextColor(strongColor)
                }
            }
        }

        findViewById<Button>(R.id.btn_signup_create).setOnClickListener {
            val firstName = etFirstName.text.toString().trim()
            val lastName = etLastName.text.toString().trim()
            val email = etEmail.text.toString().trim()
            val password = etPassword.text.toString().trim()

            val selectedGenderId = rgGender.checkedRadioButtonId
            val genderButton = findViewById<RadioButton>(selectedGenderId)
            val gender = genderButton?.text?.toString() ?: "Not specified"

            if (email.isEmpty() || password.isEmpty() || firstName.isEmpty()) {
                Toast.makeText(this, "Please fill in all required fields", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Check if email already exists in the Realtime Database dataset before creating an account
            val usersRef = FirebaseDatabase.getInstance().getReference("users")
            usersRef.orderByChild("email").equalTo(email)
                .addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        if (snapshot.exists()) {
                            Toast.makeText(
                                this@SignupActivity,
                                "This email is already registered. Please log in instead!",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            auth.createUserWithEmailAndPassword(email, password)
                                .addOnCompleteListener(this@SignupActivity) { task ->
                                    val userId = auth.currentUser?.uid ?: "user_${System.currentTimeMillis()}"
                                    val fullName = "$firstName $lastName".trim()

                                    val userMap = mapOf(
                                        "uid" to userId,
                                        "firstName" to firstName,
                                        "lastName" to lastName,
                                        "email" to email,
                                        "password" to password,
                                        "gender" to gender,
                                        "online" to true,
                                        "createdAt" to System.currentTimeMillis()
                                    )

                                    usersRef.child(userId).setValue(userMap)

                                    // Save last login email and name for the Recent Login card
                                    val prefs = getSharedPreferences("KinnectPrefs", MODE_PRIVATE)
                                    prefs.edit {
                                        putString("last_login_email", email)
                                        putString("last_login_name", fullName)
                                    }

                                    Toast.makeText(this@SignupActivity, "Account created successfully!", Toast.LENGTH_SHORT).show()

                                    // Pass first name, last name, and email to Edit Profile page
                                    val intent = Intent(this@SignupActivity, EditProfileActivity::class.java)
                                    intent.putExtra(EditProfileActivity.EXTRA_IS_FIRST_TIME, true)
                                    intent.putExtra(EditProfileActivity.EXTRA_USER_ID, userId)
                                    intent.putExtra(EditProfileActivity.EXTRA_FIRST_NAME, firstName)
                                    intent.putExtra(EditProfileActivity.EXTRA_LAST_NAME, lastName)
                                    intent.putExtra(EditProfileActivity.EXTRA_EMAIL, email)
                                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                    startActivity(intent)
                                    finish()
                                }
                        }
                    }

                    override fun onCancelled(error: DatabaseError) {
                        Toast.makeText(this@SignupActivity, "Database error: ${error.message}", Toast.LENGTH_SHORT).show()
                    }
                })
        }

        rgGender.setOnCheckedChangeListener { group, checkedId ->
            for (i in 0 until group.childCount) {
                val option = group.getChildAt(i) as RadioButton
                val style = if (option.id == checkedId) Typeface.BOLD else Typeface.NORMAL
                option.setTypeface(null, style)
            }
        }
    }
}
