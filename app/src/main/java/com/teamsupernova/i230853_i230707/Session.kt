package com.teamsupernova.i230853_i230707

import android.app.Activity
import android.content.Intent
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase

/*
  Shared helpers: display names, initials, avatar colours, the Home-or-setup decision and logging out.
 */
object Session {

    // SharedPreferences used by the Recent login card on Log in
    const val PREFS = "KinnectPrefs"
    const val KEY_LAST_EMAIL = "last_login_email"
    const val KEY_LAST_NAME = "last_login_name"

    // Circle / square colours for people without a photo (same palette as the design)
    private val avatarColors = intArrayOf(
        R.color.avatar_purple, R.color.avatar_green, R.color.avatar_indigo, R.color.avatar_maroon,
        R.color.avatar_brown, R.color.avatar_olive, R.color.avatar_blue
    )

    fun usersRef(): DatabaseReference = FirebaseDatabase.getInstance().getReference("users")

    // "name" if saved, otherwise first + last name from Sign up
    fun displayName(user: DataSnapshot): String {
        val name = user.child("name").getValue(String::class.java)
        if (!name.isNullOrBlank()) return name
        val first = user.child("firstName").getValue(String::class.java) ?: ""
        val last = user.child("lastName").getValue(String::class.java) ?: ""
        return "$first $last".trim()
    }

    // "Jacob West" → "JW", "Jacob" → "JA"
    fun initialsOf(name: String): String {
        val parts = name.trim().split(" ").filter { it.isNotEmpty() }
        return when {
            parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase()
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "?"
        }
    }

    // The same person always gets the same colour
    fun avatarColor(uid: String): Int = avatarColors[Math.floorMod(uid.hashCode(), avatarColors.size)]

    // Opens Home, or the first-time Edit profile step (no username yet), and clears everything behind it
    fun openHomeOrSetup(activity: Activity) {
        if (Account.needsSetup) {
            openFresh(activity, EditProfileActivity::class.java, firstTimeSetup = true)
        } else {
            openFresh(activity, HomeActivity::class.java)
        }
    }

    /*
      Everything of this account leaves the phone: the session token, the SQLite cache, queued actions and
      their photos. Then Log in opens on a fresh back stack. (The server side is done by auth/logout.php first.)
     */
    fun clearLocalSession(activity: Activity) {
        Sync.stop(activity)
        LocalDb.clearAll()
        Account.clear()
        Outbox.folder(activity).deleteRecursively()
        CallWatcher.stop()
        FirebaseAuth.getInstance().signOut()
        openFresh(activity, LoginActivity::class.java)
    }

    // Starts a screen on a fresh back stack, so Back can't return to Log in / Sign up / Splash
    fun openFresh(activity: Activity, screen: Class<*>, firstTimeSetup: Boolean = false) {
        val intent = Intent(activity, screen)
        if (firstTimeSetup) intent.putExtra(EditProfileActivity.EXTRA_IS_FIRST_TIME, true)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        activity.startActivity(intent)
        activity.finish()
    }
}