package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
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
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 10 · Story editor
  The photo / video from the Camera, an optional text label ("Aa"), then share to Your story (all friends)
  or Close friends. Long-press Close friends to change who is on the list.
 */
class StoryEditorActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_IS_VIDEO = "extra_is_video"
        private const val MAX_LABEL = 40
    }

    private lateinit var me: String
    private lateinit var media: Uri
    private var isVideo = false
    private var label = ""
    private var closeFriends = setOf<String>()
    private var sharing = false
    private lateinit var tvSticker: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark screen, so the status bar and navigation bar icons are white
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_story_editor)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val user = FirebaseAuth.getInstance().currentUser
        val uri = intent.getStringExtra(EXTRA_URI)
        if (user == null || uri == null) {
            finish()
            return
        }
        me = user.uid
        media = Uri.parse(uri)
        isVideo = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)

        // X: throw this story away and go back
        findViewById<View>(R.id.iv_editor_close).setOnClickListener { finish() }

        showMedia()

        // "Aa" (or tapping the label) writes the text label
        tvSticker = findViewById(R.id.tv_editor_sticker)
        findViewById<View>(R.id.tv_editor_text).setOnClickListener { editLabel() }
        tvSticker.setOnClickListener { editLabel() }

        // Tools the app doesn't have
        for (id in intArrayOf(R.id.iv_editor_tag, R.id.iv_editor_sticker, R.id.iv_editor_music, R.id.iv_editor_effects)) {
            findViewById<View>(id).setOnClickListener {
                Toast.makeText(this, R.string.create_option_unavailable, Toast.LENGTH_SHORT).show()
            }
        }

        // Your story / the arrow: all friends. Close friends: only the people on your list.
        findViewById<View>(R.id.ll_share_your_story).setOnClickListener { share(StoryStore.AUDIENCE_YOUR) }
        findViewById<View>(R.id.iv_editor_share).setOnClickListener { share(StoryStore.AUDIENCE_YOUR) }
        val closeFriendsButton = findViewById<View>(R.id.ll_share_close_friends)
        closeFriendsButton.setOnClickListener {
            if (closeFriends.isEmpty()) pickCloseFriends { share(StoryStore.AUDIENCE_CLOSE) } else share(StoryStore.AUDIENCE_CLOSE)
        }
        closeFriendsButton.setOnLongClickListener {
            pickCloseFriends {}
            true
        }

        // Your initials on the "Your story" button, and your close friends list
        Session.usersRef().child(me).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val avatar = findViewById<TextView>(R.id.tv_editor_avatar)
                avatar.text = Session.initialsOf(Session.displayName(snapshot))
                avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@StoryEditorActivity, Session.avatarColor(me)))
            }

            override fun onCancelled(error: DatabaseError) {}
        })
        StoryStore.closeFriendsRef(me).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                closeFriends = snapshot.children.mapNotNull { it.key }.toSet()
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // Photo: shown filling the box. Video: plays on a loop.
    private fun showMedia() {
        val photo = findViewById<ImageView>(R.id.iv_editor_photo)
        val video = findViewById<VideoView>(R.id.vv_editor_video)
        if (isVideo) {
            photo.visibility = View.GONE
            video.visibility = View.VISIBLE
            video.setVideoURI(media)
            video.setOnPreparedListener { player ->
                player.isLooping = true
                video.start()
            }
        } else {
            ImageUtils.thumbnail(this, media, 1080) { bitmap -> photo.setImageBitmap(bitmap) }
        }
    }

    private fun editLabel() {
        val input = EditText(this)
        input.setText(label)
        input.setSelection(label.length)
        input.filters = arrayOf(InputFilter.LengthFilter(MAX_LABEL))
        input.setHint(R.string.editor_label_hint)
        val pad = (20 * resources.displayMetrics.density).toInt()
        AlertDialog.Builder(this)
            .setTitle(R.string.editor_label_title)
            .setView(input.also { it.setPadding(pad, pad / 2, pad, pad / 2) })
            .setPositiveButton(R.string.editor_done) { _, _ ->
                label = input.text.toString().trim()
                tvSticker.text = label
                tvSticker.visibility = if (label.isEmpty()) View.GONE else View.VISIBLE
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Tick the friends who should see your Close friends stories
    private fun pickCloseFriends(then: () -> Unit) {
        FirebaseDatabase.getInstance().getReference("friends").child(me)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val ids = snapshot.children.mapNotNull { it.key }
                    if (ids.isEmpty()) {
                        Toast.makeText(this@StoryEditorActivity, R.string.editor_no_friends, Toast.LENGTH_SHORT).show()
                        return
                    }
                    loadNames(ids) { names -> showCloseFriendsDialog(ids, names, then) }
                }

                override fun onCancelled(error: DatabaseError) {}
            })
    }

    private fun loadNames(ids: List<String>, done: (List<String>) -> Unit) {
        val names = MutableList(ids.size) { "" }
        var waiting = ids.size
        ids.forEachIndexed { index, id ->
            Session.usersRef().child(id).addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    names[index] = Session.displayName(snapshot)
                    if (--waiting == 0) done(names)
                }

                override fun onCancelled(error: DatabaseError) {
                    if (--waiting == 0) done(names)
                }
            })
        }
    }

    private fun showCloseFriendsDialog(ids: List<String>, names: List<String>, then: () -> Unit) {
        val checked = BooleanArray(ids.size) { ids[it] in closeFriends }
        AlertDialog.Builder(this)
            .setTitle(R.string.editor_close_friends_title)
            .setMultiChoiceItems(names.toTypedArray(), checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(R.string.editor_done) { _, _ ->
                closeFriends = ids.filterIndexed { i, _ -> checked[i] }.toSet()
                StoryStore.closeFriendsRef(me).setValue(closeFriends.associateWith { true })
                if (closeFriends.isNotEmpty()) then()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Uploads the story, then shows it in Your story
    private fun share(audience: String) {
        if (sharing) return
        sharing = true
        findViewById<View>(R.id.ll_editor_share_bar).alpha = 0.5f
        Toast.makeText(this, R.string.story_sharing, Toast.LENGTH_SHORT).show()
        StoryStore.share(this, me, media, isVideo, label, audience, closeFriends) { error ->
            if (error == null) {
                val intent = Intent(this, YourStoryActivity::class.java)
                intent.putExtra(YourStoryActivity.EXTRA_SHOW_NEWEST, true)
                startActivity(intent)
                finish()
            } else {
                sharing = false
                findViewById<View>(R.id.ll_editor_share_bar).alpha = 1f
                Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            }
        }
    }
}
