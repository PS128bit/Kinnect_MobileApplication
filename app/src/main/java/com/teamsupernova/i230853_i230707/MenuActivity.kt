package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 19 · Menu
  Your real name and picture on the profile card, shortcuts, and settings.
  Log out marks the user offline, stops push notifications to this phone, signs out and clears the back stack.
 */
class MenuActivity : AppCompatActivity() {

    private var loggingOut = false
    private var meRef: DatabaseReference? = null
    private var meListener: ValueEventListener? = null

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
        // Settings & privacy: your profile details
        findViewById<View>(R.id.ll_menu_settings).setOnClickListener {
            startActivity(Intent(this, EditProfileActivity::class.java))
        }
        // Parts of Kinnect the app doesn't have
        for (id in intArrayOf(R.id.ll_shortcut_memories, R.id.ll_shortcut_saved, R.id.ll_shortcut_groups,
            R.id.ll_shortcut_events, R.id.btn_menu_see_more, R.id.ll_menu_help, R.id.ll_menu_also_from)) {
            findViewById<View>(id).setOnClickListener {
                Toast.makeText(this, R.string.create_option_unavailable, Toast.LENGTH_SHORT).show()
            }
        }

        showMe()

        findViewById<View>(R.id.ll_log_out).setOnClickListener { logOut() }
    }

    // Your name and picture on the profile card, live (they change right after Edit profile)
    private fun showMe() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val avatar = findViewById<TextView>(R.id.tv_menu_avatar)
        avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
        val ref = Session.usersRef().child(uid)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                findViewById<TextView>(R.id.tv_menu_name).text = name
                avatar.text = Session.initialsOf(name)
                ImageUtils.showPhoto(findViewById(R.id.iv_menu_avatar), snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addValueEventListener(listener)
        meRef = ref
        meListener = listener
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

        // fcmToken removed too: this phone stops getting that account's notifications
        val offline = mapOf<String, Any?>("online" to false, "lastSeen" to ServerValue.TIMESTAMP, "fcmToken" to null)
        Session.usersRef().child(user.uid).updateChildren(offline).addOnCompleteListener { finishLogOut() }
        Handler(Looper.getMainLooper()).postDelayed({ finishLogOut() }, 3000)
    }

    private var finished = false

    private fun finishLogOut() {
        if (finished) return
        finished = true
        meListener?.let { meRef?.removeEventListener(it) }
        CallWatcher.stop()
        FirebaseAuth.getInstance().signOut()
        Session.openFresh(this, LoginActivity::class.java)
    }

    private fun openTab(screen: Class<*>) {
        val intent = Intent(this, screen)
        intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        meListener?.let { meRef?.removeEventListener(it) }
    }
}
