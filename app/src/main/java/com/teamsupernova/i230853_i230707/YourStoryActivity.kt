package com.teamsupernova.i230853_i230707

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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

/*
  SCREEN 12 · Your story
  Your stories from the last 24 hours with who saw each one and the hearts from their reactions.
  Opened after sharing from the Story editor, or from your card on Home.
  Stories come from the phone (a story still uploading shows too); viewers and hearts are refreshed every few seconds.
 */
class YourStoryActivity : AppCompatActivity() {

    companion object {
        // true = start at the story you just shared
        const val EXTRA_SHOW_NEWEST = "extra_show_newest"
        private const val REFRESH_MS = 10_000L
    }

    private lateinit var me: String
    private lateinit var player: StoryPlayer
    private var started = false

    // Viewers of the story on screen, newest first
    private var viewers = listOf<String>()
    private val handler = Handler(Looper.getMainLooper())
    private val refresher = object : Runnable {
        override fun run() {
            StoryStore.refresh()
            handler.postDelayed(this, REFRESH_MS)
        }
    }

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

        me = Account.userId ?: run {
            finish()
            return
        }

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
        showStories()
        Changes.listen(this, Changes.STORIES) { showStories() }
    }

    private fun showMe() {
        val tvAvatar = findViewById<TextView>(R.id.tv_your_story_avatar)
        tvAvatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(me)))
        val person = LocalDb.user(me) ?: return
        tvAvatar.text = Session.initialsOf(person.name)
        Media.showAvatar(findViewById(R.id.iv_your_story_avatar), person.photo)
    }

    // Your active stories (a deleted one disappears straight away)
    private fun showStories() {
        val stories = StoryStore.stories().filter { it.uid == me && it.isActive }
        if (stories.isEmpty()) {
            finish()
            return
        }
        // Same stories: only the viewers / hearts of the one on screen may have changed
        if (stories.map { it.id } == player.stories.map { it.id }) {
            stories.getOrNull(player.index)?.let { showSeenBy(it) }
            return
        }
        val start = when {
            !started && intent.getBooleanExtra(EXTRA_SHOW_NEWEST, false) -> stories.size - 1
            !started -> 0
            else -> player.index.coerceAtMost(stories.size - 1)
        }
        started = true
        player.play(stories, start)
    }

    // "2h · Close friends", the label, and this story's viewers and hearts
    private fun showDetails(story: Story) {
        val audience = getString(if (story.audience == StoryStore.AUDIENCE_CLOSE) R.string.editor_close_friends else R.string.editor_your_story)
        findViewById<TextView>(R.id.tv_your_story_meta).text =
            getString(R.string.your_story_meta_format, TimeAgo.short(this, story.createdAt), audience)
        val sticker = findViewById<TextView>(R.id.tv_your_story_sticker)
        sticker.text = story.label
        sticker.visibility = if (story.label.isEmpty()) View.GONE else View.VISIBLE
        // The player keeps the list it started with; the phone may have newer viewers
        showSeenBy(StoryStore.stories().firstOrNull { it.id == story.id } ?: story)
    }

    private fun showSeenBy(story: Story) {
        // Seen by: count, and up to three circles of the latest viewers
        viewers = story.viewers
        findViewById<TextView>(R.id.tv_seen_by).text =
            resources.getQuantityString(R.plurals.your_story_seen_count, viewers.size, viewers.size)
        val people = LocalDb.users(viewers)
        val circles = listOf<TextView>(findViewById(R.id.tv_seen_1), findViewById(R.id.tv_seen_2), findViewById(R.id.tv_seen_3))
        for ((i, circle) in circles.withIndex()) {
            val uid = viewers.getOrNull(i)
            if (uid == null) {
                circle.visibility = View.GONE
                continue
            }
            circle.visibility = View.VISIBLE
            circle.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
            circle.text = Session.initialsOf(people[uid]?.name ?: "")
        }

        // One heart per reaction, up to five, filled in from the bottom (newest)
        val count = story.reactionCount.coerceAtMost(5)
        val hearts = intArrayOf(R.id.iv_heart_1, R.id.iv_heart_2, R.id.iv_heart_3, R.id.iv_heart_4, R.id.iv_heart_5)
        for ((i, id) in hearts.withIndex()) {
            findViewById<View>(id).visibility = if (i >= 5 - count) View.VISIBLE else View.GONE
        }
    }

    // "Seen by": everyone who watched this story
    private fun showViewers() {
        if (viewers.isEmpty()) {
            Toast.makeText(this, R.string.your_story_no_viewers, Toast.LENGTH_SHORT).show()
            return
        }
        player.pause()
        val people = LocalDb.users(viewers)
        val list = viewers.map { people[it]?.name ?: "" }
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
            .setPositiveButton(R.string.delete) { _, _ -> StoryStore.delete(this, story) }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { player.resume() }
            .show()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresher)
        if (::player.isInitialized) player.pause()
    }

    override fun onResume() {
        super.onResume()
        if (!::player.isInitialized) return
        player.resume()
        handler.removeCallbacks(refresher)
        handler.post(refresher)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(refresher)
        if (::player.isInitialized) player.release()
    }
}
