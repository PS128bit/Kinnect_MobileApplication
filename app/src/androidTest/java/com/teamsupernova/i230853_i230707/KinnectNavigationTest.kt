package com.teamsupernova.i230853_i230707

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/*
  TESTS · Navigation (signed in through the web services)
  1. The tab bar: Home → Friends → Marketplace → Notifications → Menu → Home.
  2. Home → Chats (header button) → Back returns to Home.
 */
@RunWith(AndroidJUnit4::class)
class KinnectNavigationTest {

    @Before
    fun signIn() {
        TestSession.allowNotifications()
        TestSession.signIn()
    }

    // Test 1: every tab opens its screen
    @Test
    fun tabBar_opensEveryTab() {
        ActivityScenario.launch(HomeActivity::class.java)
        TestSession.waitForView(withId(R.id.rv_feed))

        onView(withId(R.id.tab_friends)).perform(click())
        TestSession.waitForScreen(FriendsActivity::class.java)

        onView(withId(R.id.tab_marketplace)).perform(click())
        TestSession.waitForScreen(MarketplaceActivity::class.java)

        onView(withId(R.id.tab_notifications)).perform(click())
        TestSession.waitForScreen(NotificationsActivity::class.java)

        onView(withId(R.id.tab_menu)).perform(click())
        TestSession.waitForScreen(MenuActivity::class.java)

        onView(withId(R.id.tab_home)).perform(click())
        TestSession.waitForScreen(HomeActivity::class.java)
    }

    // Test 2: the Chats button in the header, then Back
    @Test
    fun homeToChatsAndBack() {
        ActivityScenario.launch(HomeActivity::class.java)
        TestSession.waitForView(withId(R.id.rv_feed))

        onView(withId(R.id.iv_header_chats)).perform(click())
        TestSession.waitForScreen(ChatsActivity::class.java)

        pressBack()
        TestSession.waitForScreen(HomeActivity::class.java)
    }
}
