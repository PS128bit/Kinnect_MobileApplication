package com.teamsupernova.i230853_i230707

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import java.io.ByteArrayOutputStream
import java.io.File

/*
  One story: stories/{uid}/{id}: type ("image" / "video"), label, audience ("your" / "close"),
  allowed/{uid} (close friends at the time it was shared), parts (how many pieces the media is split into), createdAt.
 */
data class Story(
    val id: String,
    val uid: String,
    val isVideo: Boolean,
    val label: String,
    val audience: String,
    val allowed: Set<String>,
    val parts: Int,
    val createdAt: Long
) {
    // Still within its 24 hours
    val isActive: Boolean get() = System.currentTimeMillis() - createdAt < StoryStore.LIFETIME

    // Your own stories, stories for all friends, and close-friends stories you're on the list for
    fun visibleTo(me: String): Boolean =
        uid == me || audience == StoryStore.AUDIENCE_YOUR || me in allowed

    companion object {
        fun from(snapshot: DataSnapshot, uid: String): Story? {
            val id = snapshot.key ?: return null
            return Story(
                id = id,
                uid = uid,
                isVideo = snapshot.child("type").getValue(String::class.java) == StoryStore.TYPE_VIDEO,
                label = snapshot.child("label").getValue(String::class.java) ?: "",
                audience = snapshot.child("audience").getValue(String::class.java) ?: StoryStore.AUDIENCE_YOUR,
                allowed = snapshot.child("allowed").children.mapNotNull { it.key }.toSet(),
                parts = snapshot.child("parts").getValue(Int::class.java) ?: 1,
                // A story just shared has no server time yet for a moment: treat it as "now"
                createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: System.currentTimeMillis()
            )
        }
    }
}

/*
  Sharing, loading and deleting stories. The picture / video is kept in storyMedia/{id}/{0..n}
  (videos are split into pieces), a small preview in storyThumbs/{id}. Viewers go in storyViews/{owner}/{id},
  reactions in storyReactions/{owner}/{id}.
 */
object StoryStore {

    const val LIFETIME = 24 * 60 * 60 * 1000L
    const val TYPE_IMAGE = "image"
    const val TYPE_VIDEO = "video"
    const val AUDIENCE_YOUR = "your"
    const val AUDIENCE_CLOSE = "close"

    private const val PHOTO_SIZE = 1080
    private const val THUMB_SIZE = 360
    // Videos up to 8 MB, saved in pieces of 1 MB of text each
    private const val MAX_VIDEO_BYTES = 8 * 1024 * 1024
    private const val PART_LENGTH = 1_000_000

    private val db get() = FirebaseDatabase.getInstance().reference
    private val mainThread = Handler(Looper.getMainLooper())

    fun ref(uid: String): DatabaseReference = db.child("stories").child(uid)

    fun closeFriendsRef(uid: String): DatabaseReference = db.child("closeFriends").child(uid)

    // Shrinks / encodes on a background thread, then saves everything in one update.
    // onDone gets null when it worked, or the message to show when it didn't.
    fun share(
        context: Context, me: String, uri: Uri, isVideo: Boolean, label: String,
        audience: String, closeFriends: Set<String>, onDone: (Int?) -> Unit
    ) {
        val app = context.applicationContext
        Thread {
            val parts: List<String>
            val thumb: String?
            if (isVideo) {
                val bytes = try {
                    app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } catch (e: Exception) {
                    null
                }
                if (bytes == null || bytes.size > MAX_VIDEO_BYTES) {
                    mainThread.post { onDone(if (bytes == null) R.string.story_share_failed else R.string.story_video_too_big) }
                    return@Thread
                }
                parts = Base64.encodeToString(bytes, Base64.NO_WRAP).chunked(PART_LENGTH)
                thumb = videoThumbnail(app, uri)
            } else {
                parts = listOfNotNull(ImageUtils.encode(app, uri, PHOTO_SIZE, square = false, quality = 75))
                thumb = ImageUtils.encode(app, uri, THUMB_SIZE, square = false, quality = 70)
            }
            if (parts.isEmpty()) {
                mainThread.post { onDone(R.string.story_share_failed) }
                return@Thread
            }
            mainThread.post { save(me, isVideo, label, audience, closeFriends, parts, thumb, onDone) }
        }.start()
    }

    private fun save(
        me: String, isVideo: Boolean, label: String, audience: String, closeFriends: Set<String>,
        parts: List<String>, thumb: String?, onDone: (Int?) -> Unit
    ) {
        val id = ref(me).push().key ?: return onDone(R.string.story_share_failed)
        val story = mutableMapOf<String, Any>(
            "type" to if (isVideo) TYPE_VIDEO else TYPE_IMAGE,
            "label" to label,
            "audience" to audience,
            "parts" to parts.size,
            "createdAt" to ServerValue.TIMESTAMP
        )
        if (audience == AUDIENCE_CLOSE) story["allowed"] = closeFriends.associateWith { true }
        val updates = mutableMapOf<String, Any>("stories/$me/$id" to story)
        parts.forEachIndexed { index, part -> updates["storyMedia/$id/$index"] = part }
        thumb?.let { updates["storyThumbs/$id"] = it }
        db.updateChildren(updates).addOnCompleteListener { task ->
            onDone(if (task.isSuccessful) null else R.string.story_share_failed)
        }
    }

    // A frame from the start of the video, as a small JPEG
    private fun videoThumbnail(context: Context, uri: Uri): String? = try {
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, uri)
        val frame = retriever.getFrameAtTime(0)
        retriever.release()
        frame?.let {
            val scale = minOf(1f, THUMB_SIZE.toFloat() / maxOf(it.width, it.height))
            val small = Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1),
                (it.height * scale).toInt().coerceAtLeast(1), true)
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 70, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    } catch (e: Exception) {
        null
    }

    // Small preview for the Home card
    fun loadThumb(storyId: String, onLoaded: (Bitmap?) -> Unit) =
        loadBitmap("storyThumbs/$storyId", "storythumb:$storyId", THUMB_SIZE, onLoaded)

    // Full picture of a photo story
    fun loadImage(story: Story, onLoaded: (Bitmap?) -> Unit) =
        loadBitmap("storyMedia/${story.id}/0", "story:${story.id}", PHOTO_SIZE, onLoaded)

    private fun loadBitmap(path: String, key: String, size: Int, onLoaded: (Bitmap?) -> Unit) {
        ImageUtils.cached(key)?.let {
            onLoaded(it)
            return
        }
        db.child(path).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                ImageUtils.decodeAsync(key, snapshot.getValue(String::class.java), size, onLoaded)
            }

            override fun onCancelled(error: DatabaseError) = onLoaded(null)
        })
    }

    // A video story: its pieces are joined, decoded and saved to a file (once), then played from there
    fun loadVideo(context: Context, story: Story, onLoaded: (File?) -> Unit) {
        val file = File(File(context.cacheDir, "stories").apply { mkdirs() }, "${story.id}.mp4")
        if (file.exists() && file.length() > 0) {
            onLoaded(file)
            return
        }
        db.child("storyMedia").child(story.id).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val parts = snapshot.children.sortedBy { it.key?.toIntOrNull() ?: 0 }
                    .mapNotNull { it.getValue(String::class.java) }
                Thread {
                    val ok = try {
                        file.writeBytes(Base64.decode(parts.joinToString(""), Base64.NO_WRAP))
                        true
                    } catch (e: Exception) {
                        file.delete()
                        false
                    }
                    mainThread.post { onLoaded(if (ok && parts.isNotEmpty()) file else null) }
                }.start()
            }

            override fun onCancelled(error: DatabaseError) = onLoaded(null)
        })
    }

    // Someone (not the owner) watched it
    fun markSeen(story: Story, me: String) {
        if (story.uid == me) return
        db.child("storyViews").child(story.uid).child(story.id).child(me).setValue(ServerValue.TIMESTAMP)
    }

    // Like / Love / Haha from the Story viewer
    fun react(story: Story, me: String, type: String) {
        db.child("storyReactions").child(story.uid).child(story.id).child(me).setValue(type)
    }

    // Removes a story with its media, preview, viewers and reactions
    fun delete(story: Story) {
        db.updateChildren(mapOf<String, Any?>(
            "stories/${story.uid}/${story.id}" to null,
            "storyMedia/${story.id}" to null,
            "storyThumbs/${story.id}" to null,
            "storyViews/${story.uid}/${story.id}" to null,
            "storyReactions/${story.uid}/${story.id}" to null
        ))
    }
}
