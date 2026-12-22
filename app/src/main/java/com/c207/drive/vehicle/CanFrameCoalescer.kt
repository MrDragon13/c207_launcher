package com.c207.drive.vehicle

/**
 * Coalesces decoded CAN frames into 100 ms batches and marks values delivered only after
 * [deliver] acknowledges the batch.
 *
 * Urgent readings (VIN fragments and blinker edges) are delivered immediately, while every
 * pending reading still reaches [observe] on flush so freshness consumers see repeated values.
 */
internal class CanFrameCoalescer(
    private val deliver: (Map<Int, RawCanC207Decoder.Reading>) -> Boolean,
    private val observe: (Map<Int, RawCanC207Decoder.Reading>, Long?) -> Unit,
    private val schedule: (delayMs: Long, task: () -> Unit) -> Unit,
    private val windowMs: Long = 100L
) {
    private val pending = LinkedHashMap<Int, RawCanC207Decoder.Reading>()
    private val delivered = HashMap<Int, RawCanC207Decoder.Reading>()
    private var wheelTimestampMs: Long? = null
    private var scheduled = false
    private var generation = 0L

    fun enqueue(id: Int, reading: RawCanC207Decoder.Reading, timestampMs: Long? = null) {
        pending[id] = reading
        if (id == 0x203 && timestampMs != null) wheelTimestampMs = timestampMs
        if (!scheduled) {
            scheduled = true
            val gen = generation
            schedule(windowMs) { if (gen == generation) flush(gen) }
        }
        if (isUrgent(id, reading) && deliver(mapOf(id to reading))) delivered[id] = reading
    }

    private fun isUrgent(id: Int, reading: RawCanC207Decoder.Reading): Boolean {
        if (reading is RawCanC207Decoder.Reading.VinFragment) return true
        if (id != 0x045 || reading !is RawCanC207Decoder.Reading.DriverControls) return false
        val previous = delivered[id] as? RawCanC207Decoder.Reading.DriverControls
        return previous == null ||
            previous.leftBlinker != reading.leftBlinker ||
            previous.rightBlinker != reading.rightBlinker
    }

    private fun flush(gen: Long) {
        if (gen != generation) return
        scheduled = false
        val observed = pending.toMap()
        pending.clear()
        val timestamp = wheelTimestampMs
        wheelTimestampMs = null
        if (observed.isEmpty()) return
        observe(observed, timestamp)
        val changed = observed.filter { (id, reading) -> delivered[id] != reading }
        if (changed.isNotEmpty() && deliver(changed)) delivered.putAll(changed)
    }

    fun reset() {
        generation++
        pending.clear()
        delivered.clear()
        wheelTimestampMs = null
        scheduled = false
    }
}
