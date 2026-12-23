package com.c207.drive.vehicle

import com.c207.drive.core.model.CentralLockState
import org.junit.Assert.assertEquals
import org.junit.Test

class CentralLockLatchTest {
    private class FakeStore(var snapshot: LockLatchSnapshot? = null) : LockLatchStore {
        override fun load() = snapshot
        override fun save(snapshot: LockLatchSnapshot) { this.snapshot = snapshot }
    }

    @Test fun `cold boot starts unlocked`() {
        val latch = CentralLockLatch(FakeStore())
        assertEquals(CentralLockState.UNLOCKED, latch.onProcessStart(bootCount = 81))
    }

    @Test fun `process restart inside the same boot restores the latched state`() {
        val store = FakeStore()
        CentralLockLatch(store).apply {
            onProcessStart(81)
            onPulse(RawCanC207Decoder.CentralLockCommand.LOCK, 81)
        }
        // APK install restarts the process; BOOT_COUNT is unchanged.
        assertEquals(CentralLockState.LOCKED, CentralLockLatch(store).onProcessStart(81))
    }

    @Test fun `a new ACC session resets to unlocked`() {
        val store = FakeStore()
        val latch = CentralLockLatch(store).apply { onProcessStart(81); onPulse(RawCanC207Decoder.CentralLockCommand.LOCK, 81) }
        assertEquals(CentralLockState.UNLOCKED, latch.onAccSessionReset(81))
        assertEquals(CentralLockState.UNLOCKED, CentralLockLatch(store).onProcessStart(81))
    }

    @Test fun `a new boot ignores the stored state`() {
        val store = FakeStore(LockLatchSnapshot(81, CentralLockState.LOCKED))
        assertEquals(CentralLockState.UNLOCKED, CentralLockLatch(store).onProcessStart(82))
    }
}
