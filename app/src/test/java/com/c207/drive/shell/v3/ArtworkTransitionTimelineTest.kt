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
    fun losesSharpnessAndReachesPeakScaleBy300() {
        val f = frame(300)
        assertEquals(0f, f.alphaOldSharp, 0.001f)
        assertEquals(1f, f.alphaOldSoft, 0.001f)
        assertEquals(1.05f, f.scaleOld, 0.001f)
    }

    @Test
    fun crossfadesBlurredLayersInTheMiddle() {
        val f = frame(475)
        assertEquals(0.5f, f.alphaOldSoft, 0.01f)
        assertEquals(0.5f, f.alphaNewSoft, 0.01f)
        assertEquals(0f, f.alphaNewSharp, 0.001f)
    }

    @Test
    fun regainsSharpnessAndReturnsToFullSize() {
        val mid = frame(650)
        assertEquals(1f, mid.alphaNewSoft, 0.001f)
        assertEquals(1.05f, mid.scaleNew, 0.001f)
        val end = frame(1000)
        assertEquals(1f, end.alphaNewSharp, 0.001f)
        assertEquals(0f, end.alphaNewSoft, 0.001f)
        assertEquals(1f, end.scaleNew, 0.001f)
    }

    @Test
    fun alphasAlwaysCoverTheAreaWithoutDarkFrames() {
        for (t in 0L..1000L step 10L) {
            val f = frame(t)
            val sum = f.alphaOldSharp + f.alphaOldSoft + f.alphaNewSoft + f.alphaNewSharp
            assertEquals("t=$t", 1f, sum, 0.002f)
            val values = listOf(f.alphaOldSharp, f.alphaOldSoft, f.alphaNewSoft, f.alphaNewSharp, f.scaleOld, f.scaleNew)
            assertTrue("t=$t", values.all { it in 0f..1.06f })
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
