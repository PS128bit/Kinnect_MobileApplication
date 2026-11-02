package com.teamsupernova.i230853_i230707

import android.app.Activity
import android.app.Application
import android.os.Bundle

/*
  The app itself (android:name in the manifest). Counts the screens on display, so you're online
  while any Kinnect screen is open and offline as soon as the app goes to the background.
  Also sets up the notification channel for push notifications.
 */
class KinnectApp : Application() {

    companion object {
        // For code that has no screen of its own (sending pushes)
        lateinit var instance: KinnectApp
            private set
    }

    private var startedScreens = 0

    override fun onCreate() {
        super.onCreate()
        instance = this
        Push.createChannel(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (startedScreens++ == 0) Presence.appVisible()
            }

            override fun onActivityStopped(activity: Activity) {
                if (--startedScreens == 0) Presence.appHidden()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
