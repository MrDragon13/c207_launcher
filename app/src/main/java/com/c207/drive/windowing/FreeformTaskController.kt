package com.c207.drive.windowing

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import com.c207.drive.TaskGeometryResolver
import com.c207.drive.TaskSummary
import com.c207.drive.shell.v3.ObservedVisibility

class FreeformTaskController : AppTaskController {
    companion object {
        const val WINDOWING_MODE_FREEFORM = 5
        private const val RESIZE_MODE_FORCED = 1
    }

    private data class ZoneBinding(
        val zoneId: String,
        var packageName: String,
        var taskId: Int? = null,
        var fullscreen: Boolean = false
    )

    private val handler = Handler(Looper.getMainLooper())
    private val bindings = linkedMapOf<String, ZoneBinding>()
    private var oemPriorityActive = false
    private var lastResult: TaskPlacementResult? = null

    override fun placeAppInZone(
        context: Context,
        zoneId: String,
        packageName: String,
        activityName: String?,
        bounds: Rect,
        onResult: ((TaskPlacementResult) -> Unit)?
    ): TaskPlacementResult {
        if (oemPriorityActive) {
            val blocked = TaskPlacementResult(
                zoneId = zoneId,
                packageName = packageName,
                taskId = null,
                requested = Rect(bounds),
                observed = null,
                observedWindowingMode = null,
                success = false,
                error = "oem_priority_active"
            )
            lastResult = blocked
            onResult?.invoke(blocked)
            return blocked
        }

        val intent = if (!activityName.isNullOrBlank()) {
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setClassName(packageName, activityName)
            }
        } else {
            context.packageManager.getLaunchIntentForPackage(packageName)
        }

        if (intent == null) {
            val missing = TaskPlacementResult(
                zoneId = zoneId,
                packageName = packageName,
                taskId = null,
                requested = Rect(bounds),
                observed = null,
                observedWindowingMode = null,
                success = false,
                error = "launch_intent_missing"
            )
            lastResult = missing
            onResult?.invoke(missing)
            return missing
        }

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val options = ActivityOptions.makeBasic().apply {
            launchBounds = bounds
        }
        setLaunchWindowingModeSafe(options, WINDOWING_MODE_FREEFORM)

        return try {
            context.startActivity(intent, options.toBundle())
            val binding = ZoneBinding(zoneId = zoneId, packageName = packageName, fullscreen = false)
            bindings[zoneId] = binding
            scheduleResizeVerification(binding, bounds, onResult)
            val pending = TaskPlacementResult(
                zoneId = zoneId,
                packageName = packageName,
                taskId = binding.taskId,
                requested = Rect(bounds),
                observed = null,
                observedWindowingMode = null,
                success = true,
                error = null,
                phase = PlacementPhase.PENDING
            )
            lastResult = pending
            pending
        } catch (t: Throwable) {
            val err = TaskPlacementResult(
                zoneId = zoneId,
                packageName = packageName,
                taskId = null,
                requested = Rect(bounds),
                observed = null,
                observedWindowingMode = null,
                success = false,
                error = t.message ?: "start_activity_failed"
            )
            lastResult = err
            onResult?.invoke(err)
            err
        }
    }

    override fun resizeZone(zoneId: String, bounds: Rect): TaskPlacementResult {
        val binding = bindings[zoneId]
            ?: return TaskPlacementResult(zoneId, "", null, Rect(bounds), null, null, false, "zone_unbound")
        if (oemPriorityActive) {
            return TaskPlacementResult(zoneId, binding.packageName, binding.taskId, Rect(bounds), null, null, false, "oem_priority_active")
        }
        val snapshots = queryTaskSnapshots()
        val tid = resolveTaskId(snapshots, binding.packageName) ?: binding.taskId
            ?: return TaskPlacementResult(zoneId, binding.packageName, null, Rect(bounds), null, null, false, "task_not_found")
        binding.taskId = tid
        val result = applyAndVerifyBounds(zoneId, binding.packageName, tid, bounds)
        lastResult = result
        return result
    }

    override fun reconcileZones(
        context: Context,
        zoneApps: List<Pair<String, com.c207.drive.core.model.ContentSpec.AndroidApp>>,
        zoneRects: Map<String, Rect>,
        onResult: ((List<TaskPlacementResult>) -> Unit)?
    ): List<TaskPlacementResult> {
        if (oemPriorityActive) return emptyList()
        val results = mutableListOf<TaskPlacementResult>()
        for ((index, pair) in zoneApps.withIndex()) {
            val (zoneId, appSpec) = pair
            val rect = zoneRects[zoneId] ?: continue
            val delayMs = index * 220L
            if (delayMs == 0L) {
                results.add(placeAppInZone(context, zoneId, appSpec.packageName, appSpec.activityName, rect))
            } else {
                handler.postDelayed({
                    if (!oemPriorityActive) {
                        val res = placeAppInZone(context, zoneId, appSpec.packageName, appSpec.activityName, rect)
                        results.add(res)
                        if (index == zoneApps.lastIndex) onResult?.invoke(results)
                    }
                }, delayMs)
            }
        }
        if (zoneApps.size <= 1) onResult?.invoke(results)
        return results
    }

    override fun toggleFullscreen(zoneId: String, fullBounds: Rect, zoneBounds: Rect): TaskPlacementResult {
        val binding = bindings[zoneId]
            ?: return TaskPlacementResult(zoneId, "", null, Rect(zoneBounds), null, null, false, "zone_unbound")
        val target = if (binding.fullscreen) zoneBounds else fullBounds
        val res = resizeZone(zoneId, target)
        if (res.success) {
            binding.fullscreen = !binding.fullscreen
        }
        return res
    }

    override fun ensureZoneGeometry(zoneId: String, zoneBounds: Rect): TaskPlacementResult? {
        if (oemPriorityActive) return null
        val binding = bindings[zoneId] ?: return null
        if (binding.fullscreen) return null
        return resizeZone(zoneId, zoneBounds)
    }

    fun adoptAndResizeIfRunning(zoneId: String, packageName: String, zoneBounds: Rect): TaskPlacementResult? {
        if (oemPriorityActive) return null
        val existing = bindings[zoneId]
        if (existing != null) return ensureZoneGeometry(zoneId, zoneBounds)
        val tid = resolveTaskId(queryTaskSnapshots(), packageName) ?: return null
        val binding = ZoneBinding(zoneId = zoneId, packageName = packageName, taskId = tid, fullscreen = false)
        bindings[zoneId] = binding
        val res = applyAndVerifyBounds(zoneId, packageName, tid, zoneBounds)
        lastResult = res
        return res
    }

    fun reconcileDriftedZones(expectedZones: Map<String, Rect>): List<TaskPlacementResult> {
        if (oemPriorityActive || bindings.isEmpty()) return emptyList()
        val snapshots = queryTaskSnapshots()
        if (snapshots.isEmpty()) return emptyList()
        val fixed = mutableListOf<TaskPlacementResult>()
        for ((zoneId, binding) in bindings) {
            if (binding.fullscreen) continue
            val expected = expectedZones[zoneId] ?: continue
            val tid = resolveTaskId(snapshots, binding.packageName) ?: continue
            binding.taskId = tid
            val snap = snapshots.firstOrNull { it.taskId == tid } ?: continue
            val observed = snap.bounds
            val observedMode = snap.windowingMode
            if (observed != null && (observed != expected || observedMode != WINDOWING_MODE_FREEFORM)) {
                val res = applyAndVerifyBounds(zoneId, binding.packageName, tid, expected)
                lastResult = res
                fixed.add(res)
            }
        }
        return fixed
    }

    override fun setOemPriorityActive(active: Boolean) {
        oemPriorityActive = active
        if (active) {
            handler.removeCallbacksAndMessages(null)
        }
    }

    override fun isOemPriorityActive(): Boolean = oemPriorityActive

    override fun activePackageForZone(zoneId: String): String? = bindings[zoneId]?.packageName

    override fun isFullscreen(zoneId: String): Boolean = bindings[zoneId]?.fullscreen == true

    override fun lastPlacementResult(): TaskPlacementResult? = lastResult

    override fun release() {
        handler.removeCallbacksAndMessages(null)
    }

    /**
     * Brings all bound freeform zone tasks in [allowedZoneIds] above the fullscreen host activity,
     * keeping [focusZoneId] on top so both split apps remain simultaneously visible.
     */
    fun bringZonesToFront(context: Context, allowedZoneIds: Set<String>, focusZoneId: String? = null) {
        if (oemPriorityActive) return
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val snapshots = queryTaskSnapshots()
        val orderedIds = allowedZoneIds.filter { it != focusZoneId } + listOfNotNull(focusZoneId)
        for (zid in orderedIds) {
            val binding = bindings[zid] ?: continue
            val tid = resolveTaskId(snapshots, binding.packageName) ?: binding.taskId ?: continue
            binding.taskId = tid
            runCatching { am.moveTaskToFront(tid, 0) }
        }
    }

    /**
     * When the host activity is stopped by a fullscreen app (for example after the user maximizes
     * a freeform window via Android's native caption), any remaining visible freeform zone tasks
     * would otherwise float on top of the fullscreen app. Demote them out of freeform mode in the
     * background (`toTop = false`) so playback/state stays alive without occluding the foreground app.
     */
    fun demoteOrphanedFreeformZones() {
        val snapshots = queryTaskSnapshots()
        val hasFullscreenForeground = snapshots.any { snap ->
            snap.isVisible == true &&
                snap.windowingMode != null &&
                snap.windowingMode != WINDOWING_MODE_FREEFORM &&
                snap.basePackage != "com.c207.drive"
        }
        if (!hasFullscreenForeground) return
        runCatching {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val service = atmClass.getMethod("getService").invoke(null) ?: return
            val setMode = service.javaClass.getMethod(
                "setTaskWindowingMode",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            )
            for (binding in bindings.values) {
                val tid = resolveTaskId(snapshots, binding.packageName) ?: binding.taskId ?: continue
                val snap = snapshots.firstOrNull { it.taskId == tid } ?: continue
                if (snap.isVisible == true && snap.windowingMode == WINDOWING_MODE_FREEFORM) {
                    setMode.invoke(service, tid, 1 /* WINDOWING_MODE_FULLSCREEN */, false)
                }
            }
        }
    }

    private fun scheduleResizeVerification(
        binding: ZoneBinding,
        bounds: Rect,
        onResult: ((TaskPlacementResult) -> Unit)?
    ) {
        handler.removeCallbacksAndMessages(binding.zoneId)
        val delays = longArrayOf(140L, 380L, 800L)
        for ((idx, delay) in delays.withIndex()) {
            handler.postDelayed({
                if (oemPriorityActive) return@postDelayed
                val snapshots = queryTaskSnapshots()
                val tid = resolveTaskId(snapshots, binding.packageName)
                if (tid != null) {
                    binding.taskId = tid
                    val res = applyAndVerifyBounds(binding.zoneId, binding.packageName, tid, bounds)
                    lastResult = res
                    if (res.success || idx == delays.lastIndex) {
                        onResult?.invoke(res)
                    }
                } else if (idx == delays.lastIndex) {
                    val miss = TaskPlacementResult(
                        zoneId = binding.zoneId,
                        packageName = binding.packageName,
                        taskId = null,
                        requested = Rect(bounds),
                        observed = null,
                        observedWindowingMode = null,
                        success = false,
                        error = "task_not_found_after_launch"
                    )
                    lastResult = miss
                    onResult?.invoke(miss)
                }
            }, binding.zoneId, delay)
        }
    }

    private fun resolveTaskId(snapshots: List<TaskSnapshot>, packageName: String): Int? {
        val summaries = snapshots.map { TaskSummary(it.taskId, it.basePackage, it.topPackage) }
        return TaskGeometryResolver.findLatestTaskId(summaries, packageName)
    }

    private fun setLaunchWindowingModeSafe(options: ActivityOptions, mode: Int) {
        runCatching {
            val m = ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
            m.invoke(options, mode)
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun queryTaskSnapshots(): List<TaskSnapshot> {
        return runCatching {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val service = atmClass.getMethod("getService").invoke(null) ?: return emptyList()
            val rawTasks = runCatching {
                val getTasks4 = service.javaClass.getMethod(
                    "getTasks",
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                )
                getTasks4.invoke(service, 20, false, false, 0) as? List<*>
            }.getOrNull() ?: runCatching {
                val getTasks1 = service.javaClass.getMethod("getTasks", Int::class.javaPrimitiveType)
                getTasks1.invoke(service, 20) as? List<*>
            }.getOrNull() ?: return emptyList()

            rawTasks.mapNotNull { info ->
                if (info == null) return@mapNotNull null
                val tid = info.javaClass.getField("taskId").getInt(info)
                val base = runCatching {
                    (info.javaClass.getField("baseActivity").get(info) as? ComponentName)?.packageName
                }.getOrNull()
                val top = runCatching {
                    (info.javaClass.getField("topActivity").get(info) as? ComponentName)?.packageName
                }.getOrNull()
                val winCfg = extractWindowConfiguration(info)
                val visible = runCatching { info.javaClass.getField("isVisible").getBoolean(info) }.getOrNull()
                TaskSnapshot(tid, base, top, winCfg.first, winCfg.second, visible)
            }
        }.getOrDefault(emptyList())
    }

    override fun observePackageVisibility(packageName: String, expectedZoneRect: Rect?): ObservedVisibility {
        val snapshots = queryTaskSnapshots()
        if (snapshots.isEmpty()) return ObservedVisibility.UNKNOWN
        val tid = resolveTaskId(snapshots, packageName) ?: return ObservedVisibility.HIDDEN
        val snap = snapshots.firstOrNull { it.taskId == tid } ?: return ObservedVisibility.HIDDEN
        if (snap.isVisible == false) return ObservedVisibility.HIDDEN
        if (snap.isVisible == true) {
            if (expectedZoneRect != null && snap.bounds != null && !Rect.intersects(snap.bounds, expectedZoneRect)) {
                return ObservedVisibility.HIDDEN
            }
            return ObservedVisibility.VISIBLE
        }
        return if (snap.bounds != null && expectedZoneRect != null && Rect.intersects(snap.bounds, expectedZoneRect)) {
            ObservedVisibility.VISIBLE
        } else {
            ObservedVisibility.UNKNOWN
        }
    }

    private fun extractWindowConfiguration(taskInfo: Any): Pair<Rect?, Int?> {
        return runCatching {
            val cfgField = taskInfo.javaClass.getField("configuration")
            val cfg = cfgField.get(taskInfo) ?: return Pair(null, null)
            val wcField = cfg.javaClass.getField("windowConfiguration")
            val wc = wcField.get(cfg) ?: return Pair(null, null)
            val bounds = runCatching {
                wc.javaClass.getMethod("getBounds").invoke(wc) as? Rect
            }.getOrNull()
            val mode = runCatching {
                wc.javaClass.getMethod("getWindowingMode").invoke(wc) as? Int
            }.getOrNull()
            Pair(bounds?.let { Rect(it) }, mode)
        }.getOrDefault(Pair(null, null))
    }

    private fun applyAndVerifyBounds(
        zoneId: String,
        packageName: String,
        taskId: Int,
        requested: Rect
    ): TaskPlacementResult {
        var modeError: String? = null
        val applied = runCatching {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val service = atmClass.getMethod("getService").invoke(null)
                ?: return TaskPlacementResult(zoneId, packageName, taskId, Rect(requested), null, null, false, "atm_service_null")
            runCatching {
                val setMode = service.javaClass.getMethod(
                    "setTaskWindowingMode",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType
                )
                setMode.invoke(service, taskId, WINDOWING_MODE_FREEFORM, false)
            }.onFailure { modeError = it.message }
            val resize = service.javaClass.getMethod(
                "resizeTask",
                Int::class.javaPrimitiveType,
                Rect::class.java,
                Int::class.javaPrimitiveType
            )
            resize.invoke(service, taskId, requested, RESIZE_MODE_FORCED)
            true
        }.getOrElse {
            return TaskPlacementResult(zoneId, packageName, taskId, Rect(requested), null, null, false, it.message ?: "resize_threw")
        }

        if (!applied) {
            return TaskPlacementResult(zoneId, packageName, taskId, Rect(requested), null, null, false, "resize_not_applied")
        }

        val snapshot = queryTaskSnapshots().firstOrNull { it.taskId == taskId }
        val observed = snapshot?.bounds
        val observedMode = snapshot?.windowingMode
        val boundsMatch = observed == null || observed == requested
        val modeMatch = observedMode == null || observedMode == WINDOWING_MODE_FREEFORM
        val ok = boundsMatch && modeMatch
        val err = when {
            !boundsMatch -> "bounds_mismatch:expected=$requested,observed=$observed"
            !modeMatch -> "mode_mismatch:expected=$WINDOWING_MODE_FREEFORM,observed=$observedMode"
            else -> modeError
        }
        return TaskPlacementResult(
            zoneId = zoneId,
            packageName = packageName,
            taskId = taskId,
            requested = Rect(requested),
            observed = observed,
            observedWindowingMode = observedMode,
            success = ok,
            error = err
        )
    }
}
