package com.c207.drive.ui.controllers

import com.c207.drive.media.MusicAutostartGateway
import com.c207.drive.shell.v3.ShellStateV3
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaAutostartCoordinatorTest {
    private class FakeMusicAutostartGateway : MusicAutostartGateway {
        var launcherReadyCount = 0
        var accSleepStartedCount = 0
        var cancelledCount = 0
        var settingChangedCount = 0

        override fun onLauncherReady() { launcherReadyCount++ }
        override fun onAccSleepStarted() { accSleepStartedCount++ }
        override fun onUserPaused() {}
        override fun onPlaybackStarted() {}
        override fun onSettingChanged() { settingChangedCount++ }
        override fun cancel() { cancelledCount++ }
        override fun diagnosticsSummary(): String = "fake"
    }

    @Test
    fun onResume_doesNotTriggerWhenAccSleeping() {
        val fake = FakeMusicAutostartGateway()
        val coordinator = MediaAutostartCoordinator(fake, getState = { ShellStateV3() })
        coordinator.onResume(accSleeping = true)
        assertEquals(0, fake.launcherReadyCount)
    }

    @Test
    fun onResume_triggersWhenAwake() {
        val fake = FakeMusicAutostartGateway()
        val coordinator = MediaAutostartCoordinator(fake, getState = { ShellStateV3() })
        coordinator.onResume(accSleeping = false)
        assertEquals(1, fake.launcherReadyCount)
    }

    @Test
    fun onSceneApplied_doesNotTriggerWhenAccSleeping() {
        val fake = FakeMusicAutostartGateway()
        val coordinator = MediaAutostartCoordinator(
            fake,
            getState = { ShellStateV3(accSleeping = true) }
        )
        coordinator.onSceneApplied("city_70_30")
        assertEquals(0, fake.launcherReadyCount)
    }
}
