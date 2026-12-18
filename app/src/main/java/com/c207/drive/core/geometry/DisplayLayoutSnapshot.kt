package com.c207.drive.core.geometry

import com.c207.drive.core.model.WorkspaceProfile

/**
 * Single source of truth for display dimensions, system insets, and dock/zone metrics.
 * Replaces hardcoded 2400x896 / 112px assumptions across apply, preview, and drift reconciliation.
 */
data class DisplayLayoutSnapshot(
    val widthPx: Int,
    val heightPx: Int,
    val insetLeft: Int,
    val insetTop: Int,
    val insetRight: Int,
    val insetBottom: Int,
    val densityDpi: Int = 300,
    val statusBarHidden: Boolean = false,
    val dockHeightPx: Int = WorkspaceGeometryEngine.DEFAULT_DOCK_HEIGHT_PX,
    val outerPaddingPx: Int = WorkspaceGeometryEngine.DEFAULT_OUTER_PADDING_PX,
    val zoneGapPx: Int = WorkspaceGeometryEngine.DEFAULT_ZONE_GAP_PX,
    val topCommandBarHeightPx: Int = 0
) {
    val effectiveInsetTop: Int
        get() = maxOf(0, topCommandBarHeightPx, if (statusBarHidden) 0 else insetTop).coerceAtMost(heightPx)

    fun topCommandBarBounds(): SafeArea = SafeArea(0, 0, widthPx, effectiveInsetTop)

    fun panelBounds(): SafeArea {
        val left = insetLeft.coerceIn(0, widthPx)
        val right = (widthPx - insetRight).coerceIn(left, widthPx)
        val top = effectiveInsetTop
        return SafeArea(left, top, right, (heightPx - insetBottom).coerceIn(top, heightPx))
    }

    fun contentArea(dockOverridePx: Int = dockHeightPx): SafeArea {
        return WorkspaceGeometryEngine.computeContentArea(
            widthPx = widthPx,
            heightPx = heightPx,
            insetLeft = insetLeft,
            insetTop = effectiveInsetTop,
            insetRight = insetRight,
            insetBottom = insetBottom,
            dockHeightPx = dockOverridePx,
            outerPaddingPx = outerPaddingPx
        )
    }

    fun dockBounds(dockOverridePx: Int = dockHeightPx): SafeArea {
        return WorkspaceGeometryEngine.computeDockBounds(
            widthPx = widthPx,
            heightPx = heightPx,
            insetLeft = insetLeft,
            insetRight = insetRight,
            insetBottom = insetBottom,
            dockHeightPx = dockOverridePx
        )
    }

    fun zoneRects(profile: WorkspaceProfile): List<ResolvedZoneRect> {
        val area = contentArea(profile.dockHeightPx)
        return WorkspaceGeometryEngine.computeZoneRects(
            contentArea = area,
            fractions = profile.zones.map { it.fractionPercent },
            zoneIds = profile.zones.map { it.id },
            densityDpi = densityDpi,
            zoneGapPx = zoneGapPx
        )
    }

    companion object {
        val DEFAULT_GT7_BASELINE = DisplayLayoutSnapshot(
            widthPx = 2400,
            heightPx = 896,
            insetLeft = 0,
            insetTop = 112,
            insetRight = 0,
            insetBottom = 0,
            densityDpi = 300,
            statusBarHidden = false,
            dockHeightPx = 0
        )
    }
}
