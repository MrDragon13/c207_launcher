package com.c207.drive.app

import com.c207.drive.vehicle.CanReading
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class GearSnapshotTest {
    @Test fun delayedBinderReplyCannotReplaceLiveGearOrCrossSessions() = runTest {
        val values = mutableListOf<CanReading>()
        var reply = 1
        val snapshot = GearSnapshot(this, { true }, { reply }, { values.add(it) },
            StandardTestDispatcher(testScheduler), { testScheduler.currentTime })
        snapshot.refresh()
        snapshot.onReading(CanReading.Gear(2))
        testScheduler.runCurrent()
        assertEquals(listOf(CanReading.Gear(2)), values)
        snapshot.invalidate()
        snapshot.refresh()
        snapshot.invalidate()
        testScheduler.runCurrent()
        assertEquals(1, values.size)
        reply = 42
        snapshot.refresh()
        testScheduler.runCurrent()
        assertEquals(1, values.size)
        reply = 3
        testScheduler.advanceTimeBy(2001)
        snapshot.onReading(CanReading.Controls())
        testScheduler.runCurrent()
        assertEquals(CanReading.Gear(3), values.last())
    }
}
