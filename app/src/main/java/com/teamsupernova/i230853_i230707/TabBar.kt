package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/*
  TabBar · shared top tab bar
  Wires the 5 tabs, the header Search / Chats buttons, and the live badges on every tab screen:
  unread notifications on the bell, chats with unread messages on the Chats button.
 */
object TabBar {

    fun setup(activity: AppCompatActivity, currentScreen: Class<*>) {
        link(activity, currentScreen, R.id.tab_home, HomeActivity::class.java)
        link(activity, currentScreen, R.id.tab_friends, FriendsActivity::class.java)
        link(activity, currentScreen, R.id.tab_marketplace, MarketplaceActivity::class.java)
        link(activity, currentScreen, R.id.tab_notifications, NotificationsActivity::class.java)
        link(activity, currentScreen, R.id.tab_menu, MenuActivity::class.java)

        // Header buttons: Search and Chats
        activity.findViewById<View>(R.id.iv_header_search).setOnClickListener {
            activity.startActivity(Intent(activity, SearchActivity::class.java))
        }
        activity.findViewById<View>(R.id.iv_header_chats).setOnClickListener {
            activity.startActivity(Intent(activity, ChatsActivity::class.java))
        }

        showBadges(activity)
    }

    // Tapping a tab brings that screen to the front (no new copy); the current tab does nothing
    private fun link(activity: AppCompatActivity, currentScreen: Class<*>, tabId: Int, target: Class<*>) {
        activity.findViewById<View>(tabId).setOnClickListener {
            if (target != currentScreen) {
                val intent = Intent(activity, target)
                intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                activity.startActivity(intent)
            }
        }
    }

    // Bell badge = number of unread notifications, Chats badge = conversations with unread messages.
    // Both come from SQLite and are refreshed from the server each time a tab shows (and by push notifications).
    private fun showBadges(activity: AppCompatActivity) {
        val bellBadge = activity.findViewById<TextView>(R.id.tv_badge_notifications)
        val chatsBadge = activity.findViewById<TextView>(R.id.tv_badge_chats)
        setBadge(bellBadge, NotificationStore.unreadCount())
        setBadge(chatsBadge, LocalDb.unreadChats())

        Changes.listen(activity, Changes.NOTIFICATIONS) { setBadge(bellBadge, NotificationStore.unreadCount()) }
        Changes.listen(activity, Changes.CHATS) { setBadge(chatsBadge, LocalDb.unreadChats()) }
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                NotificationStore.refreshUnread(tag = activity) { count -> setBadge(bellBadge, count) }
                ChatStore.refreshChats(tag = activity)
            }

            override fun onDestroy(owner: LifecycleOwner) = Api.cancel(activity)
        })
    }

    // Small orange circle with the count; hidden at 0, "9+" above 9
    fun setBadge(badge: TextView, count: Int) {
        badge.visibility = if (count > 0) View.VISIBLE else View.GONE
        badge.text = if (count > 9) "9+" else count.toString()
    }
}
