package com.c207.drive.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TwoFingerSwipeDetectorTest {
    @Test
    fun detectsLeftAndRightParallelSwipesOnceUntilAllUp() {
        val det = TwoFingerSwipeDetector(thresholdPx = 180f, maxSpanDeltaPx = 120f)
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 320f)
        assertNull(det.onMove(2) { id -> if (id == 0) 400f to 305f else 600f to 325f })
        assertEquals(
            TwoFingerSwipeDetector.SwipeDirection.LEFT,
            det.onMove(2) { id -> if (id == 0) 280f to 310f else 480f to 330f }
        )
        // Must stay locked even if a second pointer touches down again before final UP.
        assertNull(det.onMove(2) { id -> if (id == 0) 100f to 310f else 300f to 330f })
        det.onPointerUpOrExtraFinger()
        det.onPointerDown2(0, 400f, 300f, 2, 600f, 300f)
        assertNull(det.onMove(2) { id -> if (id == 0) 650f to 300f else 850f to 300f })

        // After final UP/CANCEL, a fresh swipe works cleanly.
        det.onGestureEnd()
        det.onPointerDown2(2, 400f, 300f, 3, 600f, 300f)
        assertEquals(
            TwoFingerSwipeDetector.SwipeDirection.RIGHT,
            det.onMove(2) { id -> if (id == 2) 640f to 310f else 840f to 310f }
        )
    }

    @Test
    fun rejectsAsymmetricSpanGrowthPinchVerticalDriftAndThirdFinger() {
        val det = TwoFingerSwipeDetector(thresholdPx = 180f, maxSpanDeltaPx = 120f)
        // Asymmetric drag: +110 and +400 (span delta = 290 px!) must be rejected.
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 300f)
        assertNull(det.onMove(2) { id -> if (id == 0) 610f to 300f else 1100f to 300f })

        // Pinch (opposite X directions)
        det.onGestureEnd()
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 300f)
        assertNull(det.onMove(2) { id -> if (id == 0) 250f to 300f else 950f to 300f })

        // Vertical drift exceeds horizontal
        det.onGestureEnd()
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 300f)
        assertNull(det.onMove(2) { id -> if (id == 0) 300f to 550f else 500f to 550f })

        // Third finger locks until final UP
        det.onGestureEnd()
        det.onPointerDown2(0, 500f, 300f, 1, 700f, 300f)
        assertNull(det.onMove(3) { id -> if (id == 0) 200f to 300f else 400f to 300f })
        assertNull(det.onMove(2) { id -> if (id == 0) 150f to 300f else 350f to 300f })
    }
}
