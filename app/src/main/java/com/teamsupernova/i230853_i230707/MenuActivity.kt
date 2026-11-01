package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

/*
  SCREEN 19 · Menu
  Log out signs the user out, marks them offline in Realtime Database, and clears back stack.
 */
class MenuActivity : AppCompatActivity() {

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

        // Log out -> Sign out, mark offline in Realtime Database, and clear back stack
        findViewById<View>(R.id.ll_log_out).setOnClickListener {
            val currentUser = FirebaseAuth.getInstance().currentUser
            if (currentUser != null) {
                val userId = currentUser.uid
                val userRef = FirebaseDatabase.getInstance().getReference("users").child(userId)
                userRef.child("online").setValue(false)
                userRef.child("status").setValue("offline")
            }

            FirebaseAuth.getInstance().signOut()

            val intent = Intent(this, LoginActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            startActivity(intent)
        }
    }

    private fun openTab(screen: Class<*>) {
        val intent = Intent(this, screen)
        intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        startActivity(intent)
    }
}
