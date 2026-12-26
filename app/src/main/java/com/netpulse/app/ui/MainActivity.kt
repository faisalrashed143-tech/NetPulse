package com.netpulse.app.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.netpulse.app.R
import com.netpulse.app.data.DnsPreset
import com.netpulse.app.data.DnsPresets
import com.netpulse.app.data.EventLog
import com.netpulse.app.data.LogSeverity
import com.netpulse.app.data.NetworkSnapshot
import com.netpulse.app.data.PrefsManager
import com.netpulse.app.data.VpnStats
import com.netpulse.app.databinding.ActivityMainBinding
import com.netpulse.app.dns.DnsProbe
import com.netpulse.app.dns.FastDnsVpnService
import com.netpulse.app.monitor.NetworkMonitor
import com.netpulse.app.util.SystemShortcuts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var monitor: NetworkMonitor
    private val logAdapter = EventLogAdapter()
    private var pulseAnimator: ObjectAnimator? = null
    private var isDnsRunning = false

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            FastDnsVpnService.start(this)
        } else {
            EventLog.add("VPN permission canceled — monitoring only", LogSeverity.WARNING)
            Toast.makeText(
                this,
                "Fast DNS needs local VPN permission (no external servers used)",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission */ }

    private val phoneStateLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        monitor.refreshSnapshot(runCheckOnChange = false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        monitor = NetworkMonitor(this)

        setupRecyclerView()
        setupClickListeners()
        requestOptionalPermissions()
        observeStateFlows()

        if (EventLog.flow.value.isEmpty()) {
            EventLog.add("NetPulse ready • Low-battery mode", LogSeverity.INFO)
        }
    }

    override fun onStart() {
        super.onStart()
        applyLocalizedLabels()
        binding.switchAutoConnect.isChecked = prefs.autoConnect
        renderSelectedDns()
        monitor.startForegroundMonitoring()
    }

    override fun onStop() {
        super.onStop()
        stopPulseAnimation()
        monitor.stopForegroundMonitoring()
    }

    private fun setupRecyclerView() {
        binding.rvLogs.layoutManager = LinearLayoutManager(this)
        binding.rvLogs.adapter = logAdapter
    }

    private fun setupClickListeners() {
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnConnect.setOnClickListener {
            if (isDnsRunning) {
                FastDnsVpnService.stop(this)
            } else {
                connectFastDns()
            }
        }

        binding.switchAutoConnect.setOnCheckedChangeListener { _, checked ->
            if (prefs.autoConnect != checked) {
                prefs.autoConnect = checked
                val msg = if (checked) {
                    "Auto-Connect enabled"
                } else {
                    "Manual mode enabled"
                }
                EventLog.add(msg, LogSeverity.INFO)
            }
        }

        binding.rowPickDns.setOnClickListener {
            showDnsPickerDialog(runTestImmediately = false)
        }

        binding.btnSpeedTest.setOnClickListener {
            showDnsPickerDialog(runTestImmediately = true)
        }

        binding.btnCheckNow.setOnClickListener {
            Toast.makeText(
                this,
                if (prefs.useRomanUrdu) "Connection check ho raha hai…" else "Checking connection…",
                Toast.LENGTH_SHORT
            ).show()
            monitor.runManualCheck()
        }

        binding.btnFlushCache.setOnClickListener {
            if (isDnsRunning) {
                FastDnsVpnService.flushCache(this)
            } else {
                EventLog.add("DNS cache refreshed (tunnel inactive)", LogSeverity.INFO)
            }
            Toast.makeText(
                this,
                if (prefs.useRomanUrdu) "DNS cache saaf ho gaya" else "DNS cache cleared",
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.btnOpenPrivateDnsTip.setOnClickListener {
            SystemShortcuts.openPrivateDnsSettings(this)
        }
        binding.btnShortcutMobile.setOnClickListener {
            SystemShortcuts.openMobileNetworkSettings(this)
        }
        binding.btnShortcutWifi.setOnClickListener {
            SystemShortcuts.openWifiSettings(this)
        }
        binding.btnShortcutPrivateDns.setOnClickListener {
            SystemShortcuts.openPrivateDnsSettings(this)
        }
        binding.btnShortcutDataSaver.setOnClickListener {
            SystemShortcuts.openDataSaverSettings(this)
        }
        binding.btnShortcutBattery.setOnClickListener {
            SystemShortcuts.requestBatteryExemption(this)
        }
        binding.btnClearLog.setOnClickListener {
            EventLog.clear()
        }
    }

    private fun requestOptionalPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            phoneStateLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    private fun connectFastDns() {
        if (!prefs.vpnConsentAccepted) {
            showVpnDisclosureDialog()
            return
        }
        launchVpnPrepare()
    }

    private fun showVpnDisclosureDialog() {
        val body = if (prefs.useRomanUrdu) {
            getString(R.string.vpn_disclosure_body_ur)
        } else {
            getString(R.string.vpn_disclosure_body)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.vpn_disclosure_title)
            .setMessage(body)
            .setCancelable(false)
            .setPositiveButton(R.string.action_agree_continue) { _, _ ->
                prefs.vpnConsentAccepted = true
                EventLog.add("VpnService local DNS disclosure accepted", LogSeverity.INFO)
                launchVpnPrepare()
            }
            .setNeutralButton(R.string.action_privacy_policy) { _, _ ->
                SystemShortcuts.openPrivacyPolicy(this, getString(R.string.privacy_policy_url))
            }
            .setNegativeButton(R.string.action_cancel) { _, _ ->
                EventLog.add("Local DNS disclosure declined — monitoring only", LogSeverity.INFO)
            }
            .show()
    }

    private fun launchVpnPrepare() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            FastDnsVpnService.start(this)
        }
    }

    private fun observeStateFlows() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    monitor.snapshot.collect { snap ->
                        renderSnapshot(snap)
                    }
                }
                launch {
                    FastDnsVpnService.statsFlow.collect { stats ->
                        renderVpnStats(stats)
                    }
                }
                launch {
                    EventLog.flow.collect { logs ->
                        logAdapter.submit(logs)
                    }
                }
            }
        }
    }

    private fun renderSnapshot(snap: NetworkSnapshot) {
        val badgeText = if (snap.connected) {
            "${snap.kind.label}  •  ${snap.carrierOrSsid}"
        } else {
            if (prefs.useRomanUrdu) "Offline • Koi signal nahi" else "Offline • No signal"
        }
        binding.tvNetworkBadge.text = badgeText
        binding.tvNetworkBadge.setTextColor(
            ContextCompat.getColor(
                this,
                when {
                    !snap.connected -> R.color.accent_red
                    snap.isWeakWarning -> R.color.accent_amber
                    else -> R.color.accent_cyan
                }
            )
        )

        binding.tvDiagnosis.text = snap.diagnosis

        // Latency
        binding.tvLatencyVal.text = snap.latencyMs?.let { "$it ms" } ?: "-- ms"
        binding.tvLatencyVal.setTextColor(
            ContextCompat.getColor(
                this,
                when {
                    snap.latencyMs == null -> R.color.text_muted
                    snap.latencyMs <= 75 -> R.color.accent_emerald
                    snap.latencyMs <= 180 -> R.color.accent_cyan
                    else -> R.color.accent_amber
                }
            )
        )
        binding.tvLatencySub.text = when {
            snap.latencyMs == null -> if (prefs.useRomanUrdu) "Response nahi mila" else "No probe reply"
            snap.latencyMs <= 75 -> if (prefs.useRomanUrdu) "Tez response" else "Responsive"
            snap.latencyMs <= 180 -> if (prefs.useRomanUrdu) "Normal" else "Moderate"
            else -> if (prefs.useRomanUrdu) "Slow / congested" else "High ping"
        }

        // Signal
        binding.tvSignalVal.text = snap.signalDbm?.let { "$it dBm" } ?: snap.quality.label
        binding.tvSignalVal.setTextColor(
            ContextCompat.getColor(
                this,
                when (snap.quality.bars) {
                    4, 3 -> R.color.accent_emerald
                    2 -> R.color.accent_cyan
                    1 -> R.color.accent_amber
                    else -> R.color.accent_red
                }
            )
        )
        binding.tvSignalSub.text = "${snap.quality.label} • ${snap.quality.bars}/4 bars"

        // Packet loss
        binding.tvLossVal.text = "${snap.packetLossPct}%"
        binding.tvLossVal.setTextColor(
            ContextCompat.getColor(
                this,
                when {
                    snap.packetLossPct == 0 -> R.color.accent_emerald
                    snap.packetLossPct <= 35 -> R.color.accent_amber
                    else -> R.color.accent_red
                }
            )
        )
        binding.tvLossSub.text = when {
            snap.packetLossPct == 0 -> if (prefs.useRomanUrdu) "Stable link" else "Clean link"
            snap.packetLossPct < 100 -> if (prefs.useRomanUrdu) "Kuch packets drop" else "Some drops"
            else -> if (prefs.useRomanUrdu) "Internet band" else "Unreachable"
        }

        // Private DNS notice (only visible if strict hostname mode bypasses port 53)
        if (snap.privateDnsActive && !snap.privateDnsServer.isNullOrBlank()) {
            binding.cardPrivateDnsTip.visibility = View.VISIBLE
            binding.tvPrivateDnsTip.text = getString(R.string.private_dns_tip, snap.privateDnsServer)
        } else {
            binding.cardPrivateDnsTip.visibility = View.GONE
        }
    }

    private fun renderVpnStats(stats: VpnStats) {
        isDnsRunning = stats.isRunning
        if (stats.isRunning) {
            binding.tvStatusPill.text = if (prefs.useRomanUrdu) {
                "Active • Fast DNS (${stats.activeDnsName})"
            } else {
                getString(R.string.status_active)
            }
            binding.tvStatusPill.setBackgroundResource(R.drawable.bg_pill_active)
            binding.tvStatusPill.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            binding.btnConnect.setBackgroundResource(R.drawable.bg_power_active)
            binding.ivPowerIcon.setColorFilter(ContextCompat.getColor(this, R.color.accent_emerald))
            binding.tvConnectAction.text = if (prefs.useRomanUrdu) "BAND KAREIN" else "ACTIVE"
            binding.tvConnectAction.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            startPulseAnimation()
        } else {
            binding.tvStatusPill.text = if (prefs.useRomanUrdu) {
                "Sirf Monitor Mode"
            } else {
                getString(R.string.status_idle)
            }
            binding.tvStatusPill.setBackgroundResource(R.drawable.bg_pill_idle)
            binding.tvStatusPill.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            binding.btnConnect.setBackgroundResource(R.drawable.bg_power_idle)
            binding.ivPowerIcon.setColorFilter(ContextCompat.getColor(this, R.color.text_primary))
            binding.tvConnectAction.text = if (prefs.useRomanUrdu) "CONNECT" else "CONNECT"
            binding.tvConnectAction.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            stopPulseAnimation()
        }

        binding.tvCacheVal.text = "${stats.cacheHitRatePct}%"
        val fallbackNote = if (stats.fallbacks > 0) " • ${stats.fallbacks} fb" else ""
        binding.tvCacheSub.text = "${stats.queriesTotal} queries$fallbackNote"
    }

    private fun renderSelectedDns() {
        val preset = prefs.activePreset()
        binding.tvSelectedDns.text = "${preset.name} • ${preset.primaryIp} / ${preset.secondaryIp}"
    }

    private fun applyLocalizedLabels() {
        if (prefs.useRomanUrdu) {
            binding.tvAutoConnectTitle.text = "Auto-Connect Mode"
            binding.tvAutoConnectSub.text = "Network wapis aanay ya restart par khud connect ho"
            binding.tvHonestyNote.text =
                "NetPulse DNS lookup delay kam karta hai aur stability track karta hai. " +
                    "Yeh traffic kisi bahari VPN server se nahi guzarta aur fake signal boost nahi dikhata."
        } else {
            binding.tvAutoConnectTitle.text = getString(R.string.auto_connect_label)
            binding.tvAutoConnectSub.text = getString(R.string.auto_connect_sub)
            binding.tvHonestyNote.text = getString(R.string.honesty_note)
        }
    }

    private fun showDnsPickerDialog(runTestImmediately: Boolean) {
        val baseList = buildList {
            addAll(DnsPresets.builtIn)
            if (DnsPresets.isValidIpv4(prefs.customPrimaryIp)) {
                add(
                    DnsPresets.resolve(
                        DnsPresets.ID_CUSTOM,
                        prefs.customPrimaryIp,
                        prefs.customSecondaryIp
                    )
                )
            }
        }

        val recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            setPadding(0, 12, 0, 12)
        }

        var dialogRef: AlertDialog? = null
        val adapter = DnsServerAdapter(baseList, prefs.selectedDnsId) { chosen ->
            prefs.selectedDnsId = chosen.id
            renderSelectedDns()
            if (isDnsRunning) {
                FastDnsVpnService.reloadDns(this)
            } else {
                EventLog.add("Selected DNS: ${chosen.name} (${chosen.primaryIp})", LogSeverity.INFO)
            }
            dialogRef?.dismiss()
        }
        recycler.adapter = adapter

        val title = if (runTestImmediately) "DNS Speed Test (UDP 53)" else "Choose Fast DNS"
        dialogRef = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(recycler)
            .setNeutralButton("Re-test", null)
            .setNegativeButton("Close", null)
            .create()

        dialogRef.setOnShowListener {
            val testBtn = dialogRef.getButton(AlertDialog.BUTTON_NEUTRAL)
            val runTest = {
                testBtn.isEnabled = false
                testBtn.text = "Testing…"
                lifecycleScope.launch {
                    val tested: List<DnsPreset> = withContext(Dispatchers.IO) {
                        baseList.map { preset ->
                            async {
                                val rtt = DnsProbe.measureDnsLatencyMs(preset.primaryIp, 1800)
                                preset.copy(latencyMs = rtt ?: -1)
                            }
                        }.awaitAll().sortedBy {
                            val v = it.latencyMs ?: Int.MAX_VALUE
                            if (v < 0) Int.MAX_VALUE else v
                        }
                    }
                    adapter.updateResults(tested)
                    val fastest = tested.firstOrNull { (it.latencyMs ?: -1) > 0 }
                    if (fastest != null) {
                        EventLog.add(
                            "Fastest DNS right now: ${fastest.name} (${fastest.latencyMs} ms)",
                            LogSeverity.SUCCESS
                        )
                    }
                    testBtn.isEnabled = true
                    testBtn.text = "Re-test"
                }
            }
            testBtn.setOnClickListener { runTest() }
            if (runTestImmediately) runTest()
        }

        dialogRef.show()
    }

    private fun startPulseAnimation() {
        if (pulseAnimator?.isRunning == true) return
        val sx = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.96f, 1.07f)
        val sy = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.96f, 1.07f)
        val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 0.80f, 0.16f)
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(binding.viewPowerRing, sx, sy, alpha).apply {
            duration = 2000L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    private fun stopPulseAnimation() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        binding.viewPowerRing.scaleX = 1f
        binding.viewPowerRing.scaleY = 1f
        binding.viewPowerRing.alpha = 0.25f
    }
}
