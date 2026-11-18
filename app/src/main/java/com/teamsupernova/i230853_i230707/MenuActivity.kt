package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject

/*
  SCREEN 19 · Menu
  Your real name and picture on the profile card, shortcuts, and settings.
  Log out ends the session on the server (token invalid, you show offline), clears this phone's SQLite cache
  and queued actions, and clears the back stack.
 */
class MenuActivity : AppCompatActivity() {

    private var loggingOut = false
    private var finished = false
    private val handler = Handler(Looper.getMainLooper())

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
        // Your name and picture change right after Edit profile
        Changes.listen(this, Changes.ME) { showMe() }

        findViewById<View>(R.id.ll_log_out).setOnClickListener { confirmLogOut() }
    }

    // Your name and picture on the profile card (saved on the phone, so it shows offline too)
    private fun showMe() {
        val uid = Account.userId ?: return
        val name = Account.name
        val avatar = findViewById<TextView>(R.id.tv_menu_avatar)
        avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
        findViewById<TextView>(R.id.tv_menu_name).text = name
        avatar.text = Session.initialsOf(name)
        Media.showAvatar(findViewById(R.id.iv_menu_avatar), Account.photo)
    }

    // Changes made offline that haven't reached the server yet would be lost, so ask first
    private fun confirmLogOut() {
        val waiting = Outbox.pendingCount
        if (waiting == 0) {
            logOut()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(resources.getQuantityString(R.plurals.logout_pending_title, waiting, waiting))
            .setMessage(R.string.logout_pending_message)
            .setPositiveButton(R.string.log_out) { _, _ -> logOut() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // The server invalidates the token and marks you offline. Without internet that can't happen,
    // so we wait 3 seconds at most and log out on the phone anyway.
    private fun logOut() {
        if (loggingOut) return
        loggingOut = true
        // With this phone's push token, so the server stops sending your notifications here
        val body = JSONObject()
        Push.lastToken?.let { body.put("fcm_token", it) }
        Api.post("auth/logout.php", body) { finishLogOut() }
        handler.postDelayed({ finishLogOut() }, 3000)
    }

    private fun finishLogOut() {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        Session.clearLocalSession(this)
    }

    private fun openTab(screen: Class<*>) {
        val intent = Intent(this, screen)
        intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        startActivity(intent)
    }
}
