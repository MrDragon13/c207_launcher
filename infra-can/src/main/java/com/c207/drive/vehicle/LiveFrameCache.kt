package com.c207.drive.vehicle

/** Latest payload per CAN id for ids somebody interprets; never shown raw. */
class LiveFrameCache(private val maxEntries: Int = 256) {
    private data class Entry(val data: ByteArray, val lastSeenMs: Long)

    private val entries = LinkedHashMap<Int, Entry>()

    fun onCanFrame(id: Int, data: ByteArray, nowMs: Long) {
        entries.remove(id)
        entries[id] = Entry(data.copyOf(), nowMs)
        while (entries.size > maxEntries) {
            val oldest = entries.keys.first()
            entries.remove(oldest)
        }
    }

    fun latest(id: Int): ByteArray? = entries[id]?.data

    fun lastSeenMs(id: Int): Long? = entries[id]?.lastSeenMs

    fun reset() = entries.clear()
}
