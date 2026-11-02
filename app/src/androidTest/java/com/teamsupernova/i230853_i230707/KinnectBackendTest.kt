package com.teamsupernova.i230853_i230707

import android.Manifest
import android.os.Build
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import org.hamcrest.Matcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/*
  Two Espresso tests of workflows that go through Firebase:
  1. Log in with email + password (Firebase Authentication) and land on Home.
  2. Write a post on Create post and find it saved in the Realtime Database.
  Uses a test account that has already finished profile setup (has a username).
 */
@RunWith(AndroidJUnit4::class)
class KinnectBackendTest {

    companion object {
        // A test account on the kinnect-784e4 project (sign it up once in the app and finish Edit profile)
        private const val TEST_EMAIL = "tester@kinnect.app"
        private const val TEST_PASSWORD = "12345678"
        private const val TIMEOUT = 20_000L
    }

    private val auth = FirebaseAuth.getInstance()

    // Home asks for the notification permission on Android 13+; grant it up front so no dialog covers the screen
    @Before
    fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= 33) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS
            )
        }
    }

    // ---------- Test 1: Log in → Home ----------
    @Test
    fun logIn_withEmailAndPassword_opensHome() {
        auth.signOut()
        ActivityScenario.launch(LoginActivity::class.java)

        onView(withId(R.id.et_email)).perform(replaceText(TEST_EMAIL), closeSoftKeyboard())
        onView(withId(R.id.et_password)).perform(replaceText(TEST_PASSWORD), closeSoftKeyboard())
        onView(withId(R.id.btn_log_in)).perform(click())

        // Firebase Authentication signs in…
        waitUntil { auth.currentUser != null }
        assertEquals(TEST_EMAIL, auth.currentUser?.email)
        // …and the app opens Home with its feed
        waitForView(withId(R.id.rv_feed))
    }

    // ---------- Test 2: Create post → saved in the Realtime Database ----------
    @Test
    fun createPost_isSavedInRealtimeDatabase() {
        val uid = signIn()
        val text = "Espresso test post ${System.currentTimeMillis()}"

        ActivityScenario.launch(CreatePostActivity::class.java)
        onView(withId(R.id.et_create_text)).perform(replaceText(text), closeSoftKeyboard())
        onView(withId(R.id.tv_create_post_button)).perform(click())

        // Look for the post among the newest ones in posts/
        var postId: String? = null
        waitUntil {
            val newest = Tasks.await(
                FirebaseDatabase.getInstance().getReference("posts").orderByChild("timestamp").limitToLast(20).get(),
                10, TimeUnit.SECONDS
            )
            postId = newest.children.firstOrNull {
                it.child("text").getValue(String::class.java) == text &&
                    it.child("authorUid").getValue(String::class.java) == uid
            }?.key
            postId != null
        }
        assertNotNull("The post wasn't found in the Realtime Database", postId)

        // Clean up: remove the test post
        Tasks.await(FirebaseDatabase.getInstance().getReference("posts").child(postId!!).removeValue(), 10, TimeUnit.SECONDS)
    }

    // Signs in straight through Firebase Authentication (for tests that start after the login screen)
    private fun signIn(): String {
        val result = Tasks.await(auth.signInWithEmailAndPassword(TEST_EMAIL, TEST_PASSWORD), TIMEOUT, TimeUnit.MILLISECONDS)
        return result.user!!.uid
    }

    // Firebase answers over the network: check again every quarter second until it's true (or time runs out)
    private fun waitUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + TIMEOUT
        while (System.currentTimeMillis() < end) {
            if (try { condition() } catch (e: Exception) { false }) return
            Thread.sleep(250)
        }
        throw AssertionError("Timed out after ${TIMEOUT / 1000} s")
    }

    // Waits until a view is on screen (the next screen may take a moment to open)
    private fun waitForView(matcher: Matcher<View>) {
        waitUntil {
            try {
                onView(matcher).check(matches(isDisplayed()))
                true
            } catch (e: Throwable) {
                false
            }
        }
    }
}
