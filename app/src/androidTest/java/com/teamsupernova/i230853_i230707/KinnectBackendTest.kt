package com.teamsupernova.i230853_i230707

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/*
  Espresso tests of workflows that go through our PHP web services and the SQLite cache:
  1. Log in → the session token is saved on the phone and Home opens.
  2. Create post → it goes through the sync queue and is on the server's feed.
  3. Splash with a saved session → Home (no Log in screen).
  4. Menu → Log out → the token and the SQLite cache are gone and Log in opens.
 */
@RunWith(AndroidJUnit4::class)
class KinnectBackendTest {

    // A test that gets stuck (e.g. the phone blocks the screen from opening) fails after 90 s with a stack trace
    // showing where, instead of running forever
    @get:Rule
    val timeout: Timeout = Timeout.seconds(90)

    @Before
    fun setUp() {
        TestSession.prepareDevice()
    }

    // ---------- Test 1: Log in → token saved → Home ----------
    @Test
    fun logIn_withEmailAndPassword_savesTokenAndOpensHome() {
        TestSession.signOutLocally()
        ActivityScenario.launch(LoginActivity::class.java)

        onView(withId(R.id.et_email)).perform(replaceText(TestSession.TEST_EMAIL))
        onView(withId(R.id.et_password)).perform(replaceText(TestSession.TEST_PASSWORD))
        TestSession.hideKeyboard()
        onView(withId(R.id.btn_log_in)).perform(click())

        // auth/login.php answers with a token, kept in EncryptedSharedPreferences…
        TestSession.waitUntil { Account.isSignedIn }
        assertNotNull(Account.token)
        // …and the app opens Home with its feed
        TestSession.waitForView(withId(R.id.rv_feed))
    }

    // ---------- Test 2: Create post → synced → on the server ----------
    @Test
    fun createPost_isSyncedToTheServer() {
        val me = TestSession.signIn()
        val text = "Espresso test post ${System.currentTimeMillis()}"

        ActivityScenario.launch(CreatePostActivity::class.java)
        onView(withId(R.id.et_create_text)).perform(replaceText(text))
        TestSession.hideKeyboard()
        onView(withId(R.id.tv_create_post_button)).perform(click())

        // Saved in SQLite at once (shows in the feed even offline)…
        TestSession.waitUntil { PostStore.feed().any { it.text == text } }
        // …then the sync queue sends it and the server's feed has it
        var postId: String? = null
        TestSession.waitUntil {
            val feed = Api.getSync("posts/feed.php").json?.optJSONArray("posts").objects()
            postId = feed.firstOrNull { it.optString("text") == text && it.optString("author_id") == me }?.optString("id")
            postId != null
        }
        // The server's answer reaches the phone a moment later: the post is then no longer "pending" in SQLite
        TestSession.waitUntil { PostStore.feed().any { it.id == postId && !it.pending } }

        // Clean up: delete the test post on the server
        Api.postSync("posts/delete.php", JSONObject().put("id", postId))
    }

    // ---------- Test 3: Splash with a saved session → Home ----------
    @Test
    fun splash_withSavedSession_opensHome() {
        TestSession.signIn()
        ActivityScenario.launch(SplashActivity::class.java)
        // Splash stays 5 seconds, then goes straight to Home
        TestSession.waitForView(withId(R.id.rv_feed), timeout = 15_000L)
    }

    // ---------- Test 4: Log out clears the session and the cache ----------
    @Test
    fun logOut_fromMenu_clearsSessionAndCache() {
        TestSession.signIn()
        // Wait for anything still queued, so Log out doesn't ask about unsynced changes
        TestSession.waitUntil { Outbox.pendingCount == 0 }
        ActivityScenario.launch(MenuActivity::class.java)

        onView(withId(R.id.ll_log_out)).perform(scrollTo(), click())

        // auth/logout.php ends the session on the server; the phone forgets everything and shows Log in
        TestSession.waitForView(withId(R.id.btn_log_in))
        assertFalse(Account.isSignedIn)
        assertTrue(LocalDb.feed().isEmpty())
    }
}
