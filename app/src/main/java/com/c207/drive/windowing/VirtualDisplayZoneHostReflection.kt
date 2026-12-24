package com.c207.drive.windowing

internal object VirtualDisplayZoneHostReflection {
    fun resolveTaskApi(
        className: String = "android.app.ActivityTaskManager",
        methodName: String = "getService",
        taskMethod: String = "getTasks",
    ): Pair<Any, java.lang.reflect.Method>? = runCatching {
        val svc = Class.forName(className).getMethod(methodName).invoke(null) ?: return null
        svc to svc.javaClass.getMethod(taskMethod, Integer.TYPE, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE, Integer.TYPE)
    }.getOrNull()
}
