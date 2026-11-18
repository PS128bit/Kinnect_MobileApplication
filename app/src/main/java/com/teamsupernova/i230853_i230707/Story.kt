package com.teamsupernova.i230853_i230707

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/*
  One story, as saved on the phone (SQLite table "stories").
  media / thumb: a path on our server ("uploads/stories/…"), or a file on the phone while it's still uploading.
  viewers / reactionCount: only for your own stories. seen: you've watched someone else's story.
 */
data class Story(
    val id: String,
    val uid: String,
    val isVideo: Boolean,
    val label: String,
    val audience: String,
    val media: String?,
    val thumb: String?,
    val createdAt: Long,
    val viewers: List<String> = emptyList(),
    val reactionCount: Int = 0,
    val seen: Boolean = false,
    val pending: Boolean = false
) {
    // Still within its 24 hours
    val isActive: Boolean get() = System.currentTimeMillis() - createdAt < StoryStore.LIFETIME
}

/*
  Sharing, loading and deleting stories through our web services (the stories endpoints).
  A story is saved on the phone first and uploaded by the sync queue, so you can share one offline.
  The server removes stories older than 24 hours; the phone deletes them too when it lists them.
 */
object StoryStore {

    const val LIFETIME = 24 * 60 * 60 * 1000L
    const val TYPE_IMAGE = "image"
    const val TYPE_VIDEO = "video"
    const val AUDIENCE_YOUR = "your"
    const val AUDIENCE_CLOSE = "close"

    private const val PHOTO_SIZE = 1080
    private const val THUMB_SIZE = 360
    // The server takes files up to 25 MB
    private const val MAX_VIDEO_BYTES = 25L * 1024 * 1024
    private const val DOWNLOAD_TIMEOUT_MS = 30_000

    private val mainThread = Handler(Looper.getMainLooper())

    // Saved stories (offline too), oldest first
    fun stories(): List<Story> = LocalDb.stories()

    // Gets the stories you may see from the server and saves them (with their people) on the phone
    fun refresh(onDone: (Boolean) -> Unit = {}) {
        Api.get("stories/feed.php") { result ->
            val json = result.json
            if (!result.ok || json == null) return@get onDone(false)
            LocalDb.saveUsers(json.optJSONArray("people").objects())
            LocalDb.replaceStories(json.optJSONArray("stories").objects())
            Changes.notify(Changes.STORIES)
            onDone(true)
        }
    }

    /*
      Copies the photo (made smaller) or video into the outbox folder, saves the story on the phone and queues
      the upload. Close friends stories go to whoever is on your list on the server.
      onDone gets null when it's queued, or the message to show when it couldn't be.
     */
    fun share(context: Context, me: String, uri: Uri, isVideo: Boolean, label: String, audience: String, onDone: (Int?) -> Unit) {
        val app = context.applicationContext
        val id = UUID.randomUUID().toString()
        Thread {
            val folder = Outbox.folder(app)
            val media: File?
            val thumb: File?
            if (isVideo) {
                val size = videoSize(app, uri)
                if (size == null || size > MAX_VIDEO_BYTES) {
                    mainThread.post { onDone(if (size == null) R.string.story_share_failed else R.string.story_video_too_big) }
                    return@Thread
                }
                media = copy(app, uri, File(folder, "story_$id.mp4"))
                thumb = videoThumbnail(app, uri, File(folder, "story_${id}_thumb.jpg"))
            } else {
                media = ImageUtils.compressToFile(app, uri, PHOTO_SIZE, square = false, File(folder, "story_$id.jpg"), quality = 80)
                thumb = null
            }
            mainThread.post {
                if (media == null) return@post onDone(R.string.story_share_failed)
                val now = System.currentTimeMillis()
                val type = if (isVideo) TYPE_VIDEO else TYPE_IMAGE
                LocalDb.saveStory(
                    JSONObject()
                        .put("id", id).put("user_id", me).put("type", type).put("label", label).put("audience", audience)
                        .put("media", media.absolutePath).put("thumb", (thumb ?: media).absolutePath)
                        .put("created_at", now),
                    pending = true
                )
                Changes.notify(Changes.STORIES)

                val params = JSONObject().put("id", id).put("type", type).put("label", label)
                    .put("audience", audience).put("created_at", now)
                val files = mutableListOf("media" to media.absolutePath)
                thumb?.let { files += "thumb" to it.absolutePath }
                Outbox.add(Outbox.STORY_UPLOAD, "stories/upload.php", params, files, id)
                onDone(null)
            }
        }.start()
    }

    private fun videoSize(context: Context, uri: Uri): Long? = try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it >= 0 }
            ?: context.contentResolver.openInputStream(uri)?.use { input ->
                var total = 0L
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                }
                total
            }
    } catch (e: Exception) {
        null
    }

    private fun copy(context: Context, uri: Uri, target: File): File? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { input.copyTo(it) }
        }
        target.takeIf { it.length() > 0 }
    } catch (e: Exception) {
        target.delete()
        null
    }

    // A frame from the start of the video, saved as a small JPEG (the preview on Home)
    private fun videoThumbnail(context: Context, uri: Uri, target: File): File? = try {
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, uri)
        val frame = retriever.getFrameAtTime(0)
        retriever.release()
        frame?.let {
            val scale = minOf(1f, THUMB_SIZE.toFloat() / maxOf(it.width, it.height))
            val small = Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1),
                (it.height * scale).toInt().coerceAtLeast(1), true)
            FileOutputStream(target).use { out -> small.compress(Bitmap.CompressFormat.JPEG, 70, out) }
            target
        }
    } catch (e: Exception) {
        null
    }

    // Where a watched video is kept, so it plays again without the internet
    private fun cachedVideo(context: Context, id: String): File =
        File(File(context.cacheDir, "stories").apply { mkdirs() }, "$id.mp4")

    // A video story's file: the one still uploading, one already downloaded, or downloaded now
    fun loadVideo(context: Context, story: Story, onLoaded: (File?) -> Unit) {
        val media = story.media
        if (media != null && media.startsWith("/") && File(media).exists()) return onLoaded(File(media))
        val file = cachedVideo(context, story.id)
        if (file.exists() && file.length() > 0) return onLoaded(file)
        val url = Api.mediaUrl(media) ?: return onLoaded(null)
        Thread {
            val part = File(file.path + ".part")
            val ok = try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = DOWNLOAD_TIMEOUT_MS
                connection.readTimeout = DOWNLOAD_TIMEOUT_MS
                try {
                    if (connection.responseCode != 200) false
                    else {
                        connection.inputStream.use { input -> FileOutputStream(part).use { input.copyTo(it) } }
                        part.renameTo(file)
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                false
            }
            if (!ok) part.delete()
            mainThread.post { onLoaded(if (ok) file else null) }
        }.start()
    }

    // Someone (not the owner) watched it: seen at once on the phone, and queued so the owner's
    // "Seen by" gets it even if you watched it offline (only once per story)
    fun markSeen(story: Story, me: String) {
        if (story.uid == me || story.pending || story.seen) return
        LocalDb.markStorySeen(story.id)
        Changes.notify(Changes.STORIES)
        Outbox.add(Outbox.STORY_VIEW, "stories/view.php", JSONObject().put("story_id", story.id), entityId = story.id)
    }

    // Like / Love / Haha from the Story viewer (queued, so it works offline)
    fun react(story: Story, type: String) {
        Outbox.add(Outbox.STORY_REACT, "stories/react.php", JSONObject().put("story_id", story.id).put("type", type), entityId = story.id)
    }

    // Gone from the phone at once; the server deletes it with its photo / video (after the upload if it's still queued)
    fun delete(context: Context, story: Story) {
        LocalDb.deleteStory(story.id)
        cachedVideo(context, story.id).delete()
        Changes.notify(Changes.STORIES)
        Outbox.add(Outbox.STORY_DELETE, "stories/delete.php", JSONObject().put("id", story.id), entityId = story.id)
    }

    // Your Close friends list (ids), or null without a connection
    fun closeFriends(tag: Any?, onLoaded: (Set<String>?) -> Unit) {
        Api.get("stories/close_friends.php", tag = tag) { result ->
            onLoaded(if (result.ok) result.json?.optJSONArray("ids").strings().toSet() else null)
        }
    }

    fun saveCloseFriends(ids: Set<String>, tag: Any?, onDone: (Boolean) -> Unit) {
        Api.post("stories/close_friends.php", JSONObject().put("ids", JSONArray(ids.toList())), tag) { onDone(it.ok) }
    }

    // Runs on the sync thread when the server answered (reply = null: it refused)
    fun onSynced(action: LocalDb.Action, reply: JSONObject?) {
        if (action.type != Outbox.STORY_UPLOAD) return
        val id = action.entityId ?: return
        val stillHere = LocalDb.stories().any { it.id == id }
        val story = reply?.optJSONObject("story")
        when {
            !stillHere -> Unit
            story == null -> LocalDb.deleteStory(id)
            else -> {
                // Keep the video we already have (the outbox copy is deleted after this) so it plays offline
                if (story.optString("type") == TYPE_VIDEO) {
                    action.files.objects().firstOrNull { it.optString("field") == "media" }?.let {
                        File(it.optString("path")).renameTo(cachedVideo(KinnectApp.instance, id))
                    }
                }
                LocalDb.saveStory(story)
            }
        }
        Changes.notify(Changes.STORIES)
    }
}
