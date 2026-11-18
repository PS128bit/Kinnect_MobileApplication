package com.teamsupernova.i230853_i230707

import android.app.Activity
import android.app.Application
import android.os.Bundle

/*
  The app itself (android:name in the manifest). Starts the web services client, the saved session,
  the SQLite cache and the connection watcher, and sends anything still queued from last time.
  Counts the screens on display, so you're online while any Kinnect screen is open and offline as soon as
  the app goes to the background. Also sets up the notification channel and watches for incoming calls.
 */
class KinnectApp : Application() {

    companion object {
        // For code that has no screen of its own (sending pushes)
        lateinit var instance: KinnectApp
            private set

        // true while any Kinnect screen is open
        var isVisible = false
            private set
    }

    private var startedScreens = 0

    override fun onCreate() {
        super.onCreate()
        instance = this
        Api.init(this)
        Account.init(this)
        LocalDb.init(this)
        Net.init(this)
        Push.createChannel(this)
        Sync.kick()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (startedScreens++ == 0) {
                    isVisible = true
                    Presence.appVisible()
                    // Coming back to the app: send anything still waiting straight away
                    Sync.kick()
                    // Incoming calls open their screen straight away while the app is open
                    CallWatcher.start(this@KinnectApp)
                }
            }

            override fun onActivityStopped(activity: Activity) {
                if (--startedScreens == 0) {
                    isVisible = false
                    Presence.appHidden()
                    // In the background, calls arrive as push notifications instead
                    CallWatcher.stop()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
