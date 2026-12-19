package com.c207.drive.shell.v3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkTransitionTimelineTest {
    private fun frame(t: Long) = ArtworkTransitionTimeline.frameAt(t)

    @Test
    fun startsOnOldSharpAtFullSize() {
        val f = frame(0)
        assertEquals(1f, f.alphaOldSharp, 0.001f)
        assertEquals(0f, f.alphaOldSoft, 0.001f)
        assertEquals(0f, f.alphaNewSoft, 0.001f)
        assertEquals(0f, f.alphaNewSharp, 0.001f)
        assertEquals(1f, f.scaleOld, 0.001f)
    }

    @Test
    fun losesSharpnessAndReachesPeakScaleAtEndOfPhaseA() {
        val f = frame(ArtworkTransitionTimeline.PHASE_A_END_MS)
        assertEquals(0f, f.alphaOldSharp, 0.001f)
        assertEquals(1f, f.alphaOldSoft, 0.001f)
        assertEquals(1.08f, f.scaleOld, 0.001f)
    }

    @Test
    fun crossfadesBlurredLayersInTheMiddleOfPhaseB() {
        val mid = (ArtworkTransitionTimeline.PHASE_A_END_MS + ArtworkTransitionTimeline.PHASE_B_END_MS) / 2
        val f = frame(mid)
        assertEquals(0.5f, f.alphaOldSoft, 0.01f)
        assertEquals(0.5f, f.alphaNewSoft, 0.01f)
        assertEquals(0f, f.alphaNewSharp, 0.001f)
    }

    @Test
    fun regainsSharpnessAndReturnsToFullSize() {
        val atC = frame(ArtworkTransitionTimeline.PHASE_B_END_MS)
        assertEquals(1f, atC.alphaNewSoft, 0.001f)
        assertEquals(1.08f, atC.scaleNew, 0.001f)
        val end = frame(ArtworkTransitionTimeline.DURATION_MS)
        assertEquals(1f, end.alphaNewSharp, 0.001f)
        assertEquals(0f, end.alphaNewSoft, 0.001f)
        assertEquals(1f, end.scaleNew, 0.001f)
    }

    @Test
    fun alphasAlwaysCoverTheAreaWithoutDarkFrames() {
        for (t in 0L..ArtworkTransitionTimeline.DURATION_MS step 10L) {
            val f = frame(t)
            val sum = f.alphaOldSharp + f.alphaOldSoft + f.alphaNewSoft + f.alphaNewSharp
            assertEquals("t=$t", 1f, sum, 0.002f)
            val values = listOf(f.alphaOldSharp, f.alphaOldSoft, f.alphaNewSoft, f.alphaNewSharp, f.scaleOld, f.scaleNew)
            assertTrue("t=$t", values.all { it in 0f..1.09f })
        }
    }

    @Test
    fun clampsOutsideTheTimeline() {
        val before = frame(-50)
        val after = frame(5000)
        assertEquals(1f, before.alphaOldSharp, 0.001f)
        assertEquals(1f, after.alphaNewSharp, 0.001f)
        assertEquals(1f, after.scaleNew, 0.001f)
    }
}
