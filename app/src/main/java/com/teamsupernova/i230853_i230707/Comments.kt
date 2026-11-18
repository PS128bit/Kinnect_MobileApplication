package com.teamsupernova.i230853_i230707

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.util.UUID

/*
  One comment. Replies also have parentId (the comment they sit under) and replyToUid (the person being answered).
  image = server path of a photo comment (or a file on the phone while it waits to upload).
  pending = written offline / still uploading; failed = the server refused it.
 */
data class Comment(
    val id: String,
    val postId: String,
    val uid: String,
    val text: String,
    val image: String?,
    val parentId: String?,
    val replyToUid: String?,
    val timestamp: Long,
    val likes: Set<String>,
    val pending: Boolean = false,
    val failed: Boolean = false
) {
    val hasImage: Boolean get() = image != null

    companion object {
        fun from(json: JSONObject): Comment = Comment(
            id = json.getString("id"),
            postId = json.optString("post_id"),
            uid = json.getString("user_id"),
            text = json.optString("text"),
            image = json.stringOrNull("image"),
            parentId = json.stringOrNull("parent_id"),
            replyToUid = json.stringOrNull("reply_to_id"),
            timestamp = json.optLong("created_at"),
            likes = json.optJSONArray("likes").strings().toSet()
        )
    }
}

/*
  Comments through the web services (the comments/ endpoints), kept in SQLite per post. Writing, liking and deleting show
  at once and go through the offline queue; the server tells the right people (reply / comment / like notifications).
 */
object CommentStore {

    private const val PHOTO_SIZE = 1080
    private val mainThread = Handler(Looper.getMainLooper())

    fun comments(postId: String): List<Comment> = LocalDb.comments(postId)

    // Fresh comments (and the post, and everyone in the thread) from the server. onDone(false) = no post any more.
    fun refresh(postId: String, tag: Any? = null, onDone: (postExists: Boolean) -> Unit = {}) {
        Api.get("comments/list.php", mapOf("post_id" to postId), tag) { result ->
            val json = result.json
            if (result.ok && json != null) {
                LocalDb.saveUsers(json.optJSONArray("people").objects())
                json.optJSONObject("post")?.let { if (LocalDb.post(postId) != null && !LocalDb.hasPendingActionsFor(postId)) LocalDb.savePost(it) }
                if (!LocalDb.hasPendingActionsFor(postId)) LocalDb.replaceComments(postId, json.optJSONArray("comments").objects())
                Changes.notify(Changes.COMMENTS)
                Changes.notify(Changes.POSTS)
                onDone(true)
            } else if (result.status == 404) {
                onDone(false)
            }
        }
    }

    /*
      A new comment, or a reply when replyTo is set (a reply to a reply goes under the same top comment).
      A photo is shrunk into the app's folder first. Returns the new comment's id at once.
     */
    fun send(context: Context, post: Post, me: String, text: String, photo: Uri?, replyTo: Comment?, onQueued: (Boolean) -> Unit): String {
        val app = context.applicationContext
        val id = UUID.randomUUID().toString()
        Thread {
            val file = photo?.let {
                ImageUtils.compressToFile(app, it, PHOTO_SIZE, square = false, File(Outbox.folder(app), "comment_$id.jpg"), quality = 75)
            }
            mainThread.post {
                if (photo != null && file == null) {
                    onQueued(false)
                    return@post
                }
                val now = System.currentTimeMillis()
                val local = JSONObject()
                    .put("id", id)
                    .put("post_id", post.id)
                    .put("user_id", me)
                    .put("parent_id", replyTo?.let { it.parentId ?: it.id })
                    .put("reply_to_id", replyTo?.uid)
                    .put("text", text)
                    .put("image", file?.absolutePath)
                    .put("created_at", now)
                LocalDb.saveComment(local, pending = true)
                LocalDb.changeCommentCount(post.id, 1)
                Changes.notify(Changes.COMMENTS)
                Changes.notify(Changes.POSTS)

                val params = JSONObject()
                    .put("id", id)
                    .put("post_id", post.id)
                    .put("text", text)
                    .put("created_at", now)
                replyTo?.let { params.put("reply_to", it.id) }
                val files = if (file != null) listOf("image" to file.absolutePath) else emptyList()
                Outbox.add(Outbox.COMMENT_ADD, "comments/add.php", params, files, entityId = post.id)
                onQueued(true)
            }
        }.start()
        return id
    }

    // Like / unlike (the server tells the comment's author about a like)
    fun toggleLike(postId: String, comment: Comment, me: String) {
        val like = me !in comment.likes
        LocalDb.setCommentLikes(comment.id, if (like) comment.likes + me else comment.likes - me)
        Changes.notify(Changes.COMMENTS)
        val params = JSONObject().put("comment_id", comment.id).put("like", like)
        Outbox.add(Outbox.COMMENT_LIKE, "comments/like.php", params, entityId = postId)
    }

    // Deletes a comment (and its replies, if it is a top comment)
    fun delete(postId: String, comment: Comment, all: List<Comment>) {
        val gone = 1 + all.count { it.parentId == comment.id }
        LocalDb.deleteComment(comment.id)
        LocalDb.changeCommentCount(postId, -gone)
        Changes.notify(Changes.COMMENTS)
        Changes.notify(Changes.POSTS)
        if (comment.failed) return
        Outbox.add(Outbox.COMMENT_DELETE, "comments/delete.php", JSONObject().put("id", comment.id), entityId = postId)
    }

    // The top comment with the most likes (oldest first on a tie), shown first under "Most relevant"
    fun mostRelevant(comments: List<Comment>): Comment? =
        comments.filter { it.parentId == null }
            .sortedWith(compareByDescending<Comment> { it.likes.size }.thenBy { it.timestamp })
            .firstOrNull()

    // The server answered a queued comment action (reply = null: refused)
    fun onSynced(action: LocalDb.Action, reply: JSONObject?) {
        val postId = action.entityId ?: return
        val commentId = action.params.optString("id").ifEmpty { action.params.optString("comment_id") }
        when {
            action.type == Outbox.COMMENT_ADD && reply == null -> LocalDb.markCommentFailed(commentId)
            action.type == Outbox.COMMENT_ADD -> reply?.optJSONObject("comment")?.let { LocalDb.saveComment(it) }
            action.type == Outbox.COMMENT_LIKE -> reply?.optJSONObject("comment")?.let {
                if (LocalDb.comment(commentId) != null) LocalDb.setCommentLikes(commentId, it.optJSONArray("likes").strings())
            }
        }
        Changes.notify(Changes.COMMENTS)
        // Nothing else waiting for this post: get the server's version (counts, other people's comments)
        if (!LocalDb.hasPendingActionsFor(postId)) refresh(postId)
    }
}
