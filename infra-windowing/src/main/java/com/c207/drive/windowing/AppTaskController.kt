package com.c207.drive.windowing

import android.content.Context
import android.graphics.Rect
import com.c207.drive.shell.v3.ObservedVisibility

enum class PlacementPhase {
    PENDING,
    VERIFIED,
    DEGRADED,
    FAILED,
    BLOCKED
}

data class TaskPlacementResult(
    val zoneId: String,
    val packageName: String,
    val taskId: Int?,
    val requested: Rect,
    val observed: Rect?,
    val observedWindowingMode: Int?,
    val success: Boolean,
    val error: String? = null,
    val phase: PlacementPhase = if (success && observed != null) PlacementPhase.VERIFIED else if (success) PlacementPhase.PENDING else PlacementPhase.FAILED
)

data class TaskSnapshot(
    val taskId: Int,
    val basePackage: String?,
    val topPackage: String?,
    val bounds: Rect?,
    val windowingMode: Int?,
    val isVisible: Boolean? = null
)

