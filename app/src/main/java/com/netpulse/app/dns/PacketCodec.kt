package com.netpulse.app.dns

/**
 * Pure Kotlin IPv4 / UDP / DNS packet codec for local DNS-only VpnService routing.
 * Keeps allocations tiny and computes valid IPv4 + UDP checksums per RFC 791 / RFC 768.
 */
object PacketCodec {

    private const val PROTO_UDP = 17
    private const val IPV4_MIN_HEADER = 20
    private const val UDP_HEADER_LEN = 8
    const val DNS_PORT = 53

    data class UdpPacket(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val payload: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is UdpPacket) return false
            return srcIp.contentEquals(other.srcIp) &&
                dstIp.contentEquals(other.dstIp) &&
                srcPort == other.srcPort &&
                dstPort == other.dstPort &&
                payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var result = srcIp.contentHashCode()
            result = 31 * result + dstIp.contentHashCode()
            result = 31 * result + srcPort
            result = 31 * result + dstPort
            result = 31 * result + payload.contentHashCode()
            return result
        }
    }

    /**
     * Parses an IPv4 UDP packet from raw TUN buffer. Returns null for non-IPv4,
     * fragmented packets, non-UDP packets, or malformed lengths.
     */
    fun parseIpv4Udp(packet: ByteArray, length: Int): UdpPacket? {
        if (length < IPV4_MIN_HEADER + UDP_HEADER_LEN) return null
        val version = (packet[0].toInt() and 0xF0) ushr 4
        if (version != 4) return null

        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < IPV4_MIN_HEADER || length < ihl + UDP_HEADER_LEN) return null

        // Skip fragmented IPv4 packets (MF flag or fragment offset != 0)
        val flagsAndOffset = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        if ((flagsAndOffset and 0x3FFF) != 0) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != PROTO_UDP) return null

        val totalLen = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        if (totalLen < ihl + UDP_HEADER_LEN || totalLen > length) return null

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)

        val srcPort = readU16(packet, ihl)
        val dstPort = readU16(packet, ihl + 2)
        val udpLen = readU16(packet, ihl + 4)

        val payloadStart = ihl + UDP_HEADER_LEN
        if (udpLen < UDP_HEADER_LEN || ihl + udpLen > totalLen) return null
        val payloadEnd = ihl + udpLen
        val payload = packet.copyOfRange(payloadStart, payloadEnd)

        return UdpPacket(srcIp, dstIp, srcPort, dstPort, payload)
    }

    /**
     * Builds a valid IPv4 + UDP response packet with swapped endpoints relative to [request].
     */
    fun buildIpv4UdpResponse(request: UdpPacket, responsePayload: ByteArray): ByteArray {
        val udpLen = UDP_HEADER_LEN + responsePayload.size
        val totalLen = IPV4_MIN_HEADER + udpLen
        val out = ByteArray(totalLen)

        // IPv4 header
        out[0] = 0x45 // Version 4, IHL 5 (20 bytes)
        out[1] = 0x00 // DSCP/ECN
        writeU16(out, 2, totalLen)
        writeU16(out, 4, 0) // Identification
        writeU16(out, 6, 0x4000) // Don't fragment
        out[8] = 64 // TTL
        out[9] = PROTO_UDP.toByte()
        // Checksum at 10..11 left 0 for computation
        System.arraycopy(request.dstIp, 0, out, 12, 4) // Src = original Dst (virtual DNS)
        System.arraycopy(request.srcIp, 0, out, 16, 4) // Dst = original Src (app/client)

        val ipChecksum = computeIpv4Checksum(out, 0, IPV4_MIN_HEADER)
        writeU16(out, 10, ipChecksum)

        // UDP header
        writeU16(out, IPV4_MIN_HEADER, request.dstPort)
        writeU16(out, IPV4_MIN_HEADER + 2, request.srcPort)
        writeU16(out, IPV4_MIN_HEADER + 4, udpLen)
        // Copy payload
        System.arraycopy(responsePayload, 0, out, IPV4_MIN_HEADER + UDP_HEADER_LEN, responsePayload.size)

        val udpChecksum = computeUdpChecksum(out, IPV4_MIN_HEADER, udpLen, request.dstIp, request.srcIp)
        writeU16(out, IPV4_MIN_HEADER + 6, udpChecksum)

        return out
    }

    /**
     * Computes RFC 1071 ones'-complement Internet checksum over [offset, offset + len).
     */
    fun computeIpv4Checksum(data: ByteArray, offset: Int, len: Int): Int {
        var sum = 0
        var i = offset
        val end = offset + len
        while (i + 1 < end) {
            sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (data[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    /**
     * Computes RFC 768 UDP checksum over IPv4 pseudo-header + UDP header & payload.
     */
    fun computeUdpChecksum(
        packet: ByteArray,
        udpOffset: Int,
        udpLen: Int,
        srcIp: ByteArray,
        dstIp: ByteArray
    ): Int {
        var sum = 0
        // Pseudo-header: srcIp (4) + dstIp (4) + zero + protocol (17) + udpLen
        sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
        sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
        sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
        sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
        sum += PROTO_UDP
        sum += udpLen

        var i = udpOffset
        val end = udpOffset + udpLen
        while (i + 1 < end) {
            // Skip existing checksum field at udpOffset + 6
            if (i == udpOffset + 6) {
                i += 2
                continue
            }
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (packet[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        val result = sum.inv() and 0xFFFF
        // In IPv4 UDP, a computed checksum of 0 is transmitted as 0xFFFF
        return if (result == 0) 0xFFFF else result
    }

    /**
     * Extracts a normalized cache key ("example.com:1:1") from a DNS query payload.
     * Returns null if malformed or if QDCOUNT != 1.
     */
    fun extractDnsQuestionKey(dnsPayload: ByteArray): String? {
        if (dnsPayload.size < 17) return null
        val qdCount = readU16(dnsPayload, 4)
        if (qdCount != 1) return null

        val labels = StringBuilder()
        var pos = 12
        var jumps = 0
        while (pos < dnsPayload.size && jumps < 64) {
            val len = dnsPayload[pos].toInt() and 0xFF
            if (len == 0) {
                pos++
                break
            }
            // Reject compressed question labels
            if ((len and 0xC0) != 0) return null
            if (pos + 1 + len > dnsPayload.size) return null
            if (labels.isNotEmpty()) labels.append('.')
            for (k in 0 until len) {
                val ch = (dnsPayload[pos + 1 + k].toInt() and 0xFF).toChar().lowercaseChar()
                labels.append(ch)
            }
            pos += 1 + len
            jumps++
        }
        if (pos + 4 > dnsPayload.size || labels.isEmpty()) return null
        val qType = readU16(dnsPayload, pos)
        val qClass = readU16(dnsPayload, pos + 2)
        return "$labels:$qType:$qClass"
    }

    /**
     * Checks whether a DNS response is cacheable (QR=1, RCODE=0, ANCOUNT>0) and returns
     * its minimum answer TTL in seconds (null if not cacheable).
     */
    fun extractCacheableTtlSec(dnsResponse: ByteArray): Int? {
        if (dnsResponse.size < 12) return null
        val flags = readU16(dnsResponse, 2)
        val isResponse = (flags and 0x8000) != 0
        val truncated = (flags and 0x0200) != 0
        val rcode = flags and 0x000F
        if (!isResponse || truncated || rcode != 0) return null

        val qdCount = readU16(dnsResponse, 4)
        val anCount = readU16(dnsResponse, 6)
        if (anCount <= 0) return null

        var pos = 12
        // Skip question section
        repeat(qdCount) {
            pos = skipDnsName(dnsResponse, pos) ?: return null
            pos += 4 // QTYPE + QCLASS
            if (pos > dnsResponse.size) return null
        }

        var minTtl = Int.MAX_VALUE
        repeat(anCount) {
            pos = skipDnsName(dnsResponse, pos) ?: return null
            if (pos + 10 > dnsResponse.size) return null
            val ttl = readU32(dnsResponse, pos + 4)
            val rdLen = readU16(dnsResponse, pos + 8)
            pos += 10 + rdLen
            if (pos > dnsResponse.size) return null
            if (ttl in 0 until minTtl.toLong()) {
                minTtl = ttl.toInt()
            }
        }
        return if (minTtl == Int.MAX_VALUE) null else minTtl
    }

    /**
     * Replaces the 2-byte DNS transaction ID in a copy of [response] with [query]'s ID.
     */
    fun rewriteDnsId(response: ByteArray, query: ByteArray): ByteArray {
        val copy = response.copyOf()
        if (copy.size >= 2 && query.size >= 2) {
            copy[0] = query[0]
            copy[1] = query[1]
        }
        return copy
    }

    fun ipToBytes(ip: String): ByteArray {
        val parts = ip.split('.')
        return byteArrayOf(
            parts[0].toInt().toByte(),
            parts[1].toInt().toByte(),
            parts[2].toInt().toByte(),
            parts[3].toInt().toByte()
        )
    }

    private fun skipDnsName(data: ByteArray, start: Int): Int? {
        var pos = start
        var steps = 0
        while (pos < data.size && steps < 128) {
            val len = data[pos].toInt() and 0xFF
            if (len == 0) return pos + 1
            if ((len and 0xC0) == 0xC0) {
                return if (pos + 2 <= data.size) pos + 2 else null
            }
            pos += 1 + len
            steps++
        }
        return null
    }

    private fun readU16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun readU32(data: ByteArray, offset: Int): Long =
        ((data[offset].toLong() and 0xFF) shl 24) or
            ((data[offset + 1].toLong() and 0xFF) shl 16) or
            ((data[offset + 2].toLong() and 0xFF) shl 8) or
            (data[offset + 3].toLong() and 0xFF)

    private fun writeU16(data: ByteArray, offset: Int, value: Int) {
        data[offset] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 1] = (value and 0xFF).toByte()
    }
}
