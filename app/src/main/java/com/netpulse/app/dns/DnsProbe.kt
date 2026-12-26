package com.netpulse.app.dns

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Lightweight network probes (UDP DNS lookup timing and TCP handshake ping).
 */
object DnsProbe {

    private val probeQueryTemplate: ByteArray = buildQuery("example.com")

    /**
     * Measures real DNS lookup RTT in milliseconds to [serverIp] via UDP port 53.
     * Returns null on timeout or error.
     */
    fun measureDnsLatencyMs(serverIp: String, timeoutMs: Int = 1800): Int? {
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            socket.soTimeout = timeoutMs
            val query = probeQueryTemplate.copyOf()
            val txId = (System.nanoTime() and 0xFFFF).toInt()
            query[0] = ((txId ushr 8) and 0xFF).toByte()
            query[1] = (txId and 0xFF).toByte()

            val addr = InetAddress.getByName(serverIp)
            val sendPacket = DatagramPacket(query, query.size, addr, PacketCodec.DNS_PORT)
            val recvBuf = ByteArray(512)
            val recvPacket = DatagramPacket(recvBuf, recvBuf.size)

            val startNs = System.nanoTime()
            socket.send(sendPacket)
            socket.receive(recvPacket)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            if (recvPacket.length >= 12) elapsedMs else null
        } catch (_: Exception) {
            null
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Lightweight TCP reachability ping (port 53 or 443) used by the watchdog to verify
     * real internet connectivity and estimate packet loss without ICMP privileges.
     */
    fun measureTcpPingMs(host: String, port: Int = 443, timeoutMs: Int = 1800): Int? {
        val socket = Socket()
        return try {
            val startNs = System.nanoTime()
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            null
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Runs [samples] lightweight probes against [host]:[port] and returns
     * (averageLatencyMs, packetLossPercent).
     */
    fun runHealthCheck(
        host: String = "1.1.1.1",
        port: Int = 443,
        samples: Int = 3,
        timeoutMs: Int = 1600
    ): Pair<Int?, Int> {
        var success = 0
        var sumMs = 0
        repeat(samples) {
            val rtt = measureTcpPingMs(host, port, timeoutMs)
            if (rtt != null) {
                success++
                sumMs += rtt
            }
        }
        val lossPct = (((samples - success) * 100f) / samples.toFloat()).toInt().coerceIn(0, 100)
        val avgMs = if (success > 0) sumMs / success else null
        return avgMs to lossPct
    }

    private fun buildQuery(domain: String): ByteArray {
        val parts = domain.split('.')
        val size = 12 + parts.sumOf { it.length + 1 } + 1 + 4
        val buf = ByteArray(size)
        // Flags: RD = 1 (standard recursive query)
        buf[2] = 0x01
        buf[3] = 0x00
        // QDCOUNT = 1
        buf[5] = 0x01
        var pos = 12
        for (label in parts) {
            buf[pos++] = label.length.toByte()
            for (ch in label) {
                buf[pos++] = ch.code.toByte()
            }
        }
        buf[pos++] = 0 // root terminator
        buf[pos++] = 0 // QTYPE A high
        buf[pos++] = 1 // QTYPE A low
        buf[pos++] = 0 // QCLASS IN high
        buf[pos] = 1   // QCLASS IN low
        return buf
    }
}
