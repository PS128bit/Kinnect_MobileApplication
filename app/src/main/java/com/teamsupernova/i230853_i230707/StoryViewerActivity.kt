package com.teamsupernova.i230853_i230707

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 11 · Story viewer
  A friend's stories from the last 24 hours, one after another with progress bars.
  Tap the right side for the next story, the left side for the previous one; a message goes to your chat with them.
  Opened from a story card on Home.
 */
class StoryViewerActivity : AppCompatActivity() {

    companion object {
        // Whose stories to show
        const val EXTRA_UID = "extra_uid"
    }

    private lateinit var me: String
    private lateinit var owner: String
    private lateinit var player: StoryPlayer
    private lateinit var etMessage: EditText

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark screen: ask for light (white) status and navigation bar icons
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_story_viewer)

        // Pad for the system bars and the keyboard (when typing a message)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val user = FirebaseAuth.getInstance().currentUser
        val uid = intent.getStringExtra(EXTRA_UID)
        if (user == null || uid == null) {
            finish()
            return
        }
        me = user.uid
        owner = uid

        // Close (X) returns to Home
        findViewById<ImageView>(R.id.iv_story_close).setOnClickListener { finish() }
        findViewById<View>(R.id.iv_story_more).setOnClickListener {
            Toast.makeText(this, R.string.create_option_unavailable, Toast.LENGTH_SHORT).show()
        }

        player = StoryPlayer(
            findViewById(R.id.iv_story_photo), findViewById(R.id.vv_story_video), findViewById(R.id.ll_story_progress),
            onShow = { story, _ -> showDetails(story) },
            onEnd = { finish() }
        )

        // Tap the left third for the previous story, anywhere else for the next one
        findViewById<View>(R.id.rl_story_card).setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                if (event.x < v.width / 3f) player.previous() else player.next()
            }
            true
        }

        // Quick reactions
        val reactions = mapOf(
            R.id.iv_story_like to Reactions.LIKE, R.id.iv_story_love to Reactions.LOVE, R.id.iv_story_haha to Reactions.HAHA
        )
        for ((id, type) in reactions) {
            findViewById<View>(id).setOnClickListener { button -> react(button, type) }
        }

        // Typing a message pauses the story; Send replies
        etMessage = findViewById(R.id.et_story_message)
        etMessage.setOnFocusChangeListener { _, focused -> if (focused) player.pause() else player.resume() }
        etMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendMessage()
                true
            } else false
        }

        showOwner()
        loadStories()
    }

    // Their name and picture in the header
    private fun showOwner() {
        val tvAvatar = findViewById<TextView>(R.id.tv_story_avatar)
        tvAvatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(owner)))
        Session.usersRef().child(owner).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                findViewById<TextView>(R.id.tv_story_name).text = name
                tvAvatar.text = Session.initialsOf(name)
                ImageUtils.showPhoto(findViewById(R.id.iv_story_avatar), snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // Their stories from the last 24 hours that you're allowed to see, oldest first
    private fun loadStories() {
        StoryStore.ref(owner).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val stories = snapshot.children.mapNotNull { Story.from(it, owner) }
                    .filter { it.isActive && it.visibleTo(me) }
                    .sortedBy { it.createdAt }
                if (stories.isEmpty()) {
                    Toast.makeText(this@StoryViewerActivity, R.string.story_gone, Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    player.play(stories, 0)
                }
            }

            override fun onCancelled(error: DatabaseError) = finish()
        })
    }

    // Time and label of the story now showing; it counts as seen
    private fun showDetails(story: Story) {
        findViewById<TextView>(R.id.tv_story_time).text =
            getString(R.string.post_time_format, TimeAgo.short(this, story.createdAt))
        val caption = findViewById<TextView>(R.id.tv_story_caption)
        caption.text = story.label
        caption.visibility = if (story.label.isEmpty()) View.GONE else View.VISIBLE
        StoryStore.markSeen(story, me)
    }

    // Saves the reaction; the face pops so you can see it was sent
    private fun react(button: View, type: String) {
        val story = player.current ?: return
        StoryStore.react(story, me, type)
        button.animate().scaleX(1.4f).scaleY(1.4f).setDuration(120).withEndAction {
            button.animate().scaleX(1f).scaleY(1f).setDuration(120)
        }
        Toast.makeText(this, R.string.story_reaction_sent, Toast.LENGTH_SHORT).show()
    }

    // The reply goes to your chat with them
    private fun sendMessage() {
        val text = etMessage.text.toString().trim()
        if (text.isEmpty()) return
        ChatStore.send(me, owner, ChatStore.TYPE_TEXT, getString(R.string.story_reply_text, text))
        etMessage.text.clear()
        etMessage.clearFocus()
        WindowCompat.getInsetsController(window, etMessage).hide(WindowInsetsCompat.Type.ime())
        Toast.makeText(this, R.string.story_reply_sent, Toast.LENGTH_SHORT).show()
    }

    override fun onPause() {
        super.onPause()
        if (::player.isInitialized) player.pause()
    }

    override fun onResume() {
        super.onResume()
        if (::player.isInitialized && !etMessage.hasFocus()) player.resume()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::player.isInitialized) player.release()
    }
}
