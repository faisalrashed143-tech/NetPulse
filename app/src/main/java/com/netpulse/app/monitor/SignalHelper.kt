package com.netpulse.app.monitor

import com.netpulse.app.data.ConnectionKind
import com.netpulse.app.data.SignalQuality

/**
 * Pure Kotlin helper for interpreting signal dBm, latency, and packet loss into
 * clear status ratings and honest diagnostics (English or Roman Urdu).
 */
object SignalHelper {

    fun classifyWifiDbm(dbm: Int): SignalQuality = when {
        dbm >= -55 -> SignalQuality.EXCELLENT
        dbm >= -67 -> SignalQuality.GOOD
        dbm >= -78 -> SignalQuality.FAIR
        else -> SignalQuality.POOR
    }

    fun classifyCellularDbm(dbm: Int): SignalQuality = when {
        dbm >= -85 -> SignalQuality.EXCELLENT
        dbm >= -98 -> SignalQuality.GOOD
        dbm >= -110 -> SignalQuality.FAIR
        else -> SignalQuality.POOR
    }

    fun diagnose(
        connected: Boolean,
        hasInternet: Boolean,
        kind: ConnectionKind,
        quality: SignalQuality,
        latencyMs: Int?,
        packetLossPct: Int,
        romanUrdu: Boolean
    ): Pair<String, Boolean> {
        if (!connected) {
            return if (romanUrdu) {
                "Network band hai — Wi-Fi ya Mobile Data on karein." to true
            } else {
                "No network — turn on Mobile Data or Wi-Fi." to true
            }
        }
        if (!hasInternet || packetLossPct >= 100) {
            return if (romanUrdu) {
                "Signal mila magar internet nahi chal raha. Data toggle ya DNS refresh try karein." to true
            } else {
                "Connected, no internet — try refreshing DNS or toggling Data." to true
            }
        }
        if (packetLossPct >= 34) {
            return if (romanUrdu) {
                "Packet loss ziyada hai ($packetLossPct%) — Fast DNS cache aur fallback madad kar raha hai." to true
            } else {
                "High packet loss ($packetLossPct%) — DNS cache & fallback active." to true
            }
        }
        if (quality == SignalQuality.POOR) {
            return if (romanUrdu) {
                "${kind.label} signal kamzor hai — khuli jagah ya behtar tower coverage dekhein." to true
            } else {
                "Weak ${kind.label} signal — Fast DNS reduces lookup delay on shaky links." to true
            }
        }
        if (latencyMs != null && latencyMs > 220) {
            return if (romanUrdu) {
                "Tower/line congested lag rahi hai (${latencyMs} ms ping). DNS optimize rakhein." to true
            } else {
                "High latency (${latencyMs} ms) — carrier or router may be congested." to true
            }
        }
        if (latencyMs != null && latencyMs <= 70 && quality.bars >= 3) {
            return if (romanUrdu) {
                "Internet bilkul behtareen aur stable hai (${latencyMs} ms)." to false
            } else {
                "Connection is fast and stable (${latencyMs} ms)." to false
            }
        }
        return if (romanUrdu) {
            "${kind.label} theek chal raha hai — Watchdog nazar rakh raha hai." to false
        } else {
            "${kind.label} is steady — low-battery watchdog active." to false
        }
    }
}
