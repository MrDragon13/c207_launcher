package com.c207.drive

data class ZoneBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

object DisplayMetricsCalculator {
    fun calculateLeft70Bounds(
        widthPx: Int,
        heightPx: Int,
        insetLeft: Int,
        insetTop: Int,
        insetRight: Int,
        insetBottom: Int
    ): ZoneBounds {
        val safeLeft = insetLeft.coerceIn(0, widthPx)
        val safeRight = (widthPx - insetRight).coerceIn(safeLeft, widthPx)
        val safeTop = insetTop.coerceIn(0, heightPx)
        val safeBottom = (heightPx - insetBottom).coerceIn(safeTop, heightPx)
        val workWidth = safeRight - safeLeft
        val navRight = safeLeft + (workWidth * 70) / 100
        return ZoneBounds(safeLeft, safeTop, navRight, safeBottom)
    }

    fun calculateFullscreenBounds(
        widthPx: Int,
        heightPx: Int,
        insetLeft: Int,
        insetTop: Int,
        insetRight: Int,
        insetBottom: Int
    ): ZoneBounds {
        val safeLeft = insetLeft.coerceIn(0, widthPx)
        val safeRight = (widthPx - insetRight).coerceIn(safeLeft, widthPx)
        val safeTop = insetTop.coerceIn(0, heightPx)
        val safeBottom = (heightPx - insetBottom).coerceIn(safeTop, heightPx)
        return ZoneBounds(safeLeft, safeTop, safeRight, safeBottom)
    }

    fun calculateRight30Width(widthPx: Int, insetLeft: Int, insetRight: Int): Int {
        val safeLeft = insetLeft.coerceIn(0, widthPx)
        val safeRight = (widthPx - insetRight).coerceIn(safeLeft, widthPx)
        val workWidth = safeRight - safeLeft
        return workWidth - (workWidth * 70) / 100
    }
}
