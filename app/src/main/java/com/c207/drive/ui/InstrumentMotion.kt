package com.c207.drive.ui

import kotlin.math.abs
import kotlin.math.exp

/** Continuously retargeted critically damped motion, independent of CAN packet timing. */
internal class InstrumentMotion(private val response: Float, private val epsilon: Float = 0.001f) {
    var value: Float = 0f
        private set
    private var target = 0f
    private var velocity = 0f
    private var available = false

    fun retarget(next: Float?, animate: Boolean) {
        if (next == null || !next.isFinite()) {
            available = false
            value = 0f
            target = 0f
            velocity = 0f
            return
        }
        target = next
        if (!available || !animate) snap()
        available = true
    }

    fun snap() {
        value = target
        velocity = 0f
    }

    fun advance(dt: Float, responseMultiplier: Float = 1f): Boolean {
        if (!available) return false
        val error = value - target
        if (abs(error) <= epsilon && abs(velocity) <= epsilon * response) {
            snap()
            return false
        }
        val omega = response * responseMultiplier
        val time = dt.coerceIn(0f, 0.1f)
        val v = velocity + omega * error
        val decay = exp(-omega * time)
        val remaining = (error + v * time) * decay
        velocity = (velocity - omega * v * time) * decay
        value = target + remaining
        // A direction change can leave incoming velocity; never overshoot the
        // latest real reading into a false extreme.
        if (remaining * error <= 0f || abs(remaining) <= epsilon && abs(velocity) <= epsilon * response) {
            snap()
            return false
        }
        return true
    }
}

/** Expanded near-center section with explicit ±90° breakpoints on the dial. */
internal fun steeringTrackFraction(angle: Float): Float {
    val degrees = angle.coerceIn(-450f, 450f)
    val magnitude = abs(degrees)
    val distance = if (magnitude <= 90f) magnitude / 90f * .20f
    else .20f + (magnitude - 90f) / 360f * .30f
    return .5f + if (degrees < 0f) -distance else distance
}
