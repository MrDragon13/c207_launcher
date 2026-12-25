package com.c207.drive.vehicle

/** Latest payload per CAN id for ids somebody interprets; never shown raw. */
class LiveFrameCache(private val maxEntries: Int = 256) {
    data class Entry(val data: ByteArray, val lastSeenMs: Long)

    private val entries = LinkedHashMap<Int, Entry>()

    @Synchronized fun onCanFrame(id: Int, data: ByteArray, nowMs: Long) {
        entries.remove(id)
        entries[id] = Entry(data.copyOf(), nowMs)
        while (entries.size > maxEntries) {
            val oldest = entries.keys.first()
            entries.remove(oldest)
        }
    }

    @Synchronized fun snapshot(id: Int): Entry? = entries[id]?.let { it.copy(data = it.data.copyOf()) }

    fun latest(id: Int): ByteArray? = snapshot(id)?.data

    @Synchronized fun lastSeenMs(id: Int): Long? = entries[id]?.lastSeenMs

    @Synchronized fun reset() = entries.clear()
}
