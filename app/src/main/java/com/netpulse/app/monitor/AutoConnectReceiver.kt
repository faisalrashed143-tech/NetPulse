package com.netpulse.app.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.netpulse.app.data.EventLog
import com.netpulse.app.data.LogSeverity
import com.netpulse.app.data.PrefsManager
import com.netpulse.app.dns.FastDnsVpnService

/**
 * Starts the lightweight local DNS tunnel automatically after device boot or app update
 * when Auto-Connect is turned on and VPN permission has already been granted once.
 */
class AutoConnectReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val prefs = PrefsManager(context)
        if (!prefs.autoConnect || !prefs.vpnConsentAccepted) return

        // Only auto-start if user already approved VPN permission before
        if (VpnService.prepare(context) == null) {
            EventLog.add("Auto-Connect started after boot/update", LogSeverity.INFO)
            FastDnsVpnService.start(context)
        }
    }
}
