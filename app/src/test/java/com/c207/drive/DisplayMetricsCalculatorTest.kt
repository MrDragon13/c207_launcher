package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayMetricsCalculatorTest {
    @Test
    fun gt7DisplayWith112TopInsetProducesExact7030Bounds() {
        val nav = DisplayMetricsCalculator.calculateLeft70Bounds(2400, 896, 0, 112, 0, 0)
        assertEquals(ZoneBounds(0, 112, 1680, 896), nav)

        val full = DisplayMetricsCalculator.calculateFullscreenBounds(2400, 896, 0, 112, 0, 0)
        assertEquals(ZoneBounds(0, 112, 2400, 896), full)

        assertEquals(720, DisplayMetricsCalculator.calculateRight30Width(2400, 0, 0))
    }

    @Test
    fun zeroOrOversizedInsetsClampSafely() {
        val zero = DisplayMetricsCalculator.calculateLeft70Bounds(1920, 720, 0, 0, 0, 0)
        assertEquals(ZoneBounds(0, 0, 1344, 720), zero)

        val clamped = DisplayMetricsCalculator.calculateLeft70Bounds(100, 100, 80, 90, 80, 90)
        assertEquals(0, clamped.right - clamped.left)
        assertEquals(0, clamped.bottom - clamped.top)
    }
}
