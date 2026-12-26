package com.netpulse.app.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

/**
 * Safe, OEM-compatible shortcuts to Android network, DNS, data saver, and battery settings.
 */
object SystemShortcuts {

    fun openMobileNetworkSettings(context: Context) {
        launchFirstAvailable(
            context,
            listOf(
                Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
                Intent(Settings.ACTION_DATA_ROAMING_SETTINGS),
                Intent(Settings.ACTION_WIRELESS_SETTINGS)
            ),
            "Could not open mobile network settings"
        )
    }

    fun openWifiSettings(context: Context) {
        launchFirstAvailable(
            context,
            listOf(Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)),
            "Could not open Wi-Fi settings"
        )
    }

    fun openPrivateDnsSettings(context: Context) {
        launchFirstAvailable(
            context,
            listOf(
                Intent(Settings.ACTION_WIRELESS_SETTINGS),
                Intent(Settings.ACTION_SETTINGS)
            ),
            "Could not open DNS settings"
        )
    }

    fun openDataSaverSettings(context: Context) {
        val pkgIntent = Intent(
            Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
        launchFirstAvailable(
            context,
            listOf(pkgIntent, Intent(Settings.ACTION_DATA_USAGE_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)),
            "Could not open Data Saver settings"
        )
    }

    @SuppressLint("BatteryLife")
    fun requestBatteryExemption(context: Context) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val alreadyIgnoring = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        } else {
            true
        }
        if (alreadyIgnoring) {
            launchFirstAvailable(
                context,
                listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)),
                "Already unrestricted for background efficiency"
            )
            return
        }
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        launchFirstAvailable(
            context,
            listOf(direct, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)),
            "Could not open battery settings"
        )
    }

    fun isBatteryUnrestricted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        } else {
            true
        }
    }

    private fun launchFirstAvailable(context: Context, intents: List<Intent>, errorMsg: String) {
        for (intent in intents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(context, errorMsg, Toast.LENGTH_SHORT).show()
    }
}
