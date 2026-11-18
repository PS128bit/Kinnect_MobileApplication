package com.teamsupernova.i230853_i230707

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/*
  TESTS · Navigation (signed in through the web services)
  1. The tab bar: Home → Friends → Marketplace → Notifications → Menu → Home.
  2. Home → Chats (header button) → Back returns to Home.
 */
@RunWith(AndroidJUnit4::class)
class KinnectNavigationTest {

    // A test that gets stuck (e.g. the phone blocks the screen from opening) fails after 90 s with a stack trace
    // showing where, instead of running forever
    @get:Rule
    val timeout: Timeout = Timeout.seconds(90)

    @Before
    fun signIn() {
        TestSession.prepareDevice()
        TestSession.signIn()
    }

    // Test 1: every tab opens its screen
    @Test
    fun tabBar_opensEveryTab() {
        ActivityScenario.launch(HomeActivity::class.java)
        TestSession.waitForView(withId(R.id.rv_feed))

        TestSession.tapAndWaitForScreen(R.id.tab_friends, FriendsActivity::class.java)

        TestSession.tapAndWaitForScreen(R.id.tab_marketplace, MarketplaceActivity::class.java)

        TestSession.tapAndWaitForScreen(R.id.tab_notifications, NotificationsActivity::class.java)

        TestSession.tapAndWaitForScreen(R.id.tab_menu, MenuActivity::class.java)

        TestSession.tapAndWaitForScreen(R.id.tab_home, HomeActivity::class.java)
    }

    // Test 2: the Chats button in the header, then Back
    @Test
    fun homeToChatsAndBack() {
        ActivityScenario.launch(HomeActivity::class.java)
        TestSession.waitForView(withId(R.id.rv_feed))

        TestSession.tapAndWaitForScreen(R.id.iv_header_chats, ChatsActivity::class.java)

        pressBack()
        TestSession.waitForScreen(HomeActivity::class.java)
    }
}
