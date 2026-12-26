package com.netpulse.app.dns

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.netpulse.app.NetPulseApp
import com.netpulse.app.R
import com.netpulse.app.data.EventLog
import com.netpulse.app.data.LogSeverity
import com.netpulse.app.data.PrefsManager
import com.netpulse.app.data.VpnStats
import com.netpulse.app.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Local DNS-only VpnService.
 *
 * Only routes the virtual DNS IP (10.10.0.1/32) through the TUN interface so regular app
 * TCP/UDP traffic flows directly over Wi-Fi / mobile data with zero throughput penalty
 * and ultra-low battery consumption.
 */
class FastDnsVpnService : VpnService() {

    private val running = AtomicBoolean(false)
    private var vpnInterface: ParcelFileDescriptor? = null
    private var tunReaderThread: Thread? = null
    private var workerPool: ExecutorService? = null
    private val writeLock = Any()

    private val dnsCache = DnsCache(maxEntries = 256)
    private lateinit var prefs: PrefsManager

    @Volatile
    private var primaryDnsIp: String = "1.1.1.1"
    @Volatile
    private var secondaryDnsIp: String = "1.0.0.1"
    @Volatile
    private var activeDnsName: String = "Cloudflare"
    @Volatile
    private var cacheEnabled: Boolean = true
    @Volatile
    private var connectedSinceMs: Long = 0L

    private val queriesTotal = AtomicLong(0L)
    private val cacheHits = AtomicLong(0L)
    private val fallbacks = AtomicLong(0L)
    private val timeouts = AtomicLong(0L)
    private val lastDnsMs = AtomicInteger(-1)
    private val lastStatsPushMs = AtomicLong(0L)

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel("Disconnected manually")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_FLUSH_CACHE -> {
                dnsCache.clear()
                EventLog.add("DNS cache cleared", LogSeverity.INFO)
                publishStats(force = true)
                return if (running.get()) START_STICKY else START_NOT_STICKY
            }
            ACTION_RELOAD_DNS -> {
                loadActiveDns()
                dnsCache.clear()
                EventLog.add("Switched DNS to $activeDnsName ($primaryDnsIp)", LogSeverity.SUCCESS)
                publishStats(force = true)
                updateNotification()
                return if (running.get()) START_STICKY else START_NOT_STICKY
            }
            else -> {
                startTunnel()
                return START_STICKY
            }
        }
    }

    private fun startTunnel() {
        loadActiveDns()
        if (running.get()) {
            publishStats(force = true)
            updateNotification()
            return
        }

        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            val builder = Builder()
                .setSession("NetPulse Fast DNS")
                .setMtu(1500)
                .addAddress(VIRTUAL_CLIENT_IP, 32)
                .addDnsServer(VIRTUAL_DNS_IP)
                // Route ONLY the virtual DNS endpoint so all regular traffic stays direct!
                .addRoute(VIRTUAL_DNS_IP, 32)
                .setBlocking(true)

            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
            }

            val pfd = builder.establish()
            if (pfd == null) {
                EventLog.add("VPN permission needed to start Fast DNS", LogSeverity.WARNING)
                stopSelf()
                return
            }

            vpnInterface = pfd
            queriesTotal.set(0L)
            cacheHits.set(0L)
            fallbacks.set(0L)
            timeouts.set(0L)
            lastDnsMs.set(-1)
            connectedSinceMs = System.currentTimeMillis()
            running.set(true)

            workerPool = Executors.newFixedThreadPool(4) { runnable ->
                Thread(runnable, "netpulse-dns-worker").apply { isDaemon = true }
            }

            tunReaderThread = Thread({ runPacketLoop(pfd) }, "netpulse-tun-reader").apply {
                isDaemon = true
                start()
            }

            EventLog.add(
                "Fast DNS active: $activeDnsName ($primaryDnsIp / $secondaryDnsIp)",
                LogSeverity.SUCCESS
            )
            publishStats(force = true)
        } catch (e: Exception) {
            EventLog.add("Failed to start tunnel: ${e.message ?: "error"}", LogSeverity.ERROR)
            stopTunnel(null)
            stopSelf()
        }
    }

    private fun runPacketLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val buffer = ByteArray(2048)

        while (running.get()) {
            try {
                val readLen = input.read(buffer)
                if (readLen <= 0) {
                    if (!running.get()) break
                    continue
                }

                val packet = PacketCodec.parseIpv4Udp(buffer, readLen) ?: continue
                if (packet.dstPort != PacketCodec.DNS_PORT || packet.payload.size < 12) continue

                queriesTotal.incrementAndGet()

                val questionKey = if (cacheEnabled) {
                    PacketCodec.extractDnsQuestionKey(packet.payload)
                } else {
                    null
                }

                if (questionKey != null) {
                    val hit = dnsCache.get(questionKey, packet.payload)
                    if (hit != null) {
                        cacheHits.incrementAndGet()
                        lastDnsMs.set(1)
                        val responseBytes = PacketCodec.buildIpv4UdpResponse(packet, hit)
                        writeTunPacket(output, responseBytes)
                        publishStats(force = false)
                        continue
                    }
                }

                val pool = workerPool
                if (pool != null && !pool.isShutdown) {
                    pool.execute {
                        forwardDnsQuery(packet, questionKey, output)
                    }
                }
            } catch (_: Exception) {
                if (!running.get()) break
            }
        }
    }

    private fun forwardDnsQuery(
        request: PacketCodec.UdpPacket,
        questionKey: String?,
        output: FileOutputStream
    ) {
        val startNs = System.nanoTime()
        var response = sendUdpUpstream(request.payload, primaryDnsIp, UPSTREAM_TIMEOUT_MS)

        if (response == null && secondaryDnsIp != primaryDnsIp) {
            fallbacks.incrementAndGet()
            response = sendUdpUpstream(request.payload, secondaryDnsIp, UPSTREAM_TIMEOUT_MS)
        }

        if (response == null) {
            timeouts.incrementAndGet()
            publishStats(force = false)
            return
        }

        val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
        lastDnsMs.set(rttMs)

        if (cacheEnabled && questionKey != null) {
            val ttl = PacketCodec.extractCacheableTtlSec(response)
            if (ttl != null && ttl > 0) {
                dnsCache.put(questionKey, response, ttl)
            }
        }

        if (running.get()) {
            val ipUdpResp = PacketCodec.buildIpv4UdpResponse(request, response)
            writeTunPacket(output, ipUdpResp)
        }
        publishStats(force = false)
    }

    private fun sendUdpUpstream(payload: ByteArray, serverIp: String, timeoutMs: Int): ByteArray? {
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            if (!protect(socket)) {
                return null
            }
            socket.soTimeout = timeoutMs
            val addr = InetAddress.getByName(serverIp)
            val sendPkt = DatagramPacket(payload, payload.size, addr, PacketCodec.DNS_PORT)
            socket.send(sendPkt)

            val recvBuf = ByteArray(1500)
            val recvPkt = DatagramPacket(recvBuf, recvBuf.size)
            socket.receive(recvPkt)
            if (recvPkt.length >= 12) recvBuf.copyOf(recvPkt.length) else null
        } catch (_: Exception) {
            null
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun writeTunPacket(output: FileOutputStream, data: ByteArray) {
        synchronized(writeLock) {
            try {
                if (running.get()) {
                    output.write(data)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun stopTunnel(reason: String?) {
        val wasRunning = running.getAndSet(false)
        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null

        try {
            workerPool?.shutdownNow()
        } catch (_: Exception) {
        }
        workerPool = null

        try {
            tunReaderThread?.interrupt()
        } catch (_: Exception) {
        }
        tunReaderThread = null

        if (wasRunning && reason != null) {
            EventLog.add(reason, LogSeverity.INFO)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        publishStats(force = true)
    }

    private fun loadActiveDns() {
        val preset = prefs.activePreset()
        activeDnsName = preset.name
        primaryDnsIp = preset.primaryIp
        secondaryDnsIp = preset.secondaryIp
        cacheEnabled = prefs.enableDnsCache
    }

    private fun publishStats(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastStatsPushMs.get() < 750L) return
        lastStatsPushMs.set(now)

        val currentRtt = lastDnsMs.get().takeIf { it > 0 }
        _statsFlow.value = VpnStats(
            isRunning = running.get(),
            activeDnsName = activeDnsName,
            activePrimaryIp = primaryDnsIp,
            activeSecondaryIp = secondaryDnsIp,
            queriesTotal = queriesTotal.get(),
            cacheHits = cacheHits.get(),
            fallbacks = fallbacks.get(),
            timeouts = timeouts.get(),
            lastDnsMs = currentRtt,
            connectedSinceMs = if (running.get()) connectedSinceMs else null
        )
    }

    private fun updateNotification() {
        if (!running.get()) return
        val manager = getSystemService(android.app.NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, FastDnsVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, NetPulseApp.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_pulse_notif)
            .setContentTitle(getString(R.string.notif_title_active, activeDnsName))
            .setContentText(getString(R.string.notif_text_active, primaryDnsIp))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPi)
            .addAction(0, getString(R.string.action_disconnect), stopPi)
            .build()
    }

    override fun onRevoke() {
        stopTunnel("VPN permission revoked by system")
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel(null)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.netpulse.app.action.START"
        const val ACTION_STOP = "com.netpulse.app.action.STOP"
        const val ACTION_FLUSH_CACHE = "com.netpulse.app.action.FLUSH_CACHE"
        const val ACTION_RELOAD_DNS = "com.netpulse.app.action.RELOAD_DNS"

        const val VIRTUAL_CLIENT_IP = "10.10.0.2"
        const val VIRTUAL_DNS_IP = "10.10.0.1"
        private const val UPSTREAM_TIMEOUT_MS = 1500
        private const val NOTIFICATION_ID = 1001

        private val _statsFlow = MutableStateFlow(VpnStats())
        val statsFlow: StateFlow<VpnStats> = _statsFlow.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FastDnsVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FastDnsVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun flushCache(context: Context) {
            val intent = Intent(context, FastDnsVpnService::class.java).apply {
                action = ACTION_FLUSH_CACHE
            }
            context.startService(intent)
        }

        fun reloadDns(context: Context) {
            val intent = Intent(context, FastDnsVpnService::class.java).apply {
                action = ACTION_RELOAD_DNS
            }
            context.startService(intent)
        }
    }
}
