package com.c207.drive.ui

import kotlin.math.abs

/**
 * Pure two-finger horizontal scene swipe recognizer.
 * Tracks two distinct pointer IDs from ACTION_POINTER_DOWN, requires both fingers
 * to move horizontally in the same direction past [thresholdPx], and rejects pinch,
 * vertical drift, or 3+ fingers.
 */
class TwoFingerSwipeDetector(private val thresholdPx: Float = 180f) {
    enum class SwipeDirection { LEFT, RIGHT }

    private var active = false
    private var triggered = false
    private var id0 = -1
    private var id1 = -1
    private var startX0 = 0f
    private var startY0 = 0f
    private var startX1 = 0f
    private var startY1 = 0f

    fun reset() {
        active = false
        triggered = false
        id0 = -1
        id1 = -1
    }

    fun onPointerDown2(pointerId0: Int, x0: Float, y0: Float, pointerId1: Int, x1: Float, y1: Float) {
        if (pointerId0 == pointerId1) {
            reset()
            return
        }
        active = true
        triggered = false
        id0 = pointerId0
        id1 = pointerId1
        startX0 = x0
        startY0 = y0
        startX1 = x1
        startY1 = y1
    }

    fun onMove(pointerCount: Int, findPos: (Int) -> Pair<Float, Float>?): SwipeDirection? {
        if (!active || triggered) return null
        if (pointerCount != 2) {
            reset()
            return null
        }
        val p0 = findPos(id0) ?: return null
        val p1 = findPos(id1) ?: return null
        val dx0 = p0.first - startX0
        val dy0 = p0.second - startY0
        val dx1 = p1.first - startX1
        val dy1 = p1.second - startY1
        // Reject pinch (opposite directions) or predominantly vertical motion.
        if (dx0 * dx1 <= 0f) return null
        val avgDx = (dx0 + dx1) * 0.5f
        val avgDy = (abs(dy0) + abs(dy1)) * 0.5f
        if (abs(avgDx) < thresholdPx) return null
        if (avgDy > abs(avgDx) * 0.65f) return null
        if (abs(dx0) < thresholdPx * 0.55f || abs(dx1) < thresholdPx * 0.55f) return null
        triggered = true
        return if (avgDx < 0f) SwipeDirection.LEFT else SwipeDirection.RIGHT
    }
}
