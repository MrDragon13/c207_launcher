package com.c207.drive.core.geometry

import kotlin.math.roundToInt

data class SafeArea(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

data class ResolvedZoneRect(
    val zoneId: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val widthDp: Float,
    val heightDp: Float
) {
    val widthPx: Int get() = (right - left).coerceAtLeast(0)
    val heightPx: Int get() = (bottom - top).coerceAtLeast(0)
}

object WorkspaceGeometryEngine {
    const val DEFAULT_DOCK_HEIGHT_PX = 104
    const val DEFAULT_OUTER_PADDING_PX = 14
    const val DEFAULT_ZONE_GAP_PX = 14

    fun computeContentArea(
        widthPx: Int,
        heightPx: Int,
        insetLeft: Int,
        insetTop: Int,
        insetRight: Int,
        insetBottom: Int,
        dockHeightPx: Int = DEFAULT_DOCK_HEIGHT_PX,
        outerPaddingPx: Int = 0
    ): SafeArea {
        val pad = outerPaddingPx.coerceAtLeast(0)
        val safeLeft = (insetLeft + pad).coerceIn(0, widthPx)
        val safeRight = (widthPx - insetRight - pad).coerceIn(safeLeft, widthPx)
        val safeTop = (insetTop + pad).coerceIn(0, heightPx)
        val safeDock = dockHeightPx.coerceAtLeast(0)
        val safeBottom = (heightPx - insetBottom - safeDock - pad).coerceIn(safeTop, heightPx)
        return SafeArea(safeLeft, safeTop, safeRight, safeBottom)
    }

    fun computeDockBounds(
        widthPx: Int,
        heightPx: Int,
        insetLeft: Int,
        insetRight: Int,
        insetBottom: Int,
        dockHeightPx: Int = DEFAULT_DOCK_HEIGHT_PX
    ): SafeArea {
        val safeLeft = insetLeft.coerceIn(0, widthPx)
        val safeRight = (widthPx - insetRight).coerceIn(safeLeft, widthPx)
        val safeBottom = (heightPx - insetBottom).coerceIn(0, heightPx)
        val safeTop = (safeBottom - dockHeightPx.coerceAtLeast(0)).coerceIn(0, safeBottom)
        return SafeArea(safeLeft, safeTop, safeRight, safeBottom)
    }

    fun computeZoneRects(
        contentArea: SafeArea,
        fractions: List<Int>,
        zoneIds: List<String>,
        densityDpi: Int = 300,
        zoneGapPx: Int = 0
    ): List<ResolvedZoneRect> {
        if (fractions.isEmpty() || fractions.size != zoneIds.size) return emptyList()
        val totalFraction = fractions.sum().takeIf { it > 0 } ?: return emptyList()
        val gap = zoneGapPx.coerceAtLeast(0)
        val totalGaps = gap * (fractions.size - 1)
        val distributableWidth = (contentArea.width - totalGaps).coerceAtLeast(0)
        val totalHeight = contentArea.height
        val heightDp = pxToDp(totalHeight, densityDpi)

        val result = ArrayList<ResolvedZoneRect>(fractions.size)
        var cursorX = contentArea.left
        for (i in fractions.indices) {
            val rightX = if (i == fractions.lastIndex) {
                contentArea.right
            } else {
                val w = (distributableWidth.toFloat() * fractions[i] / totalFraction.toFloat()).roundToInt()
                (cursorX + w).coerceIn(cursorX, contentArea.right)
            }
            val widthDp = pxToDp(rightX - cursorX, densityDpi)
            result.add(
                ResolvedZoneRect(
                    zoneId = zoneIds[i],
                    left = cursorX,
                    top = contentArea.top,
                    right = rightX,
                    bottom = contentArea.bottom,
                    widthDp = widthDp,
                    heightDp = heightDp
                )
            )
            cursorX = (rightX + gap).coerceAtMost(contentArea.right)
        }
        return result
    }

    fun pxToDp(px: Int, densityDpi: Int = 300): Float {
        val safeDpi = densityDpi.coerceAtLeast(120)
        return px * 160f / safeDpi.toFloat()
    }
}
