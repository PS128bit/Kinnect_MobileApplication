package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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

/*
  SCREEN 18 · Notifications
  Notifications (New / Earlier) from notifications/list.php, saved in SQLite so they show offline.
  Friend requests can be confirmed or deleted here.
 */
class NotificationsActivity : AppCompatActivity() {

    companion object {
        private const val PAGE_SIZE = 30
        private const val POLL_MS = 10_000L
    }

    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker

    private val rows = mutableListOf<NotificationAdapter.Row>()
    private lateinit var adapter: NotificationAdapter
    private lateinit var tvEmpty: TextView
    private lateinit var btnSeePrevious: Button

    // Unread when the user opened this screen: they stay under "New" until the user leaves and comes back
    private val newIds = mutableSetOf<String>()
    private var latestNotices = listOf<Notice>()
    private var isOnScreen = false

    // How many of the latest notifications to show; "See previous" adds another page
    private var limit = PAGE_SIZE
    private var hasMore = false

    // New notifications show up while the tab is open (the server is asked again every few seconds)
    private val handler = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, POLL_MS)
        }
    }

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

        val myId = Account.userId
        if (myId == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = myId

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
            refresh()
        }

        // Saved notifications first; the list is redrawn whenever new ones are saved
        Changes.listen(this, Changes.NOTIFICATIONS) { onNotifications() }
        onNotifications()
    }

    private fun refresh() {
        NotificationStore.refresh(limit, tag = this) { more ->
            hasMore = more
            btnSeePrevious.visibility = if (hasMore) View.VISIBLE else View.GONE
        }
    }

    private fun onNotifications() {
        latestNotices = NotificationStore.all()

        // Unread ones go under "New". They're marked read only while the user is looking at this tab.
        val unread = latestNotices.filter { !it.read }
        newIds.addAll(unread.map { it.id })
        if (isOnScreen) NotificationStore.markRead(unread.map { it.id })
        showRows(latestNotices)
    }

    // Each time the tab is opened: what arrived since last time becomes "New", the rest moves to "Earlier"
    override fun onResume() {
        super.onResume()
        isOnScreen = true
        if (!::me.isInitialized) return
        val unread = latestNotices.filter { !it.read }
        newIds.clear()
        newIds.addAll(unread.map { it.id })
        NotificationStore.markRead(unread.map { it.id })
        showRows(latestNotices)
        handler.post(poll)
    }

    override fun onPause() {
        super.onPause()
        isOnScreen = false
        handler.removeCallbacks(poll)
    }

    private fun showRows(notices: List<Notice>) {
        val people = LocalDb.users(notices.map { it.fromUid })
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

    // "..." → remove this notification
    private fun confirmRemove(notice: Notice) {
        AlertDialog.Builder(this)
            .setTitle(R.string.notif_remove)
            .setPositiveButton(R.string.friend_remove) { _, _ -> NotificationStore.delete(notice.id) }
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
        handler.removeCallbacks(poll)
        Api.cancel(this)
        if (::tracker.isInitialized) tracker.stop()
    }
}