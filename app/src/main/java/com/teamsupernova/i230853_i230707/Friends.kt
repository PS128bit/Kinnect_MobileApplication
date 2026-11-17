package com.teamsupernova.i230853_i230707

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import org.json.JSONObject

/*
  Friend requests and friendships through the web services (the friends/ endpoints), kept in SQLite (relations table).
  A change shows on screen straight away (pending) and is sent through the offline queue; the server's answer
  then confirms it. The server also leaves the notification for the other person.
 */
object Friends {

    enum class State { NONE, SENT, RECEIVED, FRIENDS }

    fun stateOf(text: String?): State = when (text) {
        "friends" -> State.FRIENDS
        "sent" -> State.SENT
        "received" -> State.RECEIVED
        else -> State.NONE
    }

    private const val REFRESH_GAP_MS = 2_000L
    private var lastRefresh = 0L

    // Fresh friends / requests / suggestions from friends/overview.php. Several screens may ask at once: one call is enough.
    fun refresh(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastRefresh < REFRESH_GAP_MS) return
        lastRefresh = now
        Api.get("friends/overview.php") { result ->
            val json = result.json
            if (result.ok && json != null) {
                LocalDb.replaceRelations(json)
                Changes.notify(Changes.FRIENDS)
            }
        }
    }

    // me is kept in these calls so the screens read the same as before; the server knows who "me" is from the token

    fun sendRequest(me: String, other: String) = change(other, "sent", "friends/request.php", "to")

    fun cancelRequest(me: String, other: String) = change(other, "none", "friends/cancel.php", "to")

    fun accept(me: String, other: String) = change(other, "friends", "friends/accept.php", "from")

    fun decline(me: String, other: String) = change(other, "none", "friends/decline.php", "from")

    fun unfriend(me: String, other: String) = change(other, "none", "friends/unfriend.php", "id")

    private fun change(other: String, newState: String, endpoint: String, field: String) {
        LocalDb.setRelation(other, newState, pending = true)
        Changes.notify(Changes.FRIENDS)
        Outbox.add(Outbox.FRIEND, endpoint, JSONObject().put(field, other), entityId = other)
    }

    // The server answered a queued friend action (reply = null if it refused it)
    fun onSynced(action: LocalDb.Action, reply: JSONObject?) {
        val other = action.entityId ?: return
        // Another change for this person is still waiting: keep showing that one
        if (LocalDb.hasPendingActionsFor(other)) return
        if (reply == null) {
            refresh(force = true)
            return
        }
        LocalDb.setRelation(other, reply.optString("state"), pending = false)
        Changes.notify(Changes.FRIENDS)
        // Friend lists, mutual friends and suggestions may have changed too
        refresh(force = true)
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
      The signed-in user's friends, sent requests and received requests, read from SQLite.
      start() reads them, refreshes from the server and keeps listening; stop() ends it. onChange runs after every update.
     */
    class Tracker(private val me: String, private val onChange: () -> Unit) {

        val friends = mutableSetOf<String>()
        val sent = mutableSetOf<String>()
        val received = mutableSetOf<String>()
        val pending = mutableSetOf<String>()

        private var stopListening: (() -> Unit)? = null

        fun start() {
            reload()
            stopListening = Changes.listen(Changes.FRIENDS) { reload() }
            refresh()
        }

        fun stop() {
            stopListening?.invoke()
            stopListening = null
        }

        fun stateOf(uid: String): State = when (uid) {
            in friends -> State.FRIENDS
            in received -> State.RECEIVED
            in sent -> State.SENT
            else -> State.NONE
        }

        fun isPending(uid: String): Boolean = uid in pending

        private fun reload() {
            friends.clear()
            sent.clear()
            received.clear()
            pending.clear()
            for (relation in LocalDb.relations()) {
                when (relation.state) {
                    "friends" -> friends.add(relation.userId)
                    "sent" -> sent.add(relation.userId)
                    "received" -> received.add(relation.userId)
                }
                if (relation.pending) pending.add(relation.userId)
            }
            onChange()
        }
    }
}
