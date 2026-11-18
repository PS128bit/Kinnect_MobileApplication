package com.teamsupernova.i230853_i230707

import android.Manifest
import android.os.Build
import android.view.View
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.hamcrest.Matcher
import org.json.JSONObject

/*
  Shared helpers for the Espresso tests. They run against the real PHP web services, so XAMPP must be running and
  api.baseUrl in local.properties must point at the laptop (the phone and laptop on the same Wi-Fi).
  TEST_EMAIL / TEST_PASSWORD: an account made once in the app that has finished Edit profile (has a username).
 */
object TestSession {

    const val TEST_EMAIL = "tester@kinnect.app"
    const val TEST_PASSWORD = "12345678"
    const val TIMEOUT = 20_000L

    // Home asks for the notification permission on Android 13+; grant it up front so no dialog covers the screen
    fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= 33) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS
            )
        }
    }

    // Nobody signed in on the phone and nothing saved (like after Log out)
    fun signOutLocally() {
        Account.clear()
        LocalDb.clearAll()
    }

    // Logs in straight through auth/login.php (for tests that start after the Log in screen). Returns the user id.
    fun signIn(): String {
        val result = Api.postSync("auth/login.php", JSONObject().put("email", TEST_EMAIL).put("password", TEST_PASSWORD))
        val json = result.json
        check(result.ok && json != null) {
            "Couldn't log in as $TEST_EMAIL (${result.status} ${result.error}). Is XAMPP running and api.baseUrl right?"
        }
        val user = json.getJSONObject("user")
        if (Account.userId != user.getString("id")) LocalDb.clearAll()
        Account.signIn(json.getString("token"), user)
        LocalDb.saveUser(user)
        return user.getString("id")
    }

    // The server answers over the network: check again every quarter second until it's true (or time runs out)
    fun waitUntil(timeout: Long = TIMEOUT, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < end) {
            if (try { condition() } catch (e: Exception) { false }) return
            Thread.sleep(250)
        }
        throw AssertionError("Timed out after ${timeout / 1000} s")
    }

    // Waits until a view is on screen (the next screen may take a moment to open)
    fun waitForView(matcher: Matcher<View>, timeout: Long = TIMEOUT) {
        waitUntil(timeout) {
            try {
                onView(matcher).check(matches(isDisplayed()))
                true
            } catch (e: Throwable) {
                false
            }
        }
    }

    // Waits until the given screen is the one in front (resumed)
    fun waitForScreen(screen: Class<*>, timeout: Long = TIMEOUT) {
        waitUntil(timeout) {
            var inFront = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                inFront = ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED).any { it.javaClass == screen }
            }
            inFront
        }
    }
}
