package app.ezcall.android.legacy

import java.util.ArrayDeque

/** Bounded in-memory history measured by encoded wire size, not message count alone. */
internal class LegacySmsWindow<T>(
    private val maxCount: Int,
    private val maxBytes: Int,
    private val sizeOf: (T) -> Int
) {
    private data class Entry<T>(val value: T, val bytes: Int)
    private val entries = ArrayDeque<Entry<T>>()
    private var bytes = 0

    init { require(maxCount > 0 && maxBytes > 0) }

    fun add(value: T) {
        val size = sizeOf(value)
        require(size > 0)
        if (size > maxBytes) return
        while (entries.isNotEmpty() && (entries.size >= maxCount || size > maxBytes - bytes)) {
            bytes -= entries.removeFirst().bytes
        }
        entries.addLast(Entry(value, size))
        bytes += size
    }

    fun snapshot(): List<T> = entries.map { it.value }
    fun clear() { entries.clear(); bytes = 0 }
}
