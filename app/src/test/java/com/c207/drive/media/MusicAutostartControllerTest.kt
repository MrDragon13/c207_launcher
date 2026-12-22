package com.c207.drive.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TARGET_PACKAGE = "ru.yandex.music"

class MusicAutostartControllerTest {
    private class FakeStore(
        var value: MusicAutostartState = MusicAutostartState()
    ) : MusicAutostartStateStore {
        override fun load(): MusicAutostartState = value

        override fun save(state: MusicAutostartState) {
            value = state
        }
    }

    private class FakeSession : MusicSessionPort {
        var active: String? = null
        var playing = false
        var listenerGranted = true
        var installed = true
        var playCalls = 0
        var backgroundPlayCalls = 0

        override fun activePackage(): String? = active

        override fun isPlayingPackage(packageName: String): Boolean = playing && active == packageName

        override fun isListenerGranted(): Boolean = listenerGranted

        override fun isPackageInstalled(packageName: String): Boolean = installed

        override fun play() {
            playCalls++
        }

        override fun requestBackgroundPlay() {
            backgroundPlayCalls++
        }
    }

    private class FakeWarm(var launchResult: Boolean = true) : WarmMusicPort {
        val launched = mutableListOf<String>()
        var released = 0

        override fun ensureLaunched(packageName: String): Boolean {
            launched += packageName
            return launchResult
        }

        override fun release() {
            released++
        }
    }

    private class FakeScheduler : AutostartScheduler {
        var pending: Pair<Long, () -> Unit>? = null
        var cancels = 0
        var schedules = 0

        override fun schedule(delayMs: Long, task: () -> Unit) {
            schedules++
            pending = delayMs to task
        }

        override fun cancelAll() {
            cancels++
            pending = null
        }

        fun runNext(): Long {
            val next = pending ?: throw AssertionError("no scheduled task to run")
            pending = null
            val (delayMs, task) = next
            task()
            return delayMs
        }
    }

    private class Harness(
        var enabled: Boolean = true,
        var canAttempt: Boolean = true,
        var bootCount: Int = 7,
        launchResult: Boolean = true
    ) {
        val store = FakeStore(MusicAutostartState(bootCount = bootCount))
        var wallMs = 1_000_000L
        val policy = MusicAutostartPolicy(store, { wallMs })
        val session = FakeSession()
        val warm = FakeWarm(launchResult)
        val scheduler = FakeScheduler()
        val logs = mutableListOf<String>()
        val controller = MusicAutostartController(
            settingsEnabled = { enabled },
            canAttempt = { canAttempt },
            session = session,
            warm = warm,
            policy = policy,
            scheduler = scheduler,
            bootCount = { bootCount },
            startDelayMs = 10L,
            pollMs = 5L,
            sessionWaitMs = 15L,
            playWaitMs = 10L,
            log = { logs += it }
        )
    }

    @Test
    fun `no session launches hidden display then plays when session appears and confirms playing`() {
        val h = Harness()

        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        assertTrue(h.warm.launched.isEmpty())
        assertEquals(0, h.session.playCalls)

        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertEquals(0, h.session.playCalls)
        assertEquals(5L, h.scheduler.pending?.first)

        h.session.active = TARGET_PACKAGE
        h.session.playing = false
        h.scheduler.runNext()
        assertEquals(1, h.session.playCalls)
        assertTrue(h.logs.contains("session_found"))
        assertEquals(5L, h.scheduler.pending?.first)

        h.session.playing = true
        h.scheduler.runNext()
        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("started"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=started"))
    }

    @Test
    fun `already playing target does nothing`() {
        val h = Harness()
        h.session.active = TARGET_PACKAGE
        h.session.playing = true

        h.controller.onLauncherReady()
        h.scheduler.runNext()

        assertTrue(h.warm.launched.isEmpty())
        assertEquals(0, h.session.playCalls)
        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("already_playing"))
    }

    @Test
    fun `existing paused target session resumes without warm launch`() {
        val h = Harness()
        h.session.active = TARGET_PACKAGE
        h.session.playing = false

        h.controller.onLauncherReady()
        h.scheduler.runNext()

        assertEquals(1, h.session.playCalls)
        assertTrue(h.warm.launched.isEmpty())
        assertTrue(h.logs.contains("resume_existing"))
        assertEquals(5L, h.scheduler.pending?.first)

        h.session.playing = true
        h.scheduler.runNext()
        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("started"))
    }

    @Test
    fun `session timeout tries background play once then gives up`() {
        val h = Harness(launchResult = true)
        h.session.active = null

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)

        h.scheduler.runNext()
        assertEquals(0, h.session.backgroundPlayCalls)
        assertNotNull(h.scheduler.pending)
        h.scheduler.runNext()
        assertEquals(0, h.session.backgroundPlayCalls)
        assertNotNull(h.scheduler.pending)
        h.scheduler.runNext()
        assertEquals(1, h.session.backgroundPlayCalls)
        assertTrue(h.logs.contains("session_timeout_fallback"))
        assertNotNull(h.scheduler.pending)

        h.session.active = TARGET_PACKAGE
        h.session.playing = false
        h.scheduler.runNext()
        assertEquals(1, h.session.playCalls)
        assertEquals(1, h.session.backgroundPlayCalls)
        assertNotNull(h.scheduler.pending)

        h.session.playing = true
        h.scheduler.runNext()
        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("started_fallback"))
    }

    @Test
    fun `background fallback also times out cleanly`() {
        val h = Harness()
        h.session.active = null

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        repeat(3) { h.scheduler.runNext() }
        assertEquals(1, h.session.backgroundPlayCalls)
        assertNotNull(h.scheduler.pending)

        h.scheduler.runNext()
        assertNotNull(h.scheduler.pending)
        h.scheduler.runNext()

        assertNull(h.scheduler.pending)
        assertEquals(1, h.session.backgroundPlayCalls)
        assertEquals(0, h.session.playCalls)
        assertTrue(h.logs.contains("fallback_timeout"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=fallback_timeout"))
    }

    @Test
    fun `fallback plays the appeared session only once`() {
        val h = Harness()
        h.session.active = null

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        repeat(3) { h.scheduler.runNext() }
        assertEquals(1, h.session.backgroundPlayCalls)

        h.session.active = TARGET_PACKAGE
        h.session.playing = false
        h.scheduler.runNext()
        assertEquals(1, h.session.playCalls)
        assertNotNull(h.scheduler.pending)

        h.scheduler.runNext()
        assertNull(h.scheduler.pending)
        assertEquals(1, h.session.playCalls)
        assertTrue(h.logs.contains("fallback_timeout"))
    }

    @Test
    fun `manual pause blocks autostart until twenty minute idle reset`() {
        val h = Harness()
        h.policy.onUserPaused()

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertTrue(h.warm.launched.isEmpty())
        assertEquals(0, h.session.playCalls)
        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("manual_pause"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=manual_pause"))

        h.controller.onAccSleepStarted()
        h.wallMs += MusicAutostartPolicy.IDLE_RESET_MS
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertFalse(h.store.value.manualPause)
    }

    @Test
    fun `manual pause survives short acc sleep and clears after twenty minutes`() {
        val h = Harness()
        h.policy.onLauncherReady(7)
        h.policy.onUserPaused()

        h.controller.onAccSleepStarted()
        h.wallMs += MusicAutostartPolicy.IDLE_RESET_MS - 1
        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertTrue(h.warm.launched.isEmpty())
        assertEquals(1, h.logs.count { it == "manual_pause" })
        assertTrue(h.store.value.manualPause)

        h.controller.onAccSleepStarted()
        h.wallMs += MusicAutostartPolicy.IDLE_RESET_MS
        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertFalse(h.store.value.manualPause)
    }

    @Test
    fun `cold boot resets latch and allows autostart`() {
        val h = Harness()
        h.policy.onLauncherReady(7)
        h.policy.onUserPaused()
        assertTrue(h.store.value.manualPause)

        h.bootCount = 8
        h.controller.onLauncherReady()
        h.scheduler.runNext()

        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertFalse(h.store.value.manualPause)
        assertEquals(8, h.store.value.bootCount)
    }

    @Test
    fun `one attempt per activation and rearm after acc sleep`() {
        val h = Harness()

        h.controller.onLauncherReady()
        val first = h.scheduler.pending
        assertNotNull(first)
        assertEquals(10L, first!!.first)

        h.controller.onLauncherReady()
        assertSame(first, h.scheduler.pending)
        assertEquals(1, h.scheduler.schedules)
        assertEquals(1, h.scheduler.cancels)

        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        h.session.active = TARGET_PACKAGE
        h.scheduler.runNext()
        h.session.playing = true
        h.scheduler.runNext()
        assertNull(h.scheduler.pending)
        val schedulesAfterFinish = h.scheduler.schedules

        h.controller.onLauncherReady()
        assertNull(h.scheduler.pending)
        assertEquals(schedulesAfterFinish, h.scheduler.schedules)

        h.controller.onAccSleepStarted()
        assertNull(h.scheduler.pending)
        assertTrue(h.warm.released >= 1)

        h.session.active = null
        h.session.playing = false
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()
        assertEquals(2, h.warm.launched.size)
    }

    @Test
    fun `guard failure at fire time skips without consuming activation`() {
        val h = Harness(canAttempt = false)

        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()

        assertTrue(h.warm.launched.isEmpty())
        assertEquals(0, h.session.playCalls)
        assertNull(h.scheduler.pending)
        assertTrue(h.logs.isEmpty())

        h.canAttempt = true
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertNotNull(h.scheduler.pending)
    }

    @Test
    fun `disabled setting at fire time skips without consuming activation`() {
        val h = Harness(enabled = false)

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertTrue(h.warm.launched.isEmpty())
        assertNull(h.scheduler.pending)

        h.enabled = true
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
    }

    @Test
    fun `disabled setting missing listener or missing package skip quietly`() {
        val disabled = Harness(enabled = false)
        disabled.controller.onLauncherReady()
        disabled.scheduler.runNext()
        assertTrue(disabled.warm.launched.isEmpty())
        assertEquals(0, disabled.session.playCalls)
        assertEquals(0, disabled.session.backgroundPlayCalls)
        assertNull(disabled.scheduler.pending)
        assertTrue(disabled.logs.isEmpty())

        val noListener = Harness()
        noListener.session.listenerGranted = false
        noListener.controller.onLauncherReady()
        noListener.scheduler.runNext()
        assertTrue(noListener.warm.launched.isEmpty())
        assertEquals(0, noListener.session.playCalls)
        assertNull(noListener.scheduler.pending)
        assertTrue(noListener.logs.contains("no_listener"))
        noListener.controller.onLauncherReady()
        assertNull(noListener.scheduler.pending)

        val notInstalled = Harness()
        notInstalled.session.installed = false
        notInstalled.controller.onLauncherReady()
        notInstalled.scheduler.runNext()
        assertTrue(notInstalled.warm.launched.isEmpty())
        assertEquals(0, notInstalled.session.playCalls)
        assertNull(notInstalled.scheduler.pending)
        assertTrue(notInstalled.logs.contains("not_installed"))
    }

    @Test
    fun `acc sleep during waits cancels timers releases warm display and prevents late play`() {
        val h = Harness()

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertEquals(5L, h.scheduler.pending?.first)

        h.scheduler.runNext()
        assertEquals(5L, h.scheduler.pending?.first)
        assertEquals(0, h.warm.released)

        h.controller.onAccSleepStarted()

        assertEquals(1, h.warm.released)
        assertNull(h.scheduler.pending)
        assertEquals(0, h.session.playCalls)
        assertEquals(0, h.session.backgroundPlayCalls)
        assertTrue(h.logs.contains("acc_sleep"))

        h.session.active = TARGET_PACKAGE
        h.session.playing = false
        assertNull(h.scheduler.pending)
        assertEquals(0, h.session.playCalls)
    }

    @Test
    fun `acc sleep during fallback wait cancels fallback and prevents late play`() {
        val h = Harness()
        h.session.active = null

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        repeat(3) { h.scheduler.runNext() }
        assertEquals(1, h.session.backgroundPlayCalls)
        assertTrue(h.logs.contains("session_timeout_fallback"))
        assertNotNull(h.scheduler.pending)
        assertEquals(0, h.warm.released)

        h.controller.onAccSleepStarted()

        assertEquals(1, h.warm.released)
        assertNull(h.scheduler.pending)
        assertEquals(0, h.session.playCalls)
        assertEquals(1, h.session.backgroundPlayCalls)
        assertTrue(h.logs.contains("acc_sleep"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=acc_sleep"))
        assertTrue(h.controller.diagnosticsSummary().contains("pending=none"))

        // A session appearing afterwards must not receive a late fallback play().
        h.session.active = TARGET_PACKAGE
        h.session.playing = false
        assertNull(h.scheduler.pending)
        assertEquals(0, h.session.playCalls)
    }

    @Test
    fun `acc sleep during start delay and play wait cancels pending work`() {
        val duringDelay = Harness()
        duringDelay.controller.onLauncherReady()
        assertNotNull(duringDelay.scheduler.pending)
        duringDelay.controller.onAccSleepStarted()
        assertNull(duringDelay.scheduler.pending)
        assertTrue(duringDelay.warm.launched.isEmpty())
        assertEquals(1, duringDelay.warm.released)

        val duringPlay = Harness()
        duringPlay.controller.onLauncherReady()
        duringPlay.scheduler.runNext()
        duringPlay.session.active = TARGET_PACKAGE
        duringPlay.scheduler.runNext()
        assertEquals(1, duringPlay.session.playCalls)
        assertNotNull(duringPlay.scheduler.pending)

        duringPlay.controller.onAccSleepStarted()
        assertNull(duringPlay.scheduler.pending)
        assertEquals(1, duringPlay.warm.released)
        assertEquals(1, duringPlay.session.playCalls)

        duringPlay.controller.onLauncherReady()
        assertEquals(10L, duringPlay.scheduler.pending?.first)
        duringPlay.scheduler.runNext()
        assertEquals(1, duringPlay.warm.launched.size)
        assertEquals(2, duringPlay.session.playCalls)
    }

    @Test
    fun `acc sleep after skipped wake attempt records new sleep start and cancels pending timer`() {
        val h = Harness()

        // Sleep #1.
        h.controller.onAccSleepStarted()
        assertEquals(h.wallMs, h.store.value.accSleepStartedAtMs)
        assertEquals(1, h.warm.released)

        // Wake, but the delayed attempt fires while the guard is closed: it must not consume
        // the activation.
        h.wallMs += 30_000L
        h.canAttempt = false
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()
        assertTrue(h.warm.launched.isEmpty())
        assertNull(h.scheduler.pending)

        // Sleep #2 after another launcher-ready: must overwrite the sleep start, cancel the
        // pending timer and release the warm display again.
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.wallMs += 60_000L
        val secondSleepAt = h.wallMs
        h.controller.onAccSleepStarted()
        assertEquals(secondSleepAt, h.store.value.accSleepStartedAtMs)
        assertEquals(2, h.warm.released)
        assertNull(h.scheduler.pending)
        assertEquals(2, h.logs.count { it == "acc_sleep" })

        // A later wake with the guard open launches normally.
        h.canAttempt = true
        h.wallMs += 5_000L
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertNotNull(h.scheduler.pending)
    }

    @Test
    fun `diagnostics summary reports last outcome and pending state`() {
        val h = Harness()

        val initial = h.controller.diagnosticsSummary()
        assertTrue(initial.startsWith("on;"))
        assertTrue(initial.contains("attempt=idle"))
        assertTrue(initial.contains("pending=none"))
        assertTrue(initial.contains("last=idle"))
        assertTrue(initial.contains("manualPause=false"))
        assertTrue(initial.contains("accSleepRecorded=false"))
        assertTrue(initial.contains("bootCount=7"))

        h.controller.onLauncherReady()
        val scheduled = h.controller.diagnosticsSummary()
        assertTrue(scheduled.contains("attempt=idle"))
        assertTrue(scheduled.contains("pending=start"))
        assertTrue(scheduled.contains("last=idle"))

        h.scheduler.runNext()
        val waiting = h.controller.diagnosticsSummary()
        assertTrue(waiting.contains("attempt=in_flight"))
        assertTrue(waiting.contains("pending=session"))
        assertTrue(waiting.contains("last=idle"))

        h.session.active = TARGET_PACKAGE
        h.scheduler.runNext()
        val playingWait = h.controller.diagnosticsSummary()
        assertTrue(playingWait.contains("attempt=in_flight"))
        assertTrue(playingWait.contains("pending=play"))

        h.session.playing = true
        h.scheduler.runNext()
        val done = h.controller.diagnosticsSummary()
        assertTrue(done.contains("attempt=done"))
        assertTrue(done.contains("pending=none"))
        assertTrue(done.contains("last=started"))
        assertTrue(done.contains("manualPause=false"))
        assertTrue(done.contains("bootCount=7"))

        h.controller.onUserPaused()
        val paused = h.controller.diagnosticsSummary()
        assertTrue(paused.contains("last=user_paused"))
        assertTrue(paused.contains("manualPause=true"))

        h.controller.onAccSleepStarted()
        val asleep = h.controller.diagnosticsSummary()
        assertTrue(asleep.contains("attempt=idle"))
        assertTrue(asleep.contains("last=acc_sleep"))
        assertTrue(asleep.contains("accSleepRecorded=true"))
    }

    @Test
    fun `manual pause during attempt cancels pending polls and keeps activation consumed`() {
        val h = Harness()

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertNotNull(h.scheduler.pending)

        h.controller.onUserPaused()
        assertTrue(h.store.value.manualPause)
        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("user_paused"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=user_paused"))

        h.session.active = TARGET_PACKAGE
        h.session.playing = false
        h.controller.onLauncherReady()
        assertNull(h.scheduler.pending)
        assertEquals(0, h.session.playCalls)

        h.controller.onPlaybackStarted()
        assertFalse(h.store.value.manualPause)
        h.controller.onLauncherReady()
        assertNull(h.scheduler.pending)

        h.controller.onAccSleepStarted()
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
    }

    @Test
    fun `play wait times out when playback never starts`() {
        val h = Harness()

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        h.session.active = TARGET_PACKAGE
        h.scheduler.runNext()
        assertEquals(1, h.session.playCalls)
        assertEquals(5L, h.scheduler.pending?.first)

        h.scheduler.runNext()
        assertNotNull(h.scheduler.pending)
        h.scheduler.runNext()

        assertNull(h.scheduler.pending)
        assertEquals(1, h.session.playCalls)
        assertTrue(h.logs.contains("play_timeout"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=play_timeout"))
    }

    @Test
    fun `warm launch failure still waits for session and logs failure`() {
        val h = Harness(launchResult = false)

        h.controller.onLauncherReady()
        h.scheduler.runNext()

        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertTrue(h.logs.contains("warm_launch_failed"))
        assertNotNull(h.scheduler.pending)

        h.session.active = TARGET_PACKAGE
        h.scheduler.runNext()
        assertEquals(1, h.session.playCalls)
        h.session.playing = true
        h.scheduler.runNext()
        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("started"))
    }

    @Test
    fun `mid attempt guard failure aborts and re-arms for retry`() {
        val h = Harness()

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertNotNull(h.scheduler.pending)

        h.canAttempt = false
        h.scheduler.runNext()

        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("aborted"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=aborted"))
        assertTrue(h.controller.diagnosticsSummary().contains("attempt=idle"))
        assertEquals(0, h.session.playCalls)
        assertEquals(0, h.session.backgroundPlayCalls)

        h.canAttempt = true
        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()
        assertEquals(2, h.warm.launched.size)
        assertNotNull(h.scheduler.pending)

        // Play-wait abort also re-arms and resumes the existing session.
        val p = Harness()
        p.session.active = TARGET_PACKAGE
        p.controller.onLauncherReady()
        p.scheduler.runNext()
        assertNotNull(p.scheduler.pending)
        p.enabled = false
        p.scheduler.runNext()
        assertNull(p.scheduler.pending)
        assertTrue(p.logs.contains("aborted"))
        assertEquals(1, p.session.playCalls)

        p.enabled = true
        p.controller.onLauncherReady()
        assertEquals(10L, p.scheduler.pending?.first)
        p.scheduler.runNext()
        assertTrue(p.warm.launched.isEmpty())
        assertEquals(2, p.session.playCalls)
        assertNotNull(p.scheduler.pending)
    }

    @Test
    fun `session appearing already playing during wait finishes with playing`() {
        val h = Harness()

        h.controller.onLauncherReady()
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
        assertNotNull(h.scheduler.pending)

        h.session.active = TARGET_PACKAGE
        h.session.playing = true
        h.scheduler.runNext()

        assertNull(h.scheduler.pending)
        assertEquals(0, h.session.playCalls)
        assertTrue(h.logs.contains("playing"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=playing"))
    }

    @Test
    fun `cancel clears pending work and records cancelled`() {
        val h = Harness()
        h.controller.onLauncherReady()
        assertNotNull(h.scheduler.pending)

        h.controller.cancel()

        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("cancelled"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=cancelled"))
        assertEquals(2, h.scheduler.cancels)

        val waiting = Harness()
        waiting.controller.onLauncherReady()
        waiting.scheduler.runNext()
        waiting.controller.cancel()
        assertNull(waiting.scheduler.pending)
        waiting.session.active = TARGET_PACKAGE
        assertEquals(0, waiting.session.playCalls)
    }

    @Test
    fun `setting change to disabled cancels pending attempt and records disabled`() {
        val h = Harness()
        h.controller.onLauncherReady()
        assertNotNull(h.scheduler.pending)

        h.enabled = false
        h.controller.onSettingChanged()

        assertNull(h.scheduler.pending)
        assertTrue(h.logs.contains("disabled"))
        assertTrue(h.controller.diagnosticsSummary().contains("last=disabled"))

        h.enabled = true
        h.controller.onSettingChanged()
        assertNull(h.scheduler.pending)

        h.controller.onLauncherReady()
        assertEquals(10L, h.scheduler.pending?.first)
        h.scheduler.runNext()
        assertEquals(listOf(TARGET_PACKAGE), h.warm.launched)
    }

    @Test
    fun `default target package is yandex music`() {
        assertEquals("ru.yandex.music", MusicAutostartController.DEFAULT_TARGET_PACKAGE)
    }
}
