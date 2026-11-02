package com.teamsupernova.i230853_i230707

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue

/*
  Saves in-app notifications under notifications/{uid}/{id}: type, fromUid, refId (e.g. a post), timestamp, read.
 */
object NotificationStore {

    const val FRIEND_REQUEST = "friend_request"
    const val FRIEND_ACCEPTED = "friend_accepted"
    const val REACTION = "reaction"
    const val COMMENT = "comment"
    const val REPLY = "reply"
    const val COMMENT_LIKE = "comment_like"

    fun ref(uid: String): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("notifications").child(uid)

    // push() makes a new id that sorts by time, so the newest notification is always last
    fun send(to: String, from: String, type: String, refId: String? = null) {
        if (to == from) return
        val data = mutableMapOf<String, Any>(
            "type" to type,
            "fromUid" to from,
            "timestamp" to ServerValue.TIMESTAMP,
            "read" to false
        )
        refId?.let { data["refId"] = it }
        ref(to).push().setValue(data)
    }
}

/*
  One notification read back from the database.
 */
data class Notice(
    val id: String,
    val type: String,
    val fromUid: String,
    val refId: String?,
    val timestamp: Long,
    val read: Boolean
) {
    companion object {
        fun from(snapshot: DataSnapshot): Notice? {
            val id = snapshot.key ?: return null
            val fromUid = snapshot.child("fromUid").getValue(String::class.java) ?: return null
            return Notice(
                id = id,
                type = snapshot.child("type").getValue(String::class.java) ?: "",
                fromUid = fromUid,
                refId = snapshot.child("refId").getValue(String::class.java),
                timestamp = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L,
                read = snapshot.child("read").getValue(Boolean::class.java) ?: false
            )
        }
    }
}