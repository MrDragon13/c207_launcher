package com.c207.drive.journal

/**
 * Detects whether the first engine-running state observed after an ACC wake belongs to an
 * engine that was already running before the head unit booted.
 *
 * A confirmed [Observation.STARTED_AFTER_BOOT] means no OFF/ACC/CRANK preceded the run and
 * RPM stayed running for [confirmMs] without interruption (an interrupted run such as an ECO
 * idle stop restarts the timer instead of confirming).
 */
internal class BootStartDetector(private val confirmMs: Long = 3000L) {
    enum class Observation { UNDECIDED, NORMAL_START, STARTED_AFTER_BOOT }

    var observation: Observation = Observation.UNDECIDED
        private set
    private var sawPreStart = false
    private var runningSinceMs: Long? = null

    fun onSample(nowMs: Long, ignition: String?, rpm: Int?, speedKmh: Float?): Observation {
        if (observation != Observation.UNDECIDED) return observation
        when (EnginePhaseResolver.resolve(ignition, rpm, speedKmh)) {
            EnginePhase.OFF, EnginePhase.ACC, EnginePhase.CRANK -> {
                sawPreStart = true
                runningSinceMs = null
            }
            EnginePhase.RUNNING -> {
                if (sawPreStart) {
                    observation = Observation.NORMAL_START
                } else {
                    val since = runningSinceMs ?: nowMs
                    runningSinceMs = since
                    if (nowMs - since >= confirmMs) observation = Observation.STARTED_AFTER_BOOT
                }
            }
            else -> runningSinceMs = null
        }
        return observation
    }

    fun reset() {
        observation = Observation.UNDECIDED
        sawPreStart = false
        runningSinceMs = null
    }
}
