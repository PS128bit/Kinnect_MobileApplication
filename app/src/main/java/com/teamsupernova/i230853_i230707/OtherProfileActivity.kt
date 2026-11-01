package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.ImageViewCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
  SCREEN 17 · Other profile
  Someone else's live profile: pictures, bio, friend + mutual counts and the Add friend → Requested → Friends button.
 */
class OtherProfileActivity : AppCompatActivity() {

    companion object {
        // The person to show (their uid)
        const val EXTRA_UID = "extra_uid"
    }

    private val db = FirebaseDatabase.getInstance()
    private lateinit var me: String
    private lateinit var otherUid: String
    private var otherName = ""
    private var otherColor = 0

    private lateinit var tracker: Friends.Tracker
    private var theirFriends = listOf<String>()

    // People already loaded for the mutual friends row (uid → Person)
    private val loadedPeople = mutableMapOf<String, Person>()

    private lateinit var tvCounts: TextView
    private lateinit var llAddFriend: View
    private lateinit var ivAddFriend: ImageView
    private lateinit var tvAddFriend: TextView

    private val listeners = mutableListOf<Pair<DatabaseReference, ValueEventListener>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_other_profile)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val user = FirebaseAuth.getInstance().currentUser
        val uid = intent.getStringExtra(EXTRA_UID)
        if (user == null || uid == null) {
            finish()
            return
        }
        me = user.uid
        otherUid = uid

        // Tapping your own name somewhere opens your own Profile instead
        if (otherUid == me) {
            startActivity(Intent(this, ProfileActivity::class.java))
            finish()
            return
        }

        otherColor = ContextCompat.getColor(this, Session.avatarColor(otherUid))
        tvCounts = findViewById(R.id.tv_other_counts)
        llAddFriend = findViewById(R.id.ll_add_friend)
        ivAddFriend = findViewById(R.id.iv_add_friend)
        tvAddFriend = findViewById(R.id.tv_add_friend)

        // Work, home town and photos aren't collected by the app, so those parts are hidden
        findViewById<View>(R.id.ll_other_detail_1).visibility = View.GONE
        findViewById<View>(R.id.ll_other_detail_2).visibility = View.GONE
        findViewById<View>(R.id.rl_other_photos_header).visibility = View.GONE
        findViewById<View>(R.id.ll_other_photos).visibility = View.GONE
        findViewById<View>(R.id.ll_mutual_friends).visibility = View.GONE

        findViewById<View>(R.id.iv_other_back).setOnClickListener { finish() }
        findViewById<View>(R.id.iv_other_search).setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java))
        }

        llAddFriend.setOnClickListener { onFriendButton() }

        // Message: open a chat with this person
        findViewById<View>(R.id.ll_message).setOnClickListener {
            val chat = Intent(this, ChatActivity::class.java)
            chat.putExtra(ChatActivity.EXTRA_NAME, otherName)
            chat.putExtra(ChatActivity.EXTRA_INITIALS, Session.initialsOf(otherName))
            chat.putExtra(ChatActivity.EXTRA_AVATAR_COLOR, otherColor)
            startActivity(chat)
        }

        // My friends / requests: the button and the mutual count follow them live
        tracker = Friends.Tracker(me) {
            styleFriendButton()
            showCounts()
        }
        tracker.start()

        listenToProfile()
        listenToCover()
        listenToTheirFriends()
    }

    // users/{uid}: name, picture, bio, join date
    private fun listenToProfile() {
        listen(Session.usersRef().child(otherUid)) { snapshot ->
            otherName = Session.displayName(snapshot)
            findViewById<TextView>(R.id.tv_other_top_name).text = otherName
            findViewById<TextView>(R.id.tv_other_name).text = otherName

            val avatar = findViewById<TextView>(R.id.tv_other_avatar)
            avatar.text = Session.initialsOf(otherName)
            avatar.backgroundTintList = ColorStateList.valueOf(otherColor)
            ImageUtils.showPhoto(findViewById(R.id.iv_other_avatar), snapshot.child("photo").getValue(String::class.java))

            val bio = snapshot.child("bio").getValue(String::class.java) ?: ""
            val tvBio = findViewById<TextView>(R.id.tv_other_bio)
            tvBio.text = bio
            tvBio.visibility = if (bio.isEmpty()) View.GONE else View.VISIBLE

            val joinedRow = findViewById<View>(R.id.ll_other_detail_3)
            val createdAt = snapshot.child("createdAt").getValue(Long::class.java)
            if (createdAt == null) {
                joinedRow.visibility = View.GONE
            } else {
                val month = SimpleDateFormat("MMMM yyyy", Locale.US).format(Date(createdAt))
                findViewById<TextView>(R.id.tv_other_joined).text = getString(R.string.profile_joined_format, month)
                joinedRow.visibility = View.VISIBLE
            }
        }
    }

    // covers/{uid}: their cover photo, or the default art
    private fun listenToCover() {
        listen(db.getReference("covers").child(otherUid)) { snapshot ->
            val cover = ImageUtils.decode(snapshot.getValue(String::class.java))
            val ivCover = findViewById<ImageView>(R.id.iv_other_cover)
            if (cover != null) ivCover.setImageBitmap(cover) else ivCover.setImageResource(R.drawable.art_cover_other)
        }
    }

    // friends/{uid}: their friend list, for the friend count and mutual friends
    private fun listenToTheirFriends() {
        listen(db.getReference("friends").child(otherUid)) { snapshot ->
            theirFriends = snapshot.children.mapNotNull { it.key }
            showCounts()
        }
    }

    // "1,204 friends · 38 mutual" with the numbers bold and dark
    private fun showCounts() {
        val total = theirFriends.size
        val mutualIds = theirFriends.filter { it in tracker.friends }

        val friendsText = resources.getQuantityString(R.plurals.friends_count, total, total)
        val mutualText = getString(R.string.other_mutual_count, mutualIds.size)
        val text = SpannableStringBuilder(friendsText).append(" · ").append(mutualText)
        boldDark(text, 0, total.toString().length)
        val mutualStart = friendsText.length + 3
        boldDark(text, mutualStart, mutualStart + mutualIds.size.toString().length)
        tvCounts.text = text

        showMutualRow(mutualIds)
    }

    private fun boldDark(text: SpannableStringBuilder, start: Int, end: Int) {
        text.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(
            ForegroundColorSpan(ContextCompat.getColor(this, R.color.text_primary)),
            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    // Up to three small circles + "Friends with Aisha, Lina and 36 others"
    private fun showMutualRow(mutualIds: List<String>) {
        val row = findViewById<View>(R.id.ll_mutual_friends)
        if (mutualIds.isEmpty()) {
            row.visibility = View.GONE
            return
        }

        // Load any mutual friends we haven't loaded yet, then come back here
        val shown = mutualIds.take(3)
        val missing = shown.filter { it !in loadedPeople }
        if (missing.isNotEmpty()) {
            var waiting = missing.size
            for (id in missing) {
                Session.usersRef().child(id).addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        Person.from(snapshot)?.let { loadedPeople[id] = it }
                        if (--waiting == 0) showMutualRow(mutualIds)
                    }

                    override fun onCancelled(error: DatabaseError) {
                        if (--waiting == 0) showMutualRow(mutualIds)
                    }
                })
            }
            return
        }

        val circles = listOf<TextView>(findViewById(R.id.tv_mutual_1), findViewById(R.id.tv_mutual_2), findViewById(R.id.tv_mutual_3))
        for ((i, circle) in circles.withIndex()) {
            val person = shown.getOrNull(i)?.let { loadedPeople[it] }
            if (person == null) {
                circle.visibility = View.GONE
            } else {
                circle.visibility = View.VISIBLE
                circle.text = Session.initialsOf(person.name)
                circle.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(person.uid)))
            }
        }

        val names = shown.mapNotNull { loadedPeople[it]?.name?.let(TextUtils::htmlEncode) }
        val html = when {
            names.size == 1 -> getString(R.string.mutual_one, names[0])
            mutualIds.size == 2 && names.size == 2 -> getString(R.string.mutual_two, names[0], names[1])
            names.size >= 2 -> getString(R.string.mutual_many, names[0], names[1], mutualIds.size - 2)
            else -> ""
        }
        findViewById<TextView>(R.id.tv_mutual_text).text = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY)
        row.visibility = View.VISIBLE
    }

    // Add friend (teal) → Requested (grey) → Friends (grey). Respond (teal) if they asked me first.
    private fun styleFriendButton() {
        val state = tracker.stateOf(otherUid)
        val (background, icon, color, label) = when (state) {
            Friends.State.NONE -> listOf(R.color.kinnect_teal, R.drawable.ic_person_add, R.color.white, R.string.other_add_friend)
            Friends.State.SENT -> listOf(R.color.pill_grey, R.drawable.ic_clock, R.color.text_primary, R.string.other_requested)
            Friends.State.RECEIVED -> listOf(R.color.kinnect_teal, R.drawable.ic_person_add, R.color.white, R.string.other_respond)
            Friends.State.FRIENDS -> listOf(R.color.pill_grey, R.drawable.ic_friends, R.color.text_primary, R.string.other_friends)
        }
        val textColor = ContextCompat.getColor(this, color)
        llAddFriend.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, background))
        ivAddFriend.setImageResource(icon)
        ImageViewCompat.setImageTintList(ivAddFriend, ColorStateList.valueOf(textColor))
        tvAddFriend.setText(label)
        tvAddFriend.setTextColor(textColor)
    }

    private fun onFriendButton() {
        when (tracker.stateOf(otherUid)) {
            Friends.State.NONE -> Friends.sendRequest(me, otherUid)
            Friends.State.SENT -> Friends.cancelRequest(me, otherUid)
            Friends.State.RECEIVED -> Friends.showRespondDialog(this, me, otherUid, otherName)
            Friends.State.FRIENDS -> Friends.showUnfriendDialog(this, me, otherUid, otherName)
        }
    }

    // Adds a live listener and remembers it so it can be removed later
    private fun listen(ref: DatabaseReference, onChange: (DataSnapshot) -> Unit) {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) = onChange(snapshot)
            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addValueEventListener(listener)
        listeners.add(ref to listener)
    }

    override fun onDestroy() {
        super.onDestroy()
        for ((ref, listener) in listeners) ref.removeEventListener(listener)
        if (::tracker.isInitialized) tracker.stop()
    }
}