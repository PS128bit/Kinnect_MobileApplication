package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import java.io.File

/*
  SCREEN 06 · Comments
  Live comments of a post with replies, comment likes and photo comments. Reply opens "Replying to …" with Cancel.
  Opened from Comment on a Home post (or a notification about a post).
 */
class CommentsActivity : AppCompatActivity() {

    companion object {
        // How many replies show under a comment before "View N more replies"
        private const val REPLIES_SHOWN = 2
        private const val PHOTO_SIZE = 1080
    }

    private lateinit var me: String
    private lateinit var postId: String
    private var post: Post? = null

    private var comments = listOf<Comment>()
    private val people = mutableMapOf<String, Person>()
    private val rows = mutableListOf<CommentAdapter.Row>()
    private lateinit var adapter: CommentAdapter
    private lateinit var list: RecyclerView
    private lateinit var tvEmpty: TextView

    // Comments whose replies are all showing ("View N more replies" was tapped)
    private val expanded = mutableSetOf<String>()
    private var newestFirst = false
    // A comment just sent: scroll to it once it shows up
    private var scrollToId: String? = null

    // Reply bar
    private lateinit var etReply: EditText
    private lateinit var ivSend: ImageView
    private var replyingTo: Comment? = null
    private var photo: Uri? = null
    private var cameraPhoto: Uri? = null
    private var sending = false

    private val listeners = mutableListOf<Pair<Query, ValueEventListener>>()

    // Photo picker → one photo for the comment
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val picked = IntentCompat.getParcelableArrayListExtra(result.data!!, PhotoPickerActivity.EXTRA_URIS, Uri::class.java)
            picked?.firstOrNull()?.let { showPhoto(it) }
        }
    }

    // Camera app → saves the photo into the file we give it
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = cameraPhoto
        if (saved && uri != null) showPhoto(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_comments)

        // Pad the layout for the status bar, navigation bar AND the keyboard (ime),
        // so the reply bar is pushed up above the keyboard when typing.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val user = FirebaseAuth.getInstance().currentUser
        val id = intent.getStringExtra(Post.EXTRA_POST_ID)
        if (user == null || id == null) {
            finish()
            return
        }
        me = user.uid
        postId = id

        // Back arrow: return to the previous screen
        findViewById<ImageView>(R.id.iv_comments_back).setOnClickListener { finish() }

        // Sort pill: Most relevant (most liked first) ↔ Newest
        findViewById<View>(R.id.ll_sort).setOnClickListener {
            newestFirst = !newestFirst
            findViewById<TextView>(R.id.tv_comments_sort)
                .setText(if (newestFirst) R.string.comments_newest else R.string.most_relevant)
            showComments()
        }

        // Reactions row opens the Reaction picker for this post
        findViewById<View>(R.id.ll_comments_reactions).setOnClickListener {
            val picker = Intent(this, ReactionPickerActivity::class.java)
            picker.putExtra(Post.EXTRA_POST_ID, postId)
            startActivity(picker)
        }

        tvEmpty = findViewById(R.id.tv_comments_empty)
        adapter = CommentAdapter(
            rows, postId, me,
            personOf = { uid -> people[uid] },
            onOpenAuthor = { uid -> openProfile(uid) },
            onLike = { comment -> CommentStore.toggleLike(postId, comment, me) },
            onReply = { comment -> startReply(comment) },
            onLongPress = { comment -> confirmDelete(comment) },
            onShowMore = { parentId ->
                expanded.add(parentId)
                showComments()
            }
        )
        list = findViewById(R.id.rv_comments)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        setUpReplyBar()

        // The post: reaction summary, and its author (who gets told about new comments)
        listen(FirebaseDatabase.getInstance().getReference("posts").child(postId)) { snapshot ->
            val loaded = if (snapshot.exists()) Post.from(snapshot) else null
            if (loaded == null) {
                Toast.makeText(this, R.string.post_unavailable, Toast.LENGTH_SHORT).show()
                finish()
                return@listen
            }
            post = loaded
            showReactions(loaded)
        }

        // All comments and replies of the post, live
        listen(CommentStore.ref(postId)) { snapshot ->
            comments = snapshot.children.mapNotNull { Comment.from(it) }
            val uids = comments.map { it.uid } + comments.mapNotNull { it.replyToUid }
            loadPeople(uids) { showComments() }
        }
    }

    private fun setUpReplyBar() {
        etReply = findViewById(R.id.et_reply)
        ivSend = findViewById(R.id.iv_reply_send)

        ivSend.setOnClickListener { send() }
        findViewById<View>(R.id.tv_reply_cancel).setOnClickListener { cancelReply() }
        findViewById<View>(R.id.iv_reply_camera).setOnClickListener { choosePhoto() }
        findViewById<View>(R.id.iv_reply_photo_remove).setOnClickListener {
            photo = null
            findViewById<View>(R.id.rl_reply_photo).visibility = View.GONE
        }
        // Emoji: the keyboard has the emoji panel
        findViewById<View>(R.id.iv_reply_emoji).setOnClickListener { showKeyboard() }
    }

    private fun showReactions(post: Post) {
        val visibility = if (post.reactions.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.ll_comments_reactions).visibility = visibility
        findViewById<View>(R.id.v_comments_reactions_divider).visibility = visibility
        val icons = listOf<ImageView>(
            findViewById(R.id.iv_comments_react_1), findViewById(R.id.iv_comments_react_2),
            findViewById(R.id.iv_comments_react_3)
        )
        Reactions.bindSummary(icons, findViewById(R.id.tv_comments_reaction_count), post.reactions, me)
    }

    // Builds the rows: each top comment, then its replies (oldest first), then "View N more replies"
    private fun showComments() {
        val tops = comments.filter { it.parentId == null }
        val sorted = if (newestFirst) {
            tops.sortedByDescending { it.timestamp }
        } else {
            tops.sortedWith(compareByDescending<Comment> { it.likes.size }.thenBy { it.timestamp })
        }

        rows.clear()
        for (top in sorted) {
            rows.add(CommentAdapter.Row.Item(top, isReply = false, mention = null))
            val replies = comments.filter { it.parentId == top.id }.sortedBy { it.timestamp }
            val shown = if (top.id in expanded || replies.size <= REPLIES_SHOWN) replies else replies.take(REPLIES_SHOWN)
            for (reply in shown) {
                // "@Name" only when answering someone other than the top comment's author
                val mention = reply.replyToUid?.takeIf { it != top.uid }?.let { people[it]?.name }
                rows.add(CommentAdapter.Row.Item(reply, isReply = true, mention = mention))
            }
            if (shown.size < replies.size) rows.add(CommentAdapter.Row.More(top.id, replies.size - shown.size))
        }
        adapter.notifyDataSetChanged()
        tvEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE

        // Bring a comment you just sent into view
        val target = scrollToId ?: return
        val index = rows.indexOfFirst { it is CommentAdapter.Row.Item && it.comment.id == target }
        if (index >= 0) {
            list.smoothScrollToPosition(index)
            scrollToId = null
        }
    }

    // Reply: "Replying to Aisha Khan" + Cancel, and the keyboard opens
    private fun startReply(comment: Comment) {
        replyingTo = comment
        val name = people[comment.uid]?.name ?: ""
        findViewById<TextView>(R.id.tv_replying_to).text = HtmlCompat.fromHtml(
            getString(R.string.replying_to, TextUtils.htmlEncode(name)), HtmlCompat.FROM_HTML_MODE_LEGACY
        )
        findViewById<View>(R.id.ll_replying).visibility = View.VISIBLE
        etReply.setHint(R.string.write_a_reply)
        showKeyboard()
    }

    private fun cancelReply() {
        replyingTo = null
        findViewById<View>(R.id.ll_replying).visibility = View.GONE
        etReply.setHint(R.string.write_a_comment)
    }

    private fun showKeyboard() {
        etReply.requestFocus()
        WindowCompat.getInsetsController(window, etReply).show(WindowInsetsCompat.Type.ime())
    }

    // Camera: take a photo or pick one from the phone
    private fun choosePhoto() {
        val options = arrayOf(getString(R.string.comment_take_photo), getString(R.string.comment_choose_photo))
        AlertDialog.Builder(this)
            .setItems(options) { _, which ->
                if (which == 0) openCamera() else {
                    val picker = Intent(this, PhotoPickerActivity::class.java)
                    picker.putExtra(PhotoPickerActivity.EXTRA_MAX, 1)
                    pickPhoto.launch(picker)
                }
            }
            .show()
    }

    private fun openCamera() {
        val folder = File(cacheDir, "camera").apply { mkdirs() }
        val file = File(folder, "comment_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        cameraPhoto = uri
        takePhoto.launch(uri)
    }

    private fun showPhoto(uri: Uri) {
        photo = uri
        findViewById<View>(R.id.rl_reply_photo).visibility = View.VISIBLE
        val iv = findViewById<ImageView>(R.id.iv_reply_photo)
        iv.setImageDrawable(null)
        ImageUtils.thumbnail(this, uri, 300) { bitmap -> if (photo == uri) iv.setImageBitmap(bitmap) }
    }

    // Shrinks the photo (background thread), then saves the comment
    private fun send() {
        val current = post ?: return
        if (sending) return
        val text = etReply.text.toString().trim()
        val image = photo
        if (text.isEmpty() && image == null) return

        sending = true
        ivSend.isEnabled = false
        ivSend.alpha = 0.5f
        val target = replyingTo
        Thread {
            val encoded = image?.let { ImageUtils.encode(this, it, PHOTO_SIZE, square = false, quality = 70) }
            runOnUiThread {
                if (image != null && encoded == null) {
                    doneSending()
                    Toast.makeText(this, R.string.comment_failed, Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                // A reply keeps its thread open so it shows up; scroll to the new comment when it arrives
                if (target != null) expanded.add(target.parentId ?: target.id)
                scrollToId = CommentStore.send(current, me, text, encoded, target) { ok ->
                    if (!ok) Toast.makeText(this, R.string.comment_failed, Toast.LENGTH_SHORT).show()
                }
                // The comment shows straight away (Firebase saves it locally first), so clear the bar now
                etReply.text.clear()
                photo = null
                findViewById<View>(R.id.rl_reply_photo).visibility = View.GONE
                cancelReply()
                doneSending()
            }
        }.start()
    }

    private fun doneSending() {
        sending = false
        ivSend.isEnabled = true
        ivSend.alpha = 1f
    }

    // Long press: your own comment (or any comment on your own post) can be deleted
    private fun confirmDelete(comment: Comment) {
        if (comment.uid != me && post?.authorUid != me) return
        AlertDialog.Builder(this)
            .setTitle(R.string.comment_delete_title)
            .setPositiveButton(R.string.delete) { _, _ ->
                if (replyingTo?.id == comment.id) cancelReply()
                CommentStore.delete(postId, comment, comments)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openProfile(uid: String) {
        if (uid == me) {
            startActivity(Intent(this, ProfileActivity::class.java))
        } else {
            val profile = Intent(this, OtherProfileActivity::class.java)
            profile.putExtra(OtherProfileActivity.EXTRA_UID, uid)
            startActivity(profile)
        }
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

    // Adds a live listener and remembers it so it can be removed later
    private fun listen(query: Query, onChange: (DataSnapshot) -> Unit) {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) = onChange(snapshot)
            override fun onCancelled(error: DatabaseError) {}
        }
        query.addValueEventListener(listener)
        listeners.add(query to listener)
    }

    override fun onDestroy() {
        super.onDestroy()
        for ((query, listener) in listeners) query.removeEventListener(listener)
    }
}