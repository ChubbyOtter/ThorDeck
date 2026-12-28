package com.thordeck.app.data

import android.content.Context
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class AdbDiscoveryStatus {
    SCANNING,
    ACTIVE,
    DISABLED,
    ERROR
}

data class AdbEndpointState(
    val status: AdbDiscoveryStatus = AdbDiscoveryStatus.SCANNING,
    val ipAddress: String? = null,
    val port: Int? = null,
    val serviceName: String? = null,
    val detail: String = "Scanning for Wireless Debugging..."
)

class AdbMdnsDiscovery(context: Context) {

    companion object {
        const val SERVICE_TYPE = "_adb-tls-connect._tcp."
        private const val SETTING_ADB_WIFI_ENABLED = "adb_wifi_enabled"
        private const val PROP_ADB_TLS_PORT = "service.adb.tls.port"
        private const val PROP_ADB_TLS_ENABLE = "persist.adb.tls_server.enable"
        private const val SCAN_TIMEOUT_MS = 4_500L
        private const val RESTART_NSD_DELAY_MS = 180L
        private const val FOREGROUND_SYNC_INTERVAL_MS = 5_000L
    }

    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val probeExecutor = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow(AdbEndpointState())
    val state: StateFlow<AdbEndpointState> = _state.asStateFlow()

    private val sessionCounter = AtomicInteger(0)
    private var isStarted = false
    private var multicastLock: WifiManager.MulticastLock? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var adbWifiObserver: ContentObserver? = null
    private var wifiNetworkCallback: ConnectivityManager.NetworkCallback? = null

    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private val isResolving = AtomicBoolean(false)
    private val discoveredEndpoints = linkedMapOf<String, Pair<String, Int>>()

    private val periodicSyncRunnable = object : Runnable {
        override fun run() {
            if (!isStarted) return
            val sid = sessionCounter.get()
            probeSystemAdbState(sid, allowDisabledOverwrite = true)
            mainHandler.postDelayed(this, FOREGROUND_SYNC_INTERVAL_MS)
        }
    }

    fun start() {
        startInternal(delayNsdMs = 0L)
    }

    fun refresh() {
        // Give Android's NsdService a brief window to finish STOP_DISCOVERY before re-subscribing
        startInternal(delayNsdMs = RESTART_NSD_DELAY_MS)
    }

    fun syncNow() {
        if (!isStarted) return
        probeSystemAdbState(sessionCounter.get(), allowDisabledOverwrite = true)
    }

    fun stop() {
        isStarted = false
        sessionCounter.incrementAndGet()
        mainHandler.removeCallbacksAndMessages(null)
        unregisterSystemObservers()
        stopNsdListener()
        releaseMulticastLock()
        synchronized(resolveQueue) { resolveQueue.clear() }
        synchronized(discoveredEndpoints) { discoveredEndpoints.clear() }
        isResolving.set(false)
    }

    fun shutdown() {
        stop()
        probeExecutor.shutdownNow()
    }

    private fun startInternal(delayNsdMs: Long) {
        val previousRunning = isStarted
        isStarted = true
        val sid = sessionCounter.incrementAndGet()
        mainHandler.removeCallbacksAndMessages(null)

        stopNsdListener()
        synchronized(resolveQueue) { resolveQueue.clear() }
        synchronized(discoveredEndpoints) { discoveredEndpoints.clear() }
        isResolving.set(false)

        if (!previousRunning) {
            registerSystemObservers()
        }

        _state.value = AdbEndpointState(
            status = AdbDiscoveryStatus.SCANNING,
            detail = "Checking Wireless Debugging..."
        )

        acquireMulticastLock()

        // 1. Immediately check local Android Wireless Debugging state & live TLS port
        //    (immune to Android 13 NsdService DAEMON_CLEANUP stopping mdnsd).
        probeSystemAdbState(sid, allowDisabledOverwrite = false)
        scheduleFollowUpProbes(sid)

        // 2. Also listen via NsdManager for live _adb-tls-connect._tcp. mDNS updates
        val startNsdRunnable = Runnable {
            if (isStarted && sessionCounter.get() == sid) {
                startNsdDiscovery(sid)
            }
        }
        if (delayNsdMs > 0L) {
            mainHandler.postDelayed(startNsdRunnable, delayNsdMs)
        } else {
            startNsdRunnable.run()
        }

        // 3. Timeout fallback if neither system probe nor mDNS resolves an active endpoint
        mainHandler.postDelayed({
            if (isStarted && sessionCounter.get() == sid) {
                probeSystemAdbState(sid, allowDisabledOverwrite = true)
            }
        }, SCAN_TIMEOUT_MS)

        // 4. Lightweight periodic sync while foregrounded to catch port rotations
        mainHandler.postDelayed(periodicSyncRunnable, FOREGROUND_SYNC_INTERVAL_MS)
    }

    private fun scheduleFollowUpProbes(sid: Int) {
        for (delay in longArrayOf(400L, 1_200L)) {
            mainHandler.postDelayed({
                if (isStarted && sessionCounter.get() == sid) {
                    probeSystemAdbState(sid, allowDisabledOverwrite = false)
                }
            }, delay)
        }
    }

    private fun registerSystemObservers() {
        if (adbWifiObserver == null) {
            val observer = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    if (!isStarted) return
                    val sid = sessionCounter.get()
                    probeSystemAdbState(sid, allowDisabledOverwrite = true)
                    scheduleFollowUpProbes(sid)
                    // If Wireless Debugging was just turned ON, restart NSD so fresh mDNS records are seen
                    if (isAdbWifiSettingEnabled() == true) {
                        mainHandler.postDelayed({
                            if (isStarted && sessionCounter.get() == sid) {
                                stopNsdListener()
                                mainHandler.postDelayed({
                                    if (isStarted && sessionCounter.get() == sid) {
                                        startNsdDiscovery(sid)
                                    }
                                }, RESTART_NSD_DELAY_MS)
                            }
                        }, 300L)
                    }
                }
            }
            adbWifiObserver = observer
            runCatching {
                appContext.contentResolver.registerContentObserver(
                    Settings.Global.getUriFor(SETTING_ADB_WIFI_ENABLED),
                    false,
                    observer
                )
            }
        }

        if (wifiNetworkCallback == null) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = triggerNetworkSync()
                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                    triggerNetworkSync()
                override fun onLost(network: Network) = triggerNetworkSync()
            }
            wifiNetworkCallback = callback
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            runCatching {
                connectivityManager.registerNetworkCallback(request, callback)
            }
        }
    }

    private fun triggerNetworkSync() {
        mainHandler.post {
            if (!isStarted) return@post
            val sid = sessionCounter.get()
            probeSystemAdbState(sid, allowDisabledOverwrite = true)
            scheduleFollowUpProbes(sid)
        }
    }

    private fun unregisterSystemObservers() {
        adbWifiObserver?.let { observer ->
            runCatching { appContext.contentResolver.unregisterContentObserver(observer) }
        }
        adbWifiObserver = null

        wifiNetworkCallback?.let { callback ->
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
        wifiNetworkCallback = null
    }

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        runCatching {
            multicastLock = wifiManager.createMulticastLock("ThorDeckMdnsLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        multicastLock?.let { lock ->
            if (lock.isHeld) runCatching { lock.release() }
        }
        multicastLock = null
    }

    private fun stopNsdListener() {
        discoveryListener?.let { listener ->
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
    }

    private fun startNsdDiscovery(sid: Int) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!isStarted || sessionCounter.get() != sid) return
                if (serviceInfo.serviceType.contains("_adb-tls-connect")) {
                    synchronized(resolveQueue) {
                        resolveQueue.addLast(serviceInfo)
                    }
                    drainResolveQueue(sid)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (!isStarted || sessionCounter.get() != sid) return
                synchronized(discoveredEndpoints) {
                    discoveredEndpoints.remove(serviceInfo.serviceName)
                }
                // Re-verify against system state instead of blindly marking disabled
                probeSystemAdbState(sid, allowDisabledOverwrite = true)
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (!isStarted || sessionCounter.get() != sid) return
                // Fall back cleanly to system state probe rather than showing an error if ADB is active
                probeSystemAdbState(sid, allowDisabledOverwrite = true)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }

        discoveryListener = listener
        runCatching {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            if (isStarted && sessionCounter.get() == sid) {
                probeSystemAdbState(sid, allowDisabledOverwrite = true)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun drainResolveQueue(sid: Int) {
        if (!isStarted || sessionCounter.get() != sid) return
        if (!isResolving.compareAndSet(false, true)) return
        val next = synchronized(resolveQueue) {
            if (resolveQueue.isEmpty()) null else resolveQueue.removeFirst()
        }
        if (next == null) {
            isResolving.set(false)
            return
        }

        runCatching {
            nsdManager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    isResolving.set(false)
                    if (isStarted && sessionCounter.get() == sid) {
                        drainResolveQueue(sid)
                    }
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host?.hostAddress
                    val port = serviceInfo.port
                    if (isStarted && sessionCounter.get() == sid && !host.isNullOrBlank() && port in 1..65535) {
                        val localIps = getLocalIpv4Addresses()
                        // Strictly accept only this device's own IP (ignore other Android devices on LAN)
                        if (host in localIps || host == "127.0.0.1") {
                            synchronized(discoveredEndpoints) {
                                discoveredEndpoints[serviceInfo.serviceName] = host to port
                            }
                            if (isAdbWifiSettingEnabled() != false) {
                                _state.value = AdbEndpointState(
                                    status = AdbDiscoveryStatus.ACTIVE,
                                    ipAddress = host,
                                    port = port,
                                    serviceName = serviceInfo.serviceName,
                                    detail = "Wireless Debugging active · Tap to copy"
                                )
                            }
                        }
                    }
                    isResolving.set(false)
                    if (isStarted && sessionCounter.get() == sid) {
                        drainResolveQueue(sid)
                    }
                }
            })
        }.onFailure {
            isResolving.set(false)
            if (isStarted && sessionCounter.get() == sid) {
                drainResolveQueue(sid)
            }
        }
    }

    private fun probeSystemAdbState(sid: Int, allowDisabledOverwrite: Boolean) {
        if (probeExecutor.isShutdown) return
        runCatching {
            probeExecutor.execute {
                if (!isStarted || sessionCounter.get() != sid) return@execute

                val wifiAdbEnabled = isAdbWifiSettingEnabled()
                if (wifiAdbEnabled == false) {
                    synchronized(discoveredEndpoints) { discoveredEndpoints.clear() }
                    _state.value = AdbEndpointState(
                        status = AdbDiscoveryStatus.DISABLED,
                        detail = "Wireless Debugging is off"
                    )
                    return@execute
                }

                val tlsPort = readSystemProperty(PROP_ADB_TLS_PORT)?.toIntOrNull()
                val tlsEnabledProp = if (wifiAdbEnabled == null) {
                    readSystemProperty(PROP_ADB_TLS_ENABLE) == "1"
                } else {
                    true
                }

                if (tlsEnabledProp && tlsPort != null && tlsPort in 1..65535) {
                    val localIp = getPreferredLocalIpv4() ?: "127.0.0.1"
                    _state.value = AdbEndpointState(
                        status = AdbDiscoveryStatus.ACTIVE,
                        ipAddress = localIp,
                        port = tlsPort,
                        serviceName = "local-tls",
                        detail = "Wireless Debugging active · Tap to copy"
                    )
                    return@execute
                }

                // Fallback to any verified local mDNS endpoint if system property wasn't populated
                val localIps = getLocalIpv4Addresses()
                val mdnsLocal = synchronized(discoveredEndpoints) {
                    discoveredEndpoints.entries.firstOrNull { (_, pair) ->
                        pair.first in localIps || pair.first == "127.0.0.1"
                    }
                }
                if (mdnsLocal != null) {
                    _state.value = AdbEndpointState(
                        status = AdbDiscoveryStatus.ACTIVE,
                        ipAddress = mdnsLocal.value.first,
                        port = mdnsLocal.value.second,
                        serviceName = mdnsLocal.key,
                        detail = "Wireless Debugging active · Tap to copy"
                    )
                    return@execute
                }

                if (allowDisabledOverwrite) {
                    val detail = if (wifiAdbEnabled == true) {
                        "Waiting for Wireless Debugging port..."
                    } else {
                        "Wireless Debugging off or not advertising"
                    }
                    _state.value = AdbEndpointState(
                        status = AdbDiscoveryStatus.DISABLED,
                        detail = detail
                    )
                }
            }
        }
    }

    private fun isAdbWifiSettingEnabled(): Boolean? {
        return runCatching {
            when (Settings.Global.getInt(appContext.contentResolver, SETTING_ADB_WIFI_ENABLED, -1)) {
                1 -> true
                0 -> false
                else -> null
            }
        }.getOrNull()
    }

    private fun readSystemProperty(name: String): String? {
        return runCatching {
            val process = ProcessBuilder("/system/bin/getprop", name)
                .redirectErrorStream(true)
                .start()
            val value = BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                reader.readLine()?.trim()
            }
            process.waitFor()
            value?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun getPreferredLocalIpv4(): String? {
        var fallback: String? = null
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (nif.name.startsWith("wlan")) return ip
                        if (fallback == null) fallback = ip
                    }
                }
            }
        }
        return fallback
    }

    private fun getLocalIpv4Addresses(): Set<String> {
        val ips = mutableSetOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return ips
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        addr.hostAddress?.let { ips += it }
                    }
                }
            }
        }
        return ips
    }
}
