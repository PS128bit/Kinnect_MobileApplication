package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
  SCREEN 15 · Profile
  Your own profile from users/profile.php: name, pictures, bio, join date, friend count and friends.
  The last answer is saved in SQLite, so the profile shows offline too.
 */
class ProfileActivity : AppCompatActivity() {

    private lateinit var uid: String

    private lateinit var tvTopName: TextView
    private lateinit var tvName: TextView
    private lateinit var tvBio: TextView
    private lateinit var tvAvatar: TextView
    private lateinit var ivAvatar: ImageView
    private lateinit var ivCover: ImageView
    private lateinit var tvFriendCount: TextView
    private lateinit var tvFriendsSubtitle: TextView

    // The three friend tiles
    private val tileIds = intArrayOf(R.id.ll_friend_1, R.id.ll_friend_2, R.id.ll_friend_3)
    private val tileInitialsIds = intArrayOf(R.id.tv_friend_1_initials, R.id.tv_friend_2_initials, R.id.tv_friend_3_initials)
    private val tilePhotoIds = intArrayOf(R.id.iv_friend_1_photo, R.id.iv_friend_2_photo, R.id.iv_friend_3_photo)
    private val tileNameIds = intArrayOf(R.id.tv_friend_1_name, R.id.tv_friend_2_name, R.id.tv_friend_3_name)

    // Opens Edit profile and waits for its answer; the profile then reloads.
    private val editProfileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                Toast.makeText(this, R.string.profile_updated, Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_profile)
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
        uid = myId

        tvTopName = findViewById(R.id.tv_profile_top_name)
        tvName = findViewById(R.id.tv_profile_name)
        tvBio = findViewById(R.id.tv_profile_bio)
        tvAvatar = findViewById(R.id.tv_profile_avatar)
        ivAvatar = findViewById(R.id.iv_profile_avatar)
        ivCover = findViewById(R.id.iv_profile_cover)
        tvFriendCount = findViewById(R.id.tv_profile_friend_count)
        tvFriendsSubtitle = findViewById(R.id.tv_profile_friends_subtitle)

        findViewById<View>(R.id.iv_profile_back).setOnClickListener { finish() }

        findViewById<View>(R.id.iv_profile_search).setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java))
        }

        // Edit profile button and both camera buttons open Edit profile
        val openEdit = View.OnClickListener {
            editProfileLauncher.launch(Intent(this, EditProfileActivity::class.java))
        }
        findViewById<View>(R.id.ll_edit_profile).setOnClickListener(openEdit)
        findViewById<View>(R.id.iv_profile_avatar_camera).setOnClickListener(openEdit)
        findViewById<View>(R.id.iv_profile_cover_camera).setOnClickListener(openEdit)

        // "Find friends" and "See all friends": bring the Friends tab to the front
        findViewById<View>(R.id.tv_find_friends).setOnClickListener { openFriendsTab() }
        findViewById<View>(R.id.btn_see_all_friends).setOnClickListener { openFriendsTab() }

        // "Add to story" opens the Camera
        findViewById<View>(R.id.ll_add_to_story).setOnClickListener {
            startActivity(Intent(this, CameraActivity::class.java))
        }

        // Work / school / home town aren't collected by the app, so only "Joined" is shown
        findViewById<View>(R.id.ll_detail_1).visibility = View.GONE
        findViewById<View>(R.id.ll_detail_2).visibility = View.GONE
        findViewById<View>(R.id.ll_detail_3).visibility = View.GONE

        // Saved profile first (instant, offline), then the server's; again whenever profile or friends change
        Account.me?.let { showUser(it) }
        load()
        Changes.listen(this, Changes.ME, Changes.FRIENDS) { load() }
    }

    private fun load() {
        Remote.load("profile:$uid", "users/profile.php", tag = this) { json, _ ->
            json.optJSONObject("user")?.let { showUser(it) }
            showFriends(json)
        }
    }

    // Name, pictures, bio and join date
    private fun showUser(user: JSONObject) {
        val name = user.optString("name")
        tvTopName.text = name
        tvName.text = name
        tvAvatar.text = Session.initialsOf(name)
        Media.showAvatar(ivAvatar, user.stringOrNull("photo"))
        // The cover photo, or the default art if there is none
        Media.load(ivCover, user.stringOrNull("cover"), R.drawable.art_cover_me)

        val bio = user.stringOrNull("bio") ?: ""
        tvBio.text = bio
        tvBio.visibility = if (bio.isEmpty()) View.GONE else View.VISIBLE

        val joinedRow = findViewById<View>(R.id.ll_detail_4)
        val createdAt = user.optLong("created_at")
        if (createdAt <= 0L) {
            joinedRow.visibility = View.GONE
        } else {
            val month = SimpleDateFormat("MMMM yyyy", Locale.US).format(Date(createdAt))
            findViewById<TextView>(R.id.tv_detail_joined).text = getString(R.string.profile_joined_format, month)
            joinedRow.visibility = View.VISIBLE
        }
    }

    // Real friend count and the first three friends as tiles
    private fun showFriends(json: JSONObject) {
        val count = json.optInt("friend_count")
        val friends = json.optJSONArray("friends").objects().map { Person.from(it) }

        tvFriendCount.text = boldNumber(resources.getQuantityString(R.plurals.friends_count, count, count), count)
        tvFriendsSubtitle.text = resources.getQuantityString(R.plurals.friends_count, count, count)

        val hasFriends = count > 0
        findViewById<View>(R.id.ll_profile_friends).visibility = if (hasFriends) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btn_see_all_friends).visibility = if (hasFriends) View.VISIBLE else View.GONE

        for (i in tileIds.indices) {
            val tile = findViewById<View>(tileIds[i])
            val friend = friends.getOrNull(i)
            if (friend == null) {
                // INVISIBLE (not GONE) keeps the other tiles the same width
                tile.visibility = View.INVISIBLE
                continue
            }
            tile.visibility = View.VISIBLE
            val tvInitials = findViewById<TextView>(tileInitialsIds[i])
            findViewById<TextView>(tileNameIds[i]).text = friend.name
            tvInitials.text = Session.initialsOf(friend.name)
            tvInitials.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(friend.uid)))
            Media.showAvatar(findViewById(tilePhotoIds[i]), friend.photo)
            tile.setOnClickListener { openFriend(friend.uid) }
        }
    }

    // "834 friends" with the number bold and dark, as in the design
    private fun boldNumber(text: String, number: Int): CharSequence {
        val end = number.toString().length
        val styled = SpannableString(text)
        styled.setSpan(StyleSpan(Typeface.BOLD), 0, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        styled.setSpan(
            ForegroundColorSpan(ContextCompat.getColor(this, R.color.text_primary)),
            0, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return styled
    }

    // Opens the friend's profile; Other profile loads everything else from their uid
    private fun openFriend(friendUid: String) {
        val intent = Intent(this, OtherProfileActivity::class.java)
        intent.putExtra(OtherProfileActivity.EXTRA_UID, friendUid)
        startActivity(intent)
    }

    private fun openFriendsTab() {
        val intent = Intent(this, FriendsActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        Api.cancel(this)
    }
}
