package com.c207.drive.windowing

import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchWatchTest {
    @Test fun `slow cold start stays waiting instead of failing at 1_5 s`() {
        val w = LaunchWatch(maxWaitMs = 30_000L)
        assertEquals(LaunchWatch.Outcome.WAITING, w.start("ru.yandex.music", 0L, launchAccepted = true))
        assertEquals(LaunchWatch.Outcome.WAITING, w.onTick(1_500L, visible = false))
        assertEquals(LaunchWatch.Outcome.CONFIRMED, w.onTick(11_700L, visible = true))
    }

    @Test fun `a rejected launch fails immediately`() {
        assertEquals(LaunchWatch.Outcome.FAILED, LaunchWatch().start("x", 0L, launchAccepted = false))
    }

    @Test fun `a launch that never becomes visible fails after the deadline`() {
        val w = LaunchWatch(maxWaitMs = 30_000L)
        w.start("x", 0L, launchAccepted = true)
        assertEquals(LaunchWatch.Outcome.WAITING, w.onTick(29_999L, visible = false))
        assertEquals(LaunchWatch.Outcome.FAILED, w.onTick(30_000L, visible = false))
    }

    @Test fun `a new launch resets the watch`() {
        val w = LaunchWatch(maxWaitMs = 1000L)
        w.start("a", 0L, launchAccepted = true)
        assertEquals(LaunchWatch.Outcome.FAILED, w.onTick(1000L, visible = false))
        assertEquals(LaunchWatch.Outcome.WAITING, w.start("b", 1001L, launchAccepted = true))
    }
}
