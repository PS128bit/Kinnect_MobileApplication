package com.teamsupernova.i230853_i230707

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 01 · Splash
  Shows for 5 seconds, then opens Home (or unfinished profile setup) if signed in, otherwise Log in.
 */
class SplashActivity : AppCompatActivity() {

    // Splash stays visible for 5 seconds
    private val splashDelay = 5000L

    private val handler = Handler(Looper.getMainLooper())
    private val navigateRunnable = Runnable { checkAuthAndNavigate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        handler.postDelayed(navigateRunnable, splashDelay)
    }

    private fun checkAuthAndNavigate() {
        val currentUser = FirebaseAuth.getInstance().currentUser
        if (currentUser == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }

        // Signed in: Home if the profile is set up, otherwise back to the setup step
        Session.usersRef().child(currentUser.uid)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (!isFinishing) Session.openHomeOrSetup(this@SplashActivity, snapshot)
                }

                override fun onCancelled(error: DatabaseError) {
                    if (!isFinishing) Session.openFresh(this@SplashActivity, HomeActivity::class.java)
                }
            })
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(navigateRunnable)
    }
}