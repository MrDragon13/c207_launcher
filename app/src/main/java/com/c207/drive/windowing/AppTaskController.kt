package com.c207.drive.windowing

import android.content.Context
import android.graphics.Rect

data class TaskPlacementResult(
    val zoneId: String,
    val packageName: String,
    val taskId: Int?,
    val requested: Rect,
    val observed: Rect?,
    val observedWindowingMode: Int?,
    val success: Boolean,
    val error: String? = null
)

data class TaskSnapshot(
    val taskId: Int,
    val basePackage: String?,
    val topPackage: String?,
    val bounds: Rect?,
    val windowingMode: Int?
)

interface AppTaskController {
    fun placeAppInZone(
        context: Context,
        zoneId: String,
        packageName: String,
        activityName: String?,
        bounds: Rect,
        onResult: ((TaskPlacementResult) -> Unit)? = null
    ): TaskPlacementResult

    fun resizeZone(zoneId: String, bounds: Rect): TaskPlacementResult
    fun reconcileZones(
        context: Context,
        zoneApps: List<Pair<String, com.c207.drive.core.model.ContentSpec.AndroidApp>>,
        zoneRects: Map<String, Rect>,
        onResult: ((List<TaskPlacementResult>) -> Unit)? = null
    ): List<TaskPlacementResult>
    fun toggleFullscreen(zoneId: String, fullBounds: Rect, zoneBounds: Rect): TaskPlacementResult
    fun ensureZoneGeometry(zoneId: String, zoneBounds: Rect): TaskPlacementResult?
    fun setOemPriorityActive(active: Boolean)
    fun isOemPriorityActive(): Boolean
    fun activePackageForZone(zoneId: String): String?
    fun isFullscreen(zoneId: String): Boolean
    fun lastPlacementResult(): TaskPlacementResult?
    fun queryTaskSnapshots(): List<TaskSnapshot>
    fun release()
}
