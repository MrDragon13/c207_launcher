package com.c207.drive

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper

interface NavigationHost {
    fun launchAppInZone(context: Context, packageName: String, activityName: String?, bounds: Rect): Boolean
    fun resizeActiveTask(bounds: Rect): Boolean
    fun toggleFullscreen(context: Context, fullBounds: Rect, zoneBounds: Rect): Boolean
    fun ensureZoneGeometry(zoneBounds: Rect)
    fun currentPackage(): String?
    fun isFullscreen(): Boolean
    fun release()
}

class FreeformNavigationHost : NavigationHost {
    companion object {
        private const val WINDOWING_MODE_FREEFORM = 5
        private const val RESIZE_MODE_FORCED = 1
    }

    private val handler = Handler(Looper.getMainLooper())
    private var activePackage: String? = null
    private var activeTaskId: Int? = null
    private var fullscreenMode = false

    override fun launchAppInZone(
        context: Context,
        packageName: String,
        activityName: String?,
        bounds: Rect
    ): Boolean {
        val intent = if (!activityName.isNullOrBlank()) {
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setClassName(packageName, activityName)
            }
        } else {
            context.packageManager.getLaunchIntentForPackage(packageName)
                ?: return false
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val options = ActivityOptions.makeBasic().apply {
            launchBounds = bounds
        }
        setLaunchWindowingModeSafe(options, WINDOWING_MODE_FREEFORM)

        return try {
            context.startActivity(intent, options.toBundle())
            activePackage = packageName
            fullscreenMode = false
            scheduleResizeRetries(packageName, bounds)
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun resizeActiveTask(bounds: Rect): Boolean {
        val pkg = activePackage ?: return false
        val tid = resolveTaskId(pkg) ?: activeTaskId ?: return false
        activeTaskId = tid
        return applyFreeformBounds(tid, bounds)
    }

    override fun toggleFullscreen(context: Context, fullBounds: Rect, zoneBounds: Rect): Boolean {
        val pkg = activePackage ?: return false
        val target = if (fullscreenMode) zoneBounds else fullBounds
        val ok = resizeActiveTask(target)
        if (ok) fullscreenMode = !fullscreenMode
        return ok
    }

    override fun ensureZoneGeometry(zoneBounds: Rect) {
        if (!fullscreenMode) {
            resizeActiveTask(zoneBounds)
        }
    }

    override fun currentPackage(): String? = activePackage

    override fun isFullscreen(): Boolean = fullscreenMode

    override fun release() {
        handler.removeCallbacksAndMessages(null)
    }

    private fun scheduleResizeRetries(packageName: String, bounds: Rect) {
        handler.removeCallbacksAndMessages(null)
        for (delay in longArrayOf(120L, 350L, 750L)) {
            handler.postDelayed({
                val tid = resolveTaskId(packageName)
                if (tid != null) {
                    activeTaskId = tid
                    applyFreeformBounds(tid, bounds)
                }
            }, delay)
        }
    }

    private fun setLaunchWindowingModeSafe(options: ActivityOptions, mode: Int) {
        runCatching {
            val m = ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
            m.invoke(options, mode)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun resolveTaskId(packageName: String): Int? {
        return runCatching {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val getService = atmClass.getMethod("getService")
            val service = getService.invoke(null) ?: return null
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
            }.getOrNull() ?: return null
            val summaries = rawTasks.mapNotNull { info ->
                if (info == null) return@mapNotNull null
                val tid = info.javaClass.getField("taskId").getInt(info)
                val base = runCatching {
                    val c = info.javaClass.getField("baseActivity").get(info) as? android.content.ComponentName
                    c?.packageName
                }.getOrNull()
                val top = runCatching {
                    val c = info.javaClass.getField("topActivity").get(info) as? android.content.ComponentName
                    c?.packageName
                }.getOrNull()
                TaskSummary(tid, base, top)
            }
            TaskGeometryResolver.findLatestTaskId(summaries, packageName)
        }.getOrNull()
    }

    private fun applyFreeformBounds(taskId: Int, bounds: Rect): Boolean {
        return runCatching {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val service = atmClass.getMethod("getService").invoke(null) ?: return false
            runCatching {
                val setMode = service.javaClass.getMethod(
                    "setTaskWindowingMode",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType
                )
                setMode.invoke(service, taskId, WINDOWING_MODE_FREEFORM, false)
            }
            val resize = service.javaClass.getMethod(
                "resizeTask",
                Int::class.javaPrimitiveType,
                Rect::class.java,
                Int::class.javaPrimitiveType
            )
            resize.invoke(service, taskId, bounds, RESIZE_MODE_FORCED)
            true
        }.getOrDefault(false)
    }
}

class TaskViewNavigationHost : NavigationHost {
    override fun launchAppInZone(context: Context, packageName: String, activityName: String?, bounds: Rect): Boolean = false
    override fun resizeActiveTask(bounds: Rect): Boolean = false
    override fun toggleFullscreen(context: Context, fullBounds: Rect, zoneBounds: Rect): Boolean = false
    override fun ensureZoneGeometry(zoneBounds: Rect) = Unit
    override fun currentPackage(): String? = null
    override fun isFullscreen(): Boolean = false
    override fun release() = Unit
}

class VirtualDisplayNavigationHost : NavigationHost {
    override fun launchAppInZone(context: Context, packageName: String, activityName: String?, bounds: Rect): Boolean = false
    override fun resizeActiveTask(bounds: Rect): Boolean = false
    override fun toggleFullscreen(context: Context, fullBounds: Rect, zoneBounds: Rect): Boolean = false
    override fun ensureZoneGeometry(zoneBounds: Rect) = Unit
    override fun currentPackage(): String? = null
    override fun isFullscreen(): Boolean = false
    override fun release() = Unit
}
