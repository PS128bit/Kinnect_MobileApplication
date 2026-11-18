package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/*
  SCREEN 20 · Chats
  Your real conversations, newest first, with the last message, time, unread dot and green online dot.
  Friends who are online right now are in the row at the top. Opened from the Chats button on any tab.
  The list is read from SQLite (works offline) and refreshed from the server every 5 seconds while open.
 */
class ChatsActivity : AppCompatActivity() {

    companion object {
        private const val REFRESH_MS = 5_000L
        // Friends' online dots are refreshed every third time
        private const val FRIENDS_EVERY = 3
    }

    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker

    private var allChats = listOf<ChatListAdapter.Row>()
    private val rows = mutableListOf<ChatListAdapter.Row>()
    private lateinit var adapter: ChatListAdapter
    private val people = mutableMapOf<String, Person>()
    private var search = ""

    private val handler = Handler(Looper.getMainLooper())
    private var ticks = 0
    private val periodicRefresh = object : Runnable {
        override fun run() {
            ChatStore.refreshChats(tag = this@ChatsActivity)
            if (ticks++ % FRIENDS_EVERY == 0) Friends.refresh(force = true)
            handler.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_chats)
        // ime() too, so the screen moves up above the keyboard when searching
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val myId = Account.userId
        if (myId == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = myId

        // Back arrow: return to the tab we came from
        findViewById<View>(R.id.iv_chats_back).setOnClickListener { finish() }

        // New message: choose a friend
        findViewById<View>(R.id.iv_chats_new).setOnClickListener {
            ChatStore.pickFriend(this, R.string.chats_new_message) { uid, _ -> openChat(uid) }
        }
        findViewById<View>(R.id.ll_note_yours).setOnClickListener {
            Toast.makeText(this, R.string.create_option_unavailable, Toast.LENGTH_SHORT).show()
        }

        // Bottom tabs: People = your friends, Stories = the story camera
        findViewById<View>(R.id.ll_chats_tab_people).setOnClickListener {
            startActivity(Intent(this, FriendsActivity::class.java))
        }
        findViewById<View>(R.id.ll_chats_tab_stories).setOnClickListener {
            startActivity(Intent(this, CameraActivity::class.java))
        }

        adapter = ChatListAdapter(
            rows, me,
            personOf = { uid -> people[uid] },
            isOnline = { uid -> people[uid]?.online == true },
            onOpen = { uid -> openChat(uid) }
        )
        val list = findViewById<RecyclerView>(R.id.rv_chats)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        // Search: filters the conversations by name as you type
        findViewById<EditText>(R.id.et_chats_search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                search = s.toString().trim().lowercase()
                showChats()
            }
        })

        // Friends: for the "online now" row
        tracker = Friends.Tracker(me) { showOnlineFriends() }
        tracker.start()

        // Saved conversations at once, then whenever they change
        showSaved()
        Changes.listen(this, Changes.CHATS, Changes.FRIENDS) { showSaved() }
    }

    private fun showSaved() {
        allChats = LocalDb.chats()
        people.putAll(LocalDb.users(allChats.map { it.otherUid } + tracker.friends))
        showChats()
        showOnlineFriends()
    }

    private fun showChats() {
        rows.clear()
        rows.addAll(allChats.filter { search.isEmpty() || (people[it.otherUid]?.name ?: "").lowercase().contains(search) })
        adapter.notifyDataSetChanged()
        findViewById<View>(R.id.tv_chats_empty).visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    // "Your note" stays first; after it, friends who are online now
    private fun showOnlineFriends() {
        people.putAll(LocalDb.users(tracker.friends))
        val ids = tracker.friends.filter { people[it]?.online == true }
        val row = findViewById<LinearLayout>(R.id.ll_chats_notes)
        while (row.childCount > 1) row.removeViewAt(1)
        for (uid in ids) {
            val note = layoutInflater.inflate(R.layout.item_chat_note, row, false)
            val name = people[uid]?.name ?: ""
            note.findViewById<TextView>(R.id.tv_note_name).text = name.substringBefore(" ")
            val avatar = note.findViewById<TextView>(R.id.tv_note_avatar)
            avatar.text = Session.initialsOf(name)
            avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
            Media.showAvatar(note.findViewById<ImageView>(R.id.iv_note_avatar), people[uid]?.photo)
            note.setOnClickListener { openChat(uid) }
            row.addView(note)
        }
    }

    private fun openChat(uid: String) {
        val intent = Intent(this, ChatActivity::class.java)
        intent.putExtra(ChatActivity.EXTRA_UID, uid)
        startActivity(intent)
    }

    override fun onResume() {
        super.onResume()
        if (!::me.isInitialized) return
        handler.removeCallbacks(periodicRefresh)
        handler.post(periodicRefresh)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(periodicRefresh)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(periodicRefresh)
        Api.cancel(this)
        if (::tracker.isInitialized) tracker.stop()
    }
}
