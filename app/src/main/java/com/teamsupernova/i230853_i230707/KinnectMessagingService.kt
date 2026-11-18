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
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/*
  Receives push notifications from FCM (sent by our PHP server) and shows them.
  Messages / screenshots: tapping one opens the chat (with Home behind it); nothing is shown for the chat
  that's already open on screen, and the saved chats are refreshed. Friend requests open Friends,
  accepted requests open the new friend's profile.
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
        val me = Account.userId ?: return
        when (data[Push.KEY_TYPE]) {
            CallStore.PUSH_TYPE_CALL -> showCall(data, data[CallStore.KEY_CALL_ID] ?: return)
            // The caller hung up before you answered: take the ringing notification away
            CallStore.PUSH_TYPE_CALL_ENDED -> data[CallStore.KEY_CALL_ID]?.let {
                NotificationManagerCompat.from(this).cancel(it.hashCode())
            }
            Push.TYPE_FRIEND_REQUEST, Push.TYPE_FRIEND_ACCEPTED -> showFriend(data, from)
            else -> showMessage(data, me, from)
        }
    }

    private fun showMessage(data: Map<String, String>, me: String, from: String) {
        val chatId = data[Push.KEY_CHAT_ID] ?: ChatStore.chatId(me, from)
        // The Chats badge and list (and the open chat) pick it up now instead of at the next refresh
        ChatStore.refreshChats()
        if (ChatActivity.openChatId == chatId) {
            ChatStore.refreshMessages(from)
            return
        }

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

    // "Aisha Khan sent you a friend request" / "… accepted your friend request"
    private fun showFriend(data: Map<String, String>, from: String) {
        Friends.refresh(force = true)
        NotificationStore.refreshUnread {}
        val target = if (data[Push.KEY_TYPE] == Push.TYPE_FRIEND_REQUEST) {
            Intent(this, FriendsActivity::class.java)
        } else {
            Intent(this, OtherProfileActivity::class.java).putExtra(OtherProfileActivity.EXTRA_UID, from)
        }
        val open = TaskStackBuilder.create(this)
            .addNextIntent(Intent(this, HomeActivity::class.java))
            .addNextIntent(target)
            .getPendingIntent(("friend" + from).hashCode(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, Push.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_person_add)
            .setColor(ContextCompat.getColor(this, R.color.kinnect_teal))
            .setContentTitle(data[Push.KEY_TITLE])
            .setContentText(data[Push.KEY_BODY])
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        notify(("friend" + from).hashCode(), notification)
    }

    // Incoming call while the app is in the background: tapping it opens the Incoming call screen.
    // With the app open, the Incoming call screen opens straight away.
    private fun showCall(data: Map<String, String>, callId: String) {
        if (KinnectApp.isVisible) {
            CallWatcher.open(applicationContext, callId)
            return
        }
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
