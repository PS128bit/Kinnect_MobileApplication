package com.teamsupernova.i230853_i230707

import org.json.JSONObject

/*
  In-app notifications. The server creates them (friend requests, accepts, …) and the notifications/ endpoints serve them;
  the latest page is kept in SQLite so the tab and the bell badge work offline.
 */
object NotificationStore {

    const val FRIEND_REQUEST = "friend_request"
    const val FRIEND_ACCEPTED = "friend_accepted"
    const val REACTION = "reaction"
    const val COMMENT = "comment"
    const val REPLY = "reply"
    const val COMMENT_LIKE = "comment_like"

    fun all(): List<Notice> = LocalDb.notifications()

    fun unreadCount(): Int = LocalDb.unreadNotifications()

    fun refresh(limit: Int = 30, tag: Any? = null, onDone: (hasMore: Boolean) -> Unit = {}) {
        Api.get("notifications/list.php", mapOf("limit" to limit), tag) { result ->
            val json = result.json
            if (result.ok && json != null) {
                LocalDb.replaceNotifications(json.optJSONArray("notifications").objects())
                Changes.notify(Changes.NOTIFICATIONS)
                onDone(json.optBoolean("has_more"))
            }
        }
    }

    // Just the bell count (cheap, used by every tab)
    fun refreshUnread(tag: Any? = null, onCount: (Int) -> Unit) {
        Api.get("notifications/unread.php", tag = tag) { result ->
            result.json?.takeIf { result.ok }?.let { onCount(it.optInt("unread")) }
        }
    }

    fun markRead(ids: Collection<String>) {
        if (ids.isEmpty()) return
        LocalDb.markNotificationsRead(ids)
        Changes.notify(Changes.NOTIFICATIONS)
        Api.post("notifications/read.php", JSONObject().put("ids", ids.toList().toJsonArray()))
    }

    fun delete(id: String) {
        LocalDb.deleteNotification(id)
        Changes.notify(Changes.NOTIFICATIONS)
        Api.post("notifications/delete.php", JSONObject().put("id", id))
    }
}

/*
  One notification.
 */
data class Notice(
    val id: String,
    val type: String,
    val fromUid: String,
    val refId: String?,
    val timestamp: Long,
    val read: Boolean
)
