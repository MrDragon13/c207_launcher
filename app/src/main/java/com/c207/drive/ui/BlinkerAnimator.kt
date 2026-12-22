package com.c207.drive.ui

/** Visual blinker state for one frame and the delay until the next phase toggle, or null when idle. */
internal data class BlinkFrame(
    val visualLeft: Boolean,
    val visualRight: Boolean,
    val nextToggleInMs: Long?
)

/**
 * Pure blinker phase clock. Flashes only while the turn-signal source is fresh and the
 * surface is eligible; the first half period is lit immediately, a side change restarts
 * the lit phase, and phase advances by elapsed time rather than tick count.
 */
internal class BlinkerAnimator {
    private var activeSides: Int = 0
    private var startedAtMs: Long = 0L

    fun update(
        left: Boolean,
        right: Boolean,
        sourceFresh: Boolean,
        eligible: Boolean,
        nowMs: Long,
        halfPeriodMs: Long
    ): BlinkFrame {
        val want = if (sourceFresh && eligible) {
            (if (left) 1 else 0) or (if (right) 2 else 0)
        } else 0
        if (want == 0) return stop()
        if (want != activeSides) {
            activeSides = want
            startedAtMs = nowMs
        }
        val half = halfPeriodMs.coerceAtLeast(1L)
        val elapsed = (nowMs - startedAtMs).coerceAtLeast(0L)
        val lit = (elapsed / half) % 2L == 0L
        val next = half - elapsed % half
        return BlinkFrame(
            visualLeft = lit && (activeSides and 1) != 0,
            visualRight = lit && (activeSides and 2) != 0,
            nextToggleInMs = next
        )
    }

    fun stop(): BlinkFrame {
        activeSides = 0
        startedAtMs = 0L
        return BlinkFrame(visualLeft = false, visualRight = false, nextToggleInMs = null)
    }
}
