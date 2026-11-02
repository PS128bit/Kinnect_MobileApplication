package com.teamsupernova.i230853_i230707

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 12 · Your story
  Your stories from the last 24 hours with who saw each one and the hearts from their reactions.
  Opened after sharing from the Story editor, or from your card on Home.
 */
class YourStoryActivity : AppCompatActivity() {

    companion object {
        // true = start at the story you just shared
        const val EXTRA_SHOW_NEWEST = "extra_show_newest"
    }

    private lateinit var me: String
    private lateinit var player: StoryPlayer
    private var started = false

    private var storiesListener: ValueEventListener? = null
    // Viewers + reactions of the story on screen (they change with it)
    private var viewsRef: DatabaseReference? = null
    private var viewsListener: ValueEventListener? = null
    private var reactionsRef: DatabaseReference? = null
    private var reactionsListener: ValueEventListener? = null
    private var viewers = listOf<String>()
    private val names = mutableMapOf<String, String>()

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark screen, so the status bar and navigation bar icons are white
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_your_story)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            finish()
            return
        }
        me = user.uid

        // X: close. Camera and editor already closed themselves, so this returns to where the story was started.
        findViewById<View>(R.id.iv_your_story_close).setOnClickListener { finish() }

        player = StoryPlayer(
            findViewById(R.id.iv_your_story_photo), findViewById(R.id.vv_your_story_video),
            findViewById(R.id.ll_your_story_progress),
            onShow = { story, _ -> showDetails(story) },
            onEnd = { finish() }
        )
        findViewById<View>(R.id.rl_your_story_view).setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                if (event.x < v.width / 3f) player.previous() else player.next()
            }
            true
        }

        // Actions
        findViewById<View>(R.id.ll_story_seen).setOnClickListener { showViewers() }
        findViewById<View>(R.id.ll_story_create).setOnClickListener {
            startActivity(Intent(this, CameraActivity::class.java))
            finish()
        }
        for (id in intArrayOf(R.id.ll_story_highlight, R.id.ll_story_send)) {
            findViewById<View>(id).setOnClickListener {
                Toast.makeText(this, R.string.create_option_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.ll_story_more).setOnClickListener { confirmDelete() }

        showMe()
        listenToStories()
    }

    private fun showMe() {
        val tvAvatar = findViewById<TextView>(R.id.tv_your_story_avatar)
        tvAvatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(me)))
        Session.usersRef().child(me).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                tvAvatar.text = Session.initialsOf(Session.displayName(snapshot))
                ImageUtils.showPhoto(findViewById(R.id.iv_your_story_avatar), snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // Your active stories, live (a deleted story disappears straight away)
    private fun listenToStories() {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val stories = snapshot.children.mapNotNull { Story.from(it, me) }
                    .filter { it.isActive }
                    .sortedBy { it.createdAt }
                if (stories.isEmpty()) {
                    finish()
                    return
                }
                // Only restart the player when the list itself changed
                if (stories.map { it.id } == player.stories.map { it.id }) return
                val start = when {
                    !started && intent.getBooleanExtra(EXTRA_SHOW_NEWEST, false) -> stories.size - 1
                    !started -> 0
                    else -> player.index.coerceAtMost(stories.size - 1)
                }
                started = true
                player.play(stories, start)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        StoryStore.ref(me).addValueEventListener(listener)
        storiesListener = listener
    }

    // "2h · Close friends", the label, and this story's viewers and hearts
    private fun showDetails(story: Story) {
        val audience = getString(if (story.audience == StoryStore.AUDIENCE_CLOSE) R.string.editor_close_friends else R.string.editor_your_story)
        findViewById<TextView>(R.id.tv_your_story_meta).text =
            getString(R.string.your_story_meta_format, TimeAgo.short(this, story.createdAt), audience)
        val sticker = findViewById<TextView>(R.id.tv_your_story_sticker)
        sticker.text = story.label
        sticker.visibility = if (story.label.isEmpty()) View.GONE else View.VISIBLE
        listenToViewers(story)
    }

    private fun listenToViewers(story: Story) {
        stopViewerListeners()
        val db = FirebaseDatabase.getInstance().reference

        // Seen by: count, and up to three circles of the latest viewers
        val views = db.child("storyViews").child(me).child(story.id)
        val onViews = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                viewers = snapshot.children.sortedByDescending { it.getValue(Long::class.java) ?: 0L }.mapNotNull { it.key }
                findViewById<TextView>(R.id.tv_seen_by).text =
                    resources.getQuantityString(R.plurals.your_story_seen_count, viewers.size, viewers.size)
                showViewerCircles()
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        views.addValueEventListener(onViews)
        viewsRef = views
        viewsListener = onViews

        // One heart per reaction, up to five, filled in from the bottom (newest)
        val reactions = db.child("storyReactions").child(me).child(story.id)
        val onReactions = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val count = snapshot.childrenCount.toInt().coerceAtMost(5)
                val hearts = intArrayOf(R.id.iv_heart_1, R.id.iv_heart_2, R.id.iv_heart_3, R.id.iv_heart_4, R.id.iv_heart_5)
                for ((i, id) in hearts.withIndex()) {
                    findViewById<View>(id).visibility = if (i >= 5 - count) View.VISIBLE else View.GONE
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        reactions.addValueEventListener(onReactions)
        reactionsRef = reactions
        reactionsListener = onReactions
    }

    private fun showViewerCircles() {
        val circles = listOf<TextView>(findViewById(R.id.tv_seen_1), findViewById(R.id.tv_seen_2), findViewById(R.id.tv_seen_3))
        for ((i, circle) in circles.withIndex()) {
            val uid = viewers.getOrNull(i)
            if (uid == null) {
                circle.visibility = View.GONE
                continue
            }
            circle.visibility = View.VISIBLE
            circle.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
            loadName(uid) { name -> circle.text = Session.initialsOf(name) }
        }
    }

    private fun loadName(uid: String, done: (String) -> Unit) {
        names[uid]?.let { return done(it) }
        Session.usersRef().child(uid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                names[uid] = name
                done(name)
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // "Seen by": everyone who watched this story
    private fun showViewers() {
        if (viewers.isEmpty()) {
            Toast.makeText(this, R.string.your_story_no_viewers, Toast.LENGTH_SHORT).show()
            return
        }
        player.pause()
        val list = viewers.map { names[it] ?: "" }
        AlertDialog.Builder(this)
            .setTitle(R.string.your_story_viewers_title)
            .setItems(list.toTypedArray(), null)
            .setOnDismissListener { player.resume() }
            .show()
    }

    // More: delete the story on screen
    private fun confirmDelete() {
        val story = player.current ?: return
        player.pause()
        AlertDialog.Builder(this)
            .setTitle(R.string.your_story_delete_title)
            .setPositiveButton(R.string.delete) { _, _ -> StoryStore.delete(story) }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { player.resume() }
            .show()
    }

    private fun stopViewerListeners() {
        viewsListener?.let { viewsRef?.removeEventListener(it) }
        reactionsListener?.let { reactionsRef?.removeEventListener(it) }
    }

    override fun onPause() {
        super.onPause()
        if (::player.isInitialized) player.pause()
    }

    override fun onResume() {
        super.onResume()
        if (::player.isInitialized) player.resume()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!::me.isInitialized) return
        storiesListener?.let { StoryStore.ref(me).removeEventListener(it) }
        stopViewerListeners()
        player.release()
    }
}
