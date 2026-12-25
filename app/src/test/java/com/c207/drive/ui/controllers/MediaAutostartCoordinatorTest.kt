package com.c207.drive.ui.controllers

import com.c207.drive.media.AutostartScheduler
import com.c207.drive.media.MusicAutostartController
import com.c207.drive.media.MusicAutostartGateway
import com.c207.drive.media.MusicAutostartPolicy
import com.c207.drive.media.MusicAutostartState
import com.c207.drive.media.MusicAutostartStateStore
import com.c207.drive.media.MusicSessionPort
import com.c207.drive.media.WarmMusicPort
import com.c207.drive.shell.v3.ShellStateV3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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

    private class FakeStore(
        var value: MusicAutostartState = MusicAutostartState()
    ) : MusicAutostartStateStore {
        override fun load(): MusicAutostartState = value
        override fun save(state: MusicAutostartState) { value = state }
    }

    private class FakeSession : MusicSessionPort {
        var active: String? = "ru.yandex.music"
        var playing = true
        var listenerGranted = true
        var installed = true
        var playCalls = 0
        var backgroundPlayCalls = 0
        override fun activePackage(): String? = active
        override fun isPlayingPackage(packageName: String): Boolean = playing && active == packageName
        override fun isListenerGranted(): Boolean = listenerGranted
        override fun isPackageInstalled(packageName: String): Boolean = installed
        override fun play() { playCalls++ }
        override fun requestBackgroundPlay() { backgroundPlayCalls++ }
    }

    private class FakeWarm : WarmMusicPort {
        override fun ensureLaunched(packageName: String): Boolean = true
        override fun release() {}
    }

    private class FakeScheduler : AutostartScheduler {
        var pending: (() -> Unit)? = null
        var schedules = 0
        override fun schedule(delayMs: Long, task: () -> Unit) {
            schedules++
            pending = task
        }
        override fun cancelAll() { pending = null }
        fun runNext() {
            val t = pending ?: error("no scheduled task")
            pending = null
            t()
        }
    }

    @Test
    fun stopThenResume_rearmsAutostartAfterLifecycleStop() {
        val store = FakeStore(MusicAutostartState(bootCount = 7))
        val session = FakeSession() // already playing target => first attempt completes immediately
        val scheduler = FakeScheduler()
        val controller = MusicAutostartController(
            settingsEnabled = { true },
            canAttempt = { true },
            session = session,
            warm = FakeWarm(),
            policy = MusicAutostartPolicy(store, { 1_000_000L }),
            scheduler = scheduler,
            bootCount = { 7 },
            startDelayMs = 10L,
            pollMs = 5L,
            sessionWaitMs = 15L,
            playWaitMs = 10L,
        )
        val coordinator = MediaAutostartCoordinator(controller, getState = { ShellStateV3() })

        // First activation: attempt runs and completes.
        coordinator.onResume(accSleeping = false)
        scheduler.runNext() // start delay -> attempt(), finishes as already_playing

        val schedulesAfterFirst = scheduler.schedules
        assertTrue("first attempt should have scheduled work", schedulesAfterFirst > 0)

        // Simulate lifecycle stop/start (the bug: cancel poisoned attemptInFlightOrDone).
        coordinator.stop()

        // After resume the coordinator must be able to trigger autostart again.
        coordinator.onResume(accSleeping = false)
        assertNotNull("autostart should be scheduled again after stop/resume", scheduler.pending)
    }

    @Test fun loneSignalSettlesAndSleepCancelsNextSignal() {
        var now = 0L
        val fake = FakeMusicAutostartGateway()
        val queue = mutableListOf<Runnable>()
        val c = MediaAutostartCoordinator(fake, { ShellStateV3() },
            schedule = { task, delay -> assertEquals(220L, delay); queue.add(task) },
            cancelTask = { queue.remove(it) }, clockMs = { now })
        c.onMusicVisibilityChanged(true)
        c.onMusicVisibilityChanged(false)
        assertEquals(1, queue.size)
        now = 220
        queue.removeAt(0).run()
        assertEquals(1, fake.launcherReadyCount)
        c.onMusicVisibilityChanged(true)
        c.onAccSleepStarted()
        assertTrue(queue.isEmpty())
    }
}
