package com.c207.drive.windowing

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.Trace
import com.c207.drive.TaskGeometryResolver
import com.c207.drive.TaskSummary
import com.c207.drive.shell.v3.ObservedVisibility

class FreeformTaskController : AppTaskController {
    companion object {
        const val WINDOWING_MODE_FREEFORM = 5
        private const val WINDOWING_MODE_FULLSCREEN = 1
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
    private var sceneBatchingAvailable = true
    private var lastResult: TaskPlacementResult? = null

    override fun placeAppInZone(
        context: Context,
        zoneId: String,
        packageName: String,
        activityName: String?,
        bounds: Rect,
        animateLaunch: Boolean,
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
        if (!animateLaunch) intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val options = ActivityOptions.makeBasic().apply {
            launchBounds = bounds
        }
        setLaunchWindowingModeSafe(options, WINDOWING_MODE_FREEFORM)

        return try {
            context.startActivity(intent, options.toBundle())
            val binding = ZoneBinding(zoneId = zoneId, packageName = packageName, fullscreen = false)
            bindings[zoneId] = binding
            scheduleResizeVerification(binding, bounds, animateLaunch, onResult)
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
            if (snap.isVisible != true) continue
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
        cancelPendingPlacements()
    }

    fun cancelPendingPlacements() {
        handler.removeCallbacksAndMessages(null)
    }

    fun forgetBinding(zoneId: String) {
        bindings.remove(zoneId)
    }

    fun visibleTasksOutsideScene(expected: Map<String, Pair<String, Rect>>): Set<Int> {
        val snapshots = queryTaskSnapshots()
        val expectedIds = expected.mapNotNull { (zoneId, placement) ->
            findZoneTask(snapshots, zoneId, placement.first)?.taskId
        }.toSet()
        return visibleBoundTasksOutside(expectedIds, snapshots)
    }

    private fun visibleBoundTasksOutside(expectedIds: Set<Int>, snapshots: List<TaskSnapshot>): Set<Int> =
        bindings.values.mapNotNull { binding ->
            findZoneTask(snapshots, binding.zoneId, binding.packageName)
                ?.takeIf { it.taskId !in expectedIds && it.isVisible != false }
                ?.taskId
        }.toSet()

    fun sceneCanResume(hostTaskId: Int, nativeCameraPackage: String): Boolean {
        val tasks = queryTaskSnapshots()
        val hostIndex = tasks.indexOfFirst { it.taskId == hostTaskId && it.isVisible == true }
        if (hostIndex < 0) return false
        if (tasks.any {
            it.isVisible != false && (it.basePackage == nativeCameraPackage || it.topPackage == nativeCameraPackage)
        }) return false
        return tasks.take(hostIndex).none { it.isVisible != false && it.windowingMode != WINDOWING_MODE_FREEFORM }
    }

    fun isSceneVisible(hostTaskId: Int, expected: Map<String, Pair<String, Rect>>, excluded: Set<Int>): Boolean {
        val snapshots = queryTaskSnapshots()
        if (snapshots.isEmpty()) return expected.isEmpty()
        val hostVisibleOk = expected.isNotEmpty() || snapshots.any { it.taskId == hostTaskId && it.isVisible == true }
        val verified = hostVisibleOk &&
            snapshots.none { it.taskId in excluded && it.isVisible != false } &&
            areZonesVisible(expected, snapshots)
        val pending = lastResult
        if (verified && pending?.phase == PlacementPhase.PENDING &&
            expected[pending.zoneId] == (pending.packageName to pending.requested)
        ) {
            val seen = findZoneTask(snapshots, pending.zoneId, pending.packageName)
            if (seen != null && seen.taskId == pending.taskId) {
                lastResult = pending.copy(
                    observed = seen.bounds,
                    observedWindowingMode = seen.windowingMode,
                    phase = PlacementPhase.VERIFIED
                )
            }
        }
        return verified
    }

    /**
     * Submits geometry and stacking together for already-running freeform tasks. The caller
     * verifies the resulting scene before committing it, including visibility of excluded tasks.
     */
    fun submitRunningScene(
        hostTaskId: Int,
        expected: Map<String, Pair<String, Rect>>,
        focusZoneId: String,
        openFocusOnly: Boolean = false
    ): Set<Int>? {
        if (oemPriorityActive || !sceneBatchingAvailable || expected.isEmpty()) return null
        val infos = queryTaskInfos()
        val snapshots = infos.mapNotNull(::extractTaskSnapshot)
        if (snapshots.none { it.taskId == hostTaskId && it.isVisible == true }) return null
        val targets = expected.mapValues { (zoneId, placement) ->
            findZoneTask(snapshots, zoneId, placement.first)
                ?.takeIf { it.windowingMode == WINDOWING_MODE_FREEFORM } ?: return null
        }
        val targetIds = targets.values.map { it.taskId }.toSet()
        if (targetIds.size != targets.size || hostTaskId in targetIds) return null
        val excluded = visibleBoundTasksOutside(targetIds, snapshots)
        val orderedZones = targets.keys.filter { it != focusZoneId } +
            listOfNotNull(focusZoneId.takeIf { it in targets })
        val visibleAboveHost = snapshots.takeWhile { it.taskId != hostTaskId }.filter { it.isVisible != false }
        val orderAlreadyCorrect = excluded.isEmpty() &&
            visibleAboveHost.firstOrNull()?.taskId == targets[focusZoneId]?.taskId &&
            visibleAboveHost.size == targets.size &&
            visibleAboveHost.all { it.isVisible == true && it.taskId in targetIds }
        val zonesToResize = targets.filter { (zoneId, task) ->
            task.bounds != expected.getValue(zoneId).second
        }.keys
        val keepOtherZones = openFocusOnly && excluded.isEmpty() &&
            otherZonesArePlaced(expected, focusZoneId, snapshots)
        val zonesToRaise = when {
            orderAlreadyCorrect -> emptySet()
            keepOtherZones -> setOf(focusZoneId)
            else -> targets.keys
        }

        val submitted = (orderAlreadyCorrect && zonesToResize.isEmpty()) || runCatching {
            val byId = infos.associateBy { it.javaClass.getField("taskId").getInt(it) }
            fun token(id: Int): Any {
                val info = byId.getValue(id)
                return checkNotNull(info.javaClass.getField("token").get(info))
            }

            val tokenClass = Class.forName("android.window.WindowContainerToken")
            val transactionClass = Class.forName("android.window.WindowContainerTransaction")
            val transaction = transactionClass.getConstructor().newInstance()
            val setBounds = transactionClass.getMethod("setBounds", tokenClass, Rect::class.java)
            val reorder = transactionClass.getMethod("reorder", tokenClass, Boolean::class.javaPrimitiveType)
            // Lower only previously bound tasks. Other Android and OEM windows are untouched.
            for (taskId in excluded) reorder.invoke(transaction, token(taskId), false)
            if (excluded.isNotEmpty()) reorder.invoke(transaction, token(hostTaskId), true)
            for (zoneId in orderedZones) {
                if (zoneId !in zonesToRaise && zoneId !in zonesToResize) continue
                val taskToken = token(targets.getValue(zoneId).taskId)
                if (zoneId in zonesToResize) setBounds.invoke(transaction, taskToken, expected.getValue(zoneId).second)
                if (zoneId in zonesToRaise) reorder.invoke(transaction, taskToken, true)
            }
            Trace.beginSection(when {
                orderAlreadyCorrect -> "C207.scene.resizeOnly"
                keepOtherZones -> "C207.scene.openFocusedZone"
                else -> "C207.scene.resizeAndReorder"
            })
            try {
                applyWindowTransaction(transactionClass, transaction)
            } finally {
                Trace.endSection()
            }
        }.isSuccess
        if (!submitted) {
            disableSceneBatching()
            return null
        }
        for ((zoneId, task) in targets) {
            val (pkg, bounds) = expected.getValue(zoneId)
            bindings[zoneId] = ZoneBinding(zoneId, pkg, task.taskId)
            if (task.bounds != bounds) {
                lastResult = TaskPlacementResult(zoneId, pkg, task.taskId, Rect(bounds), null, null, success = true)
            }
        }
        return excluded
    }

    fun disableSceneBatching() {
        sceneBatchingAvailable = false
    }

    fun canOpenFocusedZone(hostTaskId: Int, expected: Map<String, Pair<String, Rect>>, focusZoneId: String): Boolean {
        val snapshots = queryTaskSnapshots()
        if (snapshots.none { it.taskId == hostTaskId && it.isVisible == true }) return false
        return otherZonesArePlaced(expected, focusZoneId, snapshots)
    }

    private fun otherZonesArePlaced(
        expected: Map<String, Pair<String, Rect>>,
        focusZoneId: String,
        snapshots: List<TaskSnapshot>
    ): Boolean = focusZoneId in expected && areZonesVisible(expected - focusZoneId, snapshots)

    fun restoreRunningZones(
        context: Context,
        expected: Map<String, Pair<String, Rect>>,
        focusZoneId: String
    ): Set<String> {
        if (oemPriorityActive) return emptySet()
        val snapshots = queryTaskSnapshots()
        val restored = linkedSetOf<String>()
        for ((zoneId, placement) in expected) {
            val (packageName, bounds) = placement
            val task = findZoneTask(snapshots, zoneId, packageName) ?: continue
            bindings[zoneId] = ZoneBinding(zoneId, packageName, task.taskId)
            if (task.windowingMode != WINDOWING_MODE_FREEFORM &&
                setTaskMode(task.taskId, WINDOWING_MODE_FREEFORM, bounds)
            ) {
                restored.add(zoneId)
                continue
            }
            if (task.bounds != bounds || task.windowingMode != WINDOWING_MODE_FREEFORM) {
                lastResult = applyAndVerifyBounds(zoneId, packageName, task.taskId, bounds)
            }
            restored.add(zoneId)
        }
        bringZonesToFront(context, restored, focusZoneId)
        return restored
    }

    fun areZonesVisible(expected: Map<String, Pair<String, Rect>>): Boolean {
        if (expected.isEmpty()) return true
        return areZonesVisible(expected, queryTaskSnapshots())
    }

    fun visibleSceneWindows(expected: Map<String, Pair<String, Rect>>): Map<String, Pair<String, Rect>> {
        val snapshots = queryTaskSnapshots()
        return expected.filter { (zoneId, placement) ->
            isZoneVisible(zoneId, placement, snapshots)
        }
    }

    private fun areZonesVisible(expected: Map<String, Pair<String, Rect>>, snapshots: List<TaskSnapshot>): Boolean =
        expected.all { (zoneId, placement) -> isZoneVisible(zoneId, placement, snapshots) }

    private fun isZoneVisible(zoneId: String, placement: Pair<String, Rect>, snapshots: List<TaskSnapshot>): Boolean {
        val (packageName, bounds) = placement
        val task = findZoneTask(snapshots, zoneId, packageName)
        return task?.isVisible == true &&
            boundsNearlyEqual(task.bounds, bounds, tolerancePx = 6) &&
            task.windowingMode == WINDOWING_MODE_FREEFORM
    }

    private fun boundsNearlyEqual(actual: Rect?, expected: Rect, tolerancePx: Int): Boolean {
        if (actual == null) return false
        return kotlin.math.abs(actual.left - expected.left) <= tolerancePx &&
            kotlin.math.abs(actual.top - expected.top) <= tolerancePx &&
            kotlin.math.abs(actual.right - expected.right) <= tolerancePx &&
            kotlin.math.abs(actual.bottom - expected.bottom) <= tolerancePx
    }

    private fun findZoneTask(snapshots: List<TaskSnapshot>, zoneId: String, packageName: String): TaskSnapshot? {
        val boundId = bindings[zoneId]?.taskId
        val matches = snapshots.filter { it.basePackage == packageName || it.topPackage == packageName }
        return matches.firstOrNull { it.taskId == boundId } ?: matches.firstOrNull()
    }

    /**
     * Brings all bound freeform zone tasks in [allowedZoneIds] above the fullscreen host activity,
     * keeping [focusZoneId] on top so both split apps remain simultaneously visible.
     */
    fun bringZonesToFront(context: Context, allowedZoneIds: Set<String>, focusZoneId: String? = null) {
        if (oemPriorityActive) return
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val snapshots = queryTaskSnapshots()
        val orderedIds = allowedZoneIds.filter { it != focusZoneId } + listOfNotNull(focusZoneId?.takeIf { it in allowedZoneIds })
        for (zid in orderedIds) {
            val binding = bindings[zid] ?: continue
            val tid = findZoneTask(snapshots, zid, binding.packageName)?.taskId ?: continue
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
        if (oemPriorityActive) return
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
        animateLaunch: Boolean,
        onResult: ((TaskPlacementResult) -> Unit)?
    ) {
        handler.removeCallbacksAndMessages(binding.zoneId)
        val delays = if (animateLaunch) longArrayOf(140L, 380L, 800L) else longArrayOf(60L, 140L, 380L, 800L)
        for ((idx, delay) in delays.withIndex()) {
            handler.postDelayed({
                if (oemPriorityActive || bindings[binding.zoneId] !== binding) return@postDelayed
                val snapshots = queryTaskSnapshots()
                val tid = resolveTaskId(snapshots, binding.packageName)
                if (tid != null) {
                    binding.taskId = tid
                    val snapshot = snapshots.firstOrNull { it.taskId == tid }
                    val res = if (snapshot != null && snapshot.bounds == bounds &&
                        snapshot.windowingMode == WINDOWING_MODE_FREEFORM
                    ) {
                        TaskPlacementResult(
                            binding.zoneId, binding.packageName, tid, Rect(bounds), snapshot.bounds,
                            snapshot.windowingMode, success = true
                        )
                    } else applyAndVerifyBounds(binding.zoneId, binding.packageName, tid, bounds)
                    lastResult = res
                    if (res.success || idx == delays.lastIndex) {
                        handler.removeCallbacksAndMessages(binding.zoneId)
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
    private fun queryTaskInfos(): List<Any> = runCatching {
        val atmClass = Class.forName("android.app.ActivityTaskManager")
        val service = atmClass.getMethod("getService").invoke(null) ?: return emptyList()
        val tasks = runCatching {
            val getTasks = service.javaClass.getMethod(
                "getTasks",
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            getTasks.invoke(service, 20, false, false, 0) as? List<Any>
        }.getOrNull() ?: runCatching {
            val getTasks = service.javaClass.getMethod("getTasks", Int::class.javaPrimitiveType)
            getTasks.invoke(service, 20) as? List<Any>
        }.getOrNull()
        tasks.orEmpty()
    }.getOrDefault(emptyList())

    override fun queryTaskSnapshots(): List<TaskSnapshot> = queryTaskInfos().mapNotNull(::extractTaskSnapshot)

    private fun extractTaskSnapshot(info: Any): TaskSnapshot? = runCatching {
        val tid = info.javaClass.getField("taskId").getInt(info)
        val base = (info.javaClass.getField("baseActivity").get(info) as? ComponentName)?.packageName
        val top = (info.javaClass.getField("topActivity").get(info) as? ComponentName)?.packageName
        val (bounds, mode) = extractWindowConfiguration(info)
        val visible = runCatching { info.javaClass.getField("isVisible").getBoolean(info) }.getOrNull()
        TaskSnapshot(tid, base, top, bounds, mode, visible)
    }.getOrNull()

    private fun setTaskMode(taskId: Int, mode: Int, bounds: Rect): Boolean = runCatching {
        val info = queryTaskInfos().firstOrNull { it.javaClass.getField("taskId").getInt(it) == taskId }
            ?: return false
        val token = info.javaClass.getField("token").get(info) ?: return false
        val tokenClass = Class.forName("android.window.WindowContainerToken")
        val transactionClass = Class.forName("android.window.WindowContainerTransaction")
        val transaction = transactionClass.getConstructor().newInstance()
        transactionClass.getMethod("setWindowingMode", tokenClass, Int::class.javaPrimitiveType)
            .invoke(transaction, token, mode)
        transactionClass.getMethod("setBounds", tokenClass, Rect::class.java)
            .invoke(transaction, token, bounds)
        applyWindowTransaction(transactionClass, transaction)
        true
    }.getOrDefault(false)

    private fun applyWindowTransaction(transactionClass: Class<*>, transaction: Any) {
        val organizer = Class.forName("android.window.WindowOrganizer")
        organizer.getMethod("applyTransaction", transactionClass)
            .invoke(organizer.getConstructor().newInstance(), transaction)
    }

    fun openFullscreen(context: Context, packageName: String): Boolean {
        if (oemPriorityActive) return false
        return runCatching {
            val snapshots = queryTaskSnapshots()
            val existingTask = resolveTaskId(snapshots, packageName)?.let { id ->
                snapshots.firstOrNull { it.taskId == id }
            }
            if (existingTask != null) {
                if (existingTask.windowingMode != WINDOWING_MODE_FULLSCREEN &&
                    !setTaskMode(existingTask.taskId, WINDOWING_MODE_FULLSCREEN, Rect())
                ) return false
                val activityManager = context.getSystemService(ActivityManager::class.java) ?: return false
                activityManager.moveTaskToFront(existingTask.taskId, 0)
            } else {
                val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val options = ActivityOptions.makeBasic()
                setLaunchWindowingModeSafe(options, WINDOWING_MODE_FULLSCREEN)
                context.startActivity(intent, options.toBundle())
            }
            true
        }.getOrDefault(false)
    }

    fun isFullscreenAppVisible(packageName: String): Boolean = queryTaskSnapshots().any {
        (it.basePackage == packageName || it.topPackage == packageName) &&
            it.windowingMode == WINDOWING_MODE_FULLSCREEN && it.isVisible == true
    }

    override fun observePackageVisibility(packageName: String, expectedZoneRect: Rect?): ObservedVisibility {
        val snapshots = queryTaskSnapshots()
        if (snapshots.isEmpty()) return ObservedVisibility.UNKNOWN
        val tid = resolveTaskId(snapshots, packageName) ?: return ObservedVisibility.HIDDEN
        val snap = snapshots.firstOrNull { it.taskId == tid } ?: return ObservedVisibility.HIDDEN
        if (snap.isVisible == false) return ObservedVisibility.HIDDEN
        if (expectedZoneRect != null) {
            val bounds = snap.bounds ?: return ObservedVisibility.UNKNOWN
            if (!Rect.intersects(bounds, expectedZoneRect)) return ObservedVisibility.HIDDEN
            if (snap.windowingMode != WINDOWING_MODE_FREEFORM) return ObservedVisibility.UNKNOWN
        }
        return if (snap.isVisible == true) ObservedVisibility.VISIBLE else ObservedVisibility.UNKNOWN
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
        val boundsMatch = observed == requested
        val modeMatch = observedMode == WINDOWING_MODE_FREEFORM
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
