package com.teamsupernova.i230853_i230707

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/*
  SCREEN 01 · Splash
  Shows for 5 seconds, then opens Home (or unfinished profile setup) if a session token is saved on the phone —
  even offline — otherwise Log in.
 */
class SplashActivity : AppCompatActivity() {

    // Splash stays visible for 5 seconds
    private val splashDelay = 5000L

    private val handler = Handler(Looper.getMainLooper())
    private val navigateRunnable = Runnable { navigate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // While the splash shows, quietly refresh the saved profile (does nothing offline).
        // If the server says the token is no longer valid, this phone is signed out and Log in opens.
        if (Account.isSignedIn) {
            Api.get("auth/me.php", tag = this) { result ->
                if (result.status == 401) {
                    LocalDb.clearAll()
                    Account.clear()
                }
                result.json?.optJSONObject("user")?.takeIf { result.ok }?.let { Account.updateMe(it) }
            }
        }

        handler.postDelayed(navigateRunnable, splashDelay)
    }

    private fun navigate() {
        if (Account.isSignedIn) {
            Session.openHomeOrSetup(this)
        } else {
            Session.openFresh(this, LoginActivity::class.java)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(navigateRunnable)
        Api.cancel(this)
    }
}
