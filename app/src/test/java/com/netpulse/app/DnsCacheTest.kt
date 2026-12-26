package com.netpulse.app

import com.netpulse.app.dns.DnsCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DnsCacheTest {

    @Test
    fun rewritesTransactionIdOnCacheHitAndExpiresByClampedTtl() {
        var fakeNow = 1000L
        val cache = DnsCache(maxEntries = 2, minTtlSec = 30, maxTtlSec = 300, nowMs = { fakeNow })

        val storedResp = byteArrayOf(0x00, 0x01, 0x81.toByte(), 0x80.toByte(), 0x00, 0x01)
        // Raw TTL 5s is clamped up to 30s minimum
        cache.put("example.com:1:1", storedResp, rawTtlSec = 5)

        val queryNewId = byteArrayOf(0x5A, 0x7F, 0x01, 0x00)
        val hit = cache.get("example.com:1:1", queryNewId)
        assertNotNull(hit)
        assertEquals(0x5A.toByte(), hit!![0])
        assertEquals(0x7F.toByte(), hit[1])

        // Advance past 30s clamped expiry
        fakeNow += 31_000L
        assertNull(cache.get("example.com:1:1", queryNewId))
    }

    @Test
    fun evictsOldestEntryWhenMaxCapacityExceeded() {
        val cache = DnsCache(maxEntries = 2)
        val sample = byteArrayOf(0x01, 0x02, 0x81.toByte(), 0x80.toByte())
        cache.put("a.com:1:1", sample, 60)
        cache.put("b.com:1:1", sample, 60)
        cache.put("c.com:1:1", sample, 60)

        assertEquals(2, cache.size())
        assertNull(cache.get("a.com:1:1", sample))
        assertNotNull(cache.get("b.com:1:1", sample))
        assertNotNull(cache.get("c.com:1:1", sample))
    }
}
