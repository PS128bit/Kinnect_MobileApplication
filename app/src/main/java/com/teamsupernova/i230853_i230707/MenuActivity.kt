package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ServerValue

/*
  SCREEN 19 · Menu
  Shortcuts and settings. Log out marks the user offline, signs out and clears the back stack.
 */
class MenuActivity : AppCompatActivity() {

    private var loggingOut = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_menu)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        TabBar.setup(this, MenuActivity::class.java)

        findViewById<View>(R.id.rl_menu_profile).setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }

        findViewById<View>(R.id.ll_shortcut_friends).setOnClickListener {
            openTab(FriendsActivity::class.java)
        }
        findViewById<View>(R.id.ll_shortcut_marketplace).setOnClickListener {
            openTab(MarketplaceActivity::class.java)
        }

        findViewById<View>(R.id.ll_log_out).setOnClickListener { logOut() }
    }

    // Offline must be written BEFORE signing out: once signed out, the database rules block the write.
    // If there's no internet the write can't finish, so we give it 3 seconds at most.
    private fun logOut() {
        if (loggingOut) return
        loggingOut = true

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            finishLogOut()
            return
        }

        val offline = mapOf<String, Any?>("online" to false, "lastSeen" to ServerValue.TIMESTAMP, "fcmToken" to null)
        Session.usersRef().child(user.uid).updateChildren(offline).addOnCompleteListener { finishLogOut() }
        Handler(Looper.getMainLooper()).postDelayed({ finishLogOut() }, 3000)
    }

    private var finished = false

    private fun finishLogOut() {
        if (finished) return
        finished = true
        FirebaseAuth.getInstance().signOut()
        Session.openFresh(this, LoginActivity::class.java)
    }

    private fun openTab(screen: Class<*>) {
        val intent = Intent(this, screen)
        intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        startActivity(intent)
    }
}