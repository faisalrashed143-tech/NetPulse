package com.netpulse.app.data

enum class SignalQuality(val bars: Int, val label: String) {
    OFFLINE(0, "Offline"),
    POOR(1, "Weak"),
    FAIR(2, "Fair"),
    GOOD(3, "Good"),
    EXCELLENT(4, "Strong")
}

enum class ConnectionKind(val label: String) {
    OFFLINE("Offline"),
    WIFI("Wi-Fi"),
    CELL_5G("5G"),
    CELL_4G("4G LTE"),
    CELL_3G("3G"),
    CELL_2G("2G"),
    CELL_OTHER("Mobile Data"),
    ETHERNET("Ethernet")
}

data class NetworkSnapshot(
    val connected: Boolean = false,
    val hasInternet: Boolean = false,
    val kind: ConnectionKind = ConnectionKind.OFFLINE,
    val carrierOrSsid: String = "No network",
    val signalDbm: Int? = null,
    val quality: SignalQuality = SignalQuality.OFFLINE,
    val latencyMs: Int? = null,
    val packetLossPct: Int = 0,
    val privateDnsActive: Boolean = false,
    val privateDnsServer: String? = null,
    val diagnosis: String = "Checking connection…",
    val isWeakWarning: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class VpnStats(
    val isRunning: Boolean = false,
    val activeDnsName: String = "Cloudflare",
    val activePrimaryIp: String = "1.1.1.1",
    val activeSecondaryIp: String = "1.0.0.1",
    val queriesTotal: Long = 0L,
    val cacheHits: Long = 0L,
    val fallbacks: Long = 0L,
    val timeouts: Long = 0L,
    val lastDnsMs: Int? = null,
    val connectedSinceMs: Long? = null
) {
    val cacheHitRatePct: Int
        get() = if (queriesTotal <= 0L) 0 else ((cacheHits * 100L) / queriesTotal).toInt().coerceIn(0, 100)
}

enum class LogSeverity { INFO, SUCCESS, WARNING, ERROR }

data class EventLogEntry(
    val timestampMs: Long,
    val message: String,
    val severity: LogSeverity = LogSeverity.INFO
)
