package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 14 · Friends
  Live friend requests (Confirm / Delete), People you may know, and Your friends. Opened from the Friends tab.
 */
class FriendsActivity : AppCompatActivity() {

    // ALL = requests + suggestions; the chips switch to only suggestions or only your friends
    private enum class Mode { ALL, SUGGESTIONS, FRIENDS }

    companion object {
        private const val REQUESTS_PREVIEW = 3
        private const val MAX_SUGGESTIONS = 10
    }

    private val db = FirebaseDatabase.getInstance()
    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker
    private var mode = Mode.ALL
    private var showAllRequests = false

    // Everyone loaded so far (uid → Person), and each of my friends' friend lists (for mutual friends)
    private val people = mutableMapOf<String, Person>()
    private val friendsOfMyFriends = mutableMapOf<String, Set<String>>()

    // Who sent me a request, and when (newest first)
    private var requestTimes = listOf<Pair<String, Long>>()
    // Suggestions the user removed while on this screen
    private val dismissed = mutableSetOf<String>()

    private val requestCards = mutableListOf<FriendCard>()
    private val suggestionCards = mutableListOf<FriendCard>()
    private val myFriends = mutableListOf<Person>()
    private lateinit var requestsAdapter: FriendCardAdapter
    private lateinit var suggestionsAdapter: FriendCardAdapter
    private lateinit var friendsAdapter: PeopleAdapter

    private lateinit var tvRequestCount: TextView
    private lateinit var tvRequestsEmpty: TextView
    private lateinit var tvSeeAll: TextView
    private lateinit var tvSuggestionsEmpty: TextView
    private lateinit var tvFriendsCount: TextView
    private lateinit var tvFriendsEmpty: TextView

    private val listeners = mutableListOf<Pair<DatabaseReference, ValueEventListener>>()

    // The tracker fires once per list when the screen opens; wait a moment and refresh once
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = Runnable { refreshNetwork() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_friends)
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
        me = user.uid

        // Top tab bar + header search button
        TabBar.setup(this, FriendsActivity::class.java)

        tvRequestCount = findViewById(R.id.tv_request_count)
        tvRequestsEmpty = findViewById(R.id.tv_requests_empty)
        tvSeeAll = findViewById(R.id.tv_requests_see_all)
        tvSuggestionsEmpty = findViewById(R.id.tv_suggestions_empty)
        tvFriendsCount = findViewById(R.id.tv_your_friends_count)
        tvFriendsEmpty = findViewById(R.id.tv_your_friends_empty)

        // Friend requests: Confirm / Delete
        requestsAdapter = FriendCardAdapter(
            requestCards, isRequest = true,
            stateOf = { uid -> tracker.stateOf(uid) },
            onOpen = { person -> openProfile(person.uid) },
            onPrimary = { person -> Friends.accept(me, person.uid) },
            onSecondary = { person -> Friends.decline(me, person.uid) }
        )
        // People you may know: Add friend ⇄ Requested / Remove
        suggestionsAdapter = FriendCardAdapter(
            suggestionCards, isRequest = false,
            stateOf = { uid -> tracker.stateOf(uid) },
            onOpen = { person -> openProfile(person.uid) },
            onPrimary = { person ->
                if (tracker.stateOf(person.uid) == Friends.State.SENT) {
                    Friends.cancelRequest(me, person.uid)
                } else {
                    Friends.sendRequest(me, person.uid)
                }
            },
            onSecondary = { person -> removeSuggestion(person.uid) }
        )
        // Your friends: same rows as Search; the friends button offers Unfriend
        friendsAdapter = PeopleAdapter(
            myFriends,
            stateOf = { uid -> tracker.stateOf(uid) },
            onClick = { person -> openProfile(person.uid) },
            onAction = { person -> Friends.showUnfriendDialog(this, me, person.uid, person.name) }
        )
        setUpList(R.id.rv_requests, requestsAdapter)
        setUpList(R.id.rv_suggestions, suggestionsAdapter)
        setUpList(R.id.rv_your_friends, friendsAdapter)

        // Chips: tap to show only that list, tap again to go back to everything
        findViewById<View>(R.id.tv_chip_suggestions).setOnClickListener { toggleMode(Mode.SUGGESTIONS) }
        findViewById<View>(R.id.tv_chip_your_friends).setOnClickListener { toggleMode(Mode.FRIENDS) }
        applyMode()

        // "See all" / "See less" for requests
        tvSeeAll.setOnClickListener {
            showAllRequests = !showAllRequests
            showRequests()
        }

        // My friends and requests, live
        tracker = Friends.Tracker(me) { scheduleRefresh() }
        tracker.start()

        // friendRequests/{me}: who asked, and when
        listen(db.getReference("friendRequests").child(me)) { snapshot ->
            requestTimes = snapshot.children
                .mapNotNull { child -> child.key?.let { it to (child.getValue(Long::class.java) ?: 0L) } }
                .sortedByDescending { it.second }
            showRequests()
        }
    }

    private fun setUpList(id: Int, adapter: RecyclerView.Adapter<*>) {
        val list = findViewById<RecyclerView>(id)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
    }

    private fun scheduleRefresh() {
        handler.removeCallbacks(refresh)
        handler.postDelayed(refresh, 200)
    }

    // Load each of my friends' friend lists, then rebuild all three lists
    private fun refreshNetwork() {
        val friendIds = tracker.friends.toList()
        friendsOfMyFriends.keys.retainAll(friendIds.toSet())
        if (friendIds.isEmpty()) {
            afterNetworkLoaded()
            return
        }
        var waiting = friendIds.size
        for (friendId in friendIds) {
            db.getReference("friends").child(friendId).addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    friendsOfMyFriends[friendId] = snapshot.children.mapNotNull { it.key }.toSet()
                    if (--waiting == 0) afterNetworkLoaded()
                }

                override fun onCancelled(error: DatabaseError) {
                    if (--waiting == 0) afterNetworkLoaded()
                }
            })
        }
    }

    private fun afterNetworkLoaded() {
        showRequests()
        showMyFriends()
        buildSuggestions()
    }

    // Mutual friends with someone = my friends whose friend list contains them
    private fun mutualIdsOf(uid: String): List<String> =
        tracker.friends.filter { friendsOfMyFriends[it]?.contains(uid) == true }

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

    private fun showRequests() {
        loadPeople(requestTimes.map { it.first }) {
            val visible = if (showAllRequests) requestTimes else requestTimes.take(REQUESTS_PREVIEW)
            requestCards.clear()
            for ((uid, time) in visible) {
                val person = people[uid] ?: continue
                requestCards.add(FriendCard(person, time, mutualIdsOf(uid)))
            }
            requestsAdapter.notifyDataSetChanged()

            val count = requestTimes.size
            tvRequestCount.text = if (count > 0) count.toString() else ""
            tvRequestsEmpty.visibility = if (count == 0) View.VISIBLE else View.GONE
            tvSeeAll.visibility = if (count > REQUESTS_PREVIEW) View.VISIBLE else View.GONE
            tvSeeAll.setText(if (showAllRequests) R.string.see_less else R.string.see_all)
        }
    }

    private fun showMyFriends() {
        val ids = tracker.friends.toList()
        loadPeople(ids) {
            myFriends.clear()
            for (person in ids.mapNotNull { people[it] }.sortedBy { it.name.lowercase() }) {
                person.mutual = mutualIdsOf(person.uid).size
                myFriends.add(person)
            }
            friendsAdapter.notifyDataSetChanged()
            tvFriendsCount.text = if (myFriends.isNotEmpty()) myFriends.size.toString() else ""
            tvFriendsEmpty.visibility = if (myFriends.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    // Friends of my friends (most mutual friends first), topped up with the newest members
    private fun buildSuggestions() {
        val excluded = tracker.friends + tracker.received + dismissed + me

        val mutualCounts = mutableMapOf<String, Int>()
        for (theirFriends in friendsOfMyFriends.values) {
            for (id in theirFriends) {
                if (id !in excluded) mutualCounts[id] = (mutualCounts[id] ?: 0) + 1
            }
        }
        val picked = mutualCounts.entries.sortedByDescending { it.value }.map { it.key }
            .take(MAX_SUGGESTIONS).toMutableList()
        if (picked.size >= MAX_SUGGESTIONS) {
            showSuggestions(picked)
            return
        }

        Session.usersRef().orderByChild("createdAt").limitToLast(30)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    for (child in snapshot.children.reversed()) {
                        val person = Person.from(child) ?: continue
                        if (person.username.isEmpty() || person.uid in excluded || person.uid in picked) continue
                        people[person.uid] = person
                        picked.add(person.uid)
                        if (picked.size >= MAX_SUGGESTIONS) break
                    }
                    showSuggestions(picked)
                }

                override fun onCancelled(error: DatabaseError) = showSuggestions(picked)
            })
    }

    private fun showSuggestions(ids: List<String>) {
        loadPeople(ids) {
            suggestionCards.clear()
            for (id in ids) {
                val person = people[id] ?: continue
                if (person.username.isEmpty() || id in dismissed) continue
                suggestionCards.add(FriendCard(person, null, mutualIdsOf(id)))
            }
            suggestionsAdapter.notifyDataSetChanged()
            tvSuggestionsEmpty.visibility = if (suggestionCards.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    // "Remove" hides a suggestion for this visit
    private fun removeSuggestion(uid: String) {
        dismissed.add(uid)
        val index = suggestionCards.indexOfFirst { it.person.uid == uid }
        if (index >= 0) {
            suggestionCards.removeAt(index)
            suggestionsAdapter.notifyItemRemoved(index)
        }
        tvSuggestionsEmpty.visibility = if (suggestionCards.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun toggleMode(newMode: Mode) {
        mode = if (mode == newMode) Mode.ALL else newMode
        applyMode()
    }

    private fun applyMode() {
        findViewById<View>(R.id.ll_requests_section).visibility = if (mode == Mode.ALL) View.VISIBLE else View.GONE
        findViewById<View>(R.id.ll_suggestions_section).visibility = if (mode != Mode.FRIENDS) View.VISIBLE else View.GONE
        findViewById<View>(R.id.ll_your_friends_section).visibility = if (mode == Mode.FRIENDS) View.VISIBLE else View.GONE
        styleChip(findViewById(R.id.tv_chip_suggestions), mode == Mode.SUGGESTIONS)
        styleChip(findViewById(R.id.tv_chip_your_friends), mode == Mode.FRIENDS)
    }

    // Selected chip: light teal with teal text (like Search); otherwise grey
    private fun styleChip(chip: TextView, selected: Boolean) {
        val background = if (selected) R.color.teal_light else R.color.pill_grey
        val text = if (selected) R.color.kinnect_teal else R.color.text_primary
        chip.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, background))
        chip.setTextColor(ContextCompat.getColor(this, text))
    }

    private fun openProfile(uid: String) {
        val intent = Intent(this, OtherProfileActivity::class.java)
        intent.putExtra(OtherProfileActivity.EXTRA_UID, uid)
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
        handler.removeCallbacks(refresh)
        for ((ref, listener) in listeners) ref.removeEventListener(listener)
        if (::tracker.isInitialized) tracker.stop()
    }
}