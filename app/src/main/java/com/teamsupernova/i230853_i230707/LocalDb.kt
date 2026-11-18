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
  users, the signed-in user's friends / requests, the feed, comments, stories, chats and messages,
  notifications, a few cached screens, and pending_actions — everything done offline, waiting to be sent
  to the server in order.
 */
object LocalDb {

    private const val NAME = "kinnect.db"
    // 2: comments, stories, chats and messages. 3: marketplace listings.
    private const val VERSION = 3
    private val TABLES = listOf(
        "users", "relations", "posts", "notifications", "cache", "pending_actions",
        "comments", "stories", "chats", "messages", "listings"
    )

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
            createVersion2(db)
            createVersion3(db)
        }

        // New tables are added; nothing already saved (like actions still waiting to sync) is lost
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createVersion2(db)
            if (oldVersion < 3) createVersion3(db)
        }

        private fun createVersion3(db: SQLiteDatabase) {
            // image = server path, or the photo on the phone while the listing waits to upload
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS listings (
                    id TEXT PRIMARY KEY, seller_id TEXT NOT NULL, title TEXT NOT NULL, price INTEGER NOT NULL DEFAULT 0,
                    area TEXT NOT NULL DEFAULT '', image TEXT, created_at INTEGER NOT NULL,
                    pending INTEGER NOT NULL DEFAULT 0, failed INTEGER NOT NULL DEFAULT 0)"""
            )
        }

        private fun createVersion2(db: SQLiteDatabase) {
            // likes = JSON list of user ids. pending = written offline, failed = the server refused it.
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS comments (
                    id TEXT PRIMARY KEY, post_id TEXT NOT NULL, user_id TEXT NOT NULL, parent_id TEXT, reply_to_id TEXT,
                    text TEXT NOT NULL DEFAULT '', image TEXT, created_at INTEGER NOT NULL, likes TEXT NOT NULL DEFAULT '[]',
                    pending INTEGER NOT NULL DEFAULT 0, failed INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_comments_post ON comments (post_id)")
            // viewers = JSON list of user ids (your own stories only)
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS stories (
                    id TEXT PRIMARY KEY, user_id TEXT NOT NULL, type TEXT NOT NULL, label TEXT NOT NULL DEFAULT '',
                    audience TEXT NOT NULL DEFAULT 'your', media TEXT, thumb TEXT, created_at INTEGER NOT NULL,
                    viewers TEXT NOT NULL DEFAULT '[]', reaction_count INTEGER NOT NULL DEFAULT 0,
                    seen INTEGER NOT NULL DEFAULT 0, pending INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS chats (
                    chat_id TEXT PRIMARY KEY, other_id TEXT NOT NULL, last_type TEXT NOT NULL DEFAULT 'text',
                    last_text TEXT NOT NULL DEFAULT '', last_sender TEXT NOT NULL DEFAULT '', last_time INTEGER NOT NULL DEFAULT 0,
                    unread INTEGER NOT NULL DEFAULT 0, their_last_read INTEGER NOT NULL DEFAULT 0)"""
            )
            // post = the shared post's card as JSON; hearts = JSON list of user ids
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS messages (
                    id TEXT PRIMARY KEY, chat_id TEXT NOT NULL, sender_id TEXT NOT NULL, type TEXT NOT NULL,
                    text TEXT NOT NULL DEFAULT '', media TEXT, thumb TEXT, media_name TEXT, media_size INTEGER,
                    post_id TEXT, post TEXT, reply_to TEXT, hearts TEXT NOT NULL DEFAULT '[]',
                    edited INTEGER NOT NULL DEFAULT 0, deleted INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL DEFAULT 0,
                    pending INTEGER NOT NULL DEFAULT 0, failed INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_chat ON messages (chat_id, created_at)")
        }
    }

    // Log out: nothing of this account stays on the phone
    fun clearAll() {
        for (table in TABLES) db.delete(table, null, null)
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

    /*
      A fresh feed from the server; posts made offline that haven't synced yet stay. A post with a reaction or
      comment still waiting to sync keeps the phone's reactions and comment count until it has synced.
     */
    fun replaceFeed(posts: List<JSONObject>) {
        db.beginTransaction()
        try {
            val localChanges = feed(500).filter { hasPendingActionsFor(it.id) }.associateBy { it.id }
            db.delete("posts", "pending = 0 AND failed = 0", null)
            val waiting = db.query("posts", arrayOf("id"), "pending = 1 OR failed = 1", null, null, null, null)
                .mapRows { it.str("id")!! }.toSet()
            for (post in posts) {
                val id = post.getString("id")
                if (id in waiting) db.delete("posts", "id = ?", arrayOf(id))
                val local = localChanges[id]
                if (local != null) {
                    post.put("reactions", JSONObject(local.reactions))
                    post.put("comment_count", local.commentCount)
                }
                savePost(post)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun feed(limit: Int = 100): List<Post> =
        db.query("posts", null, null, null, null, null, "created_at DESC", limit.toString()).mapRows { postFrom(it) }

    fun post(id: String): Post? =
        db.query("posts", null, "id = ?", arrayOf(id), null, null, null).mapRows { postFrom(it) }.firstOrNull()

    private fun postFrom(c: Cursor): Post =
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

    // Your reaction on a post, changed on the phone straight away (null = no reaction)
    fun setMyReaction(postId: String, me: String, type: String?) {
        val post = post(postId) ?: return
        val reactions = JSONObject()
        for ((uid, t) in post.reactions) if (uid != me) reactions.put(uid, t)
        if (type != null) reactions.put(me, type)
        db.update("posts", ContentValues().apply { put("reactions", reactions.toString()) }, "id = ?", arrayOf(postId))
    }

    fun changeCommentCount(postId: String, by: Int) {
        db.execSQL("UPDATE posts SET comment_count = MAX(0, comment_count + ?) WHERE id = ?", arrayOf<Any?>(by, postId))
    }

    fun markPostFailed(id: String) {
        db.update("posts", ContentValues().apply { put("pending", 0); put("failed", 1) }, "id = ?", arrayOf(id))
    }

    fun deletePost(id: String) {
        db.delete("posts", "id = ?", arrayOf(id))
    }

    // ---------------------------------------------------------------- comments

    // Server comments for a post replace the saved ones; comments written offline stay
    fun replaceComments(postId: String, comments: List<JSONObject>) {
        db.beginTransaction()
        try {
            val waiting = db.query("comments", arrayOf("id"), "post_id = ? AND (pending = 1 OR failed = 1)", arrayOf(postId),
                null, null, null).mapRows { it.str("id")!! }.toSet()
            db.delete("comments", "post_id = ? AND pending = 0 AND failed = 0", arrayOf(postId))
            for (comment in comments) {
                if (comment.optString("id") in waiting) continue
                saveComment(comment)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveComment(comment: JSONObject, pending: Boolean = false) {
        val values = ContentValues().apply {
            put("id", comment.getString("id"))
            put("post_id", comment.getString("post_id"))
            put("user_id", comment.getString("user_id"))
            put("parent_id", comment.stringOrNull("parent_id"))
            put("reply_to_id", comment.stringOrNull("reply_to_id"))
            put("text", comment.optString("text"))
            put("image", comment.stringOrNull("image"))
            put("created_at", comment.optLong("created_at", System.currentTimeMillis()))
            put("likes", (comment.optJSONArray("likes") ?: JSONArray()).toString())
            put("pending", if (pending) 1 else 0)
            put("failed", 0)
        }
        db.insertWithOnConflict("comments", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun comments(postId: String): List<Comment> =
        db.query("comments", null, "post_id = ?", arrayOf(postId), null, null, "created_at ASC").mapRows { commentFrom(it) }

    fun comment(id: String): Comment? =
        db.query("comments", null, "id = ?", arrayOf(id), null, null, null).mapRows { commentFrom(it) }.firstOrNull()

    private fun commentFrom(c: Cursor) = Comment(
        id = c.str("id")!!,
        postId = c.str("post_id")!!,
        uid = c.str("user_id")!!,
        text = c.str("text") ?: "",
        image = c.str("image"),
        parentId = c.str("parent_id"),
        replyToUid = c.str("reply_to_id"),
        timestamp = c.long("created_at"),
        likes = JSONArray(c.str("likes") ?: "[]").strings().toSet(),
        pending = c.int("pending") == 1,
        failed = c.int("failed") == 1
    )

    fun setCommentLikes(id: String, likes: Collection<String>) {
        db.update("comments", ContentValues().apply { put("likes", likes.toList().toJsonArray().toString()) }, "id = ?", arrayOf(id))
    }

    fun deleteComment(id: String) {
        db.delete("comments", "id = ? OR parent_id = ?", arrayOf(id, id))
    }

    fun markCommentFailed(id: String) {
        db.update("comments", ContentValues().apply { put("pending", 0); put("failed", 1) }, "id = ?", arrayOf(id))
    }

    // ---------------------------------------------------------------- stories

    // The server's active stories replace the saved ones; stories shared offline stay until they're uploaded
    fun replaceStories(stories: List<JSONObject>) {
        db.beginTransaction()
        try {
            val waiting = db.query("stories", arrayOf("id"), "pending = 1", null, null, null, null).mapRows { it.str("id")!! }.toSet()
            // Watched on this phone (the view may still be waiting to sync): stays seen
            val seen = db.query("stories", arrayOf("id"), "seen = 1", null, null, null, null).mapRows { it.str("id")!! }.toSet()
            db.delete("stories", "pending = 0", null)
            for (story in stories) {
                if (story.optString("id") in waiting) continue
                if (story.optString("id") in seen) story.put("seen", true)
                saveStory(story)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveStory(story: JSONObject, pending: Boolean = false) {
        val viewers = story.optJSONArray("viewers").objects().map { it.optString("id") }
        val values = ContentValues().apply {
            put("id", story.getString("id"))
            put("user_id", story.getString("user_id"))
            put("type", story.optString("type", StoryStore.TYPE_IMAGE))
            put("label", story.optString("label"))
            put("audience", story.optString("audience", StoryStore.AUDIENCE_YOUR))
            put("media", story.stringOrNull("media"))
            put("thumb", story.stringOrNull("thumb"))
            put("created_at", story.optLong("created_at", System.currentTimeMillis()))
            put("viewers", viewers.toJsonArray().toString())
            put("reaction_count", story.optInt("reaction_count"))
            put("seen", if (story.optBoolean("seen")) 1 else 0)
            put("pending", if (pending) 1 else 0)
        }
        db.insertWithOnConflict("stories", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // Only stories still within their 24 hours, oldest first. Older ones are deleted from the phone here.
    fun stories(): List<Story> {
        db.delete("stories", "created_at < ?", arrayOf((System.currentTimeMillis() - StoryStore.LIFETIME).toString()))
        return db.query("stories", null, null, null, null, null, "created_at ASC").mapRows { c ->
            Story(
                id = c.str("id")!!,
                uid = c.str("user_id")!!,
                isVideo = c.str("type") == StoryStore.TYPE_VIDEO,
                label = c.str("label") ?: "",
                audience = c.str("audience") ?: StoryStore.AUDIENCE_YOUR,
                media = c.str("media"),
                thumb = c.str("thumb"),
                createdAt = c.long("created_at"),
                viewers = JSONArray(c.str("viewers") ?: "[]").strings(),
                reactionCount = c.int("reaction_count"),
                seen = c.int("seen") == 1,
                pending = c.int("pending") == 1
            )
        }
    }

    fun markStorySeen(id: String) {
        db.update("stories", ContentValues().apply { put("seen", 1) }, "id = ?", arrayOf(id))
    }

    fun deleteStory(id: String) {
        db.delete("stories", "id = ?", arrayOf(id))
    }

    // ---------------------------------------------------------------- chats and messages

    fun replaceChats(chats: List<JSONObject>) {
        db.beginTransaction()
        try {
            db.delete("chats", null, null)
            for (chat in chats) {
                val values = ContentValues().apply {
                    put("chat_id", chat.getString("chat_id"))
                    put("other_id", chat.getString("other_id"))
                    put("last_type", chat.optString("last_type", ChatStore.TYPE_TEXT))
                    put("last_text", chat.optString("last_text"))
                    put("last_sender", chat.optString("last_sender"))
                    put("last_time", chat.optLong("last_time"))
                    put("unread", chat.optInt("unread"))
                    put("their_last_read", chat.optLong("their_last_read"))
                }
                db.insertWithOnConflict("chats", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // A message sent from this phone shows at the top of Chats straight away
    fun putChatPreview(chatId: String, otherId: String, type: String, text: String, sender: String, time: Long) {
        val old = chats().firstOrNull { it.chatId == chatId }
        val values = ContentValues().apply {
            put("chat_id", chatId)
            put("other_id", otherId)
            put("last_type", type)
            put("last_text", text)
            put("last_sender", sender)
            put("last_time", time)
            put("unread", old?.unread ?: 0)
            put("their_last_read", old?.theirLastRead ?: 0L)
        }
        db.insertWithOnConflict("chats", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun chats(): List<ChatListAdapter.Row> =
        db.query("chats", null, null, null, null, null, "last_time DESC").mapRows {
            ChatListAdapter.Row(
                chatId = it.str("chat_id")!!,
                otherUid = it.str("other_id")!!,
                lastMessage = it.str("last_text") ?: "",
                lastType = it.str("last_type") ?: ChatStore.TYPE_TEXT,
                lastSender = it.str("last_sender") ?: "",
                lastTime = it.long("last_time"),
                unread = it.int("unread"),
                theirLastRead = it.long("their_last_read")
            )
        }

    fun setChatRead(chatId: String) {
        db.update("chats", ContentValues().apply { put("unread", 0) }, "chat_id = ?", arrayOf(chatId))
    }

    fun setTheirLastRead(chatId: String, time: Long) {
        db.update("chats", ContentValues().apply { put("their_last_read", time) }, "chat_id = ?", arrayOf(chatId))
    }

    // Conversations with unread messages (the Chats badge)
    fun unreadChats(): Int =
        db.rawQuery("SELECT COUNT(*) FROM chats WHERE unread > 0", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /*
      Saves messages from the server. A message changed on this phone that hasn't synced yet (pending) keeps
      the phone's version, unless force is set (the server has just confirmed that very change).
     */
    fun saveMessages(messages: List<JSONObject>, force: Boolean = false) {
        if (messages.isEmpty()) return
        db.beginTransaction()
        try {
            val waiting = if (force) emptySet() else
                db.query("messages", arrayOf("id"), "pending = 1", null, null, null, null).mapRows { it.str("id")!! }.toSet()
            for (message in messages) {
                if (message.optString("id") in waiting) continue
                saveMessage(message, pending = false)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveMessage(message: JSONObject, pending: Boolean) {
        val values = ContentValues().apply {
            put("id", message.getString("id"))
            put("chat_id", message.getString("chat_id"))
            put("sender_id", message.getString("sender_id"))
            put("type", message.optString("type", ChatStore.TYPE_TEXT))
            put("text", message.optString("text"))
            put("media", message.stringOrNull("media"))
            put("thumb", message.stringOrNull("thumb"))
            put("media_name", message.stringOrNull("media_name"))
            val size = message.optLong("media_size", -1L)
            if (size < 0) putNull("media_size") else put("media_size", size)
            put("post_id", message.stringOrNull("post_id"))
            put("post", message.optJSONObject("post")?.toString())
            put("reply_to", message.stringOrNull("reply_to"))
            put("hearts", (message.optJSONArray("hearts") ?: JSONArray()).toString())
            put("edited", if (message.optBoolean("edited")) 1 else 0)
            put("deleted", if (message.optBoolean("deleted")) 1 else 0)
            put("created_at", message.optLong("created_at", System.currentTimeMillis()))
            put("updated_at", message.optLong("updated_at"))
            put("pending", if (pending) 1 else 0)
            put("failed", 0)
        }
        db.insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun messages(chatId: String, limit: Int = 300): List<Message> =
        db.query("messages", null, "chat_id = ?", arrayOf(chatId), null, null, "created_at DESC", limit.toString())
            .mapRows { messageFrom(it) }.reversed()

    fun message(id: String): Message? =
        db.query("messages", null, "id = ?", arrayOf(id), null, null, null).mapRows { messageFrom(it) }.firstOrNull()

    private fun messageFrom(c: Cursor) = Message(
        id = c.str("id")!!,
        chatId = c.str("chat_id")!!,
        senderUid = c.str("sender_id")!!,
        type = c.str("type") ?: ChatStore.TYPE_TEXT,
        text = c.str("text") ?: "",
        media = c.str("media"),
        thumb = c.str("thumb"),
        mediaName = c.str("media_name"),
        mediaSize = c.getColumnIndexOrThrow("media_size").let { if (c.isNull(it)) null else c.getLong(it) },
        postId = c.str("post_id"),
        post = c.str("post")?.let { runCatching { JSONObject(it) }.getOrNull() },
        replyTo = c.str("reply_to"),
        hearts = JSONArray(c.str("hearts") ?: "[]").strings().toSet(),
        edited = c.int("edited") == 1,
        deleted = c.int("deleted") == 1,
        timestamp = c.long("created_at"),
        updatedAt = c.long("updated_at"),
        pending = c.int("pending") == 1,
        failed = c.int("failed") == 1
    )

    // Newest server change time in a chat: the next "what changed since" question starts there
    fun lastMessageUpdate(chatId: String): Long =
        db.rawQuery("SELECT MAX(updated_at) FROM messages WHERE chat_id = ? AND pending = 0", arrayOf(chatId))
            .use { if (it.moveToFirst()) it.getLong(0) else 0L }

    // An edit / delete / heart made on this phone, shown at once and marked pending
    fun changeMessage(id: String, text: String? = null, edited: Boolean? = null, deleted: Boolean? = null, hearts: Set<String>? = null) {
        val values = ContentValues().apply {
            text?.let { put("text", it) }
            edited?.let { put("edited", if (it) 1 else 0) }
            deleted?.let {
                put("deleted", if (it) 1 else 0)
                if (it) {
                    putNull("media")
                    putNull("thumb")
                    putNull("post")
                }
            }
            hearts?.let { put("hearts", it.toList().toJsonArray().toString()) }
            put("pending", 1)
        }
        db.update("messages", values, "id = ?", arrayOf(id))
    }

    fun markMessageFailed(id: String) {
        db.update("messages", ContentValues().apply { put("pending", 0); put("failed", 1) }, "id = ?", arrayOf(id))
    }

    fun setMessagePending(id: String, pending: Boolean) {
        db.update("messages", ContentValues().apply { put("pending", if (pending) 1 else 0) }, "id = ?", arrayOf(id))
    }

    // ---------------------------------------------------------------- marketplace

    // The server's newest listings replace the saved ones; listings put up offline stay until they're uploaded
    fun replaceListings(listings: List<JSONObject>) {
        db.beginTransaction()
        try {
            val waiting = db.query("listings", arrayOf("id"), "pending = 1 OR failed = 1", null, null, null, null)
                .mapRows { it.str("id")!! }.toSet()
            db.delete("listings", "pending = 0 AND failed = 0", null)
            for (listing in listings) if (listing.optString("id") !in waiting) saveListing(listing)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveListing(listing: JSONObject, pending: Boolean = false) {
        val values = ContentValues().apply {
            put("id", listing.getString("id"))
            put("seller_id", listing.getString("seller_id"))
            put("title", listing.optString("title"))
            put("price", listing.optLong("price"))
            put("area", listing.optString("area"))
            put("image", listing.stringOrNull("image"))
            put("created_at", listing.optLong("created_at", System.currentTimeMillis()))
            put("pending", if (pending) 1 else 0)
            put("failed", 0)
        }
        db.insertWithOnConflict("listings", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // Newest first
    fun listings(): List<Listing> =
        db.query("listings", null, null, null, null, null, "created_at DESC").mapRows { c ->
            Listing(
                id = c.str("id")!!,
                sellerUid = c.str("seller_id")!!,
                title = c.str("title") ?: "",
                price = c.long("price"),
                area = c.str("area") ?: "",
                image = c.str("image"),
                createdAt = c.long("created_at"),
                pending = c.int("pending") == 1,
                failed = c.int("failed") == 1
            )
        }

    fun markListingFailed(id: String) {
        db.update("listings", ContentValues().apply { put("pending", 0); put("failed", 1) }, "id = ?", arrayOf(id))
    }

    fun deleteListing(id: String) {
        db.delete("listings", "id = ?", arrayOf(id))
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
