package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 18 · Notifications
  Live notifications (New / Earlier) from notifications/{uid}. Friend requests can be confirmed or deleted here.
 */
class NotificationsActivity : AppCompatActivity() {

    companion object {
        private const val PAGE_SIZE = 30
    }

    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker

    private val rows = mutableListOf<NotificationAdapter.Row>()
    private lateinit var adapter: NotificationAdapter
    private lateinit var tvEmpty: TextView
    private lateinit var btnSeePrevious: Button

    private val people = mutableMapOf<String, Person>()

    // Unread when the user opened this screen: they stay under "New" until the user leaves and comes back
    private val newIds = mutableSetOf<String>()
    private var latestNotices = listOf<Notice>()
    private var isOnScreen = false

    // How many of the latest notifications to show; "See previous" adds another page
    private var limit = PAGE_SIZE
    private var query: Query? = null
    private var listener: ValueEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_notifications)

        // Pad the layout so content never sits under the status or navigation bar
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = user.uid

        // Top tab bar
        TabBar.setup(this, NotificationsActivity::class.java)

        tvEmpty = findViewById(R.id.tv_notif_empty)
        btnSeePrevious = findViewById(R.id.btn_see_previous)

        adapter = NotificationAdapter(
            rows,
            isPendingRequest = { uid -> uid in tracker.received },
            onOpen = { notice -> openNotice(notice) },
            onConfirm = { notice -> Friends.accept(me, notice.fromUid) },
            onDelete = { notice -> Friends.decline(me, notice.fromUid) },
            onMore = { notice -> confirmRemove(notice) }
        )
        val list = findViewById<RecyclerView>(R.id.rv_notifications)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        // Confirm / Delete buttons disappear as soon as the request is answered (here or anywhere else)
        tracker = Friends.Tracker(me) { adapter.notifyDataSetChanged() }
        tracker.start()

        btnSeePrevious.setOnClickListener {
            limit += PAGE_SIZE
            listen()
        }

        listen()
    }

    // The newest notifications: push ids sort by time, so orderByKey + limitToLast = the latest ones
    private fun listen() {
        stopListening()
        val latest = NotificationStore.ref(me).orderByKey().limitToLast(limit)
        val newListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) = onNotifications(snapshot)
            override fun onCancelled(error: DatabaseError) {}
        }
        latest.addValueEventListener(newListener)
        query = latest
        listener = newListener
    }

    private fun stopListening() {
        val oldListener = listener ?: return
        query?.removeEventListener(oldListener)
        listener = null
    }

    private fun onNotifications(snapshot: DataSnapshot) {
        latestNotices = snapshot.children.mapNotNull { Notice.from(it) }.reversed()

        // Unread ones go under "New". They're marked read only while the user is looking at this tab.
        val unread = latestNotices.filter { !it.read }
        newIds.addAll(unread.map { it.id })
        if (isOnScreen) markRead(unread)

        btnSeePrevious.visibility = if (snapshot.childrenCount >= limit) View.VISIBLE else View.GONE
        val notices = latestNotices
        loadPeople(notices.map { it.fromUid }) { showRows(notices) }
    }

    // read = true clears the bell badge on every tab
    private fun markRead(notices: List<Notice>) {
        if (notices.isEmpty()) return
        NotificationStore.ref(me).updateChildren(notices.associate { "${it.id}/read" to true })
    }

    // Each time the tab is opened: what arrived since last time becomes "New", the rest moves to "Earlier"
    override fun onResume() {
        super.onResume()
        isOnScreen = true
        if (!::me.isInitialized) return
        val unread = latestNotices.filter { !it.read }
        newIds.clear()
        newIds.addAll(unread.map { it.id })
        markRead(unread)
        val notices = latestNotices
        if (notices.isNotEmpty()) loadPeople(notices.map { it.fromUid }) { showRows(notices) }
    }

    override fun onPause() {
        super.onPause()
        isOnScreen = false
    }

    private fun showRows(notices: List<Notice>) {
        rows.clear()
        val fresh = notices.filter { it.id in newIds }
        val earlier = notices.filter { it.id !in newIds }
        if (fresh.isNotEmpty()) {
            rows.add(NotificationAdapter.Row.Header(getString(R.string.notif_new)))
            fresh.forEach { rows.add(NotificationAdapter.Row.Item(it, people[it.fromUid], isNew = true)) }
        }
        if (earlier.isNotEmpty()) {
            rows.add(NotificationAdapter.Row.Header(getString(R.string.notif_earlier)))
            earlier.forEach { rows.add(NotificationAdapter.Row.Item(it, people[it.fromUid], isNew = false)) }
        }
        adapter.notifyDataSetChanged()
        tvEmpty.visibility = if (notices.isEmpty()) View.VISIBLE else View.GONE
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

    // "..." → remove this notification
    private fun confirmRemove(notice: Notice) {
        AlertDialog.Builder(this)
            .setTitle(R.string.notif_remove)
            .setPositiveButton(R.string.friend_remove) { _, _ ->
                NotificationStore.ref(me).child(notice.id).removeValue()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Notifications about a post open its comments; friend notifications open the person's profile
    private fun openNotice(notice: Notice) {
        val postTypes = listOf(
            NotificationStore.REACTION, NotificationStore.COMMENT,
            NotificationStore.REPLY, NotificationStore.COMMENT_LIKE
        )
        val postId = notice.refId
        if (postId != null && notice.type in postTypes) {
            val comments = Intent(this, CommentsActivity::class.java)
            comments.putExtra(Post.EXTRA_POST_ID, postId)
            startActivity(comments)
        } else {
            openProfile(notice.fromUid)
        }
    }

    private fun openProfile(uid: String) {
        val intent = Intent(this, OtherProfileActivity::class.java)
        intent.putExtra(OtherProfileActivity.EXTRA_UID, uid)
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopListening()
        if (::tracker.isInitialized) tracker.stop()
    }
}