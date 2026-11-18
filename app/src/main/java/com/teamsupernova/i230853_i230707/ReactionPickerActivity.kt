package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject

/*
  SCREEN 05 · Reaction picker
  The post dimmed with the six reaction faces on top. Your current reaction is the big face with its name above it.
  Tap a face to react (same face again = remove). Tap the dim layer to close. Opened from Like on a Home post.
  The post comes from SQLite (offline too) and posts/get.php, which also brings its most relevant comment.
 */
class ReactionPickerActivity : AppCompatActivity() {

    private lateinit var me: String
    private lateinit var postId: String
    private var post: Post? = null

    // Faces in the same order as Reactions.TYPES
    private lateinit var faces: List<ImageView>
    private lateinit var tvTooltip: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_reaction_picker)

        // Pad the layout so content never sits under the status or navigation bar
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val myId = Account.userId
        val id = intent.getStringExtra(Post.EXTRA_POST_ID)
        if (myId == null || id == null) {
            finish()
            return
        }
        me = myId
        postId = id

        // Back arrow and the dim layer both close the picker
        findViewById<View>(R.id.iv_post_back).setOnClickListener { finish() }
        findViewById<View>(R.id.v_scrim).setOnClickListener { finish() }

        tvTooltip = findViewById(R.id.tv_love_tooltip)
        faces = listOf(
            findViewById(R.id.iv_react_like), findViewById(R.id.iv_react_love), findViewById(R.id.iv_react_haha),
            findViewById(R.id.iv_react_wow), findViewById(R.id.iv_react_sad), findViewById(R.id.iv_react_angry)
        )
        for ((index, face) in faces.withIndex()) {
            face.setOnClickListener { react(Reactions.TYPES[index]) }
        }

        // No comment preview until it has loaded
        showTopComment(null)

        // The saved post at once; redrawn when it changes (e.g. someone else reacted and the feed refreshed)
        LocalDb.post(postId)?.let { showPost(it) }
        Changes.listen(this, Changes.POSTS) { LocalDb.post(postId)?.let { showPost(it) } }

        // The server's latest version and its most relevant comment
        Api.get("posts/get.php", mapOf("id" to postId), tag = this) { result ->
            val json = result.json
            if (result.status == 404) {
                // Deleted by its author
                Toast.makeText(this, R.string.post_unavailable, Toast.LENGTH_SHORT).show()
                LocalDb.deletePost(postId)
                Changes.notify(Changes.POSTS)
                finish()
                return@get
            }
            if (!result.ok || json == null) {
                if (post == null) finish()
                return@get
            }
            val fresh = json.getJSONObject("post")
            fresh.optJSONObject("author")?.let { LocalDb.saveUser(it) }
            // A post you've just reacted to offline keeps your reaction until it has synced
            if (!LocalDb.hasPendingActionsFor(postId)) LocalDb.savePost(fresh)
            LocalDb.post(postId)?.let { showPost(it) }
            showTopComment(json.optJSONObject("top_comment"))
        }
    }

    private fun showPost(post: Post) {
        this.post = post
        showAuthor(post.authorUid)

        findViewById<TextView>(R.id.tv_rp_time).text =
            getString(R.string.post_time_format, TimeAgo.short(this, post.timestamp))
        val tvText = findViewById<TextView>(R.id.tv_rp_text)
        tvText.text = post.text
        tvText.visibility = if (post.text.isEmpty()) View.GONE else View.VISIBLE
        tvText.setTextColor(post.textColor ?: ContextCompat.getColor(this, R.color.text_primary))

        // First photo of the post (if any)
        val ivPhoto = findViewById<ImageView>(R.id.iv_post_detail_photo)
        val firstPhoto = post.images.firstOrNull()
        ivPhoto.visibility = if (firstPhoto == null) View.GONE else View.VISIBLE
        Media.load(ivPhoto, firstPhoto)

        // Reaction badges + counts, and the Like button in your reaction's colour
        val icons = listOf<ImageView>(
            findViewById(R.id.iv_rp_react_1), findViewById(R.id.iv_rp_react_2), findViewById(R.id.iv_rp_react_3)
        )
        Reactions.bindSummary(icons, findViewById(R.id.tv_rp_reaction_count), post.reactions, me)
        findViewById<TextView>(R.id.tv_rp_counts).text = if (post.commentCount > 0) {
            resources.getQuantityString(R.plurals.comments_count, post.commentCount, post.commentCount)
        } else ""
        findViewById<View>(R.id.ll_rp_reactions).visibility =
            if (post.reactions.isNotEmpty() || post.commentCount > 0) View.VISIBLE else View.GONE
        Reactions.bindLikeButton(findViewById(R.id.iv_rp_like), findViewById(R.id.tv_rp_like), post.reactions[me])

        showFaces(post.reactions[me])
    }

    // "Omar's post", their circle / photo and name
    private fun showAuthor(uid: String) {
        val tvAvatar = findViewById<TextView>(R.id.tv_rp_avatar)
        tvAvatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
        val author = LocalDb.user(uid) ?: return
        findViewById<TextView>(R.id.tv_rp_title).text = getString(R.string.rp_title, author.name.substringBefore(" "))
        findViewById<TextView>(R.id.tv_rp_author).text = author.name
        tvAvatar.text = Session.initialsOf(author.name)
        Media.showAvatar(findViewById(R.id.iv_rp_avatar), author.photo)
    }

    // Grey band + "Most relevant" + the comment; hidden when the post has no comments
    private fun showTopComment(comment: JSONObject?) {
        val visibility = if (comment == null) View.GONE else View.VISIBLE
        findViewById<View>(R.id.v_rp_comment_band).visibility = visibility
        findViewById<View>(R.id.ll_rp_comment).visibility = visibility
        if (comment == null) return

        val text = comment.optString("text")
        findViewById<TextView>(R.id.tv_rp_comment_text).text = text.ifEmpty { getString(R.string.comment_photo_only) }
        val uid = comment.optString("user_id")
        val author = comment.optJSONObject("author")?.let { Person.from(it) }
        val name = author?.name ?: ""
        val tvAvatar = findViewById<TextView>(R.id.tv_rp_comment_avatar)
        tvAvatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
        tvAvatar.text = Session.initialsOf(name)
        findViewById<TextView>(R.id.tv_rp_comment_name).text = name
        Media.showAvatar(findViewById(R.id.iv_rp_comment_avatar), author?.photo)
    }

    // Your reaction's face is big and raised out of the bar; the others are small
    private fun showFaces(myType: String?) {
        val density = resources.displayMetrics.density
        for ((index, face) in faces.withIndex()) {
            val selected = Reactions.TYPES[index] == myType
            val params = face.layoutParams as LinearLayout.LayoutParams
            val size = ((if (selected) 49 else 36) * density).toInt()
            params.width = size
            params.height = size
            params.bottomMargin = ((if (selected) 22 else 11) * density).toInt()
            face.layoutParams = params
        }

        // No reaction yet: hide the name label but keep its space (the bar is placed below it)
        if (myType == null) {
            tvTooltip.visibility = View.INVISIBLE
            return
        }
        tvTooltip.setText(Reactions.label(myType))
        tvTooltip.visibility = View.VISIBLE

        // Centre the label over the selected face. Faces start 13dp in; every face before the selected one
        // is small (36dp) with 12dp between faces, and the selected face is 49dp wide.
        val index = Reactions.TYPES.indexOf(myType)
        val faceCentre = (13 + index * (36 + 12) + 49 / 2f) * density
        tvTooltip.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val params = tvTooltip.layoutParams as RelativeLayout.LayoutParams
        params.marginStart = (faceCentre - tvTooltip.measuredWidth / 2f).toInt().coerceAtLeast(0)
        tvTooltip.layoutParams = params
    }

    // Save the reaction (shows in the feed at once, synced through the queue) and go back
    private fun react(type: String) {
        val current = post ?: return
        Reactions.choose(current, me, type)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        Api.cancel(this)
    }
}
