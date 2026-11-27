package com.shik.app.connection

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.SoftApConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/** Owns the LocalOnlyHotspot reservation and the sender's process-wide Wi-Fi binding. */
class ShikNetworkManager(context: Context) {
    private val appContext = context.applicationContext
    private val wifi = appContext.getSystemService(WifiManager::class.java)
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var hotspotCallback: WifiManager.LocalOnlyHotspotCallback? = null
    private var addressDiscovery: Runnable? = null
    private var stopRequested = false
    private var hotspotGeneration = 0L
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var boundNetwork: Network? = null

    data class HotspotInfo(
        val ssid: String,
        val password: String,
        val securityMode: String,
        val ipAddress: String,
        val port: Int
    )

    /**
     * Starts a local-only hotspot and waits for a newly assigned private IPv4 address.
     * The public hotspot reservation provides SSID/passphrase but does not expose a
     * documented gateway address. We compare interface addresses before/after start and
     * fail closed if a unique new private address cannot be identified.
     *
     * [onReady] is delivered at most once. [onHotspotStopped] reports a later system stop.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    fun startReceiverHotspot(
        port: Int = DEFAULT_PORT,
        onHotspotStopped: () -> Unit = {},
        onReady: (Result<HotspotInfo>) -> Unit
    ) {
        if (hotspotReservation != null || hotspotCallback != null) {
            onReady(Result.failure(IllegalStateException("A Shik hotspot is already starting or active.")))
            return
        }
        val wifiManager = wifi
        if (wifiManager == null) {
            onReady(Result.failure(IllegalStateException("Wi-Fi service is unavailable on this device.")))
            return
        }
        if (port !in 1..65535) {
            onReady(Result.failure(IllegalArgumentException("Invalid TCP port.")))
            return
        }

        val delivered = AtomicBoolean(false)
        fun deliver(result: Result<HotspotInfo>) {
            if (delivered.compareAndSet(false, true)) onReady(result)
        }

        stopRequested = false
        val generation = ++hotspotGeneration
        val addressesBefore = snapshotPrivateIpv4Addresses()
        val callback = object : WifiManager.LocalOnlyHotspotCallback() {
            override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                if (generation != hotspotGeneration || stopRequested) {
                    runCatching { reservation.close() }
                    return
                }
                hotspotReservation = reservation
                val configurationResult = runCatching { reservation.softApConfiguration }
                if (configurationResult.isFailure) {
                    failHotspot(
                        configurationResult.exceptionOrNull() ?: IllegalStateException("Could not read hotspot configuration."),
                        ::deliver
                    )
                    return
                }
                val configuration = configurationResult.getOrThrow()
                val ssid = configuration.ssid.orEmpty()
                val passphrase = configuration.passphrase.orEmpty()
                val securityMode = when (configuration.securityType) {
                    SoftApConfiguration.SECURITY_TYPE_WPA2_PSK,
                    SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION -> ShikConnectionPayload.WIFI_SECURITY_WPA2
                    SoftApConfiguration.SECURITY_TYPE_WPA3_SAE -> ShikConnectionPayload.WIFI_SECURITY_WPA3
                    else -> null
                }
                if (ssid.isBlank() || ssid.toByteArray(Charsets.UTF_8).size > 32 ||
                    !isValidWifiPassphrase(passphrase) || securityMode == null) {
                    failHotspot(IllegalStateException("The hotspot did not provide a supported secured Wi-Fi configuration."), ::deliver)
                    return
                }

                val startedAt = android.os.SystemClock.elapsedRealtime()
                val discovery = object : Runnable {
                    override fun run() {
                        if (generation != hotspotGeneration || hotspotReservation !== reservation || stopRequested) return
                        val address = findNewPrivateIpv4Address(addressesBefore)
                        if (address != null) {
                            addressDiscovery = null
                            hotspotCallback = null
                            deliver(Result.success(HotspotInfo(ssid, passphrase, securityMode, address, port)))
                        } else if (android.os.SystemClock.elapsedRealtime() - startedAt >= ADDRESS_DISCOVERY_TIMEOUT_MS) {
                            failHotspot(
                                IllegalStateException("Could not reliably identify the hotspot's new IPv4 address on this device."),
                                ::deliver
                            )
                        } else {
                            mainHandler.postDelayed(this, ADDRESS_DISCOVERY_INTERVAL_MS)
                        }
                    }
                }
                addressDiscovery = discovery
                mainHandler.post(discovery)
            }

            override fun onFailed(reason: Int) {
                if (generation != hotspotGeneration) return
                hotspotGeneration++
                stopRequested = true
                hotspotCallback = null
                hotspotReservation = null
                val detail = when (reason) {
                    WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE ->
                        "Turn off your regular mobile hotspot/tethering first, then try again."
                    WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED ->
                        "Local hotspot is restricted by device policy."
                    WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL ->
                        "No Wi-Fi channel is currently available for local hotspot."
                    else -> "Local-only hotspot failed (reason $reason)."
                }
                deliver(Result.failure(IllegalStateException(detail)))
            }

            override fun onStopped() {
                if (generation != hotspotGeneration) return
                hotspotReservation = null
                hotspotCallback = null
                addressDiscovery?.let { mainHandler.removeCallbacks(it) }
                addressDiscovery = null
                val wasRequested = stopRequested
                stopRequested = false
                hotspotGeneration++
                if (!delivered.get()) {
                    deliver(Result.failure(IllegalStateException("The local hotspot stopped before it became ready.")))
                } else if (!wasRequested) {
                    onHotspotStopped()
                }
            }
        }

        hotspotCallback = callback
        try {
            wifiManager.startLocalOnlyHotspot(callback, mainHandler)
        } catch (t: Throwable) {
            hotspotCallback = null
            stopRequested = true
            hotspotGeneration++
            deliver(Result.failure(t))
        }
    }

    private fun failHotspot(error: Throwable, deliver: (Result<HotspotInfo>) -> Unit) {
        stopRequested = true
        hotspotGeneration++
        addressDiscovery?.let { mainHandler.removeCallbacks(it) }
        addressDiscovery = null
        hotspotCallback = null
        runCatching { hotspotReservation?.close() }
        hotspotReservation = null
        deliver(Result.failure(error))
    }

    /** Requests the receiver SSID and binds app sockets to the resulting local-only network. */
    fun connectSender(
        ssid: String,
        password: String,
        securityMode: String,
        onResult: (Result<Network>) -> Unit,
        onConnectionLost: () -> Unit = {}
    ) {
        disconnectSender()
        val connectivityManager = connectivity
        if (connectivityManager == null) {
            onResult(Result.failure(IllegalStateException("Connectivity service is unavailable on this device.")))
            return
        }
        if (ssid.isBlank() || ssid.toByteArray(Charsets.UTF_8).size > 32 || !isValidWifiPassphrase(password) ||
            securityMode !in setOf(ShikConnectionPayload.WIFI_SECURITY_WPA2, ShikConnectionPayload.WIFI_SECURITY_WPA3)) {
            onResult(Result.failure(IllegalArgumentException("Invalid receiver Wi-Fi credentials.")))
            return
        }

        val specifier = try {
            val builder = WifiNetworkSpecifier.Builder().setSsid(ssid)
            when (securityMode) {
                ShikConnectionPayload.WIFI_SECURITY_WPA2 -> builder.setWpa2Passphrase(password)
                ShikConnectionPayload.WIFI_SECURITY_WPA3 -> builder.setWpa3Passphrase(password)
            }
            builder.build()
        } catch (t: Throwable) {
            onResult(Result.failure(t))
            return
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()

        val delivered = AtomicBoolean(false)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val bound = runCatching { connectivityManager.bindProcessToNetwork(network) }.getOrDefault(false)
                if (bound) {
                    boundNetwork = network
                    if (delivered.compareAndSet(false, true)) onResult(Result.success(network))
                } else {
                    runCatching { connectivityManager.unregisterNetworkCallback(this) }
                    if (networkCallback === this) networkCallback = null
                    if (delivered.compareAndSet(false, true)) {
                        onResult(Result.failure(IllegalStateException("Could not bind app traffic to the local Wi-Fi network.")))
                    }
                }
            }

            override fun onUnavailable() {
                runCatching { connectivityManager.unregisterNetworkCallback(this) }
                if (networkCallback === this) networkCallback = null
                if (delivered.compareAndSet(false, true)) {
                    onResult(Result.failure(IllegalStateException("Wi-Fi connection was declined or unavailable.")))
                }
            }

            override fun onLost(network: Network) {
                if (boundNetwork == network) {
                    runCatching { connectivityManager.bindProcessToNetwork(null) }
                    boundNetwork = null
                    onConnectionLost()
                }
                runCatching { connectivityManager.unregisterNetworkCallback(this) }
                if (networkCallback === this) networkCallback = null
            }
        }

        networkCallback = callback
        try {
            connectivityManager.requestNetwork(request, callback, mainHandler, NETWORK_REQUEST_TIMEOUT_MS)
        } catch (t: Throwable) {
            networkCallback = null
            if (delivered.compareAndSet(false, true)) onResult(Result.failure(t))
        }
    }

    fun disconnectSender() {
        connectivity?.let { manager ->
            networkCallback?.let { runCatching { manager.unregisterNetworkCallback(it) } }
            runCatching { manager.bindProcessToNetwork(null) }
        }
        networkCallback = null
        boundNetwork = null
    }

    fun stopReceiverHotspot() {
        stopRequested = true
        hotspotGeneration++
        addressDiscovery?.let { mainHandler.removeCallbacks(it) }
        addressDiscovery = null
        hotspotCallback = null
        runCatching { hotspotReservation?.close() }
        hotspotReservation = null
    }

    fun release() {
        disconnectSender()
        stopReceiverHotspot()
    }

    private fun snapshotPrivateIpv4Addresses(): Set<String> = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { iface -> Collections.list(iface.inetAddresses) }
            .filterIsInstance<Inet4Address>()
            .filter(::isUsablePrivateAddress)
            .mapNotNull { it.hostAddress }
            .toSet()
    }.getOrDefault(emptySet())

    private fun findNewPrivateIpv4Address(before: Set<String>): String? = runCatching {
        val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
        val entries = interfaces.flatMap { iface ->
            Collections.list(iface.inetAddresses)
                .filterIsInstance<Inet4Address>()
                .filter(::isUsablePrivateAddress)
                .mapNotNull { address -> address.hostAddress?.takeIf { it !in before }?.let { iface.name.lowercase() to it } }
        }
        val preferredNames = listOf("ap0", "softap0", "swlan0", "wlan1", "wlan2", "wlan0")
        for (name in preferredNames) {
            val matches = entries.filter { it.first == name }.map { it.second }.distinct()
            if (matches.size == 1) return@runCatching matches.single()
            if (matches.size > 1) return@runCatching null
        }
        val preferredPrefixes = listOf("ap", "softap", "swlan", "p2p", "wlan")
        for (prefix in preferredPrefixes) {
            val matches = entries.filter { it.first.startsWith(prefix) }.map { it.second }.distinct()
            if (matches.size == 1) return@runCatching matches.single()
        }
        entries.map { it.second }.distinct().singleOrNull()
    }.getOrNull()

    private fun isUsablePrivateAddress(address: Inet4Address): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isMulticastAddress) return false
        return address.isSiteLocalAddress
    }

    private fun isValidWifiPassphrase(value: String): Boolean =
        value.length in 8..63 && value.all { it.code in 0x20..0x7E }

    companion object {
        const val DEFAULT_PORT = 45872
        private const val ADDRESS_DISCOVERY_TIMEOUT_MS = 15_000L
        private const val ADDRESS_DISCOVERY_INTERVAL_MS = 200L
        private const val NETWORK_REQUEST_TIMEOUT_MS = 60_000
    }
}
