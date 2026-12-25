package com.c207.drive.windowing

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.SystemClock
import android.view.Gravity
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.c207.drive.domain.windowing.ZoneWindowHost

/**
 * Hosts real Android apps inside rounded SurfaceViews backed by trusted VirtualDisplays.
 * Requires android.uid.system (UID 1000). Eliminates Freeform caption bars, drag handles,
 * C207ZoneFrames overlays, and cross-window z-order/focus glitches.
 */
class VirtualDisplayZoneHost(
    private val context: Context,
    private val parentContainer: FrameLayout,
    private val onZoneTouched: (zoneId: String) -> Unit,
    private val onZoneClosed: (zoneId: String) -> Unit = {}
) : ZoneWindowHost {
    companion object {
        private const val FLAG_PUBLIC = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
        private const val FLAG_OWN_CONTENT_ONLY = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        private const val FLAG_TRUSTED = 1 shl 10
        private const val FLAG_OWN_FOCUS = 1 shl 14
        private const val INJECT_INPUT_EVENT_MODE_ASYNC = 0
        private const val DEFAULT_CORNER_RADIUS_PX = 26f
    }

    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val inputManager = context.getSystemService(Context.INPUT_SERVICE) as InputManager
    private var densityDpi = context.resources.displayMetrics.densityDpi

    fun setDensityDpi(dpi: Int) {
        val next = if (dpi == 240) 240 else 300
        if (densityDpi == next) return
        densityDpi = next
        for (holder in zones.values) {
            if (holder.virtualDisplay != null && holder.surfaceW > 0 && holder.surfaceH > 0) {
                runCatching { holder.virtualDisplay?.resize(holder.surfaceW, holder.surfaceH, densityDpi) }
                    .onFailure { holder.lastError = "dpi:${it.javaClass.simpleName}" }
            }
        }
    }

    fun currentDensityDpi(): Int = densityDpi

    private val setDisplayIdMethod by lazy {
        runCatching {
            InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
        }.getOrNull()
    }

    private val injectInputEventMethod by lazy {
        runCatching {
            inputManager.javaClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
        }.getOrNull()
    }

    private var cornerRadiusPx = DEFAULT_CORNER_RADIUS_PX
    private var borderColor = Color.argb(96, 196, 167, 122)
    private var focusedBorderColor = Color.argb(153, 214, 184, 134)
    private var inactiveBorderColor = Color.argb(68, 196, 167, 122)
    private var borderStrokePx = 2
    private var focusedZoneId: String? = null
    private var placementSequence = 0L
    private var expectedZones: Set<String> = emptySet()
    var borderAnimations = true
    private val zones = LinkedHashMap<String, ZoneHolder>()

    private inner class ZoneHolder(val zoneId: String) {
        val borderDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusPx
            setColor(Color.TRANSPARENT)
            setStroke(borderStrokePx, borderColor)
        }

        val focusGlow = object : View(context) {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.STROKE
            }
            private val rect = android.graphics.RectF()
            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas)
                paint.strokeWidth = 1.5f
                for (distance in 0..5) {
                    val d = distance.toFloat()
                    rect.set(6f - d, 6f - d, width - 6f + d, height - 6f + d)
                    paint.color = focusedBorderColor
                    paint.alpha = (80 * (1f - d / 6f) * (1f - d / 6f)).toInt()
                    canvas.drawRoundRect(rect, cornerRadiusPx + d, cornerRadiusPx + d, paint)
                }
            }
        }.apply {
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
            isFocusable = false
            visibility = View.GONE
        }

        val container = FrameLayout(context).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0B0F14"))
            foreground = borderDrawable
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                }
            }
            clipToOutline = true
        }

        val surfaceView = SurfaceView(context).apply {
            setZOrderOnTop(false)
            setOnTouchListener { _, event -> forwardTouch(this@ZoneHolder, event) }
        }

        var virtualDisplay: VirtualDisplay? = null
        var displayId: Int = -1
        var surfaceW = 0
        var surfaceH = 0
        var activePackage: String? = null
        var activeActivity: String? = null
        var lastBounds: Rect? = null
        var checkedTask: Int? = null
        var measured: Rect? = null
        var misses = 0
        var graceUntil = 0L
        var everPresented = false
        var displayStateAwake = true
        var pendingLaunch = false
        var lastError: String? = null
        var lastClosedError: String? = null
        var lastPackage: String? = null
        var backPollToken = 0
        var closeToken = 0L
        var animatedClosePending = false

        init {
            container.addView(
                surfaceView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    val w = surfaceView.width.coerceAtLeast(1)
                    val h = surfaceView.height.coerceAtLeast(1)
                    surfaceW = w
                    surfaceH = h
                    ensureVirtualDisplay(this@ZoneHolder, holder, w, h)
                    virtualDisplay?.let { vd ->
                        runCatching { vd.setSurface(holder.surface) }
                        invokeSetDisplayState(this@ZoneHolder, vd, true, "surfaceCreated")
                    }
                    if (pendingLaunch) {
                        val pkg = activePackage
                        val act = activeActivity
                        pendingLaunch = false
                        if (pkg != null) launchOnDisplay(this@ZoneHolder, pkg, act)
                    }
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    if (width <= 0 || height <= 0) return
                    val changed = width != surfaceW || height != surfaceH
                    surfaceW = width
                    surfaceH = height
                    val vd = virtualDisplay
                    if (vd == null) {
                        ensureVirtualDisplay(this@ZoneHolder, holder, width, height)
                    } else {
                        runCatching { vd.setSurface(holder.surface) }
                        if (changed) {
                            runCatching { vd.resize(width, height, densityDpi) }
                                .onFailure { lastError = "resize:${it.javaClass.simpleName}" }
                        }
                        invokeSetDisplayState(this@ZoneHolder, vd, true, "surfaceChanged")
                    }
                    if (pendingLaunch) {
                        val pkg = activePackage
                        val act = activeActivity
                        pendingLaunch = false
                        if (pkg != null) launchOnDisplay(this@ZoneHolder, pkg, act)
                    }
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    runCatching { virtualDisplay?.setSurface(null) }
                }
            })
            parentContainer.addView(
                container,
                FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.START)
            )
            parentContainer.addView(focusGlow, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.START))
            container.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                val params = focusGlow.layoutParams as FrameLayout.LayoutParams
                if (params.width != right - left + 12 || params.height != bottom - top + 12 ||
                    params.leftMargin != left - 6 || params.topMargin != top - 6) {
                    params.width = right - left + 12
                    params.height = bottom - top + 12
                    params.leftMargin = left - 6
                    params.topMargin = top - 6
                    focusGlow.layoutParams = params
                }
            }
        }
    }

    private fun getOrCreateZone(zoneId: String): ZoneHolder =
        zones.getOrPut(zoneId) { ZoneHolder(zoneId) }

    /** Current pixel size of the rendered zone surface, when that zone is laid out. */
    fun zoneSurfaceSize(zoneId: String): Pair<Int, Int>? {
        val holder = zones[zoneId] ?: return null
        return if (holder.surfaceW > 0 && holder.surfaceH > 0) holder.surfaceW to holder.surfaceH else null
    }

    fun setBorderStyle(color: Int, radiusPx: Float = DEFAULT_CORNER_RADIUS_PX, strokePx: Int = 2) {
        borderColor = color
        focusedBorderColor = Color.argb(153, Color.red(color), Color.green(color), Color.blue(color))
        inactiveBorderColor = Color.argb(68, Color.red(color), Color.green(color), Color.blue(color))
        cornerRadiusPx = radiusPx
        borderStrokePx = strokePx
        updateBorderVisuals()
    }

    /** Highlights the currently focused VD zone so Back target is always obvious. */
    fun setFocusedZone(zoneId: String?) {
        if (focusedZoneId == zoneId) return
        focusedZoneId = zoneId
        updateBorderVisuals()
    }

    private fun updateBorderVisuals() {
        val activeCount = zones.values.count { it.container.visibility == View.VISIBLE }
        for ((id, holder) in zones) {
            val isFocused = activeCount > 1 && id == focusedZoneId
            holder.borderDrawable.cornerRadius = cornerRadiusPx
            holder.borderDrawable.setStroke(
                if (isFocused) (borderStrokePx + 1).coerceAtLeast(3) else borderStrokePx,
                if (isFocused) focusedBorderColor else if (activeCount > 1) inactiveBorderColor else borderColor
            )
            holder.container.invalidateOutline()
            val glow = holder.focusGlow
            glow.invalidate()
            val show = isFocused && holder.container.visibility == View.VISIBLE
            if (glow.tag == show) continue
            glow.tag = show
            glow.animate().cancel()
            if (show) {
                glow.visibility = View.VISIBLE
                glow.animate().alpha(1f).setDuration(if (borderAnimations) 160L else 0L).withEndAction(null).start()
            } else if (glow.visibility == View.VISIBLE) {
                glow.animate().alpha(0f).setDuration(if (borderAnimations) 160L else 0L).withEndAction {
                    if (glow.alpha == 0f) glow.visibility = View.GONE
                }.start()
            }
        }
    }

    /** Returns the visible VD zone ID containing the given activity-window point, or null. */
    fun visibleZoneAt(windowX: Float, windowY: Float): String? {
        val loc = IntArray(2)
        for ((id, holder) in zones) {
            if (holder.container.visibility != View.VISIBLE || holder.activePackage == null) continue
            if (holder.checkedTask == null) continue
            holder.container.getLocationInWindow(loc)
            if (windowX >= loc[0] && windowX <= loc[0] + holder.container.width &&
                windowY >= loc[1] && windowY <= loc[1] + holder.container.height
            ) {
                return id
            }
        }
        return null
    }

    fun applyZones(
        expected: Map<String, Pair<String, Rect>>,
        activities: Map<String, String?> = emptyMap(),
        forceRelaunchZones: Set<String> = emptySet()
    ): Map<String, TaskPlacementResult> {
        placementSequence++
        expectedZones = expected.keys.toSet()
        zones.values.forEach(::cancelAnimatedClose)
        val parentLoc = IntArray(2)
        parentContainer.getLocationOnScreen(parentLoc)
        val offsetX = parentLoc[0]
        val offsetY = parentLoc[1]
        val results = LinkedHashMap<String, TaskPlacementResult>()

        // Hide zones not in expected (keep VD alive for instant resume, pause rendering).
        for ((zoneId, holder) in zones) {
            if (zoneId !in expected && holder.container.visibility != View.GONE) {
                holder.container.visibility = View.GONE
                holder.virtualDisplay?.let { invokeSetDisplayState(holder, it, false, "applyZones:not-expected") }
            }
        }

        for ((zoneId, spec) in expected) {
            val (pkg, bounds) = spec
            val holder = getOrCreateZone(zoneId)
            val activityName = activities[zoneId]
            val localLeft = (bounds.left - offsetX).coerceAtLeast(0)
            val localTop = (bounds.top - offsetY).coerceAtLeast(0)
            val targetW = bounds.width().coerceAtLeast(1)
            val targetH = bounds.height().coerceAtLeast(1)

            val lp = holder.container.layoutParams as FrameLayout.LayoutParams
            if (lp.width != targetW || lp.height != targetH || lp.leftMargin != localLeft || lp.topMargin != localTop) {
                lp.width = targetW
                lp.height = targetH
                lp.leftMargin = localLeft
                lp.topMargin = localTop
                holder.container.layoutParams = lp
            }
            val baseRelaunch = holder.activePackage != pkg ||
                zoneId in forceRelaunchZones ||
                (holder.displayId <= 0 && holder.virtualDisplay == null)
            val wasGone = holder.container.visibility != View.VISIBLE
            val geometryChanged = holder.surfaceW != targetW || holder.surfaceH != targetH ||
                holder.measured != bounds
            // Query the real task list instead of trusting stale checkedTask. A hidden VD
            // (container GONE) is checked as well so waking it does not relaunch a live task.
            var liveTask: android.app.ActivityManager.RunningTaskInfo? = null
            var taskQueryFailed = false
            if (!baseRelaunch && holder.displayId > 0) {
                if (taskApi == null) {
                    taskQueryFailed = true
                } else {
                    val tasks = tasksOnDisplay(holder.displayId)
                    if (tasks == null) taskQueryFailed = true
                    else liveTask = findTaskForPackage(tasks, pkg, holder.checkedTask)
                }
            }
            val needsLaunch = when {
                baseRelaunch -> true
                holder.displayId <= 0 -> false
                taskQueryFailed -> false
                else -> liveTask == null
            }
            val keepVerified = !baseRelaunch && !wasGone && liveTask != null &&
                liveTask.taskId == holder.checkedTask &&
                !geometryChanged && holder.surfaceView.holder.surface.isValid &&
                holder.lastError == null
            holder.activePackage = pkg
            holder.lastPackage = pkg
            holder.activeActivity = activityName
            holder.lastBounds = Rect(bounds)
            holder.backPollToken++

            if (needsLaunch || wasGone) {
                holder.lastError = null
            }
            if (keepVerified) holder.everPresented = true
            if (!keepVerified) {
                holder.checkedTask = null
                holder.measured = null
            }
            holder.misses = 0
            holder.graceUntil = SystemClock.uptimeMillis() + 1400
            if (wasGone) holder.container.visibility = View.VISIBLE

            val ok = if (holder.virtualDisplay != null && holder.displayId > 0) {
                holder.virtualDisplay?.let { invokeSetDisplayState(holder, it, true, "applyZones:expected") }
                if (holder.surfaceW != targetW || holder.surfaceH != targetH) {
                    runCatching { holder.virtualDisplay?.resize(targetW, targetH, densityDpi) }
                        .onFailure { holder.lastError = "resize:${it.javaClass.simpleName}" }
                }
                if (needsLaunch) {
                    if (holder.surfaceView.holder.surface.isValid) {
                        holder.pendingLaunch = false
                        launchOnDisplay(holder, pkg, activityName)
                    } else {
                        // Surface was temporarily destroyed while the VD stayed alive:
                        // launch as soon as SurfaceHolder reports a valid surface.
                        holder.pendingLaunch = true
                        true
                    }
                } else {
                    holder.pendingLaunch = false
                    true
                }
            } else {
                holder.pendingLaunch = true
                true
            }

            results[zoneId] = TaskPlacementResult(
                zoneId = zoneId,
                packageName = pkg,
                taskId = holder.checkedTask,
                requested = Rect(bounds),
                observed = holder.measured,
                observedWindowingMode = null,
                success = keepVerified && holder.lastError == null,
                error = holder.lastError,
                phase = when {
                    !ok -> PlacementPhase.FAILED
                    keepVerified && holder.lastError == null -> PlacementPhase.VERIFIED
                    else -> PlacementPhase.PENDING
                }
            )
        }
        updateBorderVisuals()
        return results
    }

    override fun showZone(zoneId: String) {
        zones[zoneId]?.let { holder ->
            cancelAnimatedClose(holder)
            holder.container.visibility = View.VISIBLE
        }
        updateBorderVisuals()
    }

    override fun hideZone(zoneId: String) {
        zones[zoneId]?.let { holder ->
            cancelAnimatedClose(holder)
            holder.container.visibility = View.GONE
        }
        updateBorderVisuals()
    }

    fun hideAll() {
        for (holder in zones.values) {
            cancelAnimatedClose(holder)
            holder.container.visibility = View.GONE
        }
        updateBorderVisuals()
    }

    fun setContainersVisible(visible: Boolean, activeZones: Set<String>) {
        for ((zoneId, holder) in zones) {
            val target = if (visible && zoneId in activeZones) View.VISIBLE else View.GONE
            if (holder.container.visibility != target) cancelAnimatedClose(holder)
            holder.container.visibility = target
        }
        updateBorderVisuals()
    }

    fun activePackageForZone(zoneId: String): String? =
        zones[zoneId]?.takeIf { it.container.visibility == View.VISIBLE }?.activePackage

    fun displayIdForZone(zoneId: String): Int =
        zones[zoneId]?.displayId ?: -1

    fun isZoneVisible(zoneId: String, packageName: String): Boolean {
        val holder = zones[zoneId] ?: return false
        return holder.container.visibility == View.VISIBLE && holder.activePackage == packageName &&
            holder.checkedTask != null
    }

    fun visibleZones(expected: Map<String, Pair<String, Rect>>): Set<String> =
        expected.keys.filterTo(LinkedHashSet()) { zoneId ->
            val pkg = expected.getValue(zoneId).first
            isZoneVisible(zoneId, pkg)
        }

    fun sendKey(zoneId: String, keyCode: Int): Boolean {
        val holder = zones[zoneId] ?: return false
        val vdId = holder.displayId
        if (vdId <= 0) return false
        val setter = setDisplayIdMethod ?: return false
        val injector = injectInputEventMethod ?: return false
        return runCatching {
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
            setter.invoke(down, vdId)
            setter.invoke(up, vdId)
            val pressed = injector.invoke(inputManager, down, INJECT_INPUT_EVENT_MODE_ASYNC) == true
            val released = injector.invoke(inputManager, up, INJECT_INPUT_EVENT_MODE_ASYNC) == true
            check(pressed && released)
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                holder.graceUntil = 0L
                val id = holder.displayId
                val token = ++holder.backPollToken
                for (delay in listOf(300L, 560L, 960L, 1700L, 2900L)) {
                    parentContainer.postDelayed({
                        if (zones[zoneId] === holder && holder.displayId == id && holder.backPollToken == token) {
                            hideIfEmpty(zoneId, afterUserBack = true)
                        }
                    }, delay)
                }
            }
            true
        }.onFailure {
            holder.lastError = "key:${it.javaClass.simpleName}"
        }.getOrDefault(false)
    }

    /** Hides any visible zone container whose VirtualDisplay no longer hosts an Activity task. */
    fun hideEmptyZones(): Set<String> {
        val closed = LinkedHashSet<String>()
        for (zoneId in zones.keys.toList()) {
            if (hideIfEmpty(zoneId)) closed += zoneId
        }
        return closed
    }

    private fun hideIfEmpty(zoneId: String, afterUserBack: Boolean = false): Boolean {
        val holder = zones[zoneId] ?: return false
        val vdId = holder.displayId
        if (holder.container.visibility != View.VISIBLE || vdId <= 0) return false
        if (holder.pendingLaunch || SystemClock.uptimeMillis() < holder.graceUntil) return false
        val tasks = tasksOnDisplay(vdId) ?: return false
        if (tasks.isEmpty()) android.util.Log.d("ZoneHost", "Empty display $vdId in $zoneId")
        if (tasks.any { visibleTask(it) }) { holder.misses = 0; holder.everPresented = true; return false }
        val nextMiss = holder.misses + 1
        if (!ZoneAwakePolicy.canAutoCloseEmpty(
                zoneId,
                isExpected = zoneId in expectedZones,
                everPresented = holder.everPresented,
                graceActive = SystemClock.uptimeMillis() < holder.graceUntil,
                misses = nextMiss,
                afterUserBack = afterUserBack
            )
        ) {
            holder.misses = nextMiss
            return false
        }
        holder.misses = nextMiss
        closeZone(holder, notify = true, reason = "empty")
        return true
    }

    private fun closeZone(holder: ZoneHolder, notify: Boolean = true, reason: String = "explicit") {
        cancelAnimatedClose(holder)
        holder.backPollToken++
        holder.pendingLaunch = false
        holder.container.visibility = View.GONE
        holder.virtualDisplay?.let { invokeSetDisplayState(holder, it, false, "closeZone:$reason") }
        holder.checkedTask = null
        holder.measured = null
        holder.misses = 0
        // Preserve diagnostic failure reason before clearing active package.
        if (holder.lastError != null) holder.lastClosedError = holder.lastError
        holder.activePackage = null
        updateBorderVisuals()
        if (notify) onZoneClosed(holder.zoneId)
    }

    private fun cancelAnimatedClose(holder: ZoneHolder) {
        if (!holder.animatedClosePending) return
        holder.animatedClosePending = false
        holder.closeToken++
        holder.container.animate().cancel()
        holder.container.alpha = 1f
        holder.container.scaleX = 1f
        holder.container.scaleY = 1f
    }

    /** Animate only the current placement; a new request always invalidates this close. */
    fun closeZoneAnimated(zoneId: String, durationMs: Long) {
        val holder = zones[zoneId] ?: return
        if (holder.container.visibility != View.VISIBLE && holder.activePackage == null) return
        if (holder.animatedClosePending) return
        if (durationMs <= 0L) {
            closeZone(holder)
            return
        }
        val token = ++holder.closeToken
        holder.animatedClosePending = true
        holder.container.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f)
            .setDuration(durationMs)
            .withEndAction {
                if (zones[zoneId] === holder && holder.animatedClosePending && holder.closeToken == token) {
                    closeZone(holder)
                }
            }
            .start()
    }
    /** Explicit close helper for temporary overlays (e.g. temporary Music cover launch). */
    fun closeZoneExplicit(zoneId: String): Boolean {
        val holder = zones[zoneId] ?: return false
        if (holder.container.visibility != View.VISIBLE && holder.activePackage == null) return false
        // Keep lastError so closeZone copies it into lastClosedError for diagnostics.
        closeZone(holder)
        return true
    }

    private val taskApi by lazy {
        VirtualDisplayZoneHostReflection.resolveTaskApi()
    }

    private fun tasksOnDisplay(id: Int): List<android.app.ActivityManager.RunningTaskInfo>? = runCatching {
        val (svc, method) = taskApi ?: return null
        (method.invoke(svc, 40, false, false, id) as List<*>)
            .filterIsInstance<android.app.ActivityManager.RunningTaskInfo>()
            .filter { it.javaClass.getField("displayId").getInt(it) == id }
    }.onFailure { android.util.Log.w("ZoneHost", "Task query", it) }.getOrNull()

    private fun visibleTask(task: android.app.ActivityManager.RunningTaskInfo): Boolean =
        task.topActivity != null && runCatching { task.javaClass.getField("isVisible").getBoolean(task) }.getOrDefault(true)

    private fun taskMatchesPackage(task: android.app.ActivityManager.RunningTaskInfo, pkg: String): Boolean =
        task.baseActivity?.packageName == pkg || task.topActivity?.packageName == pkg

    /**
     * Locates a live task for the package on the given display. Prefers the previously
     * verified taskId and an isVisible task; on a hidden VirtualDisplay the platform may
     * report isVisible=false even though the task is alive, so topActivity match is accepted.
     */
    private fun findTaskForPackage(
        tasks: List<android.app.ActivityManager.RunningTaskInfo>,
        pkg: String,
        preferredTaskId: Int?
    ): android.app.ActivityManager.RunningTaskInfo? {
        val visible = tasks.filter { visibleTask(it) && taskMatchesPackage(it, pkg) }
        val present = tasks.filter { it.topActivity != null && taskMatchesPackage(it, pkg) }
        val pool = if (visible.isNotEmpty()) visible else present
        if (preferredTaskId != null) pool.firstOrNull { it.taskId == preferredTaskId }?.let { return it }
        return pool.firstOrNull()
    }

    // Confirm the task, package and measured host separately from submitting startActivity.
    fun awaitPlacement(requests: Map<String, TaskPlacementResult>, current: () -> Boolean, done: (Boolean) -> Unit) {
        val token = placementSequence
        val deadline = SystemClock.uptimeMillis() + 6000L
        fun checkPlacement() {
            if (token != placementSequence) { android.util.Log.d("ZoneHost", "Superseded placement"); return }
            if (!current()) { android.util.Log.d("ZoneHost", "Superseded placement"); return }
            var pending = false
            var failed = false
            val now = SystemClock.uptimeMillis()
            for ((id, request) in requests) {
                val h = zones[id]
                if (h == null || h.activePackage != request.packageName) { failed = true; continue }
                val surfaceValid = h.surfaceView.holder.surface.isValid &&
                    h.surfaceView.width > 0 && h.surfaceView.height > 0
                val loc = IntArray(2)
                h.surfaceView.getLocationOnScreen(loc)
                val rect = Rect(loc[0], loc[1], loc[0] + h.surfaceView.width, loc[1] + h.surfaceView.height)
                val surfaceReady = surfaceValid && !h.pendingLaunch &&
                    h.displayId > 0 && h.container.visibility == View.VISIBLE
                var queryReason: String? = null
                var task: android.app.ActivityManager.RunningTaskInfo? = null
                if (surfaceReady) {
                    if (taskApi == null) {
                        queryReason = "task_api_unavailable"
                    } else {
                        val tasks = tasksOnDisplay(h.displayId)
                        if (tasks == null) queryReason = "task_query_failed"
                        else task = findTaskForPackage(tasks, request.packageName, request.taskId ?: h.checkedTask)
                    }
                }
                if (task != null && rect == request.requested) {
                    android.util.Log.d("ZoneHost", "Verified $id on display ${h.displayId}")
                    h.checkedTask = task.taskId
                    h.measured = rect
                    h.everPresented = true
                    h.lastError = null
                } else if (request.phase == PlacementPhase.FAILED) {
                    h.checkedTask = null
                    h.measured = null
                    h.lastError = h.lastError ?: "launch_failed"
                    failed = true
                } else if (queryReason == "task_api_unavailable") {
                    h.checkedTask = null
                    h.measured = null
                    h.lastError = queryReason
                    failed = true
                } else if (now >= deadline) {
                    h.checkedTask = null
                    h.measured = null
                    h.lastError = when {
                        h.displayId <= 0 || h.pendingLaunch || !surfaceValid -> "surface_unavailable"
                        queryReason != null -> queryReason
                        task == null -> "task_missing"
                        rect != request.requested -> "geometry_mismatch"
                        else -> "placement_timeout"
                    }
                    failed = true
                } else {
                    pending = true
                }
            }
            if (pending) parentContainer.postDelayed({ checkPlacement() }, 110L)
            else {
                if (failed) {
                    requests.values.mapNotNull { zones[it.zoneId] }
                        .filter { it.checkedTask == null && it.activePackage == requests[it.zoneId]?.packageName }
                        .forEach { closeZone(it, notify = false) }
                }
                done(!failed)
            }
        }
        checkPlacement()
    }

    fun diagnosticsSummary(): String {
        if (zones.isEmpty()) return "VD: none"
        return zones.values.joinToString(" | ") { h ->
            val vis = if (h.container.visibility == View.VISIBLE) "VIS" else "HIDE"
            val err = h.lastError ?: if (h.activePackage == null) h.lastClosedError else null
            val errPart = if (err != null) ",err=$err" else ""
            "${h.zoneId}:VD#${h.displayId}($vis,${h.activePackage ?: "-"},${h.surfaceW}x${h.surfaceH}$errPart)"
        }
    }

    fun lastPlacementResult(zoneId: String? = null): TaskPlacementResult? {
        val holder = (zoneId?.let { zones[it] }
            ?: zones.values.firstOrNull { it.activePackage != null }
            ?: zones.values.firstOrNull { it.lastError != null || it.lastClosedError != null }
            ?: zones.values.firstOrNull())
            ?: return null
        val pkg = holder.activePackage ?: holder.lastPackage ?: return null
        val bounds = holder.lastBounds ?: Rect()
        val err = holder.lastError ?: if (holder.activePackage == null) holder.lastClosedError else null
        val closed = holder.activePackage == null
        return TaskPlacementResult(
            zoneId = holder.zoneId,
            packageName = pkg,
            taskId = holder.checkedTask, requested = bounds, observed = holder.measured,
            observedWindowingMode = null, success = holder.checkedTask != null && err == null && !closed,
            error = err,
            phase = when {
                closed && err != null -> PlacementPhase.FAILED
                err != null -> PlacementPhase.DEGRADED
                holder.checkedTask != null -> PlacementPhase.VERIFIED
                else -> PlacementPhase.PENDING
            }
        )
    }

    fun setDisplayAwake(zoneId: String? = null, awake: Boolean, reason: String = "explicit") {
        val targets = if (zoneId != null) listOfNotNull(zones[zoneId]) else zones.values.toList()
        for (holder in targets) {
            if (!awake && holder.zoneId in expectedZones &&
                reason !in setOf("priority:acc", "priority:restore", "onStop")
            ) {
                android.util.Log.w(
                    "C207.VD",
                    "ignored sleep zone=${holder.zoneId} display=${holder.displayId} reason=$reason expected=$expectedZones"
                )
                continue
            }
            holder.virtualDisplay?.let { invokeSetDisplayState(holder, it, awake, "setDisplayAwake:$reason") }
        }
    }

    /** Wake expected zones whose display was slept unexpectedly; returns restored zone ids. */
    fun reconcileExpectedZonesAwake(reason: String, active: Boolean): Set<String> {
        val awakeByZone = zones.values.associate { it.zoneId to it.displayStateAwake }
        val toRestore = ZoneAwakePolicy.shouldRestore(expectedZones, awakeByZone, active)
        for (zoneId in toRestore) {
            val holder = zones[zoneId] ?: continue
            android.util.Log.w(
                "C207.VD",
                "restoring awake zone=$zoneId display=${holder.displayId} reason=$reason expected=$expectedZones"
            )
            holder.virtualDisplay?.let { invokeSetDisplayState(holder, it, true, "reconcile:$reason") }
        }
        return toRestore
    }

    private fun buildLaunchIntent(
        holder: ZoneHolder,
        packageName: String,
        activityName: String?,
        errorPrefix: String = ""
    ): Intent? {
        return if (!activityName.isNullOrBlank()) {
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setClassName(packageName, activityName)
            }
        } else {
            context.packageManager.getLaunchIntentForPackage(packageName)
                ?: run {
                    holder.lastError = "${errorPrefix}noLaunchIntent:$packageName"
                    null
                }
        }
    }

    fun restartZoneApp(zoneId: String): Boolean {
        val holder = zones[zoneId] ?: return false
        cancelAnimatedClose(holder)
        val pkg = holder.activePackage ?: return false
        val vdId = holder.displayId
        if (vdId <= 0) return false
        val intent = buildLaunchIntent(holder, pkg, holder.activeActivity, errorPrefix = "restart:") ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val options = ActivityOptions.makeBasic()
        options.launchDisplayId = vdId
        // Always launch VirtualDisplay apps in FULLSCREEN mode (1) so stale freeform
        // caption bars (← / □ / ×) never appear inside VirtualDisplay surfaces.
        runCatching {
            options.javaClass.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, 1)
        }
        return runCatching {
            context.startActivity(intent, options.toBundle())
            holder.lastError = null
            true
        }.onFailure {
            holder.lastError = "restart:${it.javaClass.simpleName}"
        }.getOrDefault(false)
    }

    fun releaseInactiveZones(keepZones: Set<String>) {
        val toRemove = zones.keys.filter { it !in keepZones }
        for (zoneId in toRemove) {
            val holder = zones.remove(zoneId) ?: continue
            cancelAnimatedClose(holder)
            holder.backPollToken++
            runCatching { holder.virtualDisplay?.release() }
            holder.virtualDisplay = null
            holder.displayId = -1
            holder.activePackage = null
            holder.checkedTask = null
            holder.measured = null
            holder.pendingLaunch = false
            holder.focusGlow.animate().cancel()
            parentContainer.removeView(holder.focusGlow)
            runCatching { parentContainer.removeView(holder.container) }
        }
    }

    override fun release() {
        for (holder in zones.values) {
            cancelAnimatedClose(holder)
            holder.backPollToken++
            runCatching { holder.virtualDisplay?.release() }
            holder.virtualDisplay = null
            holder.displayId = -1
            holder.activePackage = null
            holder.checkedTask = null
            holder.measured = null
            holder.pendingLaunch = false
            holder.focusGlow.animate().cancel()
            parentContainer.removeView(holder.focusGlow)
            runCatching { parentContainer.removeView(holder.container) }
        }
        zones.clear()
    }

    private fun ensureVirtualDisplay(holder: ZoneHolder, surfaceHolder: SurfaceHolder, w: Int, h: Int) {
        if (holder.virtualDisplay != null) return
        val fullFlags = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or
            FLAG_DESTROY_CONTENT_ON_REMOVAL or FLAG_TRUSTED or FLAG_OWN_FOCUS
        val fallbackFlags = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or
            FLAG_DESTROY_CONTENT_ON_REMOVAL or FLAG_TRUSTED

        val vd = runCatching {
            displayManager.createVirtualDisplay(
                "C207_${holder.zoneId}", w, h, densityDpi, surfaceHolder.surface, fullFlags
            )
        }.getOrElse {
            runCatching {
                displayManager.createVirtualDisplay(
                    "C207_${holder.zoneId}", w, h, densityDpi, surfaceHolder.surface, fallbackFlags
                )
            }.onFailure { err ->
                holder.lastError = "createVD:${err.javaClass.simpleName}"
            }.getOrNull()
        }
        if (vd != null) {
            holder.virtualDisplay = vd
            holder.displayId = vd.display.displayId
            holder.lastError = null
            invokeSetDisplayState(holder, vd, true, "ensureVirtualDisplay")
        }
    }

    private fun invokeSetDisplayState(holder: ZoneHolder, vd: VirtualDisplay, awake: Boolean, reason: String) {
        val previous = holder.displayStateAwake
        holder.displayStateAwake = awake
        runCatching {
            vd.javaClass.getMethod("setDisplayState", Boolean::class.javaPrimitiveType)
                .invoke(vd, awake)
        }.onFailure {
            android.util.Log.w("C207.VD", "display state: $awake zone=${holder.zoneId} reason=$reason", it)
        }
        if (!awake || previous != awake) {
            android.util.Log.d(
                "C207.VD",
                "zone=${holder.zoneId} display=${holder.displayId} awake=$awake reason=$reason expected=$expectedZones"
            )
        }
    }

    private fun launchOnDisplay(holder: ZoneHolder, packageName: String, activityName: String?): Boolean {
        val vdId = holder.displayId
        if (vdId <= 0) {
            holder.pendingLaunch = true
            return true
        }
        val intent = buildLaunchIntent(holder, packageName, activityName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        // If the app already has a task on display 0 or another display, attempt to move it first
        // so singleTask/singleTop apps appear cleanly on this VirtualDisplay.
        TaskDisplayMover.moveExistingTaskToDisplay(packageName, vdId)

        val options = ActivityOptions.makeBasic()
        options.launchDisplayId = vdId
        // Always launch VirtualDisplay apps in FULLSCREEN mode (1) so stale freeform
        // caption bars (← / □ / ×) never appear inside VirtualDisplay surfaces.
        runCatching {
            options.javaClass.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, 1)
        }
        return runCatching {
            context.startActivity(intent, options.toBundle())
            holder.lastError = null
            true
        }.onFailure {
            holder.lastError = "launch:${it.javaClass.simpleName}"
        }.getOrDefault(false)
    }

    private fun forwardTouch(holder: ZoneHolder, event: MotionEvent): Boolean {
        val vdId = holder.displayId
        if (vdId <= 0) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            onZoneTouched(holder.zoneId)
        }
        val setter = setDisplayIdMethod ?: return false
        val injector = injectInputEventMethod ?: return false
        val copy = MotionEvent.obtain(event)
        return try {
            setter.invoke(copy, vdId)
            injector.invoke(inputManager, copy, INJECT_INPUT_EVENT_MODE_ASYNC) == true
        } catch (err: Throwable) {
            holder.lastError = "touch:${err.javaClass.simpleName}"
            false
        } finally {
            copy.recycle()
        }
    }
}
