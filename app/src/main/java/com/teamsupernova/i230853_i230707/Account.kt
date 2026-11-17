package com.teamsupernova.i230853_i230707

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import org.json.JSONObject

/*
  The signed-in account on this phone: the session token from the server (kept in EncryptedSharedPreferences,
  so it is encrypted with a key from the Android Keystore), the user's id and their latest profile.
  Stays after the app is closed, so Splash can open Home straight away, even offline.
 */
object Account {

    private const val FILE = "kinnect_session"
    private const val KEY_TOKEN = "token"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USER = "user"

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = open(context.applicationContext)
    }

    // If the encrypted file can't be opened (e.g. the Keystore key was lost), start a fresh one
    private fun open(context: Context): SharedPreferences = try {
        create(context)
    } catch (e: Exception) {
        context.deleteSharedPreferences(FILE)
        create(context)
    }

    private fun create(context: Context): SharedPreferences = EncryptedSharedPreferences.create(
        FILE,
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    val token: String? get() = prefs.getString(KEY_TOKEN, null)

    val userId: String? get() = prefs.getString(KEY_USER_ID, null)

    val isSignedIn: Boolean get() = token != null && userId != null

    // The signed-in user as the server last sent it (self_user in the backend)
    val me: JSONObject?
        get() = prefs.getString(KEY_USER, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    // A first-time user hasn't chosen a username yet
    val needsSetup: Boolean get() = me?.stringOrNull("username").isNullOrEmpty()

    val name: String get() = me?.optString("name") ?: ""

    val photo: String? get() = me?.stringOrNull("photo")

    fun signIn(token: String, user: JSONObject) {
        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_USER_ID, user.getString("id"))
            .putString(KEY_USER, user.toString())
            .commit()
    }

    // After Edit profile or a refresh from auth/me.php
    fun updateMe(user: JSONObject) {
        if (user.optString("id") != userId) return
        prefs.edit().putString(KEY_USER, user.toString()).apply()
        LocalDb.saveUser(user)
        Changes.notify(Changes.ME)
    }

    fun clear() {
        prefs.edit().clear().commit()
    }
}
