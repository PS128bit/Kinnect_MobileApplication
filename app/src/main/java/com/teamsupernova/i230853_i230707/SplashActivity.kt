package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth

/*
  SCREEN 01 · Splash
  Teal launch screen with the Kinnect logo.
  Remains visible for 5 seconds, then checks authentication state:
  - If a user is already logged in, navigates directly to Home.
  - Otherwise, opens Log in.
 */

class SplashActivity : AppCompatActivity() {

    // Splash stays visible for 5 seconds (5000 milliseconds)
    private val splashDelay = 5000L

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var auth: FirebaseAuth

    private val navigateRunnable = Runnable {
        checkAuthAndNavigate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        auth = FirebaseAuth.getInstance()

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // Start the 5-second countdown
        handler.postDelayed(navigateRunnable, splashDelay)
    }

    private fun checkAuthAndNavigate() {
        val currentUser = auth.currentUser
        val intent = if (currentUser != null) {
            Intent(this, HomeActivity::class.java)
        } else {
            Intent(this, LoginActivity::class.java)
        }
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(navigateRunnable)
    }
}
