package com.c207.drive.media

/** Playback/session facts and commands the autostart flow needs. */
internal interface MusicSessionPort {
    fun activePackage(): String?
    fun isPlayingPackage(packageName: String): Boolean
    fun isListenerGranted(): Boolean
    fun isPackageInstalled(packageName: String): Boolean
    fun play()
    fun requestBackgroundPlay()
}

/** Hidden warm-display host used to launch the target app off-screen. */
internal interface WarmMusicPort {
    fun ensureLaunched(packageName: String): Boolean
    fun release()
}

/** Delayed-work abstraction so the controller stays pure and testable. */
internal interface AutostartScheduler {
    fun schedule(delayMs: Long, task: () -> Unit)
    fun cancelAll()
}

/**
 * Pure orchestration state machine for music autostart.
 *
 * One attempt runs per launcher activation (rearmed only by [onAccSleepStarted]).
 * The flow is: start delay -> hidden launch (or resume existing paused session) ->
 * wait for the session -> play() -> wait for PLAYING, with one background-play
 * fallback if the session never appears. All guards are re-checked at fire time.
 */
internal class MusicAutostartController(
    private val settingsEnabled: () -> Boolean,
    private val canAttempt: () -> Boolean,
    private val session: MusicSessionPort,
    private val warm: WarmMusicPort,
    private val policy: MusicAutostartPolicy,
    private val scheduler: AutostartScheduler,
    private val bootCount: () -> Int,
    private val targetPackage: String = DEFAULT_TARGET_PACKAGE,
    private val startDelayMs: Long = 2_000L,
    private val pollMs: Long = 200L,
    private val sessionWaitMs: Long = 10_000L,
    private val playWaitMs: Long = 3_000L,
    private val log: (String) -> Unit = {}
) {
    private var attemptInFlightOrDone = false
    private var startScheduled = false
    private var inFlight = false
    private var sessionPollsLeft = 0
    private var playPollsLeft = 0
    private var fallbackPlayed = false
    private var accSleepActive = false
    private var pendingKind = PENDING_NONE
    private var lastOutcome = "idle"

    fun onLauncherReady() {
        if (attemptInFlightOrDone || startScheduled) return
        startScheduled = true
        scheduleNext(startDelayMs, PENDING_START) {
            startScheduled = false
            attempt()
        }
    }

    fun onAccSleepStarted() {
        // Edge-triggered: repeated signals for the same sleep must not overwrite
        // the recorded sleep start (the policy stores it unconditionally).
        if (accSleepActive) return
        accSleepActive = true
        policy.onAccSleepStarted()
        scheduler.cancelAll()
        startScheduled = false
        inFlight = false
        pendingKind = PENDING_NONE
        sessionPollsLeft = 0
        playPollsLeft = 0
        fallbackPlayed = false
        attemptInFlightOrDone = false
        warm.release()
        lastOutcome = "acc_sleep"
        log("acc_sleep")
    }

    fun onUserPaused() {
        policy.onUserPaused()
        scheduler.cancelAll()
        startScheduled = false
        inFlight = false
        pendingKind = PENDING_NONE
        sessionPollsLeft = 0
        playPollsLeft = 0
        fallbackPlayed = false
        // Respect the manual pause for the rest of this activation.
        attemptInFlightOrDone = true
        lastOutcome = "user_paused"
        log("user_paused")
    }

    fun onPlaybackStarted() {
        policy.onPlaybackStarted()
    }

    fun onSettingChanged() {
        if (settingsEnabled()) return
        scheduler.cancelAll()
        startScheduled = false
        inFlight = false
        pendingKind = PENDING_NONE
        sessionPollsLeft = 0
        playPollsLeft = 0
        fallbackPlayed = false
        lastOutcome = "disabled"
        log("disabled")
    }

    fun cancel() {
        scheduler.cancelAll()
        startScheduled = false
        inFlight = false
        pendingKind = PENDING_NONE
        lastOutcome = "cancelled"
        log("cancelled")
    }

    fun diagnosticsSummary(): String {
        val snap = policy.snapshot()
        val attempt = when {
            inFlight -> "in_flight"
            attemptInFlightOrDone -> "done"
            else -> "idle"
        }
        return "${if (settingsEnabled()) "on" else "off"}; attempt=$attempt; pending=$pendingKind; " +
            "last=$lastOutcome; policy=manualPause=${snap.manualPause}," +
            "accSleepRecorded=${snap.accSleepStartedAtMs != 0L},bootCount=${snap.bootCount}"
    }

    private fun attempt() {
        if (!settingsEnabled() || !canAttempt()) return
        if (attemptInFlightOrDone) return
        attemptInFlightOrDone = true
        inFlight = true
        accSleepActive = false
        fallbackPlayed = false

        if (!session.isListenerGranted()) {
            finish("no_listener")
            return
        }
        if (!session.isPackageInstalled(targetPackage)) {
            finish("not_installed")
            return
        }
        if (!policy.onLauncherReady(bootCount())) {
            finish("manual_pause")
            return
        }
        if (session.isPlayingPackage(targetPackage)) {
            finish("already_playing")
            return
        }
        if (session.activePackage() == targetPackage) {
            log("resume_existing")
            session.play()
            playPollsLeft = pollCount(playWaitMs)
            scheduleNext(pollMs, PENDING_PLAY) { playTick() }
            return
        }
        if (!warm.ensureLaunched(targetPackage)) {
            log("warm_launch_failed")
        } else {
            log("warm_launch")
        }
        sessionPollsLeft = pollCount(sessionWaitMs)
        scheduleNext(pollMs, PENDING_SESSION) { sessionTick() }
    }

    private fun sessionTick() {
        if (!guardsPass()) {
            abort()
            return
        }
        if (session.isPlayingPackage(targetPackage)) {
            finish("playing")
            return
        }
        if (session.activePackage() == targetPackage) {
            log("session_found")
            session.play()
            playPollsLeft = pollCount(playWaitMs)
            scheduleNext(pollMs, PENDING_PLAY) { playTick() }
            return
        }
        if (--sessionPollsLeft <= 0) {
            log("session_timeout_fallback")
            session.requestBackgroundPlay()
            playPollsLeft = pollCount(playWaitMs)
            fallbackPlayed = false
            scheduleNext(pollMs, PENDING_FALLBACK) { fallbackTick() }
            return
        }
        scheduleNext(pollMs, PENDING_SESSION) { sessionTick() }
    }

    private fun playTick() {
        if (!guardsPass()) {
            abort()
            return
        }
        if (session.isPlayingPackage(targetPackage)) {
            finish("started")
            return
        }
        if (--playPollsLeft <= 0) {
            finish("play_timeout")
            return
        }
        scheduleNext(pollMs, PENDING_PLAY) { playTick() }
    }

    private fun fallbackTick() {
        if (!guardsPass()) {
            abort()
            return
        }
        if (session.isPlayingPackage(targetPackage)) {
            finish("started_fallback")
            return
        }
        if (session.activePackage() == targetPackage && !fallbackPlayed) {
            fallbackPlayed = true
            log("fallback_play")
            session.play()
        }
        if (--playPollsLeft <= 0) {
            finish("fallback_timeout")
            return
        }
        scheduleNext(pollMs, PENDING_FALLBACK) { fallbackTick() }
    }

    private fun guardsPass(): Boolean = settingsEnabled() && canAttempt()

    private fun pollCount(waitMs: Long): Int = maxOf(1, (waitMs / pollMs).toInt())

    private fun scheduleNext(delayMs: Long, kind: String, block: () -> Unit) {
        pendingKind = kind
        scheduler.cancelAll()
        scheduler.schedule(delayMs) {
            pendingKind = PENDING_NONE
            block()
        }
    }

    private fun finish(outcome: String) {
        log(outcome)
        lastOutcome = outcome
        inFlight = false
        pendingKind = PENDING_NONE
        sessionPollsLeft = 0
        playPollsLeft = 0
        fallbackPlayed = false
    }

    private fun abort() {
        log("aborted")
        lastOutcome = "aborted"
        inFlight = false
        pendingKind = PENDING_NONE
        sessionPollsLeft = 0
        playPollsLeft = 0
        fallbackPlayed = false
    }

    companion object {
        const val DEFAULT_TARGET_PACKAGE = "ru.yandex.music"

        private const val PENDING_NONE = "none"
        private const val PENDING_START = "start"
        private const val PENDING_SESSION = "session"
        private const val PENDING_PLAY = "play"
        private const val PENDING_FALLBACK = "fallback"
    }
}
