package com.c207.drive.ui

import kotlin.math.abs

/**
 * Recognizes a three-finger downward swipe inside a VirtualDisplay zone
 * to collapse that zone back to its native widget cleanly.
 * Locked until all pointers lift so a single swipe triggers at most once.
 */
class ThreeFingerSwipeDownDetector(private val thresholdPx: Float = 140f) {
    private var active = false
    private var lockedUntilAllUp = false
    private val ids = IntArray(3)
    private val startX = FloatArray(3)
    private val startY = FloatArray(3)
    var anchorX = 0f
        private set
    var anchorY = 0f
        private set

    fun reset() {
        active = false
        lockedUntilAllUp = false
    }

    fun lockUntilAllUp() {
        active = false
        lockedUntilAllUp = true
    }

    fun onPointerDown3(
        id0: Int, x0: Float, y0: Float,
        id1: Int, x1: Float, y1: Float,
        id2: Int, x2: Float, y2: Float
    ) {
        if (lockedUntilAllUp) return
        if (id0 == id1 || id1 == id2 || id0 == id2) return
        active = true
        ids[0] = id0; startX[0] = x0; startY[0] = y0
        ids[1] = id1; startX[1] = x1; startY[1] = y1
        ids[2] = id2; startX[2] = x2; startY[2] = y2
        anchorX = (x0 + x1 + x2) / 3f
        anchorY = (y0 + y1 + y2) / 3f
    }

    fun onMove(pointerCount: Int, findPos: (Int) -> Pair<Float, Float>?): Boolean {
        if (!active || lockedUntilAllUp) return false
        if (pointerCount != 3) {
            lockUntilAllUp()
            return false
        }
        var sumDx = 0f
        var sumDy = 0f
        for (i in 0..2) {
            val pos = findPos(ids[i]) ?: return false
            val dx = pos.first - startX[i]
            val dy = pos.second - startY[i]
            // Each finger must move downward significantly.
            if (dy < thresholdPx * 0.55f) return false
            sumDx += abs(dx)
            sumDy += dy
        }
        val avgDy = sumDy / 3f
        val avgDx = sumDx / 3f
        if (avgDy < thresholdPx || avgDx > avgDy * 0.70f) return false
        lockUntilAllUp()
        return true
    }
}
