package com.c207.drive.windowing

/**
 * Tracks one app launch: confirms as soon as the app is visible, keeps waiting
 * through slow cold starts (measured 7-25 s on this head unit) and only fails
 * at the deadline or when the launch itself was rejected.
 */
class LaunchWatch(private val maxWaitMs: Long = 30_000L) {
    enum class Outcome { IDLE, WAITING, CONFIRMED, FAILED }

    var packageName: String? = null
        private set
    var outcome: Outcome = Outcome.IDLE
        private set
    private var startedAtMs: Long = 0L

    fun start(packageName: String, nowMs: Long, launchAccepted: Boolean): Outcome {
        this.packageName = packageName
        startedAtMs = nowMs
        outcome = if (launchAccepted) Outcome.WAITING else Outcome.FAILED
        return outcome
    }

    fun onTick(nowMs: Long, visible: Boolean): Outcome {
        if (outcome != Outcome.WAITING) return outcome
        outcome = when {
            visible -> Outcome.CONFIRMED
            nowMs - startedAtMs < maxWaitMs -> Outcome.WAITING
            else -> Outcome.FAILED
        }
        return outcome
    }

    fun cancel(): Outcome {
        outcome = Outcome.IDLE
        packageName = null
        return outcome
    }
}
