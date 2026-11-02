package com.teamsupernova.i230853_i230707

import android.graphics.Bitmap
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  posts/{id}: authorUid, text, textColor, imageCount, timestamp,
  reactions/{uid} = "like" | "love" | "haha" | "wow" | "sad" | "angry", commentCount.
  The photos are kept separately in postImages/{id}/{0..n}, so loading the feed doesn't download every photo.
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
    val commentCount: Int = 0
) {
    companion object {
        // Key other screens use to receive a post id (Comments, Reaction picker, Post photos)
        const val EXTRA_POST_ID = "extra_post_id"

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
  Loads one photo of a post: from memory if already decoded, otherwise from postImages/{postId}/{index}.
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