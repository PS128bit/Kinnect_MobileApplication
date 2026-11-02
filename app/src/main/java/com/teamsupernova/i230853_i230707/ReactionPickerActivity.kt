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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 05 · Reaction picker
  The post dimmed with the six reaction faces on top. Your current reaction is the big face with its name above it.
  Tap a face to react (same face again = remove). Tap the dim layer to close. Opened from Like on a Home post.
 */
class ReactionPickerActivity : AppCompatActivity() {

    companion object {
        private const val PHOTO_SIZE = 1080
    }

    private lateinit var me: String
    private lateinit var postRef: DatabaseReference
    private var postListener: ValueEventListener? = null
    private var commentsListener: ValueEventListener? = null
    // Whose comment is in the preview, so their name is only loaded when it changes
    private var shownCommenter: String? = null
    private var post: Post? = null
    private var authorLoaded = false
    private var photoLoaded = false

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

        val user = FirebaseAuth.getInstance().currentUser
        val postId = intent.getStringExtra(Post.EXTRA_POST_ID)
        if (user == null || postId == null) {
            finish()
            return
        }
        me = user.uid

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

        // No comment preview until the comments have loaded
        showTopComment(null)

        // The post, live: if someone else reacts while the picker is open the counts update
        postRef = FirebaseDatabase.getInstance().getReference("posts").child(postId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val loaded = if (snapshot.exists()) Post.from(snapshot) else null
                if (loaded == null) {
                    // Deleted by its author
                    Toast.makeText(this@ReactionPickerActivity, R.string.post_unavailable, Toast.LENGTH_SHORT).show()
                    finish()
                    return
                }
                post = loaded
                showPost(loaded)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        postRef.addValueEventListener(listener)
        postListener = listener

        // The most relevant comment under the post, live
        val onComments = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                showTopComment(CommentStore.mostRelevant(snapshot.children.mapNotNull { Comment.from(it) }))
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        CommentStore.ref(postId).addValueEventListener(onComments)
        commentsListener = onComments
    }

    private fun showPost(post: Post) {
        if (!authorLoaded) {
            authorLoaded = true
            showAuthor(post.authorUid)
        }

        findViewById<TextView>(R.id.tv_rp_time).text =
            getString(R.string.post_time_format, TimeAgo.short(this, post.timestamp))
        val tvText = findViewById<TextView>(R.id.tv_rp_text)
        tvText.text = post.text
        tvText.visibility = if (post.text.isEmpty()) View.GONE else View.VISIBLE
        tvText.setTextColor(post.textColor ?: ContextCompat.getColor(this, R.color.text_primary))

        // First photo of the post (if any)
        val ivPhoto = findViewById<ImageView>(R.id.iv_post_detail_photo)
        if (post.imageCount == 0) {
            ivPhoto.visibility = View.GONE
        } else if (!photoLoaded) {
            photoLoaded = true
            ivPhoto.visibility = View.VISIBLE
            PostImages.load(post.id, 0, PHOTO_SIZE) { bitmap -> ivPhoto.setImageBitmap(bitmap) }
        }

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
        Session.usersRef().child(uid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                findViewById<TextView>(R.id.tv_rp_title).text =
                    getString(R.string.rp_title, name.substringBefore(" "))
                findViewById<TextView>(R.id.tv_rp_author).text = name
                tvAvatar.text = Session.initialsOf(name)
                ImageUtils.showPhoto(findViewById(R.id.iv_rp_avatar), snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // Grey band + "Most relevant" + the comment; hidden when the post has no comments
    private fun showTopComment(comment: Comment?) {
        val visibility = if (comment == null) View.GONE else View.VISIBLE
        findViewById<View>(R.id.v_rp_comment_band).visibility = visibility
        findViewById<View>(R.id.ll_rp_comment).visibility = visibility
        if (comment == null) return

        findViewById<TextView>(R.id.tv_rp_comment_text).text =
            comment.text.ifEmpty { getString(R.string.comment_photo_only) }
        if (shownCommenter == comment.uid) return
        shownCommenter = comment.uid

        val tvAvatar = findViewById<TextView>(R.id.tv_rp_comment_avatar)
        tvAvatar.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(comment.uid)))
        Session.usersRef().child(comment.uid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                findViewById<TextView>(R.id.tv_rp_comment_name).text = name
                tvAvatar.text = Session.initialsOf(name)
                ImageUtils.showPhoto(findViewById(R.id.iv_rp_comment_avatar),
                    snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        })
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

    // Save the reaction and go back to the feed (which updates live)
    private fun react(type: String) {
        val current = post ?: return
        Reactions.choose(current, me, type)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        postListener?.let { postRef.removeEventListener(it) }
        commentsListener?.let { CommentStore.ref(postRef.key ?: return).removeEventListener(it) }
    }
}