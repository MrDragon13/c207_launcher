package com.c207.drive.infra.concurrency

import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class HandlerUiSchedulerTest {
    @Test
    fun `postDelayed runs action on looper`() {
        val scheduler = HandlerUiScheduler(Handler(Looper.getMainLooper()))
        var runs = 0
        scheduler.postDelayed(Runnable { runs++ }, 100)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, runs)
    }

    @Test
    fun `release cancels pending action`() {
        val scheduler = HandlerUiScheduler(Handler(Looper.getMainLooper()))
        var runs = 0
        scheduler.postDelayed(Runnable { runs++ }, 100)
        scheduler.release()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(0, runs)
    }
}
