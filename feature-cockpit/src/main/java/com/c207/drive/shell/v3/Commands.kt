package com.c207.drive.shell.v3

import com.c207.drive.core.model.SceneContent

/**
 * Explicit launch/placement destination for an application.
 * Never inferred implicitly from separate click handlers.
 */
sealed interface Destination {
    data class Zone(val zoneId: String) : Destination
    data object Fullscreen : Destination
    data object AskUser : Destination
}

/**
 * Single typed command vocabulary for C207 Drive v3.
 * All UI controls, dock anchors, COMAND keys, and quick actions route through CommandRouter.
 */
sealed interface CockpitCommand {
    data object ReturnToCockpit : CockpitCommand
    data object ClosePanels : CockpitCommand
    data object OpenApplications : CockpitCommand
    data object ChooseZoneApp : CockpitCommand
    data object OpenScenePicker : CockpitCommand
    data object OpenSceneEditor : CockpitCommand
    data class OpenApp(
        val packageName: String,
        val destination: Destination,
        val temporary: Boolean = false
    ) : CockpitCommand
    data class FocusZone(val zoneId: String) : CockpitCommand
    data class MaximizeZone(val zoneId: String) : CockpitCommand
    data class RestoreZone(val zoneId: String) : CockpitCommand
    data class SwapZones(val firstZoneId: String, val secondZoneId: String) : CockpitCommand
    data class SwitchScene(val sceneId: String, val draft: SceneDraft? = null) : CockpitCommand
    data class AssignZoneApp(val zoneId: String, val packageName: String) : CockpitCommand
    data class OpenZoneActions(val zoneId: String) : CockpitCommand
    data object OpenVehicleCenter : CockpitCommand
    data object OpenQuickControls : CockpitCommand
    data object OpenSettings : CockpitCommand
    data object OpenDiagnostics : CockpitCommand
    data object OpenOemCamera : CockpitCommand
    data object OpenOemComand : CockpitCommand
    data object MediaPlayPause : CockpitCommand
    data object MediaNext : CockpitCommand
    data object MediaPrev : CockpitCommand
    data object ReturnToMusic : CockpitCommand
    data object ToggleTheme : CockpitCommand
    data object ScreenOff : CockpitCommand
    data object ToggleStatusBar : CockpitCommand
    data class SetMotionMode(val mode: MotionMode) : CockpitCommand
}

data class SceneDraft(val primaryPercent: Int, val content: SceneContent)

enum class CommandProgress {
    REQUESTED,
    VALIDATING,
    EXECUTING,
    VERIFYING,
    COMMITTED,
    DEGRADED,
    FAILED,
    BLOCKED
}

data class CommandResult(
    val traceId: Long,
    val command: CockpitCommand,
    val progress: CommandProgress,
    val detail: String? = null
)
