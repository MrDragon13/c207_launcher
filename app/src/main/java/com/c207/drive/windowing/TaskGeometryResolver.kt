package com.c207.drive.windowing

data class TaskSummary(val taskId: Int, val basePackage: String?, val topPackage: String?)

object TaskGeometryResolver {
    fun findLatestTaskId(tasks: List<TaskSummary>, packageName: String): Int? {
        return tasks.firstOrNull {
            it.basePackage == packageName || it.topPackage == packageName
        }?.taskId
    }
}
