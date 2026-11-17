package com.teamsupernova.i230853_i230707

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/*
  The phone's own copy of the data (SQLite), so screens open instantly and still work offline:
  users, the signed-in user's friends / requests, the feed, notifications, a few cached screens,
  and pending_actions — everything done offline, waiting to be sent to the server in order.
 */
object LocalDb {

    private const val NAME = "kinnect.db"
    private const val VERSION = 1

    private lateinit var helper: Helper
    private val db: SQLiteDatabase get() = helper.writableDatabase

    fun init(context: Context) {
        helper = Helper(context.applicationContext)
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE users (
                    id TEXT PRIMARY KEY, name TEXT NOT NULL, username TEXT NOT NULL DEFAULT '', bio TEXT NOT NULL DEFAULT '',
                    photo TEXT, cover TEXT, online INTEGER NOT NULL DEFAULT 0, last_seen INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL DEFAULT 0)"""
            )
            // How each person is connected to me: friends | sent | received. pending = changed offline, not synced yet.
            db.execSQL(
                """CREATE TABLE relations (
                    user_id TEXT PRIMARY KEY, state TEXT NOT NULL, since INTEGER NOT NULL DEFAULT 0,
                    mutual_ids TEXT NOT NULL DEFAULT '', pending INTEGER NOT NULL DEFAULT 0)"""
            )
            // images / reactions are JSON text; pending = made offline, failed = the server refused it
            db.execSQL(
                """CREATE TABLE posts (
                    id TEXT PRIMARY KEY, author_id TEXT NOT NULL, text TEXT NOT NULL DEFAULT '', text_color INTEGER,
                    images TEXT NOT NULL DEFAULT '[]', reactions TEXT NOT NULL DEFAULT '{}',
                    comment_count INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL,
                    pending INTEGER NOT NULL DEFAULT 0, failed INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL("CREATE INDEX idx_posts_created ON posts (created_at)")
            db.execSQL(
                """CREATE TABLE notifications (
                    id TEXT PRIMARY KEY, type TEXT NOT NULL, from_id TEXT NOT NULL, ref_id TEXT,
                    created_at INTEGER NOT NULL, is_read INTEGER NOT NULL DEFAULT 0)"""
            )
            // Whole server answers kept for offline viewing (profiles, suggestions)
            db.execSQL("CREATE TABLE cache (key TEXT PRIMARY KEY, value TEXT NOT NULL, saved_at INTEGER NOT NULL)")
            // The offline queue. seq keeps the order; action_id is the UUID the server uses to ignore repeats.
            db.execSQL(
                """CREATE TABLE pending_actions (
                    seq INTEGER PRIMARY KEY AUTOINCREMENT, action_id TEXT NOT NULL UNIQUE, type TEXT NOT NULL,
                    endpoint TEXT NOT NULL, params TEXT NOT NULL, files TEXT NOT NULL DEFAULT '[]',
                    entity_id TEXT, created_at INTEGER NOT NULL, attempts INTEGER NOT NULL DEFAULT 0, last_error TEXT)"""
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            for (table in listOf("users", "relations", "posts", "notifications", "cache", "pending_actions")) {
                db.execSQL("DROP TABLE IF EXISTS $table")
            }
            onCreate(db)
        }
    }

    // Log out: nothing of this account stays on the phone
    fun clearAll() {
        for (table in listOf("users", "relations", "posts", "notifications", "cache", "pending_actions")) {
            db.delete(table, null, null)
        }
    }

    private inline fun <T> Cursor.mapRows(block: (Cursor) -> T): List<T> = use {
        val out = ArrayList<T>(count)
        while (moveToNext()) out.add(block(this))
        out
    }

    private fun Cursor.str(column: String): String? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getString(it) }
    private fun Cursor.long(column: String): Long = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.int(column: String): Int = getInt(getColumnIndexOrThrow(column))

    // ---------------------------------------------------------------- users

    fun saveUser(user: JSONObject?) {
        val id = user?.stringOrNull("id") ?: return
        val values = ContentValues().apply {
            put("id", id)
            put("name", user.optString("name"))
            put("username", user.stringOrNull("username") ?: "")
            put("bio", user.stringOrNull("bio") ?: "")
            put("photo", user.stringOrNull("photo"))
            put("cover", user.stringOrNull("cover"))
            put("online", if (user.optBoolean("online")) 1 else 0)
            put("last_seen", user.optLong("last_seen"))
            put("created_at", user.optLong("created_at"))
        }
        db.insertWithOnConflict("users", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun saveUsers(users: List<JSONObject>) {
        db.beginTransaction()
        try {
            users.forEach { saveUser(it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun personFrom(c: Cursor) = Person(
        uid = c.str("id")!!,
        name = c.str("name") ?: "",
        username = c.str("username") ?: "",
        photo = c.str("photo"),
        cover = c.str("cover"),
        bio = c.str("bio") ?: "",
        online = c.int("online") == 1,
        lastSeen = c.long("last_seen"),
        createdAt = c.long("created_at")
    )

    fun user(id: String): Person? =
        db.query("users", null, "id = ?", arrayOf(id), null, null, null).mapRows { personFrom(it) }.firstOrNull()

    fun users(ids: Collection<String>): Map<String, Person> {
        if (ids.isEmpty()) return emptyMap()
        val list = ids.distinct()
        val marks = list.joinToString(",") { "?" }
        return db.query("users", null, "id IN ($marks)", list.toTypedArray(), null, null, null)
            .mapRows { personFrom(it) }.associateBy { it.uid }
    }

    // Offline search: name (any word) or username starting with the text
    fun searchUsers(query: String, exceptId: String?): List<Person> {
        val q = query.lowercase().replace("%", "").replace("_", "")
        return db.query(
            "users", null,
            "id <> ? AND username <> '' AND (LOWER(name) LIKE ? OR LOWER(name) LIKE ? OR LOWER(username) LIKE ?)",
            arrayOf(exceptId ?: "", "$q%", "% $q%", "$q%"), null, null, "name COLLATE NOCASE", "30"
        ).mapRows { personFrom(it) }
    }

    // ---------------------------------------------------------------- friends and requests

    data class Relation(val userId: String, val state: String, val since: Long, val mutualIds: List<String>, val pending: Boolean)

    fun relations(): List<Relation> = db.query("relations", null, null, null, null, null, "since DESC").mapRows {
        Relation(
            it.str("user_id")!!, it.str("state")!!, it.long("since"),
            (it.str("mutual_ids") ?: "").split(",").filter { id -> id.isNotEmpty() }, it.int("pending") == 1
        )
    }

    // A change made on this phone (shown at once, marked pending until the server confirms it)
    fun setRelation(userId: String, state: String?, pending: Boolean) {
        val old = relations().firstOrNull { it.userId == userId }
        if (state == null || state == "none") {
            if (pending) {
                // Keep a "none" row while pending, so a server refresh doesn't bring the old state back
                putRelation(userId, "none", old?.since ?: 0L, old?.mutualIds ?: emptyList(), true)
            } else {
                db.delete("relations", "user_id = ?", arrayOf(userId))
            }
            return
        }
        val since = old?.takeIf { it.state == state }?.since ?: System.currentTimeMillis()
        putRelation(userId, state, since, old?.mutualIds ?: emptyList(), pending)
    }

    private fun putRelation(userId: String, state: String, since: Long, mutualIds: List<String>, pending: Boolean) {
        val values = ContentValues().apply {
            put("user_id", userId)
            put("state", state)
            put("since", since)
            put("mutual_ids", mutualIds.joinToString(","))
            put("pending", if (pending) 1 else 0)
        }
        db.insertWithOnConflict("relations", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // The server's friends/overview.php answer replaces everything except changes still waiting to sync
    fun replaceRelations(overview: JSONObject) {
        db.beginTransaction()
        try {
            val pendingIds = relations().filter { it.pending }.map { it.userId }.toSet()
            db.delete("relations", "pending = 0", null)
            for ((key, state) in listOf("friends" to "friends", "sent" to "sent", "received" to "received")) {
                for (person in overview.optJSONArray(key).objects()) {
                    saveUser(person)
                    val id = person.getString("id")
                    if (id in pendingIds) continue
                    putRelation(id, state, person.optLong("since"), person.optJSONArray("mutual_ids").strings(), false)
                }
            }
            val suggestions = overview.optJSONArray("suggestions").objects()
            suggestions.forEach { saveUser(it) }
            putCache("suggestions", JSONArray(suggestions).toString())
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------------------------------------------------------------- posts

    fun savePost(post: JSONObject, pending: Boolean = false) {
        post.optJSONObject("author")?.let { saveUser(it) }
        val values = ContentValues().apply {
            put("id", post.getString("id"))
            put("author_id", post.getString("author_id"))
            put("text", post.optString("text"))
            val color = post.intOrNull("text_color")
            if (color == null) putNull("text_color") else put("text_color", color)
            put("images", (post.optJSONArray("images") ?: JSONArray()).toString())
            put("reactions", (post.optJSONObject("reactions") ?: JSONObject()).toString())
            put("comment_count", post.optInt("comment_count"))
            put("created_at", post.optLong("created_at", System.currentTimeMillis()))
            put("pending", if (pending) 1 else 0)
            put("failed", 0)
        }
        db.insertWithOnConflict("posts", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // A fresh feed from the server; posts made offline that haven't synced yet stay
    fun replaceFeed(posts: List<JSONObject>) {
        db.beginTransaction()
        try {
            db.delete("posts", "pending = 0 AND failed = 0", null)
            val waiting = db.query("posts", arrayOf("id"), "pending = 1 OR failed = 1", null, null, null, null)
                .mapRows { it.str("id")!! }.toSet()
            for (post in posts) {
                if (post.getString("id") in waiting) db.delete("posts", "id = ?", arrayOf(post.getString("id")))
                savePost(post)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun feed(limit: Int = 100): List<Post> =
        db.query("posts", null, null, null, null, null, "created_at DESC", limit.toString()).mapRows { c ->
            Post(
                id = c.str("id")!!,
                authorUid = c.str("author_id")!!,
                text = c.str("text") ?: "",
                textColor = c.getColumnIndexOrThrow("text_color").let { if (c.isNull(it)) null else c.getInt(it) },
                imageCount = JSONArray(c.str("images") ?: "[]").length(),
                timestamp = c.long("created_at"),
                reactions = JSONObject(c.str("reactions") ?: "{}").let { json ->
                    json.keys().asSequence().associateWith { json.optString(it) }.filterValues { it in Reactions.TYPES }
                },
                commentCount = c.int("comment_count"),
                images = JSONArray(c.str("images") ?: "[]").strings(),
                pending = c.int("pending") == 1,
                failed = c.int("failed") == 1
            )
        }

    fun markPostFailed(id: String) {
        db.update("posts", ContentValues().apply { put("pending", 0); put("failed", 1) }, "id = ?", arrayOf(id))
    }

    fun deletePost(id: String) {
        db.delete("posts", "id = ?", arrayOf(id))
    }

    // ---------------------------------------------------------------- notifications

    fun replaceNotifications(items: List<JSONObject>) {
        db.beginTransaction()
        try {
            db.delete("notifications", null, null)
            for (item in items) {
                item.optJSONObject("from")?.let { saveUser(it) }
                val values = ContentValues().apply {
                    put("id", item.getString("id"))
                    put("type", item.optString("type"))
                    put("from_id", item.optString("from_id"))
                    put("ref_id", item.stringOrNull("ref_id"))
                    put("created_at", item.optLong("created_at"))
                    put("is_read", if (item.optBoolean("is_read")) 1 else 0)
                }
                db.insertWithOnConflict("notifications", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun notifications(): List<Notice> =
        db.query("notifications", null, null, null, null, null, "created_at DESC").mapRows {
            Notice(it.str("id")!!, it.str("type")!!, it.str("from_id")!!, it.str("ref_id"), it.long("created_at"), it.int("is_read") == 1)
        }

    fun unreadNotifications(): Int =
        db.rawQuery("SELECT COUNT(*) FROM notifications WHERE is_read = 0", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun markNotificationsRead(ids: Collection<String>) {
        for (id in ids) db.update("notifications", ContentValues().apply { put("is_read", 1) }, "id = ?", arrayOf(id))
    }

    fun deleteNotification(id: String) {
        db.delete("notifications", "id = ?", arrayOf(id))
    }

    // ---------------------------------------------------------------- cache

    fun putCache(key: String, value: String) {
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
            put("saved_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("cache", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun cache(key: String): String? =
        db.query("cache", arrayOf("value"), "key = ?", arrayOf(key), null, null, null).mapRows { it.str("value") }.firstOrNull()

    // ---------------------------------------------------------------- pending_actions (offline queue)

    data class Action(
        val seq: Long, val actionId: String, val type: String, val endpoint: String,
        val params: JSONObject, val files: JSONArray, val entityId: String?, val attempts: Int
    )

    fun addAction(actionId: String, type: String, endpoint: String, params: JSONObject, files: JSONArray, entityId: String?) {
        val values = ContentValues().apply {
            put("action_id", actionId)
            put("type", type)
            put("endpoint", endpoint)
            put("params", params.toString())
            put("files", files.toString())
            put("entity_id", entityId)
            put("created_at", System.currentTimeMillis())
        }
        db.insertOrThrow("pending_actions", null, values)
    }

    // The oldest action still waiting
    fun nextAction(): Action? =
        db.query("pending_actions", null, null, null, null, null, "seq ASC", "1").mapRows {
            Action(
                it.long("seq"), it.str("action_id")!!, it.str("type")!!, it.str("endpoint")!!,
                JSONObject(it.str("params") ?: "{}"), JSONArray(it.str("files") ?: "[]"), it.str("entity_id"), it.int("attempts")
            )
        }.firstOrNull()

    fun removeAction(seq: Long) {
        db.delete("pending_actions", "seq = ?", arrayOf(seq.toString()))
    }

    fun actionFailedAttempt(seq: Long, error: String?) {
        db.execSQL("UPDATE pending_actions SET attempts = attempts + 1, last_error = ? WHERE seq = ?", arrayOf<Any?>(error, seq))
    }

    fun pendingActionCount(): Int =
        db.rawQuery("SELECT COUNT(*) FROM pending_actions", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun hasPendingActionsFor(entityId: String): Boolean =
        db.rawQuery("SELECT 1 FROM pending_actions WHERE entity_id = ? LIMIT 1", arrayOf(entityId)).use { it.moveToFirst() }
}
