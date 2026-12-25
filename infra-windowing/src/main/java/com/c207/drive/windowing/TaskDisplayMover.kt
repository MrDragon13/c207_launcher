package com.c207.drive.windowing

import android.content.ComponentName
import android.util.Log

interface ReflectionGateway {
    fun taskManagerService(): Any?
}

object PlatformReflectionGateway : ReflectionGateway {
    override fun taskManagerService(): Any? = runCatching {
        Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)
    }.getOrNull()
}

class FakeReflectionGateway(private val service: Any?) : ReflectionGateway {
    override fun taskManagerService(): Any? = service
}

/**
 * Moves existing root tasks between displays through the hidden ActivityTaskManager service.
 * Requires android.uid.system (UID 1000), matching [VirtualDisplayZoneHost].
 */
internal class TaskDisplayMover(
    private val gateway: ReflectionGateway = PlatformReflectionGateway
) {
    /**
     * Simple move by taskId (used by reflection-safety boundary tests).
     * Returns failure when the task manager service is unavailable.
     */
    fun move(taskId: Int, displayId: Int): Result<Boolean> = runCatching {
        val service = gateway.taskManagerService()
            ?: return Result.failure(IllegalStateException("ActivityTaskManager service unavailable"))
        val moveMethod = service.javaClass.getMethod(
            "moveRootTaskToDisplay",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType
        )
        moveMethod.invoke(service, taskId, displayId)
        true
    }

    /**
     * Moves an existing root task for [packageName] to [targetDisplayId]; when [fromDisplayId] is
     * non-null only tasks currently on that display are considered. Removes stale freeform tasks
     * as before. Returns true when a task was moved/removed or no move was needed, false when the
     * platform task API could not be used.
     */
    @Suppress("UNCHECKED_CAST")
    fun moveExistingTaskToDisplay(
        packageName: String,
        targetDisplayId: Int,
        fromDisplayId: Int? = null
    ): Boolean = runCatching {
        val service = gateway.taskManagerService() ?: return@runCatching false
        val getTasks = runCatching {
            service.javaClass.getMethod(
                "getTasks",
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
        }.getOrNull() ?: return@runCatching false
        val rawTasks = getTasks.invoke(service, 40, false, false, -1) as? List<*> ?: return@runCatching false
        val moveMethod = service.javaClass.getMethod(
            "moveRootTaskToDisplay",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType
        )
        for (info in rawTasks) {
            if (info == null) continue
            val basePkg = runCatching {
                (info.javaClass.getField("baseActivity").get(info) as? ComponentName)?.packageName
            }.getOrNull()
            if (basePkg != packageName) continue
            val tid = info.javaClass.getField("taskId").getInt(info)
            val curDisplay = runCatching { info.javaClass.getField("displayId").getInt(info) }.getOrDefault(-1)
            if (fromDisplayId != null && curDisplay != fromDisplayId) continue
            val curMode = runCatching {
                val cfg = info.javaClass.getField("configuration").get(info)
                val wc = cfg?.javaClass?.getField("windowConfiguration")?.get(cfg)
                wc?.javaClass?.getMethod("getWindowingMode")?.invoke(wc) as? Int
            }.getOrNull()
            if (curMode == 5) {
                // Task was previously opened in Freeform mode (e.g. from legacy 0.1 launcher):
                // removing it lets startActivity relaunch it cleanly FULLSCREEN on the VD
                // with zero caption bar.
                Log.d("ZoneHost", "Removing stale freeform task $tid for $packageName before VD launch")
                return@runCatching runCatching {
                    service.javaClass.getMethod("removeTask", Int::class.javaPrimitiveType).invoke(service, tid)
                }.isSuccess
            }
            if (curDisplay != targetDisplayId) {
                return@runCatching runCatching { moveMethod.invoke(service, tid, targetDisplayId) }.isSuccess
            }
            return@runCatching true
        }
        true
    }.getOrDefault(false)

    companion object {
        private val default = TaskDisplayMover()

        @Suppress("UNUSED") // preserves object-style call sites
        fun moveExistingTaskToDisplay(
            packageName: String,
            targetDisplayId: Int,
            fromDisplayId: Int? = null
        ): Boolean = default.moveExistingTaskToDisplay(packageName, targetDisplayId, fromDisplayId)
    }
}