package com.teamsupernova.i230853_i230707

import android.graphics.Bitmap
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

/*
  One comment: comments/{postId}/{id}: uid, text, hasImage, timestamp, likes/{uid} = true.
  Replies also have parentId (the comment they sit under) and replyToUid (the person being answered).
 */
data class Comment(
    val id: String,
    val uid: String,
    val text: String,
    val hasImage: Boolean,
    val parentId: String?,
    val replyToUid: String?,
    val timestamp: Long,
    val likes: Set<String>
) {
    companion object {
        fun from(snapshot: DataSnapshot): Comment? {
            val id = snapshot.key ?: return null
            val uid = snapshot.child("uid").getValue(String::class.java) ?: return null
            return Comment(
                id = id,
                uid = uid,
                text = snapshot.child("text").getValue(String::class.java) ?: "",
                hasImage = snapshot.child("hasImage").getValue(Boolean::class.java) ?: false,
                parentId = snapshot.child("parentId").getValue(String::class.java),
                replyToUid = snapshot.child("replyToUid").getValue(String::class.java),
                timestamp = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L,
                likes = snapshot.child("likes").children.mapNotNull { it.key }.toSet()
            )
        }
    }
}

/*
  Saving, liking and deleting comments. The photo of an image comment is kept in commentImages/{postId}/{id},
  and posts/{postId}/commentCount is kept up to date in the same update.
 */
object CommentStore {

    private val root: DatabaseReference get() = FirebaseDatabase.getInstance().reference

    fun ref(postId: String): DatabaseReference = root.child("comments").child(postId)

    // A new comment, or a reply when replyTo is set. Replies to a reply go under the same top comment.
    // Returns the new comment's id.
    fun send(post: Post, me: String, text: String, image: String?, replyTo: Comment?, onDone: (Boolean) -> Unit): String? {
        val id = ref(post.id).push().key
        if (id == null) {
            onDone(false)
            return null
        }
        val data = mutableMapOf<String, Any>(
            "uid" to me,
            "text" to text,
            "hasImage" to (image != null),
            "timestamp" to ServerValue.TIMESTAMP
        )
        if (replyTo != null) {
            data["parentId"] = replyTo.parentId ?: replyTo.id
            data["replyToUid"] = replyTo.uid
        }
        val updates = mutableMapOf<String, Any>(
            "comments/${post.id}/$id" to data,
            "posts/${post.id}/commentCount" to ServerValue.increment(1L)
        )
        image?.let { updates["commentImages/${post.id}/$id"] = it }

        root.updateChildren(updates).addOnCompleteListener { task ->
            onDone(task.isSuccessful)
            if (!task.isSuccessful) return@addOnCompleteListener
            // Tell the person being answered, and the post's author
            if (replyTo != null) {
                NotificationStore.send(replyTo.uid, me, NotificationStore.REPLY, post.id)
            }
            if (replyTo?.uid != post.authorUid) {
                NotificationStore.send(post.authorUid, me, NotificationStore.COMMENT, post.id)
            }
        }
        return id
    }

    // Like / unlike. The comment's author is told when it is liked.
    fun toggleLike(postId: String, comment: Comment, me: String) {
        val like = ref(postId).child(comment.id).child("likes").child(me)
        if (me in comment.likes) {
            like.removeValue()
        } else {
            like.setValue(true)
            NotificationStore.send(comment.uid, me, NotificationStore.COMMENT_LIKE, postId)
        }
    }

    // Deletes a comment (and its replies, if it is a top comment) with their photos
    fun delete(postId: String, comment: Comment, all: List<Comment>) {
        val gone = listOf(comment) + all.filter { it.parentId == comment.id }
        val updates = mutableMapOf<String, Any?>()
        for (c in gone) {
            updates["comments/$postId/${c.id}"] = null
            updates["commentImages/$postId/${c.id}"] = null
        }
        updates["posts/$postId/commentCount"] = ServerValue.increment(-gone.size.toLong())
        root.updateChildren(updates)
    }

    // The top comment with the most likes (oldest first on a tie), shown first under "Most relevant"
    fun mostRelevant(comments: List<Comment>): Comment? =
        comments.filter { it.parentId == null }
            .sortedWith(compareByDescending<Comment> { it.likes.size }.thenBy { it.timestamp })
            .firstOrNull()

    // A comment's photo: from memory if already decoded, otherwise from the database
    fun loadImage(postId: String, commentId: String, maxSize: Int, onLoaded: (Bitmap?) -> Unit) {
        val key = "comment:$postId:$commentId:$maxSize"
        ImageUtils.cached(key)?.let {
            onLoaded(it)
            return
        }
        root.child("commentImages").child(postId).child(commentId)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    ImageUtils.decodeAsync(key, snapshot.getValue(String::class.java), maxSize, onLoaded)
                }

                override fun onCancelled(error: DatabaseError) = onLoaded(null)
            })
    }
}