package com.c207.drive.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlinkerAnimatorTest {
    @Test
    fun `first half period is lit immediately and schedules toggle`() {
        val animator = BlinkerAnimator()
        val frame = animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 500L)
        assertTrue(frame.visualLeft)
        assertFalse(frame.visualRight)
        assertEquals(500L, frame.nextToggleInMs)
    }

    @Test
    fun `toggles every half period by time`() {
        val animator = BlinkerAnimator()
        animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 500L)
        val off = animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1500L, halfPeriodMs = 500L)
        assertFalse(off.visualLeft)
        assertEquals(500L, off.nextToggleInMs)
        val on = animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 2000L, halfPeriodMs = 500L)
        assertTrue(on.visualLeft)
    }

    @Test
    fun `side change restarts the lit phase`() {
        val animator = BlinkerAnimator()
        animator.update(left = false, right = true, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 500L)
        val off = animator.update(left = false, right = false, sourceFresh = true, eligible = true, nowMs = 1300L, halfPeriodMs = 500L)
        assertFalse(off.visualLeft)
        assertFalse(off.visualRight)
        assertNull(off.nextToggleInMs)
        val left = animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1300L, halfPeriodMs = 500L)
        assertTrue(left.visualLeft)
        assertEquals(500L, left.nextToggleInMs)
    }

    @Test
    fun `stale source turns lights off and stops scheduling`() {
        val animator = BlinkerAnimator()
        animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 500L)
        val frame = animator.update(left = true, right = false, sourceFresh = false, eligible = true, nowMs = 1100L, halfPeriodMs = 500L)
        assertFalse(frame.visualLeft)
        assertFalse(frame.visualRight)
        assertNull(frame.nextToggleInMs)
    }

    @Test
    fun `ineligible surface stops lights`() {
        val animator = BlinkerAnimator()
        animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 500L)
        val frame = animator.update(left = true, right = false, sourceFresh = true, eligible = false, nowMs = 1100L, halfPeriodMs = 500L)
        assertFalse(frame.visualLeft)
        assertFalse(frame.visualRight)
        assertNull(frame.nextToggleInMs)
    }

    @Test
    fun `hazard blinks both sides together`() {
        val animator = BlinkerAnimator()
        val on = animator.update(left = true, right = true, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 500L)
        assertTrue(on.visualLeft)
        assertTrue(on.visualRight)
        val off = animator.update(left = true, right = true, sourceFresh = true, eligible = true, nowMs = 1500L, halfPeriodMs = 500L)
        assertFalse(off.visualLeft)
        assertFalse(off.visualRight)
    }

    @Test
    fun `fresh frames resume blinking from lit phase`() {
        val animator = BlinkerAnimator()
        animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 500L)
        val stale = animator.update(left = true, right = false, sourceFresh = false, eligible = true, nowMs = 1100L, halfPeriodMs = 500L)
        assertFalse(stale.visualLeft)
        assertNull(stale.nextToggleInMs)
        val resumed = animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1200L, halfPeriodMs = 500L)
        assertTrue(resumed.visualLeft)
        assertEquals(500L, resumed.nextToggleInMs)
    }

    @Test
    fun `stop clears visuals`() {
        val animator = BlinkerAnimator()
        animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 500L)
        val frame = animator.stop()
        assertFalse(frame.visualLeft)
        assertFalse(frame.visualRight)
        assertNull(frame.nextToggleInMs)
    }

    @Test
    fun `half period clamps to one millisecond`() {
        val animator = BlinkerAnimator()
        val frame = animator.update(left = true, right = false, sourceFresh = true, eligible = true, nowMs = 1000L, halfPeriodMs = 0L)
        assertEquals(1L, frame.nextToggleInMs)
    }
}
