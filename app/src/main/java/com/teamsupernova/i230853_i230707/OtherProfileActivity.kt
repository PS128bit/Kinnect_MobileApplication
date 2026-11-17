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
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
  SCREEN 17 · Other profile
  Someone else's profile from users/profile.php (saved in SQLite for offline): pictures, bio, friend + mutual
  counts and the Add friend → Requested → Friends button.
 */
class OtherProfileActivity : AppCompatActivity() {

    companion object {
        // The person to show (their uid)
        const val EXTRA_UID = "extra_uid"
    }

    private lateinit var me: String
    private lateinit var otherUid: String
    private var otherName = ""
    private var otherColor = 0

    private lateinit var tracker: Friends.Tracker
    private var profile: JSONObject? = null

    private lateinit var tvCounts: TextView
    private lateinit var llAddFriend: View
    private lateinit var ivAddFriend: ImageView
    private lateinit var tvAddFriend: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_other_profile)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val myId = Account.userId
        val uid = intent.getStringExtra(EXTRA_UID)
        if (myId == null || uid == null) {
            finish()
            return
        }
        me = myId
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
            chat.putExtra(ChatActivity.EXTRA_UID, otherUid)
            startActivity(chat)
        }

        // Whatever is saved about this person shows at once (offline too)
        LocalDb.user(otherUid)?.let { showPerson(it.name, it.photo, it.cover, it.bio, it.createdAt) }

        // My friends / requests: the button follows them at once; counts reload from the server
        tracker = Friends.Tracker(me) { styleFriendButton() }
        tracker.start()
        Changes.listen(this, Changes.FRIENDS) { load() }
        load()
    }

    private fun load() {
        Remote.load("profile:$otherUid", "users/profile.php", mapOf("id" to otherUid), tag = this) { json, _ ->
            profile = json
            json.optJSONObject("user")?.let { user ->
                LocalDb.saveUser(user)
                showPerson(
                    user.optString("name"), user.stringOrNull("photo"), user.stringOrNull("cover"),
                    user.stringOrNull("bio") ?: "", user.optLong("created_at")
                )
            }
            showCounts(json)
        }
    }

    // Name, pictures, bio, join date
    private fun showPerson(name: String, photo: String?, cover: String?, bio: String, createdAt: Long) {
        otherName = name
        findViewById<TextView>(R.id.tv_other_top_name).text = otherName
        findViewById<TextView>(R.id.tv_other_name).text = otherName

        val avatar = findViewById<TextView>(R.id.tv_other_avatar)
        avatar.text = Session.initialsOf(otherName)
        avatar.backgroundTintList = ColorStateList.valueOf(otherColor)
        Media.showAvatar(findViewById(R.id.iv_other_avatar), photo)
        // Their cover photo, or the default art
        Media.load(findViewById(R.id.iv_other_cover), cover, R.drawable.art_cover_other)

        val tvBio = findViewById<TextView>(R.id.tv_other_bio)
        tvBio.text = bio
        tvBio.visibility = if (bio.isEmpty()) View.GONE else View.VISIBLE

        val joinedRow = findViewById<View>(R.id.ll_other_detail_3)
        if (createdAt <= 0L) {
            joinedRow.visibility = View.GONE
        } else {
            val month = SimpleDateFormat("MMMM yyyy", Locale.US).format(Date(createdAt))
            findViewById<TextView>(R.id.tv_other_joined).text = getString(R.string.profile_joined_format, month)
            joinedRow.visibility = View.VISIBLE
        }
    }

    // "1,204 friends · 38 mutual" with the numbers bold and dark
    private fun showCounts(json: JSONObject) {
        val total = json.optInt("friend_count")
        val mutualCount = json.optInt("mutual_count")

        val friendsText = resources.getQuantityString(R.plurals.friends_count, total, total)
        val mutualText = getString(R.string.other_mutual_count, mutualCount)
        val text = SpannableStringBuilder(friendsText).append(" · ").append(mutualText)
        boldDark(text, 0, total.toString().length)
        val mutualStart = friendsText.length + 3
        boldDark(text, mutualStart, mutualStart + mutualCount.toString().length)
        tvCounts.text = text

        showMutualRow(json.optJSONArray("mutual").objects().map { Person.from(it) }, mutualCount)
    }

    private fun boldDark(text: SpannableStringBuilder, start: Int, end: Int) {
        text.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(
            ForegroundColorSpan(ContextCompat.getColor(this, R.color.text_primary)),
            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    // Up to three small circles + "Friends with Aisha, Lina and 36 others"
    private fun showMutualRow(shown: List<Person>, mutualCount: Int) {
        val row = findViewById<View>(R.id.ll_mutual_friends)
        if (mutualCount == 0 || shown.isEmpty()) {
            row.visibility = View.GONE
            return
        }

        val circles = listOf<TextView>(findViewById(R.id.tv_mutual_1), findViewById(R.id.tv_mutual_2), findViewById(R.id.tv_mutual_3))
        for ((i, circle) in circles.withIndex()) {
            val person = shown.getOrNull(i)
            if (person == null) {
                circle.visibility = View.GONE
            } else {
                circle.visibility = View.VISIBLE
                circle.text = Session.initialsOf(person.name)
                circle.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(person.uid)))
            }
        }

        val names = shown.map { TextUtils.htmlEncode(it.name) }
        val html = when {
            names.size == 1 -> getString(R.string.mutual_one, names[0])
            mutualCount == 2 && names.size == 2 -> getString(R.string.mutual_two, names[0], names[1])
            names.size >= 2 -> getString(R.string.mutual_many, names[0], names[1], mutualCount - 2)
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

    override fun onDestroy() {
        super.onDestroy()
        Api.cancel(this)
        if (::tracker.isInitialized) tracker.stop()
    }
}
