package com.c207.drive.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicAutostartPolicyTest {
    private class FakeStore(var value: MusicAutostartState = MusicAutostartState()) : MusicAutostartStateStore {
        var saves = 0

        override fun load(): MusicAutostartState = value

        override fun save(state: MusicAutostartState) {
            value = state
            saves++
        }
    }

    private val store = FakeStore()
    private var now = 1_000_000L
    private val policy = MusicAutostartPolicy(store, { now })

    @Test fun `fresh state allows autostart and records boot count`() {
        assertTrue(policy.onLauncherReady(7))
        assertEquals(7, store.value.bootCount)
        assertFalse(store.value.manualPause)
        assertEquals(0L, store.value.accSleepStartedAtMs)
        assertEquals(store.value, policy.snapshot())
    }

    @Test fun `manual pause survives same-boot short acc sleep`() {
        assertTrue(policy.onLauncherReady(7))
        policy.onUserPaused()
        assertTrue(store.value.manualPause)
        now += 10 * 60_000L
        policy.onAccSleepStarted()
        assertEquals(now, store.value.accSleepStartedAtMs)
        now += 5 * 60_000L
        assertFalse(policy.onLauncherReady(7))
        val state = store.value
        assertTrue(state.manualPause)
        assertEquals(0L, state.accSleepStartedAtMs)
    }

    @Test fun `manual pause resets after at least twenty minutes of acc sleep`() {
        assertTrue(policy.onLauncherReady(7))
        val t0 = now
        policy.onUserPaused()
        policy.onAccSleepStarted()
        now = t0 + 1_199_999L
        assertFalse(policy.onLauncherReady(7))
        assertTrue(store.value.manualPause)
        val t1 = now
        policy.onUserPaused()
        policy.onAccSleepStarted()
        now = t1 + 1_200_000L
        assertTrue(policy.onLauncherReady(7))
        assertFalse(store.value.manualPause)
        assertEquals(0L, store.value.accSleepStartedAtMs)
    }

    @Test fun `boot count read failure preserves manual pause latch`() {
        assertTrue(policy.onLauncherReady(7))
        policy.onUserPaused()
        val savesBefore = store.saves

        assertFalse(policy.onLauncherReady(-1))
        assertTrue(store.value.manualPause)
        assertEquals(7, store.value.bootCount)
        assertEquals(savesBefore, store.saves)
    }

    @Test fun `boot count read failure with fresh state keeps unknown boot and allows autostart`() {
        assertTrue(policy.onLauncherReady(-1))
        assertEquals(-1, store.value.bootCount)
        assertFalse(store.value.manualPause)
        assertEquals(0, store.saves)
    }

    @Test fun `cold boot clears manual pause regardless of idle time`() {
        assertTrue(policy.onLauncherReady(7))
        policy.onUserPaused()
        policy.onAccSleepStarted()
        now += 1_000L
        assertTrue(policy.onLauncherReady(8))
        assertFalse(store.value.manualPause)
        assertEquals(8, store.value.bootCount)
        assertEquals(0L, store.value.accSleepStartedAtMs)
    }

    @Test fun `playback start clears manual pause`() {
        policy.onUserPaused()
        assertTrue(store.value.manualPause)
        policy.onPlaybackStarted()
        assertFalse(store.value.manualPause)
        assertTrue(policy.onLauncherReady(7))
    }

    @Test fun `interrupted sleep resets only the cleared timestamp not the latch`() {
        assertTrue(policy.onLauncherReady(7))
        policy.onUserPaused()
        policy.onAccSleepStarted()
        now += 5 * 60_000L
        assertFalse(policy.onLauncherReady(7))
        assertEquals(0L, store.value.accSleepStartedAtMs)
        assertTrue(store.value.manualPause)
    }

    @Test fun `snapshot reports persisted state without saving`() {
        val saved = MusicAutostartState(bootCount = 7, manualPause = true, accSleepStartedAtMs = 500L)
        store.value = saved
        assertEquals(saved, policy.snapshot())
        assertEquals(0, store.saves)
    }

    @Test fun `redundant transitions do not rewrite state`() {
        policy.onPlaybackStarted()
        assertEquals(0, store.saves)
        policy.onUserPaused()
        assertEquals(1, store.saves)
        policy.onUserPaused()
        assertEquals(1, store.saves)
        assertTrue(policy.onLauncherReady(7))
        assertEquals(2, store.saves)
        assertTrue(policy.onLauncherReady(7))
        assertEquals(2, store.saves)
        policy.onUserPaused()
        assertEquals(3, store.saves)
        policy.onPlaybackStarted()
        assertEquals(4, store.saves)
        policy.onPlaybackStarted()
        assertEquals(4, store.saves)
    }
}
