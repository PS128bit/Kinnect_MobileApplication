package com.teamsupernova.i230853_i230707

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/*
  Is the phone connected? Watches the connection and, when it comes back, starts the sync of queued actions.
 */
object Net {

    private lateinit var connectivity: ConnectivityManager

    fun init(context: Context) {
        connectivity = context.getSystemService(ConnectivityManager::class.java)
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Changes.notify(Changes.NETWORK)
                Sync.kick()
            }

            override fun onLost(network: Network) = Changes.notify(Changes.NETWORK)
        })
    }

    // Connected to some network (Wi-Fi or mobile data). A laptop hotspot without internet still counts.
    val isOnline: Boolean
        get() {
            if (!::connectivity.isInitialized) return true
            val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
}
