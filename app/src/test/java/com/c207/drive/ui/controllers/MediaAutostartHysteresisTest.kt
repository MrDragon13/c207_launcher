package com.c207.drive.ui.controllers

import com.c207.drive.media.MusicAutostartGateway
import com.c207.drive.shell.v3.ObservedVisibility
import com.c207.drive.shell.v3.ShellStateV3
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaAutostartHysteresisTest {

    private class FakeGateway : MusicAutostartGateway {
        var readyCalls = 0
        override fun onLauncherReady() { readyCalls++ }
        override fun onAccSleepStarted() = Unit
        override fun onUserPaused() = Unit
        override fun onPlaybackStarted() = Unit
        override fun onSettingChanged() = Unit
        override fun cancel() = Unit
        override fun diagnosticsSummary(): String = "ok"
    }

    @Test
    fun ignoresShortVisibilityGlitchAndTriggersAfterHoldMs() {
        val gw = FakeGateway()
        var now = 1_000L
        val coordinator = MediaAutostartCoordinator(
            controller = gw,
            getState = { ShellStateV3(accSleeping = false) },
            clockMs = { now },
        )

        // Initial transition to VISIBLE completes after 220 ms
        assertEquals(ObservedVisibility.UNKNOWN, coordinator.onMusicVisibilityChanged(true, now))
        now += 250L
        assertEquals(ObservedVisibility.VISIBLE, coordinator.onMusicVisibilityChanged(true, now))
        assertEquals(0, gw.readyCalls)

        // Short 100 ms blip to HIDDEN must NOT flip stable state or trigger autostart
        now += 10L
        assertEquals(ObservedVisibility.VISIBLE, coordinator.onMusicVisibilityChanged(false, now))
        now += 100L
        assertEquals(ObservedVisibility.VISIBLE, coordinator.onMusicVisibilityChanged(false, now))
        assertEquals(0, gw.readyCalls)

        // Sustained HIDDEN >= 220 ms flips state and notifies gateway once
        now += 150L
        assertEquals(ObservedVisibility.HIDDEN, coordinator.onMusicVisibilityChanged(false, now))
        assertEquals(1, gw.readyCalls)
    }
}
