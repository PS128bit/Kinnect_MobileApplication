package com.teamsupernova.i230853_i230707

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

/*
  Friend requests and friendships in the Realtime Database, plus a live view of the signed-in user's lists.

  friends/A/B = true            → a and b are friends (saved both ways)
  friendRequests/to/from = time → requests a user has received
  sentRequests/from/to = time   → the same request, filed under the sender, so "Requested" is easy to show
 */
object Friends {

    enum class State { NONE, SENT, RECEIVED, FRIENDS }

    private fun root(): DatabaseReference = FirebaseDatabase.getInstance().reference

    // Each change below is ONE multi-path update, so both copies always change together

    fun sendRequest(me: String, other: String) {
        root().updateChildren(
            mapOf<String, Any?>(
                "friendRequests/$other/$me" to ServerValue.TIMESTAMP,
                "sentRequests/$me/$other" to ServerValue.TIMESTAMP
            )
        )
        notify(other, me, "friend_request")
    }

    fun cancelRequest(me: String, other: String) {
        root().updateChildren(
            mapOf<String, Any?>(
                "friendRequests/$other/$me" to null,
                "sentRequests/$me/$other" to null
            )
        )
    }

    fun accept(me: String, other: String) {
        root().updateChildren(
            mapOf<String, Any?>(
                "friends/$me/$other" to true,
                "friends/$other/$me" to true,
                "friendRequests/$me/$other" to null,
                "sentRequests/$other/$me" to null
            )
        )
        notify(other, me, "friend_accepted")
    }

    fun decline(me: String, other: String) {
        root().updateChildren(
            mapOf<String, Any?>(
                "friendRequests/$me/$other" to null,
                "sentRequests/$other/$me" to null
            )
        )
    }

    fun unfriend(me: String, other: String) {
        root().updateChildren(
            mapOf<String, Any?>(
                "friends/$me/$other" to null,
                "friends/$other/$me" to null
            )
        )
    }

    // notifications/{to}/{id}: shown on the Notifications tab
    private fun notify(to: String, from: String, type: String) {
        root().child("notifications").child(to).push().setValue(
            mapOf(
                "type" to type,
                "fromUid" to from,
                "timestamp" to ServerValue.TIMESTAMP,
                "read" to false
            )
        )
    }

    // "Confirm / Delete" pop-up for a request someone sent me
    fun showRespondDialog(activity: Activity, me: String, other: String, otherName: String) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.friend_respond_title, otherName))
            .setPositiveButton(R.string.confirm) { _, _ -> accept(me, other) }
            .setNegativeButton(R.string.delete) { _, _ -> decline(me, other) }
            .setNeutralButton(R.string.cancel, null)
            .show()
    }

    // "Unfriend?" pop-up
    fun showUnfriendDialog(activity: Activity, me: String, other: String, otherName: String) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.friend_unfriend_title, otherName))
            .setPositiveButton(R.string.friend_unfriend) { _, _ -> unfriend(me, other) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /*
      Live copy of the signed-in user's friends, sent requests and received requests.
      start() begins listening, stop() ends it; onChange runs after every update.
     */
    class Tracker(private val me: String, private val onChange: () -> Unit) {

        val friends = mutableSetOf<String>()
        val sent = mutableSetOf<String>()
        val received = mutableSetOf<String>()

        private val listeners = mutableListOf<Pair<DatabaseReference, ValueEventListener>>()

        fun start() {
            watch("friends", friends)
            watch("sentRequests", sent)
            watch("friendRequests", received)
        }

        fun stop() {
            for ((ref, listener) in listeners) ref.removeEventListener(listener)
            listeners.clear()
        }

        fun stateOf(uid: String): State = when (uid) {
            in friends -> State.FRIENDS
            in received -> State.RECEIVED
            in sent -> State.SENT
            else -> State.NONE
        }

        private fun watch(node: String, into: MutableSet<String>) {
            val ref = root().child(node).child(me)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    into.clear()
                    snapshot.children.mapNotNullTo(into) { it.key }
                    onChange()
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            ref.addValueEventListener(listener)
            listeners.add(ref to listener)
        }
    }
}