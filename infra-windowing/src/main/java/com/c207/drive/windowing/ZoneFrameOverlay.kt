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
    data class WidgetTouchArea(val height: Int, val gestures: View.OnTouchListener? = null)

    private data class Frame(val bounds: Rect, val radius: Float, val border: Int, val mask: Int)

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val dragGuards = linkedMapOf<String, Pair<View, WindowManager.LayoutParams>>()
    private var frameView: WorkspaceFrameView? = null
    private val widgetTouchTargets = linkedMapOf<View, Pair<View, WindowManager.LayoutParams>>()
    private var guardsTouchable = true
    private var modernTrim: Int? = null

    fun useModernTrim(accent: Int?) {
        if (modernTrim == accent) return
        modernTrim = accent
        frameView?.setModernTrim(accent)
    }

    fun showForZone(
        zoneId: String,
        bounds: Rect,
        cornerRadiusPx: Float = 26f,
        borderColor: Int = 0xFF38404A.toInt(),
        maskColor: Int = 0xFF0A0E13.toInt()
    ) {
        if (bounds.isEmpty) {
            hideZone(zoneId)
            return
        }
        if (frameView == null && !Settings.canDrawOverlays(context)) return
        val view = frameView ?: createFrameView() ?: return
        view.setModernTrim(modernTrim)
        view.setFrame(zoneId, Frame(Rect(bounds), cornerRadiusPx, borderColor, maskColor))
        updateDragGuard(zoneId, bounds)
    }

    private fun createFrameView(): WorkspaceFrameView? {
        val view = WorkspaceFrameView(context)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "C207ZoneFrames"
        }
        return runCatching {
            windowManager.addView(view, params)
            frameView = view
            view
        }.getOrNull()
    }

    private fun updateDragGuard(zoneId: String, bounds: Rect) {
        val leftOffsetPx = 120
        val guardHeightPx = 46
        val guardWidth = (bounds.width() - leftOffsetPx).coerceAtLeast(0)
        if (guardWidth <= 0) {
            dragGuards[zoneId]?.first?.visibility = View.INVISIBLE
            return
        }
        val guardX = bounds.left + leftOffsetPx
        val guardY = bounds.top
        val existing = dragGuards[zoneId]
        if (existing != null) {
            val (view, params) = existing
            if (params.x != guardX || params.y != guardY || params.width != guardWidth || params.height != guardHeightPx) {
                params.x = guardX
                params.y = guardY
                params.width = guardWidth
                params.height = guardHeightPx
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            if (view.visibility != View.VISIBLE) view.visibility = View.VISIBLE
            return
        }

        val guard = View(context).apply {
            isClickable = true
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val params = WindowManager.LayoutParams(
            guardWidth,
            guardHeightPx,
            guardX,
            guardY,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                (if (guardsTouchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "C207DragGuard_$zoneId"
        }
        runCatching {
            windowManager.addView(guard, params)
            dragGuards[zoneId] = guard to params
        }
    }

    fun setFrameDrawingEnabled(enabled: Boolean) {
        // Keep the overlay window attached while the panel covers the workspace.
        frameView?.alpha = if (enabled) 1f else 0f
    }

    fun syncWidgetTouchTargets(views: Map<View, WidgetTouchArea> = emptyMap()) {
        val shown = views.filter { (view, area) -> view.isShown && view.width > 0 && area.height > 0 }
        for ((button, target) in widgetTouchTargets) {
            if (button !in shown) target.first.visibility = View.INVISIBLE
        }
        for ((view, area) in shown) syncWidgetTouchTarget(view, area)
    }

    private fun syncWidgetTouchTarget(button: View, area: WidgetTouchArea) {
        val height = area.height.coerceAtMost(button.height)
        val existing = widgetTouchTargets[button]
        val location = IntArray(2)
        button.getLocationOnScreen(location)
        if (existing != null) {
            val (target, params) = existing
            if (params.x != location[0] || params.y != location[1] ||
                params.width != button.width || params.height != height
            ) {
                params.x = location[0]
                params.y = location[1]
                params.width = button.width
                params.height = height
                if (runCatching { windowManager.updateViewLayout(target, params) }.isFailure) {
                    runCatching { windowManager.removeViewImmediate(target) }
                    widgetTouchTargets.remove(button)
                    return
                }
            }
            target.visibility = View.VISIBLE
            return
        }
        // Receive touch without bringing the activity that renders the widget above freeform tasks.
        val target = View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnClickListener { if (button.isEnabled) button.performClick() }
            area.gestures?.let { listener ->
                setOnTouchListener { _, event -> listener.onTouch(button, event) }
            }
        }
        val params = WindowManager.LayoutParams(
            button.width, height, location[0], location[1],
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            title = "C207WidgetTouch_${context.resources.getResourceEntryName(button.id)}"
        }
        runCatching { windowManager.addView(target, params) }.onSuccess { widgetTouchTargets[button] = target to params }
    }

    fun setGuardsTouchable(touchable: Boolean) {
        if (guardsTouchable == touchable) return
        for ((view, params) in dragGuards.values) {
            val previous = params.flags
            val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            params.flags = if (touchable) previous and flag.inv() else previous or flag
            runCatching { windowManager.updateViewLayout(view, params) }.onFailure {
                params.flags = previous
                // An unmodified guard could still cover the panel's first controls.
                if (!touchable) view.visibility = View.INVISIBLE
            }
        }
        guardsTouchable = touchable
    }

    fun hideZone(zoneId: String) {
        frameView?.removeFrame(zoneId)
        dragGuards[zoneId]?.first?.visibility = View.INVISIBLE
    }

    fun hideAll() {
        frameView?.clearFrames()
        for ((view, _) in dragGuards.values) view.visibility = View.INVISIBLE
        syncWidgetTouchTargets()
    }

    fun release() {
        frameView?.let { view -> runCatching { windowManager.removeViewImmediate(view) } }
        frameView = null
        for ((view, _) in dragGuards.values) runCatching { windowManager.removeViewImmediate(view) }
        dragGuards.clear()
        for ((view, _) in widgetTouchTargets.values) runCatching { windowManager.removeViewImmediate(view) }
        widgetTouchTargets.clear()
    }

    private class WorkspaceFrameView(context: Context) : View(context) {
        private val frames = LinkedHashMap<String, Frame>()
        private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        private val maskPath = Path()
        private val rect = RectF()
        private val windowOrigin = IntArray(2)
        private var trim: Int? = null

        fun setModernTrim(accent: Int?) {
            if (trim == accent) return
            trim = accent
            invalidate()
        }

        init {
            visibility = INVISIBLE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun setFrame(zoneId: String, frame: Frame) {
            if (frames.put(zoneId, frame) != frame) syncVisibility()
        }

        fun removeFrame(zoneId: String) {
            if (frames.remove(zoneId) != null) syncVisibility()
        }

        fun clearFrames() {
            if (frames.isEmpty()) return
            frames.clear()
            syncVisibility()
        }

        private fun syncVisibility() {
            visibility = if (frames.isEmpty()) INVISIBLE else VISIBLE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            getLocationOnScreen(windowOrigin)
            for (frame in frames.values) {
                rect.set(frame.bounds)
                rect.offset(-windowOrigin[0].toFloat(), -windowOrigin[1].toFloat())
                maskPath.rewind()
                maskPath.fillType = Path.FillType.EVEN_ODD
                maskPath.addRect(rect, Path.Direction.CW)
                maskPath.addRoundRect(rect, frame.radius, frame.radius, Path.Direction.CW)
                maskPaint.color = frame.mask
                canvas.drawPath(maskPath, maskPaint)
                rect.inset(1f, 1f)
                val accent = trim
                borderPaint.color = if (accent == null) frame.border
                    else {
                        val ratio = 0.16f
                        val inverse = 1f - ratio
                        android.graphics.Color.argb(
                            (android.graphics.Color.alpha(frame.border) * inverse + android.graphics.Color.alpha(accent) * ratio).toInt(),
                            (android.graphics.Color.red(frame.border) * inverse + android.graphics.Color.red(accent) * ratio).toInt(),
                            (android.graphics.Color.green(frame.border) * inverse + android.graphics.Color.green(accent) * ratio).toInt(),
                            (android.graphics.Color.blue(frame.border) * inverse + android.graphics.Color.blue(accent) * ratio).toInt()
                        )
                    }
                canvas.drawRoundRect(rect, frame.radius, frame.radius, borderPaint)
            }
        }
    }
}
