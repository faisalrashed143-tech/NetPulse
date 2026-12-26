package com.netpulse.app

import com.netpulse.app.dns.PacketCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PacketCodecTest {

    @Test
    fun parseAndBuildIpv4UdpRoundTripWithValidChecksums() {
        val dnsQuery = byteArrayOf(
            0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(),
            'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00,
            0x00, 0x01, 0x00, 0x01
        )
        val req = PacketCodec.UdpPacket(
            srcIp = PacketCodec.ipToBytes("10.10.0.2"),
            dstIp = PacketCodec.ipToBytes("10.10.0.1"),
            srcPort = 54321,
            dstPort = 53,
            payload = dnsQuery
        )

        val built = PacketCodec.buildIpv4UdpResponse(req, dnsQuery)
        // Verify IPv4 header checksum validates to 0 when summed
        val ipCheckVerify = PacketCodec.computeIpv4Checksum(built, 0, 20)
        assertEquals(0, ipCheckVerify)

        // Parse back our own output to confirm swapped endpoints & intact payload
        val parsed = PacketCodec.parseIpv4Udp(built, built.size)
        assertNotNull(parsed)
        assertArrayEquals(PacketCodec.ipToBytes("10.10.0.1"), parsed!!.srcIp)
        assertArrayEquals(PacketCodec.ipToBytes("10.10.0.2"), parsed.dstIp)
        assertEquals(53, parsed.srcPort)
        assertEquals(54321, parsed.dstPort)
        assertArrayEquals(dnsQuery, parsed.payload)
    }

    @Test
    fun parseRejectsNonIpv4AndShortPackets() {
        assertNull(PacketCodec.parseIpv4Udp(ByteArray(10), 10))
        val ipv6 = ByteArray(40)
        ipv6[0] = 0x60 // IPv6
        assertNull(PacketCodec.parseIpv4Udp(ipv6, ipv6.size))
    }

    @Test
    fun extractDnsQuestionKeyNormalizesCase() {
        val query = byteArrayOf(
            0xAB.toByte(), 0xCD.toByte(), 0x01, 0x00, 0x00, 0x01, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x06, 'G'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 'g'.code.toByte(),
            'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'C'.code.toByte(), 'O'.code.toByte(), 'M'.code.toByte(),
            0x00,
            0x00, 0x01, // A
            0x00, 0x01  // IN
        )
        assertEquals("google.com:1:1", PacketCodec.extractDnsQuestionKey(query))
    }

    @Test
    fun extractCacheableTtlSecFromValidDnsAnswer() {
        // Minimal DNS response: 1 question (example.com A IN), 1 answer (ptr 0xC00C, A, IN, TTL=120, 4 bytes IP)
        val resp = byteArrayOf(
            0x12, 0x34,
            0x81.toByte(), 0x80.toByte(), // QR=1, RD=1, RA=1, RCODE=0
            0x00, 0x01, // QDCOUNT=1
            0x00, 0x01, // ANCOUNT=1
            0x00, 0x00, 0x00, 0x00,
            // Question: example.com
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(),
            'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00, 0x00, 0x01, 0x00, 0x01,
            // Answer: compressed pointer to offset 12, A, IN, TTL=120, rdlen=4, 93.184.216.34
            0xC0.toByte(), 0x0C,
            0x00, 0x01,
            0x00, 0x01,
            0x00, 0x00, 0x00, 120,
            0x00, 0x04,
            93, 184.toByte(), 216.toByte(), 34
        )
        assertEquals(120, PacketCodec.extractCacheableTtlSec(resp))
    }
}
