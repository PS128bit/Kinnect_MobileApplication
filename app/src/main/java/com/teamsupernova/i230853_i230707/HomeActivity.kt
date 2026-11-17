package com.teamsupernova.i230853_i230707

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 04 · Home
  Composer + stories (Create story first, then yours and your friends'), then the feed of posts from you and
  your friends, newest first. The feed is read from SQLite first (instant, works offline) and refreshed from
  posts/feed.php while the screen is open.
 */
class HomeActivity : AppCompatActivity() {

    companion object {
        // How often the open feed asks the server for new posts
        private const val REFRESH_MS = 20_000L
    }

    private val db = FirebaseDatabase.getInstance()
    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker

    private lateinit var top: View
    private val posts = mutableListOf<Post>()
    // Post authors (from SQLite) and story owners
    private val people = mutableMapOf<String, Person>()
    // Posts hidden with the X during this visit
    private val hidden = mutableSetOf<String>()
    private lateinit var postAdapter: PostAdapter

    // Active stories you can see, per person (filled from the "stories" node)
    private var storiesByUser = mapOf<String, List<Story>>()

    private val listeners = mutableListOf<Pair<Query, ValueEventListener>>()

    private val handler = Handler(Looper.getMainLooper())
    private val periodicRefresh = object : Runnable {
        override fun run() {
            PostStore.refresh(tag = this@HomeActivity)
            handler.postDelayed(this, REFRESH_MS)
        }
    }

    // Android 13+ notification permission (nothing to do with the answer: pushes just don't show if denied)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_home)

        // Pad the layout so content never sits under the status or navigation bar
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
        me = myId

        // Top tab bar
        TabBar.setup(this, HomeActivity::class.java)

        // Push notifications: this phone's token on your user; Android 13+ asks for permission once
        Push.saveToken()
        // Just logged in: start watching for incoming calls (does nothing if already watching)
        CallWatcher.start(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // The feed: composer + stories as the first row (SingleViewAdapter), then the posts (PostAdapter).
        // ConcatAdapter shows the two adapters one after the other in the same RecyclerView.
        // The layout manager must be set BEFORE inflating the top row with the feed as its parent
        val feed = findViewById<RecyclerView>(R.id.rv_feed)
        feed.layoutManager = LinearLayoutManager(this)
        top = layoutInflater.inflate(R.layout.home_feed_top, feed, false)
        postAdapter = PostAdapter(
            posts,
            me,
            personOf = { uid -> people[uid] },
            onOpenAuthor = { uid -> openProfile(uid) },
            onOpenPhotos = { post, index -> openPhotos(post, index) },
            onLike = { post -> openWithPost(ReactionPickerActivity::class.java, post) },
            onQuickLike = { post -> Reactions.toggleLike(post, me) },
            onComment = { post -> openWithPost(CommentsActivity::class.java, post) },
            onShare = { post -> sharePost(post) },
            onMore = { post -> showPostOptions(post) },
            onHide = { post -> hidePost(post) }
        )
        feed.adapter = ConcatAdapter(SingleViewAdapter(top), postAdapter)

        setUpTop()

        // Friends decide whose stories show up; a new friend's posts arrive with the next feed refresh
        tracker = Friends.Tracker(me) {
            showStories()
            PostStore.refresh(tag = this)
        }
        tracker.start()

        // The saved feed at once, then whenever it changes (refresh, new post, post synced)
        showFeed()
        Changes.listen(this, Changes.POSTS) { showFeed() }
        Changes.listen(this, Changes.ME) { showMe() }

        // Is the session still valid? Also refreshes your name and picture.
        Api.get("auth/me.php", tag = this) { result ->
            if (result.status == 401) {
                Toast.makeText(this, R.string.session_expired, Toast.LENGTH_LONG).show()
                Session.clearLocalSession(this)
                return@get
            }
            result.json?.optJSONObject("user")?.takeIf { result.ok }?.let { Account.updateMe(it) }
        }

        // stories: everyone's, live; only active ones you're allowed to see are kept
        listen(db.getReference("stories")) { snapshot ->
            val active = mutableMapOf<String, List<Story>>()
            for (user in snapshot.children) {
                val uid = user.key ?: continue
                val all = user.children.mapNotNull { Story.from(it, uid) }
                // Your own stories older than 24 hours are deleted for good
                if (uid == me) all.filter { !it.isActive }.forEach { StoryStore.delete(it) }
                val visible = all.filter { it.isActive && it.visibleTo(me) }.sortedBy { it.createdAt }
                if (visible.isNotEmpty()) active[uid] = visible
            }
            storiesByUser = active
            showStories()
        }
    }

    // Composer and stories (the first row of the feed)
    private fun setUpTop() {
        // Composer avatar opens your Profile; the pill and photo icon open Create post
        top.findViewById<View>(R.id.rl_composer_avatar).setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        val openCreatePost = View.OnClickListener { startActivity(Intent(this, CreatePostActivity::class.java)) }
        top.findViewById<View>(R.id.tv_composer_prompt).setOnClickListener(openCreatePost)
        top.findViewById<View>(R.id.iv_composer_photo).setOnClickListener(openCreatePost)

        showMe()

        // "Create story" card opens the Camera
        top.findViewById<View>(R.id.rl_create_story).setOnClickListener {
            startActivity(Intent(this, CameraActivity::class.java))
        }
    }

    // Your picture and "What's on your mind, Anas?" (and your picture on the Create story card)
    private fun showMe() {
        val name = Account.name
        val photo = Account.photo
        top.findViewById<TextView>(R.id.tv_composer_avatar).text = Session.initialsOf(name)
        Media.showAvatar(top.findViewById<ImageView>(R.id.iv_composer_avatar), photo)
        top.findViewById<TextView>(R.id.tv_composer_prompt).text =
            getString(R.string.composer_prompt_name, name.substringBefore(" "))
        top.findViewById<TextView>(R.id.tv_create_story_avatar).text = Session.initialsOf(name)
        Media.showAvatar(top.findViewById<ImageView>(R.id.iv_create_story_avatar), photo)
    }

    // The server already sends only your and your friends' posts, newest first; hidden ones are skipped
    private fun showFeed() {
        val visible = PostStore.feed().filter { it.id !in hidden }
        people.putAll(LocalDb.users(visible.map { it.authorUid }))
        posts.clear()
        posts.addAll(visible)
        postAdapter.notifyDataSetChanged()
        top.findViewById<View>(R.id.tv_feed_empty).visibility = if (posts.isEmpty()) View.VISIBLE else View.GONE
    }

    // New posts while Home is open: refresh now and every 20 seconds (stops when Home is in the background)
    override fun onResume() {
        super.onResume()
        if (!::me.isInitialized) return
        handler.removeCallbacks(periodicRefresh)
        handler.post(periodicRefresh)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(periodicRefresh)
    }

    // Loads story owners not loaded yet (stories are still on the Realtime Database), then runs done()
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

    // "..." on your own post: delete it (and its photos, reactions and comments). On someone else's: hide it.
    private fun showPostOptions(post: Post) {
        if (post.authorUid != me) {
            hidePost(post)
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.post_delete_title)
            .setPositiveButton(R.string.delete) { _, _ -> PostStore.delete(post) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Share: send the post to a friend as a chat message
    private fun sharePost(post: Post) {
        ChatStore.pickFriend(this, R.string.share_post_title) { uid, name ->
            ChatStore.send(me, uid, ChatStore.TYPE_POST, postId = post.id)
            Toast.makeText(this, getString(R.string.share_post_sent, name), Toast.LENGTH_SHORT).show()
        }
    }

    private fun hidePost(post: Post) {
        hidden.add(post.id)
        showFeed()
    }

    private fun openProfile(uid: String) {
        if (uid == me) {
            startActivity(Intent(this, ProfileActivity::class.java))
        } else {
            val intent = Intent(this, OtherProfileActivity::class.java)
            intent.putExtra(OtherProfileActivity.EXTRA_UID, uid)
            startActivity(intent)
        }
    }

    private fun openPhotos(post: Post, index: Int) {
        val intent = Intent(this, PostPhotosActivity::class.java)
        intent.putExtra(Post.EXTRA_POST_ID, post.id)
        intent.putStringArrayListExtra(PostPhotosActivity.EXTRA_IMAGES, ArrayList(post.images))
        intent.putExtra(PostPhotosActivity.EXTRA_START, index)
        startActivity(intent)
    }

    // Comments and Reaction picker get the post id
    private fun openWithPost(screen: Class<*>, post: Post) {
        val intent = Intent(this, screen)
        intent.putExtra(Post.EXTRA_POST_ID, post.id)
        startActivity(intent)
    }

    // Story cards after "Create story": yours first, then friends with the newest story first
    private fun showStories() {
        val owners = storiesByUser.keys
            .filter { it == me || it in tracker.friends }
            .sortedWith(compareByDescending<String> { it == me }.thenByDescending { storiesByUser[it]?.last()?.createdAt ?: 0L })

        loadPeople(owners) {
            val row = top.findViewById<LinearLayout>(R.id.ll_stories)
            // Keep "Create story" (the first child), rebuild the cards
            while (row.childCount > 1) row.removeViewAt(1)
            for (uid in owners) {
                val newest = storiesByUser[uid]?.lastOrNull() ?: continue
                row.addView(storyCard(uid, newest, row))
            }
        }
    }

    private fun storyCard(uid: String, newest: Story, row: LinearLayout): View {
        val card = layoutInflater.inflate(R.layout.item_story_card, row, false)
        val person = people[uid]
        val name = person?.name ?: ""
        card.findViewById<TextView>(R.id.tv_story_card_name).text =
            if (uid == me) getString(R.string.editor_your_story) else name
        val tvAvatar = card.findViewById<TextView>(R.id.tv_story_card_avatar)
        tvAvatar.text = Session.initialsOf(name)
        tvAvatar.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
        Media.showAvatar(card.findViewById(R.id.iv_story_card_avatar), person?.photo)
        val ivPhoto = card.findViewById<ImageView>(R.id.iv_story_card_photo)
        StoryStore.loadThumb(newest.id) { bitmap -> ivPhoto.setImageBitmap(bitmap) }
        card.contentDescription = name

        // Your card opens Your story; a friend's opens the Story viewer
        card.setOnClickListener {
            if (uid == me) {
                startActivity(Intent(this, YourStoryActivity::class.java))
            } else {
                val intent = Intent(this, StoryViewerActivity::class.java)
                intent.putExtra(StoryViewerActivity.EXTRA_UID, uid)
                startActivity(intent)
            }
        }
        return card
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
        handler.removeCallbacks(periodicRefresh)
        Api.cancel(this)
        for ((query, listener) in listeners) query.removeEventListener(listener)
        if (::tracker.isInitialized) tracker.stop()
    }
}
