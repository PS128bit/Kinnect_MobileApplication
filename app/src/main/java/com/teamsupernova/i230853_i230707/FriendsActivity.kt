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
import org.json.JSONArray

/*
  SCREEN 14 · Friends
  Friend requests (Confirm / Delete), People you may know, and Your friends — from friends/overview.php, saved in
  SQLite so the tab works offline. Opened from the Friends tab.
 */
class FriendsActivity : AppCompatActivity() {

    // ALL = requests + suggestions; the chips switch to only suggestions or only your friends
    private enum class Mode { ALL, SUGGESTIONS, FRIENDS }

    companion object {
        private const val REQUESTS_PREVIEW = 3
        private const val MAX_SUGGESTIONS = 10
    }

    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker
    private var mode = Mode.ALL
    private var showAllRequests = false

    // Requests I received, newest first
    private var requests = listOf<LocalDb.Relation>()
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

    // The lists are rebuilt once after a burst of changes
    private val handler = Handler(Looper.getMainLooper())
    private val rebuild = Runnable { showEverything() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_friends)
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
            onAction = { person -> Friends.showUnfriendDialog(this, me, person.uid, person.name) },
            isPending = { uid -> tracker.isPending(uid) }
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

        // Saved lists straight away; the tracker refreshes them from the server and calls back on every change
        tracker = Friends.Tracker(me) { scheduleRebuild() }
        tracker.start()
    }

    // Every time the tab comes to the front, fetch the latest requests
    override fun onResume() {
        super.onResume()
        if (::tracker.isInitialized) Friends.refresh()
    }

    private fun setUpList(id: Int, adapter: RecyclerView.Adapter<*>) {
        val list = findViewById<RecyclerView>(id)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
    }

    private fun scheduleRebuild() {
        handler.removeCallbacks(rebuild)
        handler.postDelayed(rebuild, 100)
    }

    private fun showEverything() {
        val relations = LocalDb.relations()
        requests = relations.filter { it.state == "received" }.sortedByDescending { it.since }
        val people = LocalDb.users(relations.map { it.userId })
        showRequests(people)
        showMyFriends(relations.filter { it.state == "friends" }, people)
        showSuggestions()
    }

    private fun showRequests(people: Map<String, Person> = LocalDb.users(requests.map { it.userId })) {
        val visible = if (showAllRequests) requests else requests.take(REQUESTS_PREVIEW)
        requestCards.clear()
        for (request in visible) {
            val person = people[request.userId] ?: continue
            requestCards.add(FriendCard(person, request.since, request.mutualIds))
        }
        requestsAdapter.notifyDataSetChanged()

        val count = requests.size
        tvRequestCount.text = if (count > 0) count.toString() else ""
        tvRequestsEmpty.visibility = if (count == 0) View.VISIBLE else View.GONE
        tvSeeAll.visibility = if (count > REQUESTS_PREVIEW) View.VISIBLE else View.GONE
        tvSeeAll.setText(if (showAllRequests) R.string.see_less else R.string.see_all)
    }

    private fun showMyFriends(friends: List<LocalDb.Relation>, people: Map<String, Person>) {
        myFriends.clear()
        for (friend in friends) {
            val person = people[friend.userId] ?: continue
            person.mutual = friend.mutualIds.size
            myFriends.add(person)
        }
        myFriends.sortBy { it.name.lowercase() }
        friendsAdapter.notifyDataSetChanged()
        tvFriendsCount.text = if (myFriends.isNotEmpty()) myFriends.size.toString() else ""
        tvFriendsEmpty.visibility = if (myFriends.isEmpty()) View.VISIBLE else View.GONE
    }

    // People you may know: friends of my friends (most mutual friends first), topped up with the newest members.
    // The server picks them; people I've since added, or who asked me, drop out.
    private fun showSuggestions() {
        val saved = LocalDb.cache("suggestions")?.let { runCatching { JSONArray(it) }.getOrNull() }
        suggestionCards.clear()
        for (json in saved.objects()) {
            val person = Person.from(json)
            if (person.uid in dismissed || person.uid in tracker.friends || person.uid in tracker.received) continue
            suggestionCards.add(FriendCard(person, null, json.optJSONArray("mutual_ids").strings()))
        }
        suggestionsAdapter.notifyDataSetChanged()
        tvSuggestionsEmpty.visibility = if (suggestionCards.isEmpty()) View.VISIBLE else View.GONE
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

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(rebuild)
        if (::tracker.isInitialized) tracker.stop()
    }
}
