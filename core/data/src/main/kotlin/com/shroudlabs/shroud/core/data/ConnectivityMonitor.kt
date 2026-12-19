package com.shroudlabs.shroud.core.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import co.touchlab.kermit.Logger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class ConnectivityMonitor(context: Context) {
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private val log = Logger.withTag("ConnectivityMonitor")

    /** True while the default network has validated internet access. */
    val isOnline: Flow<Boolean> = callbackFlow {
        val lock = Any()
        var heardBack = false
        fun report(online: Boolean) = synchronized(lock) {
            heardBack = true
            trySend(online)
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                report(capabilities.hasValidatedInternet())
            }

            override fun onLost(network: Network) {
                report(false)
            }
        }
        connectivityManager.registerDefaultNetworkCallback(callback)
        // The callback never fires while there is no default network. `activeNetwork` can't tell
        // us either: it is null for a moment after process start even when online (API 37).
        launch {
            delay(OFFLINE_GRACE)
            synchronized(lock) { if (!heardBack) trySend(false) }
        }
        awaitClose { connectivityManager.unregisterNetworkCallback(callback) }
    }
        .conflate()
        .distinctUntilChanged()
        .onEach { log.d { "online=$it" } }

    private fun NetworkCapabilities.hasValidatedInternet(): Boolean =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    private companion object {
        val OFFLINE_GRACE = 1.seconds
    }
}
