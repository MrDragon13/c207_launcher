package com.c207.drive.windowing

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.c207.drive.shell.v3.MotionMode

/**
 * Displays a non-touchable OEM+ transition veil over a zone rect while a freeform app
 * is launching/resizing, masking initial Android window flicker and fading out smoothly
 * once bounds are verified (or after a strict safety timeout).
 */
class ZoneTransitionVeilOverlay(private val context: Context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val activeVeils = LinkedHashMap<String, View>()

    fun showVeil(
        zoneId: String,
        bounds: Rect,
        label: String,
        subtitle: String = "Подготовка рабочей зоны...",
        mode: MotionMode = MotionMode.FULL,
        maxDurationMs: Long = 950L
    ) {
        if (mode == MotionMode.OFF || bounds.width() <= 0 || bounds.height() <= 0) return
        hideVeilImmediate(zoneId)

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 24, 32, 24)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F512171E"))
                cornerRadius = 26f
                setStroke(2, Color.parseColor("#C9A97B"))
            }
            alpha = 0f
        }

        val tvTitle = TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#E8EDF2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
        }
        val tvSub = TextView(context).apply {
            text = subtitle
            setTextColor(Color.parseColor("#C9A97B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 0)
        }
        container.addView(tvTitle)
        container.addView(tvSub)

        val lp = WindowManager.LayoutParams(
            bounds.width(),
            bounds.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = bounds.left
            y = bounds.top
            title = "C207Veil_$zoneId"
        }

        val added = runCatching {
            wm.addView(container, lp)
            true
        }.getOrDefault(false)

        if (!added) return
        activeVeils[zoneId] = container

        val fadeInMs = if (mode == MotionMode.FULL) 130L else 60L
        if (mode == MotionMode.FULL) {
            container.scaleX = 0.97f
            container.scaleY = 0.97f
        }
        container.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(fadeInMs)
            .setInterpolator(interpolator)
            .start()

        handler.postDelayed({ dismissVeil(zoneId, mode) }, maxDurationMs)
    }

    fun dismissVeil(zoneId: String, mode: MotionMode = MotionMode.FULL) {
        val view = activeVeils[zoneId] ?: return
        handler.removeCallbacksAndMessages(view)
        view.animate().cancel()
        val fadeOutMs = when (mode) {
            MotionMode.FULL -> 240L
            MotionMode.REDUCED -> 100L
            MotionMode.OFF -> 0L
        }
        if (fadeOutMs == 0L) {
            hideVeilImmediate(zoneId)
            return
        }
        view.animate()
            .alpha(0f)
            .scaleX(if (mode == MotionMode.FULL) 1.015f else 1f)
            .scaleY(if (mode == MotionMode.FULL) 1.015f else 1f)
            .setDuration(fadeOutMs)
            .setInterpolator(interpolator)
            .withEndAction { hideVeilImmediate(zoneId) }
            .start()
    }

    fun hideVeilImmediate(zoneId: String) {
        val view = activeVeils.remove(zoneId) ?: return
        view.animate().cancel()
        runCatching { wm.removeViewImmediate(view) }
    }

    fun hideAllImmediate() {
        handler.removeCallbacksAndMessages(null)
        for (id in activeVeils.keys.toList()) {
            hideVeilImmediate(id)
        }
    }
}
