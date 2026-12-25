package com.c207.drive.ui

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure two-finger horizontal scene swipe recognizer.
 * Tracks two distinct pointer IDs from ACTION_POINTER_DOWN, requires both fingers
 * to move horizontally in the same direction past [thresholdPx] with bounded span
 * change (rejecting pinch/zoom drags such as +110 / +400), rejects vertical drift
 * and 3+ fingers, and stays locked until the final pointer UP/CANCEL.
 */
class TwoFingerSwipeDetector(
    private val thresholdPx: Float = 180f,
    private val maxSpanDeltaPx: Float = 120f
) {
    enum class SwipeDirection { LEFT, RIGHT }

    private var active = false
    private var lockedUntilAllUp = false
    private var id0 = -1
    private var id1 = -1
    private var startX0 = 0f
    private var startY0 = 0f
    private var startX1 = 0f
    private var startY1 = 0f
    private var startSpan = 0f

    fun reset() {
        active = false
        lockedUntilAllUp = false
        id0 = -1
        id1 = -1
        startSpan = 0f
    }

    fun onGestureEnd() {
        reset()
    }

    fun onPointerUpOrExtraFinger() {
        active = false
        lockedUntilAllUp = true
        id0 = -1
        id1 = -1
    }

    fun onPointerDown2(pointerId0: Int, x0: Float, y0: Float, pointerId1: Int, x1: Float, y1: Float) {
        if (lockedUntilAllUp || pointerId0 == pointerId1) {
            active = false
            return
        }
        active = true
        id0 = pointerId0
        id1 = pointerId1
        startX0 = x0
        startY0 = y0
        startX1 = x1
        startY1 = y1
        startSpan = hypot(x1 - x0, y1 - y0)
    }

    fun onMove(pointerCount: Int, findPos: (Int) -> Pair<Float, Float>?): SwipeDirection? {
        if (!active || lockedUntilAllUp) return null
        if (pointerCount != 2) {
            onPointerUpOrExtraFinger()
            return null
        }
        val p0 = findPos(id0) ?: return null
        val p1 = findPos(id1) ?: return null
        val dx0 = p0.first - startX0
        val dy0 = p0.second - startY0
        val dx1 = p1.first - startX1
        val dy1 = p1.second - startY1

        // Both fingers must move in the same horizontal direction.
        if (dx0 * dx1 <= 0f) return null

        // Reject pinch/spread or wildly asymmetric drags (e.g. +110 and +400 -> span delta 290).
        val curSpan = hypot(p1.first - p0.first, p1.second - p0.second)
        if (abs(curSpan - startSpan) > maxSpanDeltaPx) return null

        val avgDx = (dx0 + dx1) * 0.5f
        val avgDy = (abs(dy0) + abs(dy1)) * 0.5f
        if (abs(avgDx) < thresholdPx) return null
        if (avgDy > abs(avgDx) * 0.65f) return null
        if (abs(dx0) < thresholdPx * 0.55f || abs(dx1) < thresholdPx * 0.55f) return null

        active = false
        lockedUntilAllUp = true
        return if (avgDx < 0f) SwipeDirection.LEFT else SwipeDirection.RIGHT
    }
}
