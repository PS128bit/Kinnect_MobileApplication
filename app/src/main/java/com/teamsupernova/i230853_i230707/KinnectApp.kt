package com.teamsupernova.i230853_i230707

import android.app.Activity
import android.app.Application
import android.os.Bundle

/*
  The app itself (android:name in the manifest). Counts the screens on display, so you're online
  while any Kinnect screen is open and offline as soon as the app goes to the background.
 */
class KinnectApp : Application() {

    private var startedScreens = 0

    override fun onCreate() {
        super.onCreate()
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
