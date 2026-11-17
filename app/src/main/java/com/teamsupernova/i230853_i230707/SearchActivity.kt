package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/*
  SCREEN 13 · Search
  Finds people by name or username as you type (users/search.php), filtered by Everyone / Friends / Requests.
  Offline it searches the people saved on the phone. An empty box shows recent searches.
 */
class SearchActivity : AppCompatActivity() {

    private enum class Filter(val key: String) { EVERYONE("everyone"), FRIENDS("friends"), REQUESTS("requests") }

    companion object {
        private const val KEY_RECENTS = "recent_searches"
        private const val MAX_RECENTS = 8
        private const val TYPING_DELAY = 250L
    }

    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker
    private var filter = Filter.EVERYONE

    private lateinit var etSearch: EditText
    private lateinit var tvSection: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var rvResults: RecyclerView
    private lateinit var chips: Map<Filter, TextView>

    private val people = mutableListOf<Person>()
    private val recents = mutableListOf<String>()
    private lateinit var peopleAdapter: PeopleAdapter
    private lateinit var recentAdapter: RecentSearchAdapter

    // Waits until the user pauses typing before asking the server
    private val handler = Handler(Looper.getMainLooper())
    private var pendingSearch: Runnable? = null
    private var latestQuery = ""
    private var requestNumber = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_search)

        // Pad for the system bars and the keyboard
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val myId = Account.userId
        if (myId == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = myId

        etSearch = findViewById(R.id.et_search)
        tvSection = findViewById(R.id.tv_search_section)
        tvEmpty = findViewById(R.id.tv_search_empty)
        rvResults = findViewById(R.id.rv_search_results)

        // RecyclerView: adapter (data → rows) + layout manager (rows in a vertical list)
        rvResults.layoutManager = LinearLayoutManager(this)
        peopleAdapter = PeopleAdapter(
            people,
            stateOf = { uid -> tracker.stateOf(uid) },
            onClick = { person -> openPerson(person) },
            onAction = { person -> onFriendButton(person) },
            isPending = { uid -> tracker.isPending(uid) }
        )
        recentAdapter = RecentSearchAdapter(
            recents,
            onClick = { text ->
                etSearch.setText(text)
                etSearch.setSelection(text.length)
            },
            onRemove = { text -> removeRecent(text) }
        )

        // Friend buttons update as soon as a request is sent, accepted or cancelled
        tracker = Friends.Tracker(me) { if (rvResults.adapter == peopleAdapter) peopleAdapter.notifyDataSetChanged() }
        tracker.start()

        // Back arrow: return to the screen Search was opened from
        findViewById<ImageView>(R.id.iv_search_back).setOnClickListener { finish() }

        // Clear (X): empty the search box (recent searches come back)
        findViewById<ImageView>(R.id.iv_search_clear).setOnClickListener { etSearch.setText("") }

        // Filter chips: Everyone / Friends / Requests
        chips = mapOf(
            Filter.EVERYONE to findViewById<TextView>(R.id.tv_filter_everyone),
            Filter.FRIENDS to findViewById<TextView>(R.id.tv_filter_friends),
            Filter.REQUESTS to findViewById<TextView>(R.id.tv_filter_requests)
        )
        for ((chipFilter, chip) in chips) {
            chip.setOnClickListener {
                filter = chipFilter
                styleChips()
                onQueryChanged(etSearch.text.toString(), immediately = true)
            }
        }
        styleChips()

        etSearch.doAfterTextChanged { onQueryChanged(it?.toString() ?: "") }

        loadRecents()
        showRecents()
    }

    // Selected chip: light teal with teal text; the others grey (as in the design)
    private fun styleChips() {
        for ((chipFilter, chip) in chips) {
            val selected = chipFilter == filter
            chip.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, if (selected) R.color.teal_light else R.color.pill_grey)
            )
            chip.setTextColor(ContextCompat.getColor(this, if (selected) R.color.kinnect_teal else R.color.text_primary))
        }
    }

    private fun onQueryChanged(text: String, immediately: Boolean = false) {
        pendingSearch?.let { handler.removeCallbacks(it) }
        val query = text.trim().lowercase()
        latestQuery = query

        // Everyone + empty box → recent searches. Friends / Requests with an empty box → the whole list.
        if (query.isEmpty() && filter == Filter.EVERYONE) {
            showRecents()
            return
        }
        val search = Runnable { search(query) }
        pendingSearch = search
        handler.postDelayed(search, if (immediately) 0L else TYPING_DELAY)
    }

    private fun search(query: String) {
        val number = ++requestNumber
        val searchedFilter = filter
        // People saved on the phone first (instant, and all there is offline), then the server's answer
        showPeople(query, localResults(query, searchedFilter))
        Api.get("users/search.php", mapOf("q" to query, "filter" to searchedFilter.key), tag = this) { result ->
            // Ignore old answers if the user has typed more (or changed the filter) since
            if (number != requestNumber) return@get
            val json = result.json ?: return@get
            if (!result.ok) return@get
            val found = json.optJSONArray("people").objects()
            LocalDb.saveUsers(found)
            showPeople(query, found.map { Person.from(it) })
        }
    }

    private fun localResults(query: String, forFilter: Filter): List<Person> {
        val candidates = if (query.isEmpty()) {
            LocalDb.users(tracker.friends + tracker.sent + tracker.received).values.toList()
        } else {
            LocalDb.searchUsers(query, me)
        }
        return candidates.filter { person ->
            when (forFilter) {
                Filter.EVERYONE -> true
                Filter.FRIENDS -> person.uid in tracker.friends
                Filter.REQUESTS -> person.uid in tracker.sent || person.uid in tracker.received
            }
        }
    }

    private fun showPeople(query: String, results: List<Person>) {
        tvSection.setText(R.string.filter_people)
        if (rvResults.adapter != peopleAdapter) rvResults.adapter = peopleAdapter

        people.clear()
        people.addAll(results.sortedBy { it.name.lowercase() })
        peopleAdapter.notifyDataSetChanged()

        tvEmpty.text = when {
            query.isNotEmpty() -> getString(R.string.search_no_people, query)
            filter == Filter.FRIENDS -> getString(R.string.search_no_friends)
            else -> getString(R.string.search_no_requests)
        }
        tvEmpty.visibility = if (people.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showRecents() {
        requestNumber++
        tvSection.setText(R.string.recent_searches)
        if (rvResults.adapter != recentAdapter) rvResults.adapter = recentAdapter
        recentAdapter.notifyDataSetChanged()
        tvEmpty.setText(R.string.search_no_recent)
        tvEmpty.visibility = if (recents.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun onFriendButton(person: Person) {
        when (tracker.stateOf(person.uid)) {
            Friends.State.NONE -> Friends.sendRequest(me, person.uid)
            Friends.State.SENT -> Friends.cancelRequest(me, person.uid)
            Friends.State.RECEIVED -> Friends.showRespondDialog(this, me, person.uid, person.name)
            Friends.State.FRIENDS -> openPerson(person)
        }
    }

    private fun openPerson(person: Person) {
        addRecent(person.name)
        val intent = Intent(this, OtherProfileActivity::class.java)
        intent.putExtra(OtherProfileActivity.EXTRA_UID, person.uid)
        startActivity(intent)
    }

    // Recent searches are kept on this phone (SharedPreferences), newest first
    private fun loadRecents() {
        val saved = getSharedPreferences(Session.PREFS, MODE_PRIVATE).getString(KEY_RECENTS, "") ?: ""
        recents.clear()
        recents.addAll(saved.split("\n").filter { it.isNotBlank() })
    }

    private fun saveRecents() {
        getSharedPreferences(Session.PREFS, MODE_PRIVATE).edit {
            putString(KEY_RECENTS, recents.joinToString("\n"))
        }
    }

    private fun addRecent(text: String) {
        recents.removeAll { it.equals(text, ignoreCase = true) }
        recents.add(0, text)
        while (recents.size > MAX_RECENTS) recents.removeAt(recents.size - 1)
        saveRecents()
    }

    private fun removeRecent(text: String) {
        recents.remove(text)
        saveRecents()
        showRecents()
    }

    override fun onDestroy() {
        super.onDestroy()
        pendingSearch?.let { handler.removeCallbacks(it) }
        Api.cancel(this)
        if (::tracker.isInitialized) tracker.stop()
    }
}
