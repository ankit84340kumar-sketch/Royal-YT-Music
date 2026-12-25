package com.royalyt.music.util.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

enum class ConnectionType(val label: String) {
    WIFI("Wi-Fi"),
    CELLULAR("Mobile Data"),
    ETHERNET("Ethernet"),
    OTHER("Online"),
    NONE("Offline")
}

data class NetworkStatus(
    val isOnline: Boolean = true,
    val connectionType: ConnectionType = ConnectionType.WIFI,
    val isWifiOrUnmetered: Boolean = true,
    val isCellular: Boolean = false,
    val isMetered: Boolean = false,
    val downstreamBandwidthKbps: Int = 20_000,
    val isSlowNetwork: Boolean = false
) {
    val label: String
        get() = when {
            !isOnline -> "Offline"
            isSlowNetwork -> "${connectionType.label} • Slow"
            else -> connectionType.label
        }

    val isWifi: Boolean
        get() = isWifiOrUnmetered

    val isMeteredMobileData: Boolean
        get() = isCellular && isMetered
}

class NetworkMonitor(private val context: Context) {

    private val connectivityManager: ConnectivityManager? =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    fun currentStatus(): NetworkStatus {
        val cm = connectivityManager ?: return NetworkStatus(
            isOnline = true,
            connectionType = ConnectionType.OTHER,
            isWifiOrUnmetered = true
        )
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val network = cm.activeNetwork ?: return NetworkStatus(
                    isOnline = false,
                    connectionType = ConnectionType.NONE,
                    isWifiOrUnmetered = false
                )
                val caps = cm.getNetworkCapabilities(network) ?: return NetworkStatus(
                    isOnline = false,
                    connectionType = ConnectionType.NONE,
                    isWifiOrUnmetered = false
                )
                buildStatusFromCapabilities(caps, cm.isActiveNetworkMetered)
            } else {
                @Suppress("DEPRECATION")
                val info = cm.activeNetworkInfo
                val connected = info != null && info.isConnected
                if (!connected) {
                    NetworkStatus(isOnline = false, connectionType = ConnectionType.NONE, isWifiOrUnmetered = false)
                } else {
                    @Suppress("DEPRECATION")
                    val type = info?.type
                    val isWifi = type == ConnectivityManager.TYPE_WIFI || type == ConnectivityManager.TYPE_ETHERNET
                    val isCell = type == ConnectivityManager.TYPE_MOBILE
                    NetworkStatus(
                        isOnline = true,
                        connectionType = when {
                            type == ConnectivityManager.TYPE_WIFI -> ConnectionType.WIFI
                            type == ConnectivityManager.TYPE_ETHERNET -> ConnectionType.ETHERNET
                            isCell -> ConnectionType.CELLULAR
                            else -> ConnectionType.OTHER
                        },
                        isWifiOrUnmetered = isWifi || !cm.isActiveNetworkMetered,
                        isCellular = isCell,
                        isMetered = cm.isActiveNetworkMetered
                    )
                }
            }
        } catch (_: Exception) {
            NetworkStatus(isOnline = false, connectionType = ConnectionType.NONE, isWifiOrUnmetered = false)
        }
    }

    val networkStatusFlow: Flow<NetworkStatus>
        get() = statusFlow

    fun getCurrentNetworkStatus(): NetworkStatus = currentStatus()

    fun isCurrentlyOnline(): Boolean = currentStatus().isOnline

    val isOnline: Flow<Boolean> = statusFlow.let { flow ->
        kotlinx.coroutines.flow.flow {
            flow.collect { emit(it.isOnline) }
        }.distinctUntilChanged()
    }

    val statusFlow: Flow<NetworkStatus>
        get() = callbackFlow {
            val cm = connectivityManager
            if (cm == null) {
                trySend(NetworkStatus(isOnline = true, connectionType = ConnectionType.OTHER))
                close()
                return@callbackFlow
            }

            trySend(currentStatus())

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    trySend(currentStatus())
                }

                override fun onLost(network: Network) {
                    trySend(currentStatus())
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    trySend(buildStatusFromCapabilities(networkCapabilities, cm.isActiveNetworkMetered))
                }

                override fun onUnavailable() {
                    trySend(NetworkStatus(isOnline = false, connectionType = ConnectionType.NONE, isWifiOrUnmetered = false))
                }
            }

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    cm.registerDefaultNetworkCallback(callback)
                } else {
                    @Suppress("DEPRECATION")
                    cm.registerNetworkCallback(android.net.NetworkRequest.Builder().build(), callback)
                }
            } catch (_: Exception) {
                trySend(currentStatus())
            }

            awaitClose {
                try {
                    cm.unregisterNetworkCallback(callback)
                } catch (_: Exception) {
                }
            }
        }.distinctUntilChanged()

    private fun buildStatusFromCapabilities(
        caps: NetworkCapabilities,
        isMeteredFallback: Boolean
    ): NetworkStatus {
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val hasTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val isOnline = hasInternet || (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && hasTransport)
        if (!isOnline) {
            return NetworkStatus(isOnline = false, connectionType = ConnectionType.NONE, isWifiOrUnmetered = false)
        }
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isCell = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val notMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isMetered = !notMetered && (isCell || isMeteredFallback)

        val connType = when {
            isWifi -> ConnectionType.WIFI
            isEthernet -> ConnectionType.ETHERNET
            isCell -> ConnectionType.CELLULAR
            else -> ConnectionType.OTHER
        }

        val downstreamKbps = caps.linkDownstreamBandwidthKbps.takeIf { it > 0 } ?: if (isCell) 1_500 else 20_000
        val isSlow = downstreamKbps in 1..2_200 || (isCell && downstreamKbps <= 3_500)

        return NetworkStatus(
            isOnline = true,
            connectionType = connType,
            isWifiOrUnmetered = isWifi || isEthernet || !isMetered,
            isCellular = isCell && !isWifi && !isEthernet,
            isMetered = isMetered,
            downstreamBandwidthKbps = downstreamKbps,
            isSlowNetwork = isSlow
        )
    }
}
