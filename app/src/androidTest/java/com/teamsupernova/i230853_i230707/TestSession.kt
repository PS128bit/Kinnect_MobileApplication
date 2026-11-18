package com.teamsupernova.i230853_i230707

import android.Manifest
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.View
import androidx.test.espresso.Espresso
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withId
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

    /*
      Gradle reinstalls the app for every test run, which resets its permissions. So before each test:
      - Android 13+: allow notifications (otherwise Home's permission dialog covers the screen)
      - Xiaomi / MIUI: allow "Display pop-up windows while running in background" (MIUI's own permission 10021) and
        "Display over other apps"; without them MIUI won't let the test open the app's screens and the test hangs
      - wake the screen and dismiss the lock screen (works when the phone has no PIN / pattern)
      The shell commands run with the test's adb rights; on phones that don't know a command, it just does nothing.
     */
    fun prepareDevice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.packageName
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(app, Manifest.permission.POST_NOTIFICATIONS)
        }
        shell("appops set $app 10021 allow")
        shell("appops set $app SYSTEM_ALERT_WINDOW allow")
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
    }

    // Runs an adb shell command and waits for it to finish
    private fun shell(command: String) {
        try {
            val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
            ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
        } catch (e: Exception) {
            // Not available on this phone: carry on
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

    // The screens in front right now (resumed)
    fun screensInFront(): List<String> {
        var names = emptyList<String>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            names = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).map { it.javaClass.simpleName }
        }
        return names
    }

    // Waits until the given screen is the one in front (resumed); the error says which screen was there instead
    fun waitForScreen(screen: Class<*>, timeout: Long = TIMEOUT) {
        try {
            waitUntil(timeout) { screen.simpleName in screensInFront() }
        } catch (e: AssertionError) {
            throw AssertionError("${screen.simpleName} didn't open within ${timeout / 1000} s; in front: ${screensInFront()}")
        }
    }

    /*
      Taps a view that opens another screen and waits for it. Phones like Xiaomi sometimes drop a tap made while the
      previous screen is still animating in, so it taps again (up to 3 times) before giving up.
     */
    fun tapAndWaitForScreen(viewId: Int, screen: Class<*>) {
        repeat(3) { attempt ->
            onView(withId(viewId)).perform(click())
            try {
                waitForScreen(screen, timeout = 7_000L)
                return
            } catch (e: AssertionError) {
                if (attempt == 2) throw e
            }
        }
    }

    // Closes the keyboard if it's open. Some phones (MIUI) refuse Espresso's closeSoftKeyboard, so a failure is ignored:
    // replaceText types without the keyboard anyway.
    fun hideKeyboard() {
        try {
            Espresso.closeSoftKeyboard()
        } catch (e: Throwable) {
            // Keyboard wasn't open or the phone wouldn't let Espresso close it
        }
    }
}
