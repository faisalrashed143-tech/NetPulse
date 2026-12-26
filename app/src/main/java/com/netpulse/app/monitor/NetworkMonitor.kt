package com.netpulse.app.monitor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.CellSignalStrength
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.netpulse.app.data.ConnectionKind
import com.netpulse.app.data.EventLog
import com.netpulse.app.data.LogSeverity
import com.netpulse.app.data.NetworkSnapshot
import com.netpulse.app.data.PrefsManager
import com.netpulse.app.data.SignalQuality
import com.netpulse.app.dns.DnsProbe
import com.netpulse.app.dns.FastDnsVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Battery-first, event-driven network monitor.
 * Uses ConnectivityManager.NetworkCallback instead of constant polling, and only runs
 * lightweight TCP health probes while the app UI is actively visible.
 */
class NetworkMonitor(private val context: Context) {

    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val telephonyManager = appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val prefs = PrefsManager(appContext)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var probeJob: Job? = null
    private var registered = false
    private var lastWasConnected: Boolean? = null
    private var lastKind: ConnectionKind = ConnectionKind.OFFLINE
    private var lastLatencyMs: Int? = null
    private var lastPacketLossPct: Int = 0

    private val _snapshot = MutableStateFlow(NetworkSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handleNetworkEvent("Network connected")
        }

        override fun onLost(network: Network) {
            lastLatencyMs = null
            lastPacketLossPct = 100
            handleNetworkEvent("Network lost")
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            refreshSnapshot(runCheckOnChange = false)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            refreshSnapshot(runCheckOnChange = false)
        }
    }

    fun startForegroundMonitoring() {
        if (!registered) {
            try {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(request, networkCallback)
                registered = true
            } catch (_: Exception) {
            }
        }
        refreshSnapshot(runCheckOnChange = false)
        startProbeLoop()
    }

    fun stopForegroundMonitoring() {
        probeJob?.cancel()
        probeJob = null
        if (registered) {
            try {
                cm.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
            }
            registered = false
        }
    }

    fun runManualCheck() {
        scope.launch {
            performProbe()
            refreshSnapshot(runCheckOnChange = false)
            val snap = _snapshot.value
            val latText = snap.latencyMs?.let { "${it} ms" } ?: "timeout"
            EventLog.add(
                "Health check: ${snap.kind.label} • $latText • ${snap.packetLossPct}% loss",
                if (snap.isWeakWarning) LogSeverity.WARNING else LogSeverity.SUCCESS
            )
        }
    }

    private fun startProbeLoop() {
        probeJob?.cancel()
        probeJob = scope.launch {
            performProbe()
            refreshSnapshot(runCheckOnChange = false)
            while (isActive) {
                val intervalMs = prefs.watchdogIntervalSec * 1000L
                delay(intervalMs)
                performProbe()
                refreshSnapshot(runCheckOnChange = false)
            }
        }
    }

    private fun handleNetworkEvent(eventLabel: String) {
        scope.launch {
            delay(350L) // Brief settle delay for interface switching
            val snap = buildSnapshot()
            _snapshot.value = snap

            val wasConnected = lastWasConnected
            lastWasConnected = snap.connected
            if (wasConnected != snap.connected || lastKind != snap.kind) {
                val sev = when {
                    !snap.connected -> LogSeverity.WARNING
                    snap.hasInternet -> LogSeverity.SUCCESS
                    else -> LogSeverity.WARNING
                }
                EventLog.add("$eventLabel (${snap.kind.label})", sev)
            }
            lastKind = snap.kind

            // Auto-connect Fast DNS only if enabled, disclosure accepted, & OS permission granted
            if (snap.connected &&
                prefs.autoConnect &&
                prefs.vpnConsentAccepted &&
                !FastDnsVpnService.statsFlow.value.isRunning &&
                VpnService.prepare(appContext) == null
            ) {
                EventLog.add("Auto-Connect enabling Fast DNS…", LogSeverity.INFO)
                FastDnsVpnService.start(appContext)
            }

            if (snap.connected) {
                performProbe()
                refreshSnapshot(runCheckOnChange = false)
            }
        }
    }

    private fun performProbe() {
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        if (caps == null) {
            lastLatencyMs = null
            lastPacketLossPct = 100
            return
        }
        val targetIp = prefs.activePreset().primaryIp
        val (avgMs, loss) = DnsProbe.runHealthCheck(
            host = targetIp,
            port = 53,
            samples = 2,
            timeoutMs = 1500
        )
        // Fallback check on 443 in case carrier restricts direct port 53 probes
        if (avgMs == null) {
            val (fallbackMs, fallbackLoss) = DnsProbe.runHealthCheck(
                host = "1.1.1.1",
                port = 443,
                samples = 2,
                timeoutMs = 1500
            )
            lastLatencyMs = fallbackMs
            lastPacketLossPct = fallbackLoss
        } else {
            lastLatencyMs = avgMs
            lastPacketLossPct = loss
        }
    }

    fun refreshSnapshot(runCheckOnChange: Boolean = false) {
        _snapshot.value = buildSnapshot()
        if (runCheckOnChange) {
            runManualCheck()
        }
    }

    private fun buildSnapshot(): NetworkSnapshot {
        val active = findUnderlyingActiveNetwork()
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        val links = active?.let { cm.getLinkProperties(it) }

        if (caps == null) {
            val (diag, warn) = SignalHelper.diagnose(
                connected = false,
                hasInternet = false,
                kind = ConnectionKind.OFFLINE,
                quality = SignalQuality.OFFLINE,
                latencyMs = null,
                packetLossPct = 100,
                romanUrdu = prefs.useRomanUrdu
            )
            return NetworkSnapshot(
                connected = false,
                hasInternet = false,
                kind = ConnectionKind.OFFLINE,
                carrierOrSsid = if (prefs.useRomanUrdu) "Koi network nahi" else "No network",
                signalDbm = null,
                quality = SignalQuality.OFFLINE,
                latencyMs = null,
                packetLossPct = 100,
                diagnosis = diag,
                isWeakWarning = warn
            )
        }

        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isCell = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) || (lastLatencyMs != null && lastPacketLossPct < 100))

        val kind = when {
            isWifi -> ConnectionKind.WIFI
            isCell -> resolveCellularKind()
            isEth -> ConnectionKind.ETHERNET
            else -> ConnectionKind.CELL_OTHER
        }

        val (dbm, label) = when {
            isWifi -> readWifiSignal(caps)
            isCell -> readCellularSignal()
            else -> null to (if (isEth) "Ethernet" else "Connected")
        }

        val quality = when {
            !hasInternet && lastPacketLossPct >= 100 -> SignalQuality.POOR
            dbm != null && isWifi -> SignalHelper.classifyWifiDbm(dbm)
            dbm != null && isCell -> SignalHelper.classifyCellularDbm(dbm)
            lastLatencyMs != null && lastLatencyMs!! <= 80 -> SignalQuality.GOOD
            lastLatencyMs != null && lastLatencyMs!! <= 180 -> SignalQuality.FAIR
            lastLatencyMs != null -> SignalQuality.POOR
            else -> SignalQuality.FAIR
        }

        val privateDnsActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            links?.isPrivateDnsActive == true
        } else {
            false
        }
        val privateDnsServer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            links?.privateDnsServerName
        } else {
            null
        }

        val (diag, warn) = SignalHelper.diagnose(
            connected = true,
            hasInternet = hasInternet,
            kind = kind,
            quality = quality,
            latencyMs = lastLatencyMs,
            packetLossPct = lastPacketLossPct,
            romanUrdu = prefs.useRomanUrdu
        )

        return NetworkSnapshot(
            connected = true,
            hasInternet = hasInternet,
            kind = kind,
            carrierOrSsid = label,
            signalDbm = dbm,
            quality = quality,
            latencyMs = lastLatencyMs,
            packetLossPct = lastPacketLossPct,
            privateDnsActive = privateDnsActive,
            privateDnsServer = privateDnsServer,
            diagnosis = diag,
            isWeakWarning = warn
        )
    }

    /**
     * Prefers the underlying non-VPN physical transport (Wi-Fi/Cellular) so signal stats
     * remain accurate even while the local Fast DNS tunnel is active.
     */
    @Suppress("DEPRECATION")
    private fun findUnderlyingActiveNetwork(): Network? {
        val active = cm.activeNetwork ?: return null
        val activeCaps = cm.getNetworkCapabilities(active) ?: return null
        if (!activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return active

        return cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net) ?: return@firstOrNull false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } ?: active
    }

    @Suppress("DEPRECATION")
    private fun readWifiSignal(caps: NetworkCapabilities): Pair<Int?, String> {
        val rssiFromCaps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            caps.signalStrength.takeIf { it != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED && it in -127..-1 }
        } else {
            null
        }
        val info = try {
            wifiManager?.connectionInfo
        } catch (_: Exception) {
            null
        }
        val rssi = rssiFromCaps ?: info?.rssi?.takeIf { it in -127..-1 }
        val ssid = info?.ssid
            ?.removePrefix("\"")
            ?.removeSuffix("\"")
            ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
            ?: "Wi-Fi"
        return rssi to ssid
    }

    @SuppressLint("MissingPermission")
    private fun readCellularSignal(): Pair<Int?, String> {
        val carrier = try {
            telephonyManager?.networkOperatorName?.takeIf { it.isNotBlank() } ?: "Mobile Data"
        } catch (_: Exception) {
            "Mobile Data"
        }

        val dbm = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val strengths: List<CellSignalStrength>? = telephonyManager?.signalStrength?.cellSignalStrengths
                strengths?.firstOrNull()?.dbm?.takeIf { it in -140..-30 }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
        return dbm to carrier
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun resolveCellularKind(): ConnectionKind {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return ConnectionKind.CELL_OTHER

        return try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                telephonyManager?.dataNetworkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
            } else {
                telephonyManager?.networkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
            }
            when (type) {
                TelephonyManager.NETWORK_TYPE_NR -> ConnectionKind.CELL_5G
                TelephonyManager.NETWORK_TYPE_LTE,
                TelephonyManager.NETWORK_TYPE_IWLAN -> ConnectionKind.CELL_4G
                TelephonyManager.NETWORK_TYPE_UMTS,
                TelephonyManager.NETWORK_TYPE_EVDO_0,
                TelephonyManager.NETWORK_TYPE_EVDO_A,
                TelephonyManager.NETWORK_TYPE_HSDPA,
                TelephonyManager.NETWORK_TYPE_HSUPA,
                TelephonyManager.NETWORK_TYPE_HSPA,
                TelephonyManager.NETWORK_TYPE_EVDO_B,
                TelephonyManager.NETWORK_TYPE_EHRPD,
                TelephonyManager.NETWORK_TYPE_HSPAP,
                TelephonyManager.NETWORK_TYPE_TD_SCDMA -> ConnectionKind.CELL_3G
                TelephonyManager.NETWORK_TYPE_GPRS,
                TelephonyManager.NETWORK_TYPE_EDGE,
                TelephonyManager.NETWORK_TYPE_CDMA,
                TelephonyManager.NETWORK_TYPE_1xRTT,
                TelephonyManager.NETWORK_TYPE_IDEN -> ConnectionKind.CELL_2G
                else -> ConnectionKind.CELL_OTHER
            }
        } catch (_: Exception) {
            ConnectionKind.CELL_OTHER
        }
    }
}
