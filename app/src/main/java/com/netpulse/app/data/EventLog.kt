package com.netpulse.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque

/**
 * Lightweight in-memory ring buffer of recent network events (no disk/DB overhead).
 */
object EventLog {
    private const val MAX_ENTRIES = 40
    private val lock = Any()
    private val entries = ArrayDeque<EventLogEntry>(MAX_ENTRIES)

    private val _flow = MutableStateFlow<List<EventLogEntry>>(emptyList())
    val flow: StateFlow<List<EventLogEntry>> = _flow.asStateFlow()

    fun add(message: String, severity: LogSeverity = LogSeverity.INFO) {
        val snapshot = synchronized(lock) {
            entries.addFirst(EventLogEntry(System.currentTimeMillis(), message, severity))
            while (entries.size > MAX_ENTRIES) {
                entries.removeLast()
            }
            entries.toList()
        }
        _flow.value = snapshot
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
        _flow.value = emptyList()
    }
}
