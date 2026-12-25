package com.c207.drive.app

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ActivityMediaAndPriorityHelperTest {

    @Test
    fun dedupesCrossSourcePressesIgnoresRepeatsAndSuspendsPauseInAccSleep() {
        val events = mutableListOf<String>()
        var accSleeping = false
        val helper = ActivityMediaAndPriorityHelper(
            mediaSessionController = null,
            onAccSleepSuspendPause = { events += "acc_suspend_hook" },
            isSuspended = { false },
            isAccSleeping = { accSleeping },
            activePackageProvider = { "ru.yandex.music" },
            onNext = { events += "next" },
            onPrev = { events += "prev" },
            onToggle = { events += "toggle" },
            onPlay = { events += "play" },
            onPause = { events += "pause" },
            onPauseForSuspend = { events += "pause_for_suspend" }
        )

        // Repeat ignored
        assertTrue(helper.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_NEXT, "android", repeatCount = 1))
        assertTrue(events.isEmpty())

        // Cross-source dedupe within 100ms
        assertTrue(helper.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_NEXT, "android"))
        assertTrue(helper.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_NEXT, "can"))
        assertEquals(listOf("next"), events)

        // MEDIA_PAUSE during ACC sleep triggers suspend pause, NOT manual pause
        accSleeping = true
        assertTrue(helper.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PAUSE, "android"))
        assertEquals(listOf("next", "acc_suspend_hook", "pause_for_suspend"), events)

        // Priority takeover flags
        assertFalse(helper.hasPriorityTakeover())
        helper.oemCameraActive = true
        assertTrue(helper.hasPriorityTakeover())
        helper.oemCameraActive = false
        helper.comandDisplayActive = true
        assertTrue(helper.hasPriorityTakeover())
        helper.release()
    }
}
