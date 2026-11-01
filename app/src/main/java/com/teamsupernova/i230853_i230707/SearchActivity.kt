package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 13 · Search
  Finds people by name or username as you type (Realtime Database queries). Empty box shows recent searches.
 */
class SearchActivity : AppCompatActivity() {

    companion object {
        private const val KEY_RECENTS = "recent_searches"
        private const val MAX_RECENTS = 8
        private const val TYPING_DELAY = 250L
    }

    private lateinit var me: String
    private lateinit var tracker: Friends.Tracker

    private lateinit var etSearch: EditText
    private lateinit var tvSection: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var rvResults: RecyclerView

    private val people = mutableListOf<Person>()
    private val recents = mutableListOf<String>()
    private lateinit var peopleAdapter: PeopleAdapter
    private lateinit var recentAdapter: RecentSearchAdapter

    // Waits until the user pauses typing before asking the database
    private val handler = Handler(Looper.getMainLooper())
    private var pendingSearch: Runnable? = null
    private var latestQuery = ""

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

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = user.uid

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
            onAction = { person -> onFriendButton(person) }
        )
        recentAdapter = RecentSearchAdapter(
            recents,
            onClick = { text ->
                etSearch.setText(text)
                etSearch.setSelection(text.length)
            },
            onRemove = { text -> removeRecent(text) }
        )

        // Friend buttons update live when a request is sent, accepted or cancelled
        tracker = Friends.Tracker(me) { if (rvResults.adapter == peopleAdapter) peopleAdapter.notifyDataSetChanged() }
        tracker.start()

        // Back arrow: return to the screen Search was opened from
        findViewById<ImageView>(R.id.iv_search_back).setOnClickListener { finish() }

        // Clear (X): empty the search box (recent searches come back)
        findViewById<ImageView>(R.id.iv_search_clear).setOnClickListener { etSearch.setText("") }

        etSearch.doAfterTextChanged { onQueryChanged(it?.toString() ?: "") }

        loadRecents()
        showRecents()
    }

    private fun onQueryChanged(text: String) {
        pendingSearch?.let { handler.removeCallbacks(it) }
        val query = text.trim().lowercase()
        latestQuery = query

        if (query.isEmpty()) {
            showRecents()
            return
        }
        val search = Runnable { search(query) }
        pendingSearch = search
        handler.postDelayed(search, TYPING_DELAY)
    }

    // Two queries: names starting with the text, and usernames starting with the text.
    // "\uf8ff" is the last possible character, so startAt..endAt means "starts with".
    private fun search(query: String) {
        val found = LinkedHashMap<String, Person>()
        var waiting = 2
        val finished: () -> Unit = {
            waiting--
            // Ignore old answers if the user has typed more since
            if (waiting == 0 && query == latestQuery) showPeople(query, found.values.toList())
        }

        for (field in listOf("nameLower", "username")) {
            Session.usersRef().orderByChild(field).startAt(query).endAt(query + "\uf8ff").limitToFirst(20)
                .addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        for (child in snapshot.children) {
                            val person = Person.from(child) ?: continue
                            // Skip yourself and accounts that never finished setup
                            if (person.uid != me && person.username.isNotEmpty()) found[person.uid] = person
                        }
                        finished()
                    }

                    override fun onCancelled(error: DatabaseError) = finished()
                })
        }
    }

    private fun showPeople(query: String, results: List<Person>) {
        tvSection.setText(R.string.filter_people)
        if (rvResults.adapter != peopleAdapter) rvResults.adapter = peopleAdapter

        people.clear()
        people.addAll(results.sortedBy { it.name.lowercase() })
        peopleAdapter.notifyDataSetChanged()

        tvEmpty.text = getString(R.string.search_no_people, query)
        tvEmpty.visibility = if (people.isEmpty()) View.VISIBLE else View.GONE
        loadMutualCounts()
    }

    // Mutual friends = their friends that are also my friends
    private fun loadMutualCounts() {
        val db = FirebaseDatabase.getInstance()
        for ((index, person) in people.withIndex()) {
            db.getReference("friends").child(person.uid).addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val mutual = snapshot.children.count { it.key in tracker.friends }
                    // The list may have changed while we waited
                    if (people.getOrNull(index)?.uid == person.uid) {
                        people[index].mutual = mutual
                        peopleAdapter.notifyItemChanged(index)
                    }
                }

                override fun onCancelled(error: DatabaseError) {}
            })
        }
    }

    private fun showRecents() {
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
        if (::tracker.isInitialized) tracker.stop()
    }
}