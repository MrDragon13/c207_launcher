package com.c207.drive.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreeFingerSwipeDownDetectorTest {
    @Test
    fun detectsDownwardThreeFingerSwipeOnceUntilAllUp() {
        val det = ThreeFingerSwipeDownDetector(140f)
        det.onPointerDown3(0, 400f, 300f, 1, 600f, 300f, 2, 800f, 300f)
        assertFalse(det.onMove(3) { id ->
            when (id) {
                0 -> 400f to 360f
                1 -> 600f to 360f
                else -> 800f to 360f
            }
        })
        assertTrue(det.onMove(3) { id ->
            when (id) {
                0 -> 410f to 480f
                1 -> 605f to 490f
                else -> 795f to 485f
            }
        })
        // Locked until final UP
        assertFalse(det.onMove(3) { id ->
            when (id) {
                0 -> 410f to 700f
                1 -> 605f to 700f
                else -> 795f to 700f
            }
        })
        det.reset()
        det.onPointerDown3(0, 400f, 300f, 1, 600f, 300f, 2, 800f, 300f)
        // Reject upward swipe
        assertFalse(det.onMove(3) { id ->
            when (id) {
                0 -> 400f to 100f
                1 -> 600f to 100f
                else -> 800f to 100f
            }
        })
        // Reject horizontal swipe
        assertFalse(det.onMove(3) { id ->
            when (id) {
                0 -> 700f to 380f
                1 -> 900f to 380f
                else -> 1100f to 380f
            }
        })
    }
}
