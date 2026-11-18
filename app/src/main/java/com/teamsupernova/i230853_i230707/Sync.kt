package com.teamsupernova.i230853_i230707

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/*
  The offline queue. Every change the user makes (friend request, new post, …) is saved in pending_actions
  with its own UUID and shown on screen straight away as "pending". Then Sync sends the queue to the server
  one action at a time, oldest first. The server remembers each action's UUID, so an action that is sent
  twice (e.g. the reply was lost) is never done twice.
 */
object Outbox {

    // Action types (what to update on the phone once the server has answered)
    const val FRIEND = "friend"
    const val POST_CREATE = "post_create"
    const val POST_DELETE = "post_delete"
    const val REACTION = "reaction"
    const val COMMENT_ADD = "comment_add"
    const val COMMENT_LIKE = "comment_like"
    const val COMMENT_DELETE = "comment_delete"
    const val STORY_UPLOAD = "story_upload"
    const val STORY_DELETE = "story_delete"
    const val STORY_REACT = "story_react"
    // You watched someone's story (sent later if you watched it offline)
    const val STORY_VIEW = "story_view"
    const val MESSAGE_SEND = "message_send"
    // Edit, delete or heart of a message
    const val MESSAGE_CHANGE = "message_change"
    const val LISTING_CREATE = "listing_create"
    const val LISTING_DELETE = "listing_delete"

    /*
      files: (form field, file on the phone) pairs, e.g. ("images[]", "/data/…/outbox/x.jpg").
      With files the action is sent as multipart/form-data, otherwise as JSON.
     */
    fun add(type: String, endpoint: String, params: JSONObject, files: List<Pair<String, String>> = emptyList(), entityId: String? = null): String {
        val actionId = UUID.randomUUID().toString()
        params.put("action_id", actionId)
        val fileList = JSONArray()
        for ((field, path) in files) fileList.put(JSONObject().put("field", field).put("path", path))
        LocalDb.addAction(actionId, type, endpoint, params, fileList, entityId)
        Changes.notify(Changes.SYNC)
        Sync.kick()
        return actionId
    }

    val pendingCount: Int get() = LocalDb.pendingActionCount()

    // Folder for photos waiting to be uploaded (copied here so they survive the app closing)
    fun folder(context: Context): File = File(context.filesDir, "outbox").apply { mkdirs() }
}

object Sync {

    private const val RETRY_DELAY_MS = 15_000L

    private enum class Outcome { DONE, RETRY_LATER, STOPPED }

    private val worker = Executors.newSingleThreadExecutor()
    private val mainThread = Handler(Looper.getMainLooper())
    private val retry = Runnable { kick() }

    // Send the queue now (in the background). Also asks WorkManager to finish it if the app is closed.
    fun kick() {
        if (!Account.isSignedIn) return
        mainThread.removeCallbacks(retry)
        worker.execute {
            val outcome = drain()
            if (outcome == Outcome.RETRY_LATER) mainThread.postDelayed(retry, RETRY_DELAY_MS)
        }
        SyncWorker.schedule(KinnectApp.instance)
    }

    fun stop(context: Context) {
        mainThread.removeCallbacks(retry)
        WorkManager.getInstance(context).cancelUniqueWork(SyncWorker.NAME)
    }

    // Sends the waiting actions in order. Only one drain runs at a time (app thread or WorkManager).
    @Synchronized
    private fun drain(): Outcome {
        while (Account.isSignedIn) {
            val action = LocalDb.nextAction() ?: return Outcome.DONE
            val result = send(action)
            when {
                result.ok -> {
                    LocalDb.removeAction(action.seq)
                    onSuccess(action, result.json!!)
                    Changes.notify(Changes.SYNC)
                }
                result.status == 401 -> return Outcome.STOPPED
                result.isNetworkError -> {
                    LocalDb.actionFailedAttempt(action.seq, result.error)
                    return Outcome.RETRY_LATER
                }
                else -> {
                    // The server refused it (e.g. the post was deleted meanwhile): drop it and undo it on the phone
                    LocalDb.removeAction(action.seq)
                    onRefused(action, result)
                    Changes.notify(Changes.SYNC)
                }
            }
        }
        return Outcome.STOPPED
    }

    fun runFromWorker(): Boolean = drain() != Outcome.RETRY_LATER

    private fun send(action: LocalDb.Action): Api.Result {
        val files = action.files.objects().mapNotNull { part ->
            val file = File(part.optString("path"))
            if (file.exists()) Api.FilePart(part.optString("field"), file) else null
        }
        if (action.files.length() == 0) return Api.postSync(action.endpoint, action.params)
        val fields = action.params.keys().asSequence()
            .filter { !action.params.isNull(it) }
            .associateWith { action.params.get(it).toString() }
        return Api.uploadSync(action.endpoint, fields, files)
    }

    private fun onSuccess(action: LocalDb.Action, reply: JSONObject) {
        when (action.type) {
            Outbox.FRIEND -> Friends.onSynced(action, reply)
            Outbox.POST_CREATE -> PostStore.onCreated(action, reply)
            Outbox.REACTION -> Reactions.onSynced(action, reply)
            Outbox.COMMENT_ADD, Outbox.COMMENT_LIKE, Outbox.COMMENT_DELETE -> CommentStore.onSynced(action, reply)
            Outbox.STORY_UPLOAD, Outbox.STORY_DELETE, Outbox.STORY_REACT, Outbox.STORY_VIEW -> StoryStore.onSynced(action, reply)
            Outbox.MESSAGE_SEND, Outbox.MESSAGE_CHANGE -> ChatStore.onSynced(action, reply)
            Outbox.LISTING_CREATE, Outbox.LISTING_DELETE -> MarketStore.onSynced(action, reply)
        }
        // Uploaded: the server has its own copy now
        deleteFiles(action)
    }

    private fun onRefused(action: LocalDb.Action, result: Api.Result) {
        when (action.type) {
            Outbox.FRIEND -> Friends.onSynced(action, null)
            Outbox.POST_CREATE -> PostStore.onRefused(action)
            Outbox.REACTION -> Reactions.onSynced(action, null)
            Outbox.COMMENT_ADD, Outbox.COMMENT_LIKE, Outbox.COMMENT_DELETE -> CommentStore.onSynced(action, null)
            Outbox.STORY_UPLOAD, Outbox.STORY_DELETE, Outbox.STORY_REACT, Outbox.STORY_VIEW -> StoryStore.onSynced(action, null)
            Outbox.MESSAGE_SEND, Outbox.MESSAGE_CHANGE -> ChatStore.onRefused(action, result)
            Outbox.LISTING_CREATE, Outbox.LISTING_DELETE -> MarketStore.onSynced(action, null)
        }
        // A refused post / listing stays on screen as "Couldn't post" with its photos; anything else is cleaned up
        if (action.type != Outbox.POST_CREATE && action.type != Outbox.LISTING_CREATE) deleteFiles(action)
    }

    private fun deleteFiles(action: LocalDb.Action) {
        action.files.objects().forEach { File(it.optString("path")).delete() }
    }
}

/*
  Runs the sync when the app is in the background or closed, as soon as there is a network connection.
 */
class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    companion object {
        const val NAME = "kinnect-sync"

        fun schedule(context: Context) {
            val request = OneTimeWorkRequest.Builder(SyncWorker::class.java)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }

    override fun doWork(): Result {
        if (!Account.isSignedIn || LocalDb.pendingActionCount() == 0) return Result.success()
        return if (Sync.runFromWorker()) Result.success() else Result.retry()
    }
}
