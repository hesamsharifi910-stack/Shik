package com.shik.app.connection

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns multi-path Wi-Fi discovery and binding:
 * 1) High-speed shared Wi-Fi LAN probing when both devices share the same AP/router.
 * 2) LocalOnlyHotspot (preferred direct link when AP is unavailable or slower).
 * 3) Wi-Fi Direct (WifiP2pManager autonomous Group Owner) fallback if LocalOnlyHotspot is blocked.
 */
class ShikNetworkManager(context: Context) {
    private val appContext = context.applicationContext
    private val wifi = appContext.getSystemService(WifiManager::class.java)
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    private val wifiP2p = appContext.getSystemService(WifiP2pManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val discoveryExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "Shik-NetDiscovery").apply { isDaemon = true }
    }

    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var hotspotCallback: WifiManager.LocalOnlyHotspotCallback? = null
    private var p2pChannel: WifiP2pManager.Channel? = null
    private var p2pGroupActive = false
    private var addressDiscoveryTask: ScheduledFuture<*>? = null
    private var stopRequested = false
    private var hotspotGeneration = 0L
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var boundNetwork: Network? = null

    enum class RouteKind(val label: String) {
        WIFI_LAN("Wi-Fi LAN"),
        LOCAL_HOTSPOT("Wi-Fi Direct / Hotspot"),
        WIFI_DIRECT("Wi-Fi Direct")
    }

    data class WifiLanInfo(
        val ipAddress: String,
        val linkMbps: Int,
        val frequencyMhz: Int,
        val isHighBand: Boolean
    )

    data class HotspotInfo(
        val ssid: String,
        val password: String,
        val securityMode: String,
        val ipAddress: String,
        val port: Int,
        val routeKind: RouteKind = RouteKind.LOCAL_HOTSPOT,
        val lanIpAddress: String? = null,
        val linkMbps: Int = 0
    )

    /** Inspects the currently connected Wi-Fi LAN interface and link speed without dropping connectivity. */
    fun detectActiveWifiLan(): WifiLanInfo? = runCatching {
        val manager = connectivity ?: return@runCatching null
        val wifiNetwork = manager.allNetworks.firstOrNull { net ->
            val caps = manager.getNetworkCapabilities(net) ?: return@firstOrNull false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        } ?: return@runCatching null

        val linkProps = manager.getLinkProperties(wifiNetwork) ?: return@runCatching null
        val ipv4 = linkProps.linkAddresses
            .mapNotNull { it.address as? Inet4Address }
            .firstOrNull(::isUsablePrivateAddress)
            ?.hostAddress
            ?: return@runCatching null

        val caps = manager.getNetworkCapabilities(wifiNetwork)
        val info = @Suppress("DEPRECATION") wifi?.connectionInfo
        val linkSpeed = listOfNotNull(
            info?.linkSpeed?.takeIf { it > 0 },
            caps?.linkDownstreamBandwidthKbps?.takeIf { it > 0 }?.div(1000)
        ).maxOrNull() ?: 0
        val frequency = @Suppress("DEPRECATION") (info?.frequency ?: 0)
        WifiLanInfo(
            ipAddress = ipv4,
            linkMbps = linkSpeed,
            frequencyMhz = frequency,
            isHighBand = frequency >= 4900
        )
    }.getOrNull()

    /** Fast non-blocking-style TCP reachability probe bound explicitly to the active Wi-Fi LAN network. */
    fun probeLanReachability(host: String, port: Int, timeoutMs: Int = LAN_PROBE_TIMEOUT_MS): Boolean {
        if (!ShikConnectionPayload.isPrivateIpv4(host) || port !in 1..65535) return false
        val manager = connectivity ?: return false
        val wifiNetwork = manager.allNetworks.firstOrNull { net ->
            val caps = manager.getNetworkCapabilities(net) ?: return@firstOrNull false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } ?: return false

        val socket = runCatching { wifiNetwork.socketFactory.createSocket() }.getOrNull() ?: Socket()
        return try {
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { socket.close() }
        }
    }

    /** Reads the active/bound Wi-Fi link speed in Mbps when available for UI route diagnostics. */
    fun resolveSenderLinkBandwidthMbps(): Int = runCatching {
        val manager = connectivity
        val target = boundNetwork ?: manager?.allNetworks?.firstOrNull { net ->
            manager.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        val capsMbps = target?.let {
            manager?.getNetworkCapabilities(it)?.linkDownstreamBandwidthKbps?.div(1000)
        }?.takeIf { it > 0 } ?: 0
        val wifiMbps = @Suppress("DEPRECATION") (wifi?.connectionInfo?.linkSpeed ?: 0).takeIf { it > 0 } ?: 0
        maxOf(wifiMbps, capsMbps)
    }.getOrDefault(0)

    /**
     * Starts a local-only hotspot (and falls back to Wi-Fi Direct autonomous group if blocked),
     * while capturing any active Wi-Fi LAN endpoint so peers on the same router can connect directly.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    fun startReceiverHotspot(
        port: Int = DEFAULT_PORT,
        onHotspotStopped: () -> Unit = {},
        onReady: (Result<HotspotInfo>) -> Unit
    ) {
        if (hotspotReservation != null || hotspotCallback != null || p2pGroupActive) {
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

        val activeLan = detectActiveWifiLan()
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
                    else -> if (isValidWifiPassphrase(passphrase)) ShikConnectionPayload.WIFI_SECURITY_WPA2 else null
                }
                if (ssid.isBlank() || ssid.toByteArray(Charsets.UTF_8).size > 32 ||
                    !isValidWifiPassphrase(passphrase) || securityMode == null) {
                    failHotspot(IllegalStateException("The hotspot did not provide a supported secured Wi-Fi configuration."), ::deliver)
                    return
                }

                val startedAt = android.os.SystemClock.elapsedRealtime()
                addressDiscoveryTask?.cancel(false)
                addressDiscoveryTask = discoveryExecutor.scheduleWithFixedDelay({
                    if (generation != hotspotGeneration || hotspotReservation !== reservation || stopRequested) {
                        addressDiscoveryTask?.cancel(false)
                        return@scheduleWithFixedDelay
                    }
                    val address = findNewPrivateIpv4Address(addressesBefore)
                    if (address != null) {
                        addressDiscoveryTask?.cancel(false)
                        addressDiscoveryTask = null
                        hotspotCallback = null
                        val currentLinkMbps = activeLan?.linkMbps?.takeIf { it > 0 }
                            ?: (@Suppress("DEPRECATION") wifiManager.connectionInfo?.linkSpeed ?: 0).coerceAtLeast(0)
                        mainHandler.post {
                            deliver(
                                Result.success(
                                    HotspotInfo(
                                        ssid = ssid,
                                        password = passphrase,
                                        securityMode = securityMode,
                                        ipAddress = address,
                                        port = port,
                                        routeKind = RouteKind.LOCAL_HOTSPOT,
                                        lanIpAddress = activeLan?.ipAddress,
                                        linkMbps = currentLinkMbps
                                    )
                                )
                            )
                        }
                    } else if (android.os.SystemClock.elapsedRealtime() - startedAt >= ADDRESS_DISCOVERY_TIMEOUT_MS) {
                        addressDiscoveryTask?.cancel(false)
                        addressDiscoveryTask = null
                        mainHandler.post {
                            failHotspot(
                                IllegalStateException("Could not reliably identify the hotspot's new IPv4 address on this device."),
                                ::deliver
                            )
                        }
                    }
                }, 0L, ADDRESS_DISCOVERY_INTERVAL_MS, TimeUnit.MILLISECONDS)
            }

            override fun onFailed(reason: Int) {
                if (generation != hotspotGeneration) return
                addressDiscoveryTask?.cancel(false)
                addressDiscoveryTask = null
                hotspotCallback = null
                hotspotReservation = null

                // Try Wi-Fi Direct autonomous Group Owner as secondary high-speed P2P path
                if (!stopRequested && hasNearbyOrLocationPermission()) {
                    tryStartWifiDirectGroup(
                        generation = generation,
                        port = port,
                        addressesBefore = addressesBefore,
                        activeLan = activeLan,
                        fallbackReason = reason,
                        deliver = ::deliver
                    )
                    return
                }

                hotspotGeneration++
                stopRequested = true
                deliver(Result.failure(IllegalStateException(localHotspotErrorDetail(reason))))
            }

            override fun onStopped() {
                if (generation != hotspotGeneration) return
                hotspotReservation = null
                hotspotCallback = null
                addressDiscoveryTask?.cancel(false)
                addressDiscoveryTask = null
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
            if (!stopRequested && hasNearbyOrLocationPermission()) {
                tryStartWifiDirectGroup(
                    generation = generation,
                    port = port,
                    addressesBefore = addressesBefore,
                    activeLan = activeLan,
                    fallbackReason = -1,
                    deliver = ::deliver,
                    rootCause = t
                )
            } else {
                stopRequested = true
                hotspotGeneration++
                deliver(Result.failure(t))
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun tryStartWifiDirectGroup(
        generation: Long,
        port: Int,
        addressesBefore: Set<String>,
        activeLan: WifiLanInfo?,
        fallbackReason: Int,
        deliver: (Result<HotspotInfo>) -> Unit,
        rootCause: Throwable? = null
    ) {
        val manager = wifiP2p
        if (manager == null || !hasNearbyOrLocationPermission()) {
            hotspotGeneration++
            stopRequested = true
            deliver(Result.failure(rootCause ?: IllegalStateException(localHotspotErrorDetail(fallbackReason))))
            return
        }
        val channel = manager.initialize(appContext, Looper.getMainLooper(), null)
        p2pChannel = channel
        manager.createGroup(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                if (generation != hotspotGeneration || stopRequested) {
                    runCatching { manager.removeGroup(channel, null) }
                    return
                }
                p2pGroupActive = true
                pollWifiDirectGroupInfo(manager, channel, generation, port, addressesBefore, activeLan, 0, deliver)
            }

            override fun onFailure(reason: Int) {
                if (generation != hotspotGeneration) return
                p2pGroupActive = false
                hotspotGeneration++
                stopRequested = true
                deliver(Result.failure(rootCause ?: IllegalStateException(localHotspotErrorDetail(fallbackReason))))
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun pollWifiDirectGroupInfo(
        manager: WifiP2pManager,
        channel: WifiP2pManager.Channel,
        generation: Long,
        port: Int,
        addressesBefore: Set<String>,
        activeLan: WifiLanInfo?,
        attempt: Int,
        deliver: (Result<HotspotInfo>) -> Unit
    ) {
        if (generation != hotspotGeneration || stopRequested) return
        manager.requestGroupInfo(channel) { group: WifiP2pGroup? ->
            if (generation != hotspotGeneration || stopRequested) return@requestGroupInfo
            val ssid = group?.networkName.orEmpty()
            val password = group?.passphrase.orEmpty()
            val ip = findNewPrivateIpv4Address(addressesBefore)
            if (ssid.isNotBlank() && isValidWifiPassphrase(password) && ip != null) {
                deliver(
                    Result.success(
                        HotspotInfo(
                            ssid = ssid,
                            password = password,
                            securityMode = ShikConnectionPayload.WIFI_SECURITY_WPA2,
                            ipAddress = ip,
                            port = port,
                            routeKind = RouteKind.WIFI_DIRECT,
                            lanIpAddress = activeLan?.ipAddress,
                            linkMbps = activeLan?.linkMbps ?: 0
                        )
                    )
                )
            } else if (attempt < 24) {
                mainHandler.postDelayed({
                    pollWifiDirectGroupInfo(manager, channel, generation, port, addressesBefore, activeLan, attempt + 1, deliver)
                }, 200L)
            } else {
                stopReceiverHotspot()
                deliver(Result.failure(IllegalStateException("Could not initialize Wi-Fi Direct group address.")))
            }
        }
    }

    private fun hasNearbyOrLocationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.NEARBY_WIFI_DEVICES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun localHotspotErrorDetail(reason: Int): String = when (reason) {
        WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE ->
            "Turn off your regular mobile hotspot/tethering first, then try again."
        WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED ->
            "Local hotspot is restricted by device policy."
        WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL ->
            "No Wi-Fi channel is currently available for local hotspot."
        else -> "Local-only hotspot failed (reason $reason)."
    }

    private fun failHotspot(error: Throwable, deliver: (Result<HotspotInfo>) -> Unit) {
        stopRequested = true
        hotspotGeneration++
        addressDiscoveryTask?.cancel(false)
        addressDiscoveryTask = null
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

    @SuppressLint("MissingPermission")
    fun stopReceiverHotspot() {
        stopRequested = true
        hotspotGeneration++
        addressDiscoveryTask?.cancel(false)
        addressDiscoveryTask = null
        hotspotCallback = null
        runCatching { hotspotReservation?.close() }
        hotspotReservation = null
        if (p2pGroupActive) {
            p2pGroupActive = false
            val channel = p2pChannel
            if (channel != null) {
                runCatching { wifiP2p?.removeGroup(channel, null) }
            }
        }
        p2pChannel = null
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
        val preferredNames = listOf("ap0", "ap1", "softap0", "swlan0", "wlan_ap0", "ap_br0", "wlan1", "wlan2", "wlan0")
        for (name in preferredNames) {
            val matches = entries.filter { it.first == name }.map { it.second }.distinct()
            if (matches.size == 1) return@runCatching matches.single()
            if (matches.size > 1) return@runCatching matches.firstOrNull { it.startsWith("192.168.") } ?: matches.first()
        }
        val preferredPrefixes = listOf("ap", "softap", "swlan", "wlan_ap", "ap_br", "p2p", "wlan")
        for (prefix in preferredPrefixes) {
            val matches = entries.filter { it.first.startsWith(prefix) }.map { it.second }.distinct()
            if (matches.size == 1) return@runCatching matches.single()
            if (matches.size > 1) return@runCatching matches.firstOrNull { it.startsWith("192.168.") } ?: matches.first()
        }
        val allNew = entries.map { it.second }.distinct()
        allNew.singleOrNull() ?: allNew.firstOrNull { it.startsWith("192.168.") }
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
        private const val ADDRESS_DISCOVERY_INTERVAL_MS = 50L
        private const val NETWORK_REQUEST_TIMEOUT_MS = 60_000
        private const val LAN_PROBE_TIMEOUT_MS = 450
    }
}
