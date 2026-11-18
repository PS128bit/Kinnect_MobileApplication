package com.teamsupernova.i230853_i230707

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/*
  "Something changed, read it again from SQLite": the sync and the stores call notify(), open screens listen.
  Listeners always run on the main thread. listen(owner, …) stops by itself when the screen is destroyed.
 */
object Changes {

    const val ME = "me"
    const val FRIENDS = "friends"
    const val POSTS = "posts"
    const val NOTIFICATIONS = "notifications"
    const val COMMENTS = "comments"
    const val STORIES = "stories"
    const val CHATS = "chats"
    const val MESSAGES = "messages"
    const val LISTINGS = "listings"
    // The sync queue changed (an action was added or sent)
    const val SYNC = "sync"
    const val NETWORK = "network"

    private val mainThread = Handler(Looper.getMainLooper())
    private val listeners = mutableMapOf<String, MutableList<() -> Unit>>()

    fun notify(key: String) {
        mainThread.post { listeners[key]?.toList()?.forEach { it() } }
    }

    // Returns a function that stops listening
    fun listen(key: String, listener: () -> Unit): () -> Unit {
        listeners.getOrPut(key) { mutableListOf() }.add(listener)
        return { listeners[key]?.remove(listener) }
    }

    fun listen(owner: LifecycleOwner, vararg keys: String, listener: () -> Unit) {
        val stops = keys.map { listen(it, listener) }
        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = stops.forEach { it() }
        })
    }
}
