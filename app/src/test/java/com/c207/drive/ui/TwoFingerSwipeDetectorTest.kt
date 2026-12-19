package com.c207.drive.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TwoFingerSwipeDetectorTest {
    @Test
    fun detectsLeftAndRightSwipesOnce() {
        val det = TwoFingerSwipeDetector(180f)
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 320f)
        assertNull(det.onMove(2) { id -> if (id == 0) 400f to 305f else 600f to 325f })
        assertEquals(
            TwoFingerSwipeDetector.SwipeDirection.LEFT,
            det.onMove(2) { id -> if (id == 0) 280f to 310f else 480f to 330f }
        )
        // Must not fire again until reset.
        assertNull(det.onMove(2) { id -> if (id == 0) 100f to 310f else 300f to 330f })

        det.reset()
        det.onPointerDown2(2, 400f, 300f, 3, 600f, 300f)
        assertEquals(
            TwoFingerSwipeDetector.SwipeDirection.RIGHT,
            det.onMove(2) { id -> if (id == 2) 640f to 310f else 840f to 310f }
        )
    }

    @Test
    fun rejectsPinchVerticalDriftAndThirdFinger() {
        val det = TwoFingerSwipeDetector(180f)
        // Pinch (opposite X directions)
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 300f)
        assertNull(det.onMove(2) { id -> if (id == 0) 250f to 300f else 950f to 300f })

        // Vertical drift exceeds horizontal
        det.reset()
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 300f)
        assertNull(det.onMove(2) { id -> if (id == 0) 300f to 550f else 500f to 550f })

        // Third finger resets detector
        det.reset()
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 300f)
        assertNull(det.onMove(3) { id -> if (id == 0) 200f to 300f else 400f to 300f })
        assertNull(det.onMove(2) { id -> if (id == 0) 150f to 300f else 350f to 300f })
    }
}
