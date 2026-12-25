package com.c207.drive.windowing

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.Trace
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.TextView
import com.c207.drive.shell.v3.MotionMode

/**
 * Covers a zone during freeform launch or during the handoff from a native widget.
 * Only a widget handoff consumes taps, while the previous controls remain on screen.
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

        if (!attachVeil(zoneId, bounds, container)) return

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
        handler.postDelayed({
            if (activeVeils[zoneId] === container) dismissVeil(zoneId, mode)
        }, container, maxDurationMs)
    }

    fun showWidgetHandoff(
        zoneId: String,
        widget: View,
        mode: MotionMode,
        onReady: (Boolean) -> Unit
    ): Boolean {
        if (mode == MotionMode.OFF || !widget.isShown || widget.width <= 0 || widget.height <= 0) return false
        val bitmap = runCatching {
            val b = android.graphics.Bitmap.createBitmap(widget.width, widget.height, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            widget.draw(c)
            b
        }.getOrNull() ?: return false
        val location = IntArray(2)
        widget.getLocationOnScreen(location)
        val bounds = Rect(location[0], location[1], location[0] + bitmap.width, location[1] + bitmap.height)
        hideVeilImmediate(zoneId)
        val snapshot = ImageView(context).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_XY
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        var waitingForFrame = true
        val timeout = Runnable {
            if (waitingForFrame) {
                waitingForFrame = false
                if (activeVeils[zoneId] === snapshot) hideVeilImmediate(zoneId)
                onReady(false)
            }
        }
        snapshot.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                snapshot.removeOnAttachStateChangeListener(this)
                snapshot.viewTreeObserver.registerFrameCommitCallback {
                    handler.post {
                        if (waitingForFrame && activeVeils[zoneId] === snapshot) {
                            waitingForFrame = false
                            handler.removeCallbacks(timeout)
                            Trace.beginSection("C207.widgetHandoff.frameCommitted")
                            try {
                                onReady(true)
                            } finally {
                                Trace.endSection()
                            }
                        }
                    }
                }
            }
            override fun onViewDetachedFromWindow(v: View) = Unit
        })
        if (!attachVeil(zoneId, bounds, snapshot, touchable = true)) return false
        handler.postDelayed(timeout, 220L)
        // Safety cap only: the caller dismisses the snapshot as soon as the
        // replacement surface is verified (VD placement can take seconds).
        scheduleRemoval(zoneId, snapshot, 1200L)
        return true
    }

    private fun attachVeil(zoneId: String, bounds: Rect, view: View, touchable: Boolean = false): Boolean {
        val lp = WindowManager.LayoutParams(
            bounds.width(),
            bounds.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                (if (touchable) {
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                } else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = bounds.left
            y = bounds.top
            title = "C207Veil_$zoneId"
        }

        val added = runCatching {
            wm.addView(view, lp)
            true
        }.getOrDefault(false)

        if (added) activeVeils[zoneId] = view
        return added
    }

    private fun scheduleRemoval(zoneId: String, view: View, timeoutMs: Long) {
        handler.postDelayed({
            if (activeVeils[zoneId] === view) hideVeilImmediate(zoneId)
        }, view, timeoutMs)
    }

    fun dismissVeil(zoneId: String, mode: MotionMode = MotionMode.FULL, holdMs: Long = 0L) {
        val view = activeVeils[zoneId] ?: return
        if (holdMs == 0L) handler.removeCallbacksAndMessages(view)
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
            .scaleX(if (mode == MotionMode.FULL && holdMs == 0L) 1.015f else 1f)
            .scaleY(if (mode == MotionMode.FULL && holdMs == 0L) 1.015f else 1f)
            .setStartDelay(holdMs)
            .setDuration(fadeOutMs)
            .setInterpolator(interpolator)
            .withEndAction { hideVeilImmediate(zoneId) }
            .start()
    }

    fun hideVeilImmediate(zoneId: String) {
        val view = activeVeils.remove(zoneId) ?: return
        handler.removeCallbacksAndMessages(view)
        view.animate().cancel()
        runCatching { wm.removeViewImmediate(view) }
    }

    fun hideAllImmediate() {
        for (id in activeVeils.keys.toList()) {
            hideVeilImmediate(id)
        }
    }
}
