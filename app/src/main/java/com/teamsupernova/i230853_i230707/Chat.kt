package com.teamsupernova.i230853_i230707

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/*
  One chat message, as saved on the phone (SQLite table "messages").
  media / thumb: a path on our server, or a file on the phone while it's still uploading.
  post: the shared post's card (id, text, image, author_id, author_name), null if that post was deleted.
  pending: sent / changed on this phone and not on the server yet. failed: the server refused it.
 */
data class Message(
    val id: String,
    val chatId: String,
    val senderUid: String,
    val type: String,
    val text: String,
    val media: String? = null,
    val thumb: String? = null,
    val mediaName: String? = null,
    val mediaSize: Long? = null,
    val postId: String? = null,
    val post: JSONObject? = null,
    val replyTo: String? = null,
    val hearts: Set<String> = emptySet(),
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val timestamp: Long,
    val updatedAt: Long = 0L,
    val pending: Boolean = false,
    val failed: Boolean = false
)

/*
  Chats through our web services (chats/list.php, chats/messages.php, chats/send.php …).
  Everything you do is saved on the phone first and sent by the sync queue, so the chat works offline:
  messages show "Sending…" until they reach the server. The server sends the push notification to the other person.
 */
object ChatStore {

    const val TYPE_TEXT = "text"
    const val TYPE_IMAGE = "image"
    const val TYPE_VIDEO = "video"
    const val TYPE_FILE = "file"
    const val TYPE_POST = "post"
    const val TYPE_SYSTEM = "system"
    // A finished call: text = "voice:ended:151" (kind:status:seconds)
    const val TYPE_CALL = "call"
    // Text of the system message added when someone screenshots the chat
    const val SYSTEM_SCREENSHOT = "screenshot"
    // Your own messages can be edited or deleted for 5 minutes (the server checks it too)
    const val CHANGE_WINDOW = 5 * 60 * 1000L

    // The server takes files up to 25 MB
    private const val MAX_FILE_BYTES = 25L * 1024 * 1024
    private const val PHOTO_SIZE = 1080
    private const val THUMB_SIZE = 480

    private val mainThread = Handler(Looper.getMainLooper())

    // The same id for both people: the two ids in alphabetical order
    fun chatId(a: String, b: String): String = listOf(a, b).sorted().joinToString("_")

    private fun sinceKey(chatId: String) = "chat_since_$chatId"

    // ---------------------------------------------------------------- reading

    // Your conversations from the server (with the people in them), saved for offline
    fun refreshChats(tag: Any? = null, onDone: (Boolean) -> Unit = {}) {
        Api.get("chats/list.php", tag = tag) { result ->
            val json = result.json
            if (!result.ok || json == null) return@get onDone(false)
            LocalDb.saveUsers(json.optJSONArray("people").objects())
            LocalDb.replaceChats(json.optJSONArray("chats").objects())
            Changes.notify(Changes.CHATS)
            onDone(true)
        }
    }

    /*
      New and changed messages of one chat since the last time we asked (the first time: the newest 300),
      the other person (online / last seen) and when they last read the chat.
     */
    fun refreshMessages(other: String, tag: Any? = null, onDone: (Boolean) -> Unit = {}) {
        val me = Account.userId ?: return onDone(false)
        val chatId = chatId(me, other)
        val since = LocalDb.cache(sinceKey(chatId))?.toLongOrNull() ?: 0L
        Api.get("chats/messages.php", mapOf("with" to other, "since" to since), tag) { result ->
            val json = result.json
            if (!result.ok || json == null) return@get onDone(false)
            json.optJSONObject("other")?.let { LocalDb.saveUser(it) }
            val messages = json.optJSONArray("messages").objects()
            LocalDb.saveMessages(messages)
            val theirRead = json.optLong("their_last_read")
            val oldRead = LocalDb.chats().firstOrNull { it.chatId == chatId }?.theirLastRead ?: 0L
            if (theirRead != oldRead) LocalDb.setTheirLastRead(chatId, theirRead)
            LocalDb.putCache(sinceKey(chatId), json.optLong("server_time").toString())
            if (messages.isNotEmpty() || theirRead != oldRead) {
                // The newest message becomes the chat's preview (unless one sent from here is newer)
                val last = messages.maxByOrNull { it.optLong("created_at") }
                val shown = LocalDb.chats().firstOrNull { it.chatId == chatId }?.lastTime ?: 0L
                if (last != null && last.optLong("created_at") >= shown) {
                    LocalDb.putChatPreview(chatId, other, previewType(last), previewText(last),
                        last.optString("sender_id"), last.optLong("created_at"))
                }
                Changes.notify(Changes.MESSAGES)
                Changes.notify(Changes.CHATS)
            }
            onDone(true)
        }
    }

    // Only the newest message moves the chat in the list; an old one being hearted doesn't
    private fun previewType(message: JSONObject) = if (message.optBoolean("deleted")) "deleted" else message.optString("type")

    private fun previewText(message: JSONObject) = when {
        message.optBoolean("deleted") -> ""
        message.optString("type") == TYPE_FILE -> message.optString("media_name")
        else -> message.optString("text")
    }

    // You've seen everything in this chat: unread back to 0 here and on the server (their seen dot)
    fun markRead(other: String) {
        val me = Account.userId ?: return
        val chatId = chatId(me, other)
        if ((LocalDb.chats().firstOrNull { it.chatId == chatId }?.unread ?: 0) > 0) {
            LocalDb.setChatRead(chatId)
            Changes.notify(Changes.CHATS)
        }
        Api.post("chats/read.php", JSONObject().put("with", other))
    }

    // ---------------------------------------------------------------- sending

    /*
      Text, shared post, system note (screenshot) or call line. Shows in the chat at once and is queued.
      Returns the message id.
     */
    fun send(
        me: String, other: String, type: String, text: String = "",
        postId: String? = null, replyTo: String? = null
    ): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val local = JSONObject()
            .put("id", id).put("chat_id", chatId(me, other)).put("sender_id", me)
            .put("type", type).put("text", text).put("post_id", postId).put("reply_to", replyTo)
            .put("created_at", now)
        if (postId != null) postCard(postId)?.let { local.put("post", it) }
        saveLocal(local, other)

        val params = JSONObject().put("id", id).put("to", other).put("type", type).put("text", text)
            .put("created_at", now)
        postId?.let { params.put("post_id", it) }
        replyTo?.let { params.put("reply_to", it) }
        Outbox.add(Outbox.MESSAGE_SEND, "chats/send.php", params, entityId = id)
        return id
    }

    // The card of a shared post, from the copy on the phone (the server sends the real one)
    private fun postCard(postId: String): JSONObject? {
        val post = LocalDb.post(postId) ?: return null
        return JSONObject().put("id", post.id).put("text", post.text).put("image", post.images.firstOrNull())
            .put("author_id", post.authorUid).put("author_name", LocalDb.user(post.authorUid)?.name ?: "")
    }

    /*
      A photo (made smaller), a video (with a preview frame) or any file, up to 25 MB.
      It's copied into the outbox folder so it can be uploaded later. onDone: null = queued, else the message to show.
     */
    fun sendMedia(context: Context, me: String, other: String, type: String, uri: Uri, replyTo: String?, onDone: (Int?) -> Unit) {
        val app = context.applicationContext
        val id = UUID.randomUUID().toString()
        Thread {
            val folder = Outbox.folder(app)
            val (name, size) = nameAndSize(app, uri)
            var media: File? = null
            var thumb: File? = null
            var error: Int? = null
            when {
                type == TYPE_IMAGE -> {
                    media = ImageUtils.compressToFile(app, uri, PHOTO_SIZE, square = false, File(folder, "msg_$id.jpg"))
                }
                size == null -> error = R.string.chat_send_failed
                size > MAX_FILE_BYTES -> error = R.string.chat_file_too_big
                else -> {
                    val extension = name?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() && it.length <= 8 }
                        ?: if (type == TYPE_VIDEO) "mp4" else "bin"
                    media = copy(app, uri, File(folder, "msg_$id.$extension"))
                    if (type == TYPE_VIDEO) thumb = videoThumbnail(app, uri, File(folder, "msg_${id}_thumb.jpg"))
                }
            }
            mainThread.post {
                val file = media
                if (file == null) return@post onDone(error ?: R.string.chat_send_failed)
                val now = System.currentTimeMillis()
                val mediaName = name ?: file.name
                val local = JSONObject()
                    .put("id", id).put("chat_id", chatId(me, other)).put("sender_id", me).put("type", type)
                    .put("media", file.absolutePath).put("thumb", thumb?.absolutePath)
                    .put("media_name", mediaName).put("media_size", file.length())
                    .put("reply_to", replyTo).put("created_at", now)
                saveLocal(local, other)

                val params = JSONObject().put("id", id).put("to", other).put("type", type)
                    .put("media_name", mediaName).put("created_at", now)
                replyTo?.let { params.put("reply_to", it) }
                val files = mutableListOf("media" to file.absolutePath)
                thumb?.let { files += "thumb" to it.absolutePath }
                Outbox.add(Outbox.MESSAGE_SEND, "chats/send.php", params, files, id)
                onDone(null)
            }
        }.start()
    }

    private fun saveLocal(message: JSONObject, other: String) {
        LocalDb.saveMessage(message, pending = true)
        LocalDb.putChatPreview(message.getString("chat_id"), other, previewType(message), previewText(message),
            message.getString("sender_id"), message.getLong("created_at"))
        Changes.notify(Changes.MESSAGES)
        Changes.notify(Changes.CHATS)
    }

    // The file's name as the person sees it (e.g. "Report.pdf") and its size
    private fun nameAndSize(context: Context, uri: Uri): Pair<String?, Long?> {
        var name: String? = null
        var size: Long? = null
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0 && !c.isNull(nameIndex)) name = c.getString(nameIndex)
                    if (sizeIndex >= 0 && !c.isNull(sizeIndex)) size = c.getLong(sizeIndex)
                }
            }
        } catch (e: Exception) {
            // Not a content Uri with details: use what the file itself says
        }
        if (size == null) {
            // Camera files (our FileProvider) may not report a size
            size = try {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it >= 0 }
            } catch (e: Exception) {
                null
            }
        }
        return (name ?: uri.lastPathSegment) to size
    }

    private fun copy(context: Context, uri: Uri, target: File): File? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { input.copyTo(it) }
        }
        target.takeIf { it.exists() && it.length() > 0 }
    } catch (e: Exception) {
        target.delete()
        null
    }

    private fun videoThumbnail(context: Context, uri: Uri, target: File): File? = try {
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, uri)
        val frame = retriever.getFrameAtTime(0)
        retriever.release()
        frame?.let {
            val scale = minOf(1f, THUMB_SIZE.toFloat() / maxOf(it.width, it.height))
            val small = Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1),
                (it.height * scale).toInt().coerceAtLeast(1), true)
            FileOutputStream(target).use { out -> small.compress(Bitmap.CompressFormat.JPEG, 75, out) }
            target
        }
    } catch (e: Exception) {
        null
    }

    // ---------------------------------------------------------------- changing

    fun canChange(message: Message, me: String): Boolean =
        message.senderUid == me && !message.deleted && !message.failed &&
            message.type != TYPE_SYSTEM && message.type != TYPE_CALL &&
            System.currentTimeMillis() - message.timestamp < CHANGE_WINDOW

    // New text + "Edited". "at" is the moment you edited it: the 5 minutes are counted up to then.
    fun edit(other: String, message: Message, text: String, isLast: Boolean) {
        LocalDb.changeMessage(message.id, text = text, edited = true)
        if (isLast) LocalDb.putChatPreview(message.chatId, other, message.type, text, message.senderUid, message.timestamp)
        notifyChanged()
        Outbox.add(Outbox.MESSAGE_CHANGE, "chats/edit.php",
            JSONObject().put("id", message.id).put("text", text).put("at", System.currentTimeMillis()), entityId = message.id)
    }

    // The message stays as "Message deleted"; its text and file are removed on the server
    fun delete(other: String, message: Message, isLast: Boolean) {
        LocalDb.changeMessage(message.id, text = "", deleted = true)
        if (isLast) LocalDb.putChatPreview(message.chatId, other, "deleted", "", message.senderUid, message.timestamp)
        notifyChanged()
        Outbox.add(Outbox.MESSAGE_CHANGE, "chats/delete.php",
            JSONObject().put("id", message.id).put("at", System.currentTimeMillis()), entityId = message.id)
    }

    // The heart reaction (as in screen 21): on / off
    fun toggleHeart(message: Message, me: String) {
        val on = me !in message.hearts
        LocalDb.changeMessage(message.id, hearts = if (on) message.hearts + me else message.hearts - me)
        notifyChanged()
        Outbox.add(Outbox.MESSAGE_CHANGE, "chats/heart.php",
            JSONObject().put("id", message.id).put("heart", on), entityId = message.id)
    }

    private fun notifyChanged() {
        Changes.notify(Changes.MESSAGES)
        Changes.notify(Changes.CHATS)
    }

    // ---------------------------------------------------------------- sync results (on the sync thread)

    fun onSynced(action: LocalDb.Action, reply: JSONObject) {
        val id = action.entityId ?: return
        val message = reply.optJSONObject("message") ?: return
        // Deleted from the phone meanwhile (logout), or more changes to it are still waiting
        if (LocalDb.message(id) == null || LocalDb.hasPendingActionsFor(id)) return
        LocalDb.saveMessages(listOf(message), force = true)
        notifyChanged()
    }

    fun onRefused(action: LocalDb.Action, result: Api.Result) {
        val id = action.entityId ?: return
        val message = LocalDb.message(id) ?: return
        if (action.type == Outbox.MESSAGE_SEND) {
            LocalDb.markMessageFailed(id)
        } else {
            // Edit / delete / heart refused (e.g. more than 5 minutes): reload this chat from the server
            if (!LocalDb.hasPendingActionsFor(id)) LocalDb.setMessagePending(id, false)
            LocalDb.putCache(sinceKey(message.chatId), "0")
            if (result.error == "too_late") mainThread.post {
                Toast.makeText(KinnectApp.instance, R.string.chat_too_late, Toast.LENGTH_SHORT).show()
            }
        }
        notifyChanged()
    }

    // ---------------------------------------------------------------- friends

    // A list of your friends to choose from (New message, Share post), names from the phone
    fun pickFriend(activity: Activity, title: Int, onPicked: (uid: String, name: String) -> Unit) {
        val ids = LocalDb.relations().filter { it.state == "friends" }.map { it.userId }
        if (ids.isEmpty()) {
            Toast.makeText(activity, R.string.editor_no_friends, Toast.LENGTH_SHORT).show()
            return
        }
        val people = LocalDb.users(ids)
        val sorted = ids.sortedBy { people[it]?.name?.lowercase() ?: "" }
        val names = sorted.map { people[it]?.name ?: "" }
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setItems(names.toTypedArray()) { _, which -> onPicked(sorted[which], names[which]) }
            .show()
    }
}

/*
  Online / offline: while the app is on screen it tells the server "online" every 25 seconds
  (users/presence.php). The server counts you as online if you checked in during the last minute, so a phone
  that loses its connection or is switched off shows as offline by itself. Going to the background says "offline".
 */
object Presence {

    private const val BEAT_MS = 25_000L

    private val handler = Handler(Looper.getMainLooper())
    private val beat = object : Runnable {
        override fun run() {
            send(true)
            handler.postDelayed(this, BEAT_MS)
        }
    }

    fun appVisible() {
        handler.removeCallbacks(beat)
        handler.post(beat)
    }

    fun appHidden() {
        handler.removeCallbacks(beat)
        send(false)
    }

    private fun send(online: Boolean) {
        if (!Account.isSignedIn) return
        Api.post("users/presence.php", JSONObject().put("online", online))
    }
}
