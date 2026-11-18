package com.teamsupernova.i230853_i230707

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/*
  One call (calls table on our server): caller, callee, video, status (ringing / accepted / declined / ended / missed).
  The Agora channel name is the call id.
 */
data class CallSession(
    val id: String,
    val caller: String,
    val callee: String,
    val video: Boolean,
    val status: String
) {
    fun otherThan(me: String): String = if (me == caller) callee else caller

    companion object {
        fun from(json: JSONObject): CallSession = CallSession(
            id = json.getString("id"),
            caller = json.getString("caller_id"),
            callee = json.getString("callee_id"),
            video = json.optBoolean("video"),
            status = json.optString("status", CallStore.STATUS_ENDED)
        )
    }
}

/*
  Starting, answering and ending calls through our web services (the calls endpoints). The audio / video itself
  goes through Agora. The server keeps the call log: when a call finishes it adds "Voice call · 02:31" /
  "Missed video call" to the two people's chat, and it sends the incoming-call push notification.
  Calls need a connection, so nothing here is queued for later.
 */
object CallStore {

    const val STATUS_RINGING = "ringing"
    const val STATUS_ACCEPTED = "accepted"
    const val STATUS_DECLINED = "declined"
    const val STATUS_ENDED = "ended"
    const val STATUS_MISSED = "missed"
    // Push types sent by the server
    const val PUSH_TYPE_CALL = "call"
    const val PUSH_TYPE_CALL_ENDED = "call_ended"
    const val KEY_CALL_ID = "callId"

    // Creates the call on the server (which rings the other person); onDone gets the call, or null without a connection
    fun start(me: String, other: String, video: Boolean, tag: Any?, onDone: (CallSession?) -> Unit) {
        val id = UUID.randomUUID().toString()
        Api.post("calls/start.php", JSONObject().put("id", id).put("to", other).put("video", video), tag) { result ->
            val json = result.json
            if (!result.ok || json == null) return@post onDone(null)
            json.optJSONObject("other")?.let { LocalDb.saveUser(it) }
            onDone(CallSession.from(json.getJSONObject("call")))
        }
    }

    // The call as the server has it now, with the other person (saved for their name and picture)
    fun get(callId: String, tag: Any?, onDone: (CallSession?, Api.Result) -> Unit) {
        Api.get("calls/get.php", mapOf("id" to callId), tag) { result ->
            val json = result.json
            val call = json?.optJSONObject("call")?.takeIf { result.ok }?.let { CallSession.from(it) }
            json?.optJSONObject("other")?.let { LocalDb.saveUser(it) }
            onDone(call, result)
        }
    }

    // The person being called picks up (accept) or says no
    fun answer(callId: String, accept: Boolean, onDone: (Boolean) -> Unit = {}) {
        Api.post("calls/answer.php", JSONObject().put("id", callId).put("accept", accept)) { onDone(it.ok) }
    }

    // Hang up: the server works out ended / missed / declined and the duration, and writes the call log
    fun end(callId: String) {
        Api.post("calls/end.php", JSONObject().put("id", callId))
    }

    // The chat line for a call message ("voice:ended:151")
    fun describe(context: Context, text: String): String {
        val parts = text.split(":")
        val video = parts.getOrNull(0) == "video"
        val answered = parts.getOrNull(1) == STATUS_ENDED
        val seconds = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return when {
            answered && video -> context.getString(R.string.call_log_video, clock(seconds))
            answered -> context.getString(R.string.call_log_voice, clock(seconds))
            video -> context.getString(R.string.call_log_missed_video)
            else -> context.getString(R.string.call_log_missed_voice)
        }
    }

    fun clock(seconds: Int): String = String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
}

/*
  While the app is on screen, asks the server every few seconds whether someone is calling you
  (calls/incoming.php) and opens the Incoming call screen. In the background the push notification does this.
 */
object CallWatcher {

    private const val POLL_MS = 3_000L

    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var shownCallId: String? = null

    private val poll = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, POLL_MS)
        }
    }

    fun start(context: Context) {
        if (!Account.isSignedIn || app != null) return
        app = context.applicationContext
        handler.post(poll)
    }

    fun stop() {
        handler.removeCallbacks(poll)
        app = null
    }

    // A call screen is already open for it (or it was already shown): nothing to do
    private fun check() {
        val context = app ?: return
        if (!Account.isSignedIn) return stop()
        Api.get("calls/incoming.php") { result ->
            val json = result.json?.optJSONObject("call") ?: return@get
            val call = CallSession.from(json)
            if (call.id == shownCallId || CallController.active?.call?.id == call.id) return@get
            result.json?.optJSONObject("other")?.let { LocalDb.saveUser(it) }
            open(context, call.id)
        }
    }

    // Also used by the push notification when the app is open
    fun open(context: Context, callId: String) {
        if (callId == shownCallId) return
        shownCallId = callId
        val intent = Intent(context, IncomingCallActivity::class.java)
        intent.putExtra(IncomingCallActivity.EXTRA_CALL_ID, callId)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
