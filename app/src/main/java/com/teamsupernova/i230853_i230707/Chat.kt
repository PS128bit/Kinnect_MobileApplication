package com.teamsupernova.i230853_i230707

import android.app.Activity
import android.graphics.Bitmap
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

/*
  One chat message: messages/{chatId}/{id}: senderUid, type (text / image / post / system), text, postId,
  replyTo (id of the message being answered), hearts/{uid}, edited, deleted, timestamp.
 */
data class Message(
    val id: String,
    val senderUid: String,
    val type: String,
    val text: String,
    val postId: String?,
    val replyTo: String?,
    val hearts: Set<String>,
    val edited: Boolean,
    val deleted: Boolean,
    val timestamp: Long
) {
    companion object {
        fun from(snapshot: DataSnapshot): Message? {
            val id = snapshot.key ?: return null
            return Message(
                id = id,
                senderUid = snapshot.child("senderUid").getValue(String::class.java) ?: "",
                type = snapshot.child("type").getValue(String::class.java) ?: ChatStore.TYPE_TEXT,
                text = snapshot.child("text").getValue(String::class.java) ?: "",
                postId = snapshot.child("postId").getValue(String::class.java),
                replyTo = snapshot.child("replyTo").getValue(String::class.java),
                hearts = snapshot.child("hearts").children.mapNotNull { it.key }.toSet(),
                edited = snapshot.child("edited").getValue(Boolean::class.java) ?: false,
                deleted = snapshot.child("deleted").getValue(Boolean::class.java) ?: false,
                // A message just sent has no server time yet for a moment: treat it as "now"
                timestamp = snapshot.child("timestamp").getValue(Long::class.java) ?: System.currentTimeMillis()
            )
        }
    }
}

/*
  Sending and changing messages. Each person also has userChats/{uid}/{chatId}: otherUid, lastMessage, lastType,
  lastSender, lastTime, unread, lastRead — that's what the Chats list shows. Photos go in chatImages/{chatId}/{id}.
 */
object ChatStore {

    const val TYPE_TEXT = "text"
    const val TYPE_IMAGE = "image"
    const val TYPE_POST = "post"
    const val TYPE_SYSTEM = "system"
    // A finished call: text = "voice:ended:151" (kind:status:seconds)
    const val TYPE_CALL = "call"
    // Text of the system message added when someone screenshots the chat
    const val SYSTEM_SCREENSHOT = "screenshot"
    // Your own messages can be edited or deleted for 5 minutes
    const val CHANGE_WINDOW = 5 * 60 * 1000L

    private val db get() = FirebaseDatabase.getInstance().reference

    // The same id for both people: the two uids in alphabetical order
    fun chatId(a: String, b: String): String = listOf(a, b).sorted().joinToString("_")

    fun messages(chatId: String): DatabaseReference = db.child("messages").child(chatId)

    fun userChats(uid: String): DatabaseReference = db.child("userChats").child(uid)

    // Saves the message and updates both people's chat lists in one update. Returns the message id.
    fun send(
        me: String, other: String, type: String, text: String = "",
        postId: String? = null, image: String? = null, replyTo: String? = null
    ): String? {
        val chatId = chatId(me, other)
        val id = messages(chatId).push().key ?: return null
        val message = mutableMapOf<String, Any>(
            "senderUid" to me,
            "type" to type,
            "text" to text,
            "timestamp" to ServerValue.TIMESTAMP
        )
        postId?.let { message["postId"] = it }
        replyTo?.let { message["replyTo"] = it }

        val updates = mutableMapOf<String, Any>("messages/$chatId/$id" to message)
        image?.let { updates["chatImages/$chatId/$id"] = it }
        for (uid in listOf(me, other)) {
            val base = "userChats/$uid/$chatId"
            updates["$base/otherUid"] = if (uid == me) other else me
            updates["$base/lastMessage"] = text
            updates["$base/lastType"] = type
            updates["$base/lastSender"] = me
            updates["$base/lastTime"] = ServerValue.TIMESTAMP
        }
        // One more unread message for them
        updates["userChats/$other/$chatId/unread"] = ServerValue.increment(1L)
        db.updateChildren(updates)

        // Push notification to their phone ("Took a screenshot of your chat" for screenshots).
        // Calls already rang their phone, so the call line in the chat doesn't send another one.
        if (type == TYPE_CALL) return id
        val app = KinnectApp.instance
        val body = if (type == TYPE_SYSTEM && text == SYSTEM_SCREENSHOT) app.getString(R.string.push_screenshot)
        else ChatListAdapter.previewOf(app, type, text)
        Push.newMessage(app, me, other, body)
        return id
    }

    fun canChange(message: Message, me: String): Boolean =
        message.senderUid == me && !message.deleted && message.type != TYPE_SYSTEM && message.type != TYPE_CALL &&
            System.currentTimeMillis() - message.timestamp < CHANGE_WINDOW

    // New text + "Edited"; the chat lists change too when it was the last message
    fun edit(me: String, other: String, message: Message, text: String, isLast: Boolean) {
        val chatId = chatId(me, other)
        val updates = mutableMapOf<String, Any>(
            "messages/$chatId/${message.id}/text" to text,
            "messages/$chatId/${message.id}/edited" to true
        )
        if (isLast) for (uid in listOf(me, other)) updates["userChats/$uid/$chatId/lastMessage"] = text
        db.updateChildren(updates)
    }

    // The message stays as "Message deleted"; its text and photo are removed
    fun delete(me: String, other: String, message: Message, isLast: Boolean) {
        val chatId = chatId(me, other)
        val updates = mutableMapOf<String, Any?>(
            "messages/$chatId/${message.id}/deleted" to true,
            "messages/$chatId/${message.id}/text" to "",
            "messages/$chatId/${message.id}/postId" to null,
            "chatImages/$chatId/${message.id}" to null
        )
        if (isLast) for (uid in listOf(me, other)) {
            updates["userChats/$uid/$chatId/lastMessage"] = ""
            updates["userChats/$uid/$chatId/lastType"] = "deleted"
        }
        db.updateChildren(updates)
    }

    // The heart reaction (as in screen 21): on / off
    fun toggleHeart(chatId: String, message: Message, me: String) {
        val heart = messages(chatId).child(message.id).child("hearts").child(me)
        if (me in message.hearts) heart.removeValue() else heart.setValue(true)
    }

    // You've seen everything in this chat: unread back to 0, and the time you read it (for their seen dot)
    fun markRead(me: String, chatId: String) {
        userChats(me).child(chatId).updateChildren(mapOf("unread" to 0, "lastRead" to ServerValue.TIMESTAMP))
    }

    fun loadImage(chatId: String, messageId: String, onLoaded: (Bitmap?) -> Unit) {
        val key = "chat:$chatId:$messageId"
        ImageUtils.cached(key)?.let {
            onLoaded(it)
            return
        }
        db.child("chatImages").child(chatId).child(messageId).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                ImageUtils.decodeAsync(key, snapshot.getValue(String::class.java), 720, onLoaded)
            }

            override fun onCancelled(error: DatabaseError) = onLoaded(null)
        })
    }

    // A list of your friends to choose from (New message, Share post)
    fun pickFriend(activity: Activity, title: Int, onPicked: (uid: String, name: String) -> Unit) {
        val me = FirebaseAuth.getInstance().currentUser?.uid ?: return
        db.child("friends").child(me).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val ids = snapshot.children.mapNotNull { it.key }
                if (ids.isEmpty()) {
                    Toast.makeText(activity, R.string.editor_no_friends, Toast.LENGTH_SHORT).show()
                    return
                }
                val names = MutableList(ids.size) { "" }
                var waiting = ids.size
                ids.forEachIndexed { index, uid ->
                    Session.usersRef().child(uid).addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            names[index] = Session.displayName(snapshot)
                            if (--waiting == 0) show()
                        }

                        override fun onCancelled(error: DatabaseError) {
                            if (--waiting == 0) show()
                        }

                        fun show() {
                            if (activity.isFinishing) return
                            AlertDialog.Builder(activity)
                                .setTitle(title)
                                .setItems(names.toTypedArray()) { _, which -> onPicked(ids[which], names[which]) }
                                .show()
                        }
                    })
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }
}

/*
  Online / offline: online = true while the app is on screen. When the app goes to the background, or the
  connection drops (onDisconnect, done by the server), online = false and lastSeen = the time.
 */
object Presence {

    private var visible = false
    private var watching = false

    private fun offline(): Map<String, Any> = mapOf("online" to false, "lastSeen" to ServerValue.TIMESTAMP)

    fun appVisible() {
        visible = true
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        watchConnection()
        goOnline(uid)
    }

    fun appHidden() {
        visible = false
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        Session.usersRef().child(uid).updateChildren(offline())
    }

    // Every time the connection comes back, set online again and re-arm onDisconnect
    private fun watchConnection() {
        if (watching) return
        watching = true
        FirebaseDatabase.getInstance().getReference(".info/connected").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val connected = snapshot.getValue(Boolean::class.java) ?: false
                val uid = FirebaseAuth.getInstance().currentUser?.uid
                if (connected && visible && uid != null) goOnline(uid)
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun goOnline(uid: String) {
        val ref = Session.usersRef().child(uid)
        ref.onDisconnect().updateChildren(offline())
        ref.child("online").setValue(true)
    }
}
