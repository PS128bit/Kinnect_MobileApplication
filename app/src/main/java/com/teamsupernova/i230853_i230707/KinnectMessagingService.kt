package com.teamsupernova.i230853_i230707

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.TaskStackBuilder
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/*
  Receives push notifications from FCM and shows them. Tapping one opens the chat (with Home behind it).
  Nothing is shown for the chat that's already open on screen.
 */
class KinnectMessagingService : FirebaseMessagingService() {

    // A new token (first start, reinstall, cleared data): save it so messages keep arriving
    override fun onNewToken(token: String) {
        Push.saveToken(token)
    }

    // The notification permission is checked right before notify()
    @SuppressLint("MissingPermission")
    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val from = data[Push.KEY_FROM] ?: return
        val me = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val chatId = ChatStore.chatId(me, from)
        if (data[Push.KEY_TYPE] == CallStore.PUSH_TYPE_CALL) {
            showCall(data, data[CallStore.KEY_CALL_ID] ?: return)
            return
        }
        if (ChatActivity.openChatId == chatId) return

        val chat = Intent(this, ChatActivity::class.java).putExtra(ChatActivity.EXTRA_UID, from)
        val open = TaskStackBuilder.create(this)
            .addNextIntent(Intent(this, HomeActivity::class.java))
            .addNextIntent(chat)
            .getPendingIntent(chatId.hashCode(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(this, Push.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_chat)
            .setColor(ContextCompat.getColor(this, R.color.kinnect_teal))
            .setContentTitle(data[Push.KEY_TITLE])
            .setContentText(data[Push.KEY_BODY])
            .setStyle(NotificationCompat.BigTextStyle().bigText(data[Push.KEY_BODY]))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()

        // One notification per chat: a newer message replaces the older one
        notify(chatId.hashCode(), notification)
    }

    // Incoming call while the app is in the background: tapping it opens the Incoming call screen.
    // (With the app open, CallWatcher opens that screen itself.)
    private fun showCall(data: Map<String, String>, callId: String) {
        if (KinnectApp.isVisible) return
        val incoming = Intent(this, IncomingCallActivity::class.java)
            .putExtra(IncomingCallActivity.EXTRA_CALL_ID, callId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(this, callId.hashCode(), incoming,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, Push.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_call)
            .setColor(ContextCompat.getColor(this, R.color.kinnect_teal))
            .setContentTitle(data[Push.KEY_TITLE])
            .setContentText(data[Push.KEY_BODY])
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setTimeoutAfter(30_000)
            .setContentIntent(open)
            .build()
        notify(callId.hashCode(), notification)
    }

    // Android 13+: only when the user allowed notifications
    @SuppressLint("MissingPermission")
    private fun notify(id: Int, notification: android.app.Notification) {
        if (android.os.Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            NotificationManagerCompat.from(this).notify(id, notification)
        }
    }
}
