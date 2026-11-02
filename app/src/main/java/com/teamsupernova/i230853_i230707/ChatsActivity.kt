package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 20 · Chats
  Your real conversations, newest first, with the last message, time, unread dot and green online dot.
  Friends who are online right now are in the row at the top. Opened from the Chats button on any tab.
 */
class ChatsActivity : AppCompatActivity() {

    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker

    private var allChats = listOf<ChatListAdapter.Row>()
    private val rows = mutableListOf<ChatListAdapter.Row>()
    private lateinit var adapter: ChatListAdapter
    private val people = mutableMapOf<String, Person>()
    private var search = ""

    // Live online flags: users/{uid}/online for everyone shown
    private val online = mutableMapOf<String, Boolean>()
    private val onlineListeners = mutableMapOf<String, ValueEventListener>()

    private lateinit var chatsRef: DatabaseReference
    private var chatsListener: ValueEventListener? = null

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

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = user.uid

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
            isOnline = { uid -> online[uid] == true },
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
        tracker = Friends.Tracker(me) { watchOnline(tracker.friends) }
        tracker.start()

        // Your conversations, live
        chatsRef = ChatStore.userChats(me)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                allChats = snapshot.children.mapNotNull { chat ->
                    val other = chat.child("otherUid").getValue(String::class.java) ?: return@mapNotNull null
                    ChatListAdapter.Row(
                        chatId = chat.key ?: return@mapNotNull null,
                        otherUid = other,
                        lastMessage = chat.child("lastMessage").getValue(String::class.java) ?: "",
                        lastType = chat.child("lastType").getValue(String::class.java) ?: ChatStore.TYPE_TEXT,
                        lastSender = chat.child("lastSender").getValue(String::class.java) ?: "",
                        lastTime = chat.child("lastTime").getValue(Long::class.java) ?: 0L,
                        unread = chat.child("unread").getValue(Int::class.java) ?: 0
                    )
                }.sortedByDescending { it.lastTime }
                watchOnline(allChats.map { it.otherUid })
                loadPeople(allChats.map { it.otherUid }) { showChats() }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        chatsRef.addValueEventListener(listener)
        chatsListener = listener
    }

    private fun showChats() {
        rows.clear()
        rows.addAll(allChats.filter { search.isEmpty() || (people[it.otherUid]?.name ?: "").lowercase().contains(search) })
        adapter.notifyDataSetChanged()
        findViewById<View>(R.id.tv_chats_empty).visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    // Starts a live online listener for anyone not watched yet
    private fun watchOnline(uids: Collection<String>) {
        for (uid in uids) {
            if (uid in onlineListeners) continue
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    online[uid] = snapshot.getValue(Boolean::class.java) == true
                    adapter.notifyDataSetChanged()
                    showOnlineFriends()
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            Session.usersRef().child(uid).child("online").addValueEventListener(listener)
            onlineListeners[uid] = listener
        }
        showOnlineFriends()
    }

    // "Your note" stays first; after it, friends who are online now
    private fun showOnlineFriends() {
        val ids = tracker.friends.filter { online[it] == true }
        loadPeople(ids) {
            val row = findViewById<LinearLayout>(R.id.ll_chats_notes)
            while (row.childCount > 1) row.removeViewAt(1)
            for (uid in ids) {
                val note = layoutInflater.inflate(R.layout.item_chat_note, row, false)
                val name = people[uid]?.name ?: ""
                note.findViewById<TextView>(R.id.tv_note_name).text = name.substringBefore(" ")
                val avatar = note.findViewById<TextView>(R.id.tv_note_avatar)
                avatar.text = Session.initialsOf(name)
                avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
                ImageUtils.showPhoto(note.findViewById<ImageView>(R.id.iv_note_avatar), people[uid]?.photo)
                note.setOnClickListener { openChat(uid) }
                row.addView(note)
            }
        }
    }

    private fun openChat(uid: String) {
        val intent = Intent(this, ChatActivity::class.java)
        intent.putExtra(ChatActivity.EXTRA_UID, uid)
        startActivity(intent)
    }

    // Loads any people not loaded yet, then runs done()
    private fun loadPeople(ids: Collection<String>, done: () -> Unit) {
        val missing = ids.filter { it !in people }.distinct()
        if (missing.isEmpty()) {
            done()
            return
        }
        var waiting = missing.size
        for (id in missing) {
            Session.usersRef().child(id).addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (snapshot.exists()) Person.from(snapshot)?.let { people[id] = it }
                    if (--waiting == 0) done()
                }

                override fun onCancelled(error: DatabaseError) {
                    if (--waiting == 0) done()
                }
            })
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!::me.isInitialized) return
        chatsListener?.let { chatsRef.removeEventListener(it) }
        for ((uid, listener) in onlineListeners) Session.usersRef().child(uid).child("online").removeEventListener(listener)
        tracker.stop()
    }
}
