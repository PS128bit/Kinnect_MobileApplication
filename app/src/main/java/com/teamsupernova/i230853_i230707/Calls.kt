package com.teamsupernova.i230853_i230707

import android.content.Context
import android.content.Intent
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import java.util.Locale

/*
  One call: callSessions/{id}: caller, callee, video, status (ringing / accepted / declined / ended / missed), createdAt.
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
        fun from(snapshot: DataSnapshot): CallSession? {
            val id = snapshot.key ?: return null
            return CallSession(
                id = id,
                caller = snapshot.child("caller").getValue(String::class.java) ?: return null,
                callee = snapshot.child("callee").getValue(String::class.java) ?: return null,
                video = snapshot.child("video").getValue(Boolean::class.java) ?: false,
                status = snapshot.child("status").getValue(String::class.java) ?: CallStore.STATUS_ENDED
            )
        }
    }
}

/*
  Starting and answering calls through the Realtime Database. The person being called is told through
  incomingCalls/{uid} (while the app is open) and a push notification (when it isn't).
  When a call is over, the caller saves it to callLogs/{uid}/{id} for both people and as a line in their chat.
 */
object CallStore {

    const val STATUS_RINGING = "ringing"
    const val STATUS_ACCEPTED = "accepted"
    const val STATUS_DECLINED = "declined"
    const val STATUS_ENDED = "ended"
    const val STATUS_MISSED = "missed"
    const val PUSH_TYPE_CALL = "call"
    const val KEY_CALL_ID = "callId"

    private val db get() = FirebaseDatabase.getInstance().reference

    fun session(callId: String): DatabaseReference = db.child("callSessions").child(callId)

    fun incoming(uid: String): DatabaseReference = db.child("incomingCalls").child(uid)

    // Creates the call, rings the other person and returns the call id
    fun start(context: Context, me: String, other: String, video: Boolean): String? {
        val id = db.child("callSessions").push().key ?: return null
        db.updateChildren(mapOf(
            "callSessions/$id" to mapOf(
                "caller" to me, "callee" to other, "video" to video,
                "status" to STATUS_RINGING, "createdAt" to ServerValue.TIMESTAMP
            ),
            "incomingCalls/$other" to id
        ))
        val body = context.getString(if (video) R.string.call_incoming_video else R.string.call_incoming_voice)
        Push.send(context, me, other, mapOf(Push.KEY_TYPE to PUSH_TYPE_CALL, KEY_CALL_ID to id), body)
        return id
    }

    fun setStatus(callId: String, status: String) {
        session(callId).child("status").setValue(status)
    }

    // Stops the ringing on their side
    fun clearIncoming(uid: String) {
        incoming(uid).removeValue()
    }

    // Call log for both people, and "Voice call · 2:31" / "Missed voice call" in their chat
    fun log(call: CallSession, status: String, seconds: Int) {
        val updates = mutableMapOf<String, Any>()
        for (uid in listOf(call.caller, call.callee)) {
            updates["callLogs/$uid/${call.id}"] = mapOf(
                "otherUid" to call.otherThan(uid),
                "direction" to if (uid == call.caller) "outgoing" else "incoming",
                "video" to call.video,
                "status" to status,
                "duration" to seconds,
                "timestamp" to ServerValue.TIMESTAMP
            )
        }
        db.updateChildren(updates)
        val kind = if (call.video) "video" else "voice"
        ChatStore.send(call.caller, call.callee, ChatStore.TYPE_CALL, "$kind:$status:$seconds")
    }

    // The chat line for a call message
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
  While the app is on screen, watches incomingCalls/{you} and opens the Incoming call screen when someone calls.
 */
object CallWatcher {

    private var ref: DatabaseReference? = null
    private var listener: ValueEventListener? = null
    private var shownCallId: String? = null

    fun start(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (listener != null) return
        val app = context.applicationContext
        val watched = CallStore.incoming(uid)
        val onIncoming = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val callId = snapshot.getValue(String::class.java) ?: return
                if (callId == shownCallId) return
                shownCallId = callId
                val intent = Intent(app, IncomingCallActivity::class.java)
                intent.putExtra(IncomingCallActivity.EXTRA_CALL_ID, callId)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(intent)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        watched.addValueEventListener(onIncoming)
        ref = watched
        listener = onIncoming
    }

    fun stop() {
        listener?.let { ref?.removeEventListener(it) }
        listener = null
        ref = null
    }
}
