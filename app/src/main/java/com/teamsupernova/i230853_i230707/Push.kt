package com.teamsupernova.i230853_i230707

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject

/*
  Push notifications with Firebase Cloud Messaging. FCM is only the delivery service:
  this phone's token is saved on our server (users/fcm_token.php) and the PHP server sends every notification
  (messages, screenshots, friend requests, incoming calls). KinnectMessagingService shows them.
 */
object Push {

    const val CHANNEL_MESSAGES = "messages"
    // Data keys of a push
    const val KEY_TYPE = "type"
    const val KEY_FROM = "fromUid"
    const val KEY_TITLE = "title"
    const val KEY_BODY = "body"
    const val KEY_CHAT_ID = "chatId"
    const val TYPE_MESSAGE = "message"
    const val TYPE_SCREENSHOT = "screenshot"
    const val TYPE_FRIEND_REQUEST = "friend_request"
    const val TYPE_FRIEND_ACCEPTED = "friend_accepted"

    private const val TAG = "Push"
    // This phone's token (not tied to an account), so logging out can tell the server to forget it
    private const val PREFS = "push"
    private const val PREF_TOKEN = "fcm_token"

    // The "Messages" notification channel (Android 8+ needs one before showing notifications)
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_MESSAGES, context.getString(R.string.push_channel_messages), NotificationManager.IMPORTANCE_HIGH
        )
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    // The last token this phone got from FCM (sent with logout)
    val lastToken: String?
        get() = KinnectApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_TOKEN, null)

    // Saves this phone's FCM token on our server for the signed-in user, so the server can reach this phone
    fun saveToken(token: String? = null) {
        if (!Account.isSignedIn) return
        if (token == null) {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { saveToken(it) }
            return
        }
        KinnectApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREF_TOKEN, token).apply()
        Api.post("users/fcm_token.php", JSONObject().put("token", token)) { result ->
            if (!result.ok) Log.w(TAG, "Couldn't save the push token: ${result.error}")
        }
    }
}
