package com.netpulse.app.data

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var autoConnect: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CONNECT, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CONNECT, value).apply()

    var selectedDnsId: String
        get() = prefs.getString(KEY_DNS_ID, DnsPresets.ID_CLOUDFLARE) ?: DnsPresets.ID_CLOUDFLARE
        set(value) = prefs.edit().putString(KEY_DNS_ID, value).apply()

    var customPrimaryIp: String
        get() = prefs.getString(KEY_CUSTOM_PRIMARY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_PRIMARY, value.trim()).apply()

    var customSecondaryIp: String
        get() = prefs.getString(KEY_CUSTOM_SECONDARY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_SECONDARY, value.trim()).apply()

    var enableDnsCache: Boolean
        get() = prefs.getBoolean(KEY_DNS_CACHE, true)
        set(value) = prefs.edit().putBoolean(KEY_DNS_CACHE, value).apply()

    var weakSignalAlerts: Boolean
        get() = prefs.getBoolean(KEY_WEAK_ALERTS, true)
        set(value) = prefs.edit().putBoolean(KEY_WEAK_ALERTS, value).apply()

    var watchdogIntervalSec: Int
        get() = prefs.getInt(KEY_WATCHDOG_INTERVAL, 20).coerceIn(10, 60)
        set(value) = prefs.edit().putInt(KEY_WATCHDOG_INTERVAL, value.coerceIn(10, 60)).apply()

    var useRomanUrdu: Boolean
        get() = prefs.getBoolean(KEY_ROMAN_URDU, false)
        set(value) = prefs.edit().putBoolean(KEY_ROMAN_URDU, value).apply()

    var vpnConsentAccepted: Boolean
        get() = prefs.getBoolean(KEY_VPN_CONSENT, false)
        set(value) = prefs.edit().putBoolean(KEY_VPN_CONSENT, value).apply()

    fun activePreset(): DnsPreset =
        DnsPresets.resolve(selectedDnsId, customPrimaryIp, customSecondaryIp)

    companion object {
        private const val PREFS_NAME = "netpulse_prefs"
        private const val KEY_AUTO_CONNECT = "auto_connect"
        private const val KEY_DNS_ID = "selected_dns_id"
        private const val KEY_CUSTOM_PRIMARY = "custom_primary_ip"
        private const val KEY_CUSTOM_SECONDARY = "custom_secondary_ip"
        private const val KEY_DNS_CACHE = "enable_dns_cache"
        private const val KEY_WEAK_ALERTS = "weak_signal_alerts"
        private const val KEY_WATCHDOG_INTERVAL = "watchdog_interval_sec"
        private const val KEY_ROMAN_URDU = "use_roman_urdu"
        private const val KEY_VPN_CONSENT = "vpn_consent_accepted"
    }
}
