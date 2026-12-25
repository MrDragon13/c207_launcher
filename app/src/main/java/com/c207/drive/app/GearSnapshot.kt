package com.c207.drive.app

import android.os.SystemClock
import com.c207.drive.vehicle.CanReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Only the newest binder query can fill a gap. A live gear event always wins. */
internal class GearSnapshot(
    private val scope: CoroutineScope,
    private val connected: () -> Boolean,
    private val query: () -> Int?,
    private val accept: (CanReading) -> Unit,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private var generation = 0L
    private var nextRead = 0L

    fun invalidate() { generation++; nextRead = 0L }

    fun refresh() {
        val now = clock()
        if (!connected() || now < nextRead) return
        nextRead = now + 2000L
        val token = ++generation
        scope.launch {
            val value = withContext(io) { query() }
            if (token == generation && connected() && value != null && value in 0..3) {
                accept(CanReading.Gear(value))
            }
        }
    }

    fun onReading(reading: CanReading) {
        if (reading is CanReading.Gear || reading is CanReading.Controls && reading.gear != null) generation++
        else if (reading is CanReading.Controls) refresh()
        accept(reading)
    }
}
