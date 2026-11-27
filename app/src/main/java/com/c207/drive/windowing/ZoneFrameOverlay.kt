package com.c207.drive.windowing

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

class ZoneFrameOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val activeViews = linkedMapOf<String, Pair<RoundedFrameMaskView, WindowManager.LayoutParams>>()

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun showForZone(
        zoneId: String,
        bounds: Rect,
        cornerRadiusPx: Float = 26f,
        borderColor: Int = 0xFF38404A.toInt(),
        maskColor: Int = 0xFF0A0E13.toInt()
    ) {
        if (!canDrawOverlays()) return
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            hideZone(zoneId)
            return
        }

        val existing = activeViews[zoneId]
        if (existing != null) {
            val (view, params) = existing
            view.updateStyle(cornerRadiusPx, borderColor, maskColor)
            if (params.x != bounds.left || params.y != bounds.top ||
                params.width != bounds.width() || params.height != bounds.height()
            ) {
                params.x = bounds.left
                params.y = bounds.top
                params.width = bounds.width()
                params.height = bounds.height()
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            if (view.visibility != View.VISIBLE) {
                view.visibility = View.VISIBLE
            }
            return
        }

        val view = RoundedFrameMaskView(context, cornerRadiusPx, borderColor, maskColor)
        val params = WindowManager.LayoutParams(
            bounds.width(),
            bounds.height(),
            bounds.left,
            bounds.top,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1.0f
            title = "C207ZoneFrame_$zoneId"
        }

        runCatching {
            windowManager.addView(view, params)
            activeViews[zoneId] = view to params
        }
    }

    fun hideZone(zoneId: String) {
        activeViews[zoneId]?.first?.visibility = View.GONE
    }

    fun hideAll() {
        for ((view, _) in activeViews.values) {
            view.visibility = View.GONE
        }
    }

    fun release() {
        for ((view, _) in activeViews.values) {
            runCatching { windowManager.removeViewImmediate(view) }
        }
        activeViews.clear()
    }

    private class RoundedFrameMaskView(
        context: Context,
        private var radiusPx: Float,
        borderColor: Int,
        maskColor: Int
    ) : View(context) {

        private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = maskColor
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = borderColor
        }
        private val maskPath = Path().apply { fillType = Path.FillType.EVEN_ODD }
        private val outerRect = RectF()
        private val borderRect = RectF()

        fun updateStyle(radius: Float, borderColor: Int, maskColor: Int) {
            if (radiusPx != radius || borderPaint.color != borderColor || maskPaint.color != maskColor) {
                radiusPx = radius
                borderPaint.color = borderColor
                maskPaint.color = maskColor
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            outerRect.set(0f, 0f, w, h)
            maskPath.reset()
            maskPath.addRect(outerRect, Path.Direction.CW)
            maskPath.addRoundRect(outerRect, radiusPx, radiusPx, Path.Direction.CW)
            canvas.drawPath(maskPath, maskPaint)

            borderRect.set(1f, 1f, w - 1f, h - 1f)
            canvas.drawRoundRect(borderRect, radiusPx, radiusPx, borderPaint)
        }
    }
}
