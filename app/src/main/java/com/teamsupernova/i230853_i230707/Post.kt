package com.teamsupernova.i230853_i230707

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/*
  A post: author, text (+ colour), photos (server paths, or files on the phone while waiting to upload),
  reactions (user id → "like" | "love" | "haha" | "wow" | "sad" | "angry") and the comment count.
  pending = made offline and waiting to sync; failed = the server refused it.
 */
data class Post(
    val id: String,
    val authorUid: String,
    val text: String,
    val textColor: Int?,
    val imageCount: Int,
    val timestamp: Long,
    // Who reacted and with what: uid -> reaction type
    val reactions: Map<String, String> = emptyMap(),
    val commentCount: Int = 0,
    val images: List<String> = emptyList(),
    val pending: Boolean = false,
    val failed: Boolean = false
) {
    companion object {
        // Key other screens use to receive a post id (Comments, Reaction picker, Post photos)
        const val EXTRA_POST_ID = "extra_post_id"

        // posts/{id} snapshot (screens still on Firebase until their step)
        fun from(snapshot: DataSnapshot): Post? {
            val id = snapshot.key ?: return null
            val author = snapshot.child("authorUid").getValue(String::class.java) ?: return null
            return Post(
                id = id,
                authorUid = author,
                text = snapshot.child("text").getValue(String::class.java) ?: "",
                textColor = snapshot.child("textColor").getValue(Long::class.java)?.toInt(),
                imageCount = snapshot.child("imageCount").getValue(Int::class.java) ?: 0,
                timestamp = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L,
                reactions = snapshot.child("reactions").children.mapNotNull { child ->
                    val type = child.getValue(String::class.java)
                    if (child.key != null && type in Reactions.TYPES) child.key!! to type!! else null
                }.toMap(),
                commentCount = snapshot.child("commentCount").getValue(Int::class.java) ?: 0
            )
        }
    }
}

/*
  The feed: kept in SQLite (so Home opens instantly and works offline) and refreshed from posts/feed.php.
  New posts and deletes go through the offline queue.
 */
object PostStore {

    private const val FEED_SIZE = 50
    private val mainThread = Handler(Looper.getMainLooper())

    fun feed(): List<Post> = LocalDb.feed()

    fun refresh(tag: Any? = null, onDone: (Boolean) -> Unit = {}) {
        Api.get("posts/feed.php", mapOf("limit" to FEED_SIZE), tag) { result ->
            val json = result.json
            if (result.ok && json != null) {
                LocalDb.replaceFeed(json.optJSONArray("posts").objects())
                Changes.notify(Changes.POSTS)
            }
            onDone(result.ok)
        }
    }

    /*
      Shrinks the photos into the app's own folder (background thread), shows the post in the feed at once
      as pending, and queues it. It's uploaded now if online, otherwise as soon as the phone reconnects.
     */
    fun create(context: Context, text: String, textColor: Int, photos: List<Uri>, onQueued: (Boolean) -> Unit) {
        val app = context.applicationContext
        val me = Account.userId ?: return onQueued(false)
        val postId = UUID.randomUUID().toString()
        Thread {
            val folder = Outbox.folder(app)
            val files = photos.mapIndexedNotNull { index, uri ->
                ImageUtils.compressToFile(app, uri, ImageUtils.POST_SIZE, square = false, File(folder, "${postId}_$index.jpg"))
            }
            mainThread.post {
                if (photos.isNotEmpty() && files.isEmpty()) {
                    onQueued(false)
                    return@post
                }
                val now = System.currentTimeMillis()
                val local = JSONObject()
                    .put("id", postId)
                    .put("author_id", me)
                    .put("text", text)
                    .put("text_color", textColor)
                    .put("images", JSONArray(files.map { it.absolutePath }))
                    .put("created_at", now)
                LocalDb.savePost(local, pending = true)
                Changes.notify(Changes.POSTS)

                val params = JSONObject()
                    .put("id", postId)
                    .put("text", text)
                    .put("text_color", textColor)
                    .put("created_at", now)
                Outbox.add(Outbox.POST_CREATE, "posts/create.php", params, files.map { "images[]" to it.absolutePath }, postId)
                onQueued(true)
            }
        }.start()
    }

    // Gone from the feed at once; the server is told (now or when back online)
    fun delete(post: Post) {
        LocalDb.deletePost(post.id)
        Changes.notify(Changes.POSTS)
        if (post.failed) return
        Outbox.add(Outbox.POST_DELETE, "posts/delete.php", JSONObject().put("id", post.id), entityId = post.id)
    }

    // The server saved it: swap the pending copy for the server's (photos now come from the server)
    fun onCreated(action: LocalDb.Action, reply: JSONObject) {
        val post = reply.optJSONObject("post") ?: return
        // Deleted on this phone while it was uploading: the delete is already queued behind it
        if (LocalDb.feed().none { it.id == post.optString("id") }) return
        LocalDb.savePost(post, pending = false)
        Changes.notify(Changes.POSTS)
    }

    fun onRefused(action: LocalDb.Action) {
        action.entityId?.let { LocalDb.markPostFailed(it) }
        Changes.notify(Changes.POSTS)
    }
}

/*
  Loads one photo of a post from the Realtime Database (only used by screens still on Firebase until their step).
 */
object PostImages {

    fun load(postId: String, index: Int, maxSize: Int, onLoaded: (Bitmap?) -> Unit) {
        val key = "post:$postId:$index:$maxSize"
        ImageUtils.cached(key)?.let {
            onLoaded(it)
            return
        }
        FirebaseDatabase.getInstance().getReference("postImages").child(postId).child(index.toString())
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    ImageUtils.decodeAsync(key, snapshot.getValue(String::class.java), maxSize, onLoaded)
                }

                override fun onCancelled(error: DatabaseError) = onLoaded(null)
            })
    }
}
