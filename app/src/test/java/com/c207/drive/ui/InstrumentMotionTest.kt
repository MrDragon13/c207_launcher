package com.c207.drive.ui

import org.junit.Assert.*
import org.junit.Test

class InstrumentMotionTest {
    @Test fun motionRetargetsWithoutJumpAndSettlesWithoutOvershoot() {
        val meter = InstrumentMotion(9f)
        meter.retarget(.1f, true)
        meter.retarget(.8f, true)
        val before = meter.value
        assertTrue(meter.advance(1f / 60))
        assertTrue(meter.value > before && meter.value < .8f)
        val halfway = meter.value
        meter.retarget(.5f, true)
        assertEquals(halfway, meter.value, 0f)
        repeat(240) {
            meter.advance(1f / 60)
            assertTrue(meter.value <= .5001f)
        }
        assertEquals(.5f, meter.value, .001f)
        meter.retarget(.2f, false)
        assertEquals(.2f, meter.value, 0f)
        assertFalse(meter.advance(1f / 60))
    }

    @Test fun steeringTrackIsSymmetricClampedAndExpandedNearZero() {
        assertEquals(0f, steeringTrackFraction(-900f), .00001f)
        assertEquals(.3f, steeringTrackFraction(-90f), .00001f)
        assertEquals(.5f, steeringTrackFraction(0f), .00001f)
        assertEquals(.7f, steeringTrackFraction(90f), .00001f)
        assertEquals(1f, steeringTrackFraction(900f), .00001f)
        assertEquals(1f, steeringTrackFraction(-38f) + steeringTrackFraction(38f), .0001f)
        assertTrue(.5f - steeringTrackFraction(-38f) > 38f / 900f)
    }
}
