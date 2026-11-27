package com.c207.drive.core.geometry

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceGeometryEngineTest {
    @Test
    fun gt7ContentAreaAndDockBoundsAreExactWith112TopAnd104Dock() {
        val content = WorkspaceGeometryEngine.computeContentArea(2400, 896, 0, 112, 0, 0, 104)
        assertEquals(SafeArea(0, 112, 2400, 792), content)
        assertEquals(680, content.height)

        val dock = WorkspaceGeometryEngine.computeDockBounds(2400, 896, 0, 0, 0, 104)
        assertEquals(SafeArea(0, 792, 2400, 896), dock)
        assertEquals(104, dock.height)
    }

    @Test
    fun computes7030_8020_502525_WithExactPixelSum() {
        val content = SafeArea(0, 112, 2400, 792)

        val z7030 = WorkspaceGeometryEngine.computeZoneRects(content, listOf(70, 30), listOf("nav", "media"), 300)
        assertEquals(1680, z7030[0].right)
        assertEquals(1680, z7030[1].left)
        assertEquals(2400, z7030[1].right)
        assertEquals(2400, z7030.sumOf { it.widthPx })

        val z8020 = WorkspaceGeometryEngine.computeZoneRects(content, listOf(80, 20), listOf("nav", "media"), 300)
        assertEquals(1920, z8020[0].right)
        assertEquals(480, z8020[1].widthPx)
        assertEquals(2400, z8020.sumOf { it.widthPx })

        val z3 = WorkspaceGeometryEngine.computeZoneRects(content, listOf(50, 25, 25), listOf("nav", "media", "veh"), 300)
        assertEquals(1200, z3[0].widthPx)
        assertEquals(600, z3[1].widthPx)
        assertEquals(600, z3[2].widthPx)
        assertEquals(2400, z3.sumOf { it.widthPx })
    }

    @Test
    fun oddFractionsPreserveExactTotalWidth() {
        val content = SafeArea(0, 112, 2400, 792)
        val z = WorkspaceGeometryEngine.computeZoneRects(content, listOf(33, 33, 34), listOf("a", "b", "c"), 300)
        assertEquals(2400, z.sumOf { it.widthPx })
        assertEquals(2400, z.last().right)
    }

    @Test
    fun outerPaddingAndZoneGapLeaveCleanMarginsBetweenZonesAndDock() {
        val content = WorkspaceGeometryEngine.computeContentArea(2400, 896, 0, 112, 0, 0, 104, outerPaddingPx = 14)
        assertEquals(SafeArea(14, 126, 2386, 778), content)
        val z = WorkspaceGeometryEngine.computeZoneRects(content, listOf(70, 30), listOf("nav", "media"), 300, zoneGapPx = 14)
        assertEquals(14, z[0].left)
        assertEquals(14, z[1].left - z[0].right)
        assertEquals(2386, z[1].right)
    }
}
