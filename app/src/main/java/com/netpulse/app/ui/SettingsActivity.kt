package com.netpulse.app.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.netpulse.app.R
import com.netpulse.app.data.DnsPresets
import com.netpulse.app.data.EventLog
import com.netpulse.app.data.LogSeverity
import com.netpulse.app.data.PrefsManager
import com.netpulse.app.databinding.ActivitySettingsBinding
import com.netpulse.app.dns.FastDnsVpnService
import com.netpulse.app.util.SystemShortcuts

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PrefsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = PrefsManager(this)

        binding.btnBack.setOnClickListener { finish() }

        binding.swAutoConnect.isChecked = prefs.autoConnect
        binding.swAutoConnect.setOnCheckedChangeListener { _, checked ->
            prefs.autoConnect = checked
        }

        binding.swDnsCache.isChecked = prefs.enableDnsCache
        binding.swDnsCache.setOnCheckedChangeListener { _, checked ->
            prefs.enableDnsCache = checked
            if (FastDnsVpnService.statsFlow.value.isRunning) {
                FastDnsVpnService.reloadDns(this)
            }
        }

        binding.swRomanUrdu.isChecked = prefs.useRomanUrdu
        binding.swRomanUrdu.setOnCheckedChangeListener { _, checked ->
            prefs.useRomanUrdu = checked
        }

        when (prefs.watchdogIntervalSec) {
            10 -> binding.rb10s.isChecked = true
            30 -> binding.rb30s.isChecked = true
            60 -> binding.rb60s.isChecked = true
            else -> binding.rb20s.isChecked = true
        }
        updateIntervalHint(prefs.watchdogIntervalSec)

        binding.rgInterval.setOnCheckedChangeListener { _, checkedId ->
            val sec = when (checkedId) {
                R.id.rb10s -> 10
                R.id.rb30s -> 30
                R.id.rb60s -> 60
                else -> 20
            }
            prefs.watchdogIntervalSec = sec
            updateIntervalHint(sec)
        }

        binding.etPrimaryDns.setText(prefs.customPrimaryIp)
        binding.etSecondaryDns.setText(prefs.customSecondaryIp)

        binding.btnSaveCustomDns.setOnClickListener {
            val primary = binding.etPrimaryDns.text.toString().trim()
            val secondary = binding.etSecondaryDns.text.toString().trim()
            if (!DnsPresets.isValidIpv4(primary)) {
                Toast.makeText(this, "Enter a valid primary IPv4 address (e.g. 1.1.1.1)", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (secondary.isNotEmpty() && !DnsPresets.isValidIpv4(secondary)) {
                Toast.makeText(this, "Secondary IPv4 address is invalid", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.customPrimaryIp = primary
            prefs.customSecondaryIp = if (secondary.isEmpty()) "1.1.1.1" else secondary
            prefs.selectedDnsId = DnsPresets.ID_CUSTOM
            if (FastDnsVpnService.statsFlow.value.isRunning) {
                FastDnsVpnService.reloadDns(this)
            } else {
                EventLog.add("Custom DNS saved: $primary", LogSeverity.SUCCESS)
            }
            Toast.makeText(this, "Custom DNS saved & selected", Toast.LENGTH_SHORT).show()
        }

        binding.btnBatteryAllow.setOnClickListener {
            SystemShortcuts.requestBatteryExemption(this)
        }

        binding.rowPrivacyPolicy.setOnClickListener {
            SystemShortcuts.openPrivacyPolicy(this, getString(R.string.privacy_policy_url))
        }
    }

    override fun onResume() {
        super.onResume()
        val unrestricted = SystemShortcuts.isBatteryUnrestricted(this)
        binding.tvBatteryStatus.text = if (unrestricted) {
            "Unrestricted ✓ — background DNS stays stable"
        } else {
            "Helps prevent Xiaomi / Oppo / Vivo / Samsung from stopping DNS"
        }
        binding.btnBatteryAllow.text = if (unrestricted) "Manage" else "Allow"
    }

    private fun updateIntervalHint(sec: Int) {
        binding.tvIntervalHint.text = "Every ${sec}s while screen is open (saves battery)"
    }
}
