package com.c207.drive.journal

import com.c207.drive.journal.BootStartDetector.Observation

/**
 * Service-level gate for [BootStartDetector].
 *
 * Applies the boot-delayed mark only on the one-shot transition
 * UNDECIDED → STARTED_AFTER_BOOT for the trip during which it is decided.
 * A normal stop (ignition OFF or ACC) re-arms the detector so later trips
 * in the same ACC session are evaluated as normal starts.
 */
internal class BootStartGate(private val detector: BootStartDetector = BootStartDetector()) {
    data class Decision(val observation: Observation, val markBootDelayedStart: Boolean)

    val observation: Observation
        get() = detector.observation

    fun onSample(nowMs: Long, ignition: String?, rpm: Int?, speedKmh: Float?): Decision {
        if (detector.observation == Observation.STARTED_AFTER_BOOT && ignition in STOP_IGNITIONS) {
            detector.reset()
        }
        val previous = detector.observation
        val observation = detector.onSample(nowMs, ignition, rpm, speedKmh)
        return Decision(
            observation = observation,
            markBootDelayedStart = previous == Observation.UNDECIDED &&
                observation == Observation.STARTED_AFTER_BOOT
        )
    }

    fun startedAfterBootDelay(currentTrip: TripRecord?): Boolean =
        observation == Observation.STARTED_AFTER_BOOT || currentTrip?.startedAfterBootDelay == true

    fun reset() {
        detector.reset()
    }

    private companion object {
        val STOP_IGNITIONS = setOf("OFF", "ACC")
    }
}
