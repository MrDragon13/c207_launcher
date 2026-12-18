package com.c207.drive.shell.v3

import org.junit.Assert.assertEquals
import org.junit.Test

class MotionLoadPolicyTest {
    private val framePeriod = 18_181_818L

    @Test
    fun fullMotionSurvivesOnTimeFramesAndOneIsolatedMiss() {
        val policy = MotionLoadPolicy()
        policy.onDraw(0, framePeriod)
        policy.onDraw(framePeriod, framePeriod)
        policy.onDraw(framePeriod * 3, framePeriod)
        policy.onDraw(framePeriod * 4, framePeriod)
        policy.onDraw(framePeriod * 6, framePeriod)

        assertEquals(MotionMode.FULL, policy.modeFor(MotionMode.FULL, framePeriod * 6))
    }

    @Test
    fun consecutiveMissesTemporarilyReduceFullMotion() {
        val policy = MotionLoadPolicy()
        policy.onDraw(0, framePeriod)
        policy.onDraw(framePeriod * 2, framePeriod)
        policy.onDraw(framePeriod * 2 + 100_000L, framePeriod)
        val lastFrame = framePeriod * 4
        policy.onDraw(lastFrame, framePeriod)

        assertEquals(MotionMode.REDUCED, policy.modeFor(MotionMode.FULL, lastFrame))
        assertEquals(MotionMode.FULL, policy.modeFor(MotionMode.FULL, lastFrame + 3_000_000_000L))
        assertEquals(MotionMode.REDUCED, policy.modeFor(MotionMode.REDUCED, lastFrame + 3_000_000_000L))
        assertEquals(MotionMode.OFF, policy.modeFor(MotionMode.OFF, lastFrame))
    }

    @Test
    fun severeFrameDelayAndPriorityResetClearTemporaryReduction() {
        val policy = MotionLoadPolicy()
        val dispatch = framePeriod * 4
        policy.onDraw(0, framePeriod)
        policy.onDraw(dispatch, framePeriod)
        policy.beginBurst()
        assertEquals(MotionMode.REDUCED, policy.modeFor(MotionMode.FULL, dispatch))
        policy.reset()
        assertEquals(MotionMode.FULL, policy.modeFor(MotionMode.FULL, dispatch))
    }

    @Test
    fun theFrameBudgetUsesTheActualRefreshPeriod() {
        val policy = MotionLoadPolicy()
        val fastDisplayPeriod = 8_333_333L
        policy.onDraw(0, fastDisplayPeriod)
        policy.onDraw(15_000_000L, fastDisplayPeriod)
        policy.onDraw(30_000_000L, fastDisplayPeriod)

        assertEquals(MotionMode.REDUCED, policy.modeFor(MotionMode.FULL, 30_000_000L))
    }
}
