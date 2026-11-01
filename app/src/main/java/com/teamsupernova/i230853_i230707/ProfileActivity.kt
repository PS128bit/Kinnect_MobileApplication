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
  SCREEN 15 · Profile
  Your own profile: live name, pictures, bio, join date, friend count and friends from the Realtime Database.
 */
class ProfileActivity : AppCompatActivity() {

    private lateinit var uid: String
    private val db = FirebaseDatabase.getInstance()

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

    // Live listeners: the screen updates by itself when the data changes. Removed in onDestroy.
    private val listeners = mutableListOf<Pair<DatabaseReference, ValueEventListener>>()

    // Opens Edit profile and waits for its answer. The live listener already shows the new data.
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

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        uid = user.uid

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

        listenToProfile()
        listenToCover()
        listenToFriends()
    }

    // users/{uid}: name, picture, bio and join date
    private fun listenToProfile() {
        listen(Session.usersRef().child(uid)) { snapshot ->
            val name = Session.displayName(snapshot)
            tvTopName.text = name
            tvName.text = name
            tvAvatar.text = Session.initialsOf(name)
            ImageUtils.showPhoto(ivAvatar, snapshot.child("photo").getValue(String::class.java))

            val bio = snapshot.child("bio").getValue(String::class.java) ?: ""
            tvBio.text = bio
            tvBio.visibility = if (bio.isEmpty()) View.GONE else View.VISIBLE

            val joinedRow = findViewById<View>(R.id.ll_detail_4)
            val createdAt = snapshot.child("createdAt").getValue(Long::class.java)
            if (createdAt == null) {
                joinedRow.visibility = View.GONE
            } else {
                val month = SimpleDateFormat("MMMM yyyy", Locale.US).format(Date(createdAt))
                findViewById<TextView>(R.id.tv_detail_joined).text = getString(R.string.profile_joined_format, month)
                joinedRow.visibility = View.VISIBLE
            }
        }
    }

    // covers/{uid}: the cover photo, or the default art if there is none
    private fun listenToCover() {
        listen(db.getReference("covers").child(uid)) { snapshot ->
            val cover = ImageUtils.decode(snapshot.getValue(String::class.java))
            if (cover != null) ivCover.setImageBitmap(cover) else ivCover.setImageResource(R.drawable.art_cover_me)
        }
    }

    // friends/{uid}: real friend count and the first three friends as tiles
    private fun listenToFriends() {
        listen(db.getReference("friends").child(uid)) { snapshot ->
            val friendIds = snapshot.children.mapNotNull { it.key }
            val count = friendIds.size

            tvFriendCount.text = boldNumber(resources.getQuantityString(R.plurals.friends_count, count, count), count)
            tvFriendsSubtitle.text = resources.getQuantityString(R.plurals.friends_count, count, count)

            val hasFriends = count > 0
            findViewById<View>(R.id.ll_profile_friends).visibility = if (hasFriends) View.VISIBLE else View.GONE
            findViewById<View>(R.id.btn_see_all_friends).visibility = if (hasFriends) View.VISIBLE else View.GONE

            for (i in tileIds.indices) {
                val tile = findViewById<View>(tileIds[i])
                if (i < friendIds.size) {
                    tile.visibility = View.VISIBLE
                    showFriendTile(i, friendIds[i])
                } else {
                    // INVISIBLE (not GONE) keeps the other tiles the same width
                    tile.visibility = View.INVISIBLE
                }
            }
        }
    }

    private fun showFriendTile(index: Int, friendUid: String) {
        val tvInitials = findViewById<TextView>(tileInitialsIds[index])
        val ivPhoto = findViewById<ImageView>(tilePhotoIds[index])
        val tvFriendName = findViewById<TextView>(tileNameIds[index])
        val color = ContextCompat.getColor(this, Session.avatarColor(friendUid))

        Session.usersRef().child(friendUid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                val initials = Session.initialsOf(name)
                tvFriendName.text = name
                tvInitials.text = initials
                tvInitials.backgroundTintList = ColorStateList.valueOf(color)
                ImageUtils.showPhoto(ivPhoto, snapshot.child("photo").getValue(String::class.java))
                findViewById<View>(tileIds[index]).setOnClickListener { openFriend(name, initials, color) }
            }

            override fun onCancelled(error: DatabaseError) {}
        })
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

    // Sends the friend's name, initials and circle colour to Other profile
    private fun openFriend(name: String, initials: String, color: Int) {
        val intent = Intent(this, OtherProfileActivity::class.java)
        intent.putExtra(OtherProfileActivity.EXTRA_NAME, name)
        intent.putExtra(OtherProfileActivity.EXTRA_INITIALS, initials)
        intent.putExtra(OtherProfileActivity.EXTRA_AVATAR_COLOR, color)
        startActivity(intent)
    }

    private fun openFriendsTab() {
        val intent = Intent(this, FriendsActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        startActivity(intent)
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
    }
}