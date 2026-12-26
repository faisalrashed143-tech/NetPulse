package com.netpulse.app.dns

/**
 * Tiny thread-safe LRU DNS cache that eliminates repeated lookup delays on slow mobile links.
 * Keeps memory usage minimal (<= 256 records) and clamps TTL to [30s, 300s] for freshness.
 */
class DnsCache(
    private val maxEntries: Int = 256,
    private val minTtlSec: Int = 30,
    private val maxTtlSec: Int = 300,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private class Entry(val response: ByteArray, val expiresAtMs: Long)

    private val lock = Any()
    private val map = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean {
            return size > maxEntries
        }
    }

    fun get(queryKey: String, originalQuery: ByteArray): ByteArray? {
        val cached = synchronized(lock) {
            val entry = map[queryKey] ?: return null
            if (nowMs() >= entry.expiresAtMs) {
                map.remove(queryKey)
                return null
            }
            entry.response
        }
        return PacketCodec.rewriteDnsId(cached, originalQuery)
    }

    fun put(queryKey: String, response: ByteArray, rawTtlSec: Int) {
        val effectiveTtl = rawTtlSec.coerceIn(minTtlSec, maxTtlSec)
        val expiresAt = nowMs() + effectiveTtl * 1000L
        val copy = response.copyOf()
        synchronized(lock) {
            map[queryKey] = Entry(copy, expiresAt)
        }
    }

    fun clear() {
        synchronized(lock) {
            map.clear()
        }
    }

    fun size(): Int = synchronized(lock) { map.size }
}
