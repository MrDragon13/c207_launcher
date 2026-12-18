package com.c207.drive.shell.v3

internal class MotionLoadPolicy {
    private var previousFrameNs: Long? = null
    private var consecutiveLateFrames = 0
    private var reduceUntilNs = Long.MIN_VALUE

    fun beginBurst() {
        previousFrameNs = null
        consecutiveLateFrames = 0
    }

    fun onDraw(frameTimeNs: Long, refreshPeriodNs: Long) {
        val previous = previousFrameNs
        if (previous == null) {
            previousFrameNs = frameTimeNs
            return
        }
        val intervalNs = frameTimeNs - previous
        // Several cockpit windows may draw during the same refresh.
        if (intervalNs < refreshPeriodNs / 2) return
        previousFrameNs = frameTimeNs
        consecutiveLateFrames = if (intervalNs >= refreshPeriodNs * 3 / 2) consecutiveLateFrames + 1 else 0
        if (intervalNs >= refreshPeriodNs * 3 || consecutiveLateFrames >= 2) {
            reduceUntilNs = frameTimeNs + 2_500_000_000L
        }
    }

    fun modeFor(preferred: MotionMode, nowNs: Long): MotionMode =
        if (preferred == MotionMode.FULL && nowNs < reduceUntilNs) MotionMode.REDUCED else preferred

    fun reset() {
        beginBurst()
        reduceUntilNs = Long.MIN_VALUE
    }
}
