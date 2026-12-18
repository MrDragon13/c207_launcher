package com.c207.drive.shell.v3

import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles

enum class ShellPanel {
    NONE,
    APPLICATIONS,
    SCENE_PICKER,
    VEHICLE_CENTER,
    QUICK_CONTROLS,
    SETTINGS,
    SCENE_EDITOR,
    DIAGNOSTICS,
    ZONE_ACTIONS,
    APP_TARGET_PICKER
}

enum class ObservedVisibility {
    VISIBLE,
    HIDDEN,
    UNKNOWN
}

enum class TransactionPhase {
    IDLE,
    PREPARING,
    APPLYING,
    VERIFYING,
    COMMITTED,
    DEGRADED,
    FAILED;

    val inProgress: Boolean
        get() = this == PREPARING || this == APPLYING || this == VERIFYING
}

enum class MotionMode {
    FULL,
    REDUCED,
    OFF
}

data class VerifiedVehicleAlert(
    val id: String,
    val title: String,
    val subtitle: String,
    val critical: Boolean = false
)

data class ShellStateV3(
    val selectedSceneId: String = BuiltInProfiles.ID_CITY_70_30,
    val appliedSceneId: String = BuiltInProfiles.ID_CITY_70_30,
    val lastSplitSceneId: String = BuiltInProfiles.ID_CITY_70_30,
    val activeZoneId: String = "nav",
    val maximizedZoneId: String? = null,
    val activePanel: ShellPanel = ShellPanel.NONE,
    val sceneEditorParent: ShellPanel = ShellPanel.SCENE_PICKER,
    val zoneActionsTargetId: String? = null,
    val pendingTargetPackage: String? = null,
    val appTargetFromCatalog: Boolean = false,
    val oemCameraActive: Boolean = false,
    val cameraLaunchPending: Boolean = false,
    val comandDisplayActive: Boolean = false,
    val comandLaunchPending: Boolean = false,
    val accSleeping: Boolean = false,
    val displayAwake: Boolean = true,
    val systemCallActive: Boolean = false,
    val verifiedVehicleAlert: VerifiedVehicleAlert? = null,
    val volumeAdjusting: Boolean = false,
    val transactionPhase: TransactionPhase = TransactionPhase.IDLE,
    val transactionDetail: String? = null,
    val sceneRetry: CockpitCommand? = null,
    val transactionGeneration: Long = 0L,
    val returningToMusic: Boolean = false,
    val musicZoneVisibility: ObservedVisibility = ObservedVisibility.UNKNOWN,
    val playingYandexMusic: Boolean = false,
    val mediaTitle: String = "",
    val mediaArtist: String = "",
    val activeNavPackage: String = "ru.yandex.yandexnavi",
    val activeMediaPackage: String = "ru.yandex.music",
    val motionMode: MotionMode = MotionMode.FULL,
    val lastFocusId: String? = null,
    val layoutSnapshot: DisplayLayoutSnapshot = DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE
) {
    val displaySuspended: Boolean
        get() = oemCameraActive || cameraLaunchPending || comandDisplayActive || comandLaunchPending ||
            accSleeping || !displayAwake

    val windowChangesSuspended: Boolean
        get() = displaySuspended || systemCallActive

    val isUserPanelOpen: Boolean
        get() = activePanel != ShellPanel.NONE

    val isSceneTransitionActive: Boolean
        get() = transactionPhase.inProgress
}

data class ScenePresentation(
    val musicVisibility: ObservedVisibility,
    val navPackage: String,
    val mediaPackage: String,
    val focusedZoneId: String,
    val maximizedZoneId: String? = null
)

sealed interface ShellEvent {
    data class OpenPanel(
        val panel: ShellPanel,
        val zoneTargetId: String? = null,
        val pendingPackage: String? = null
    ) : ShellEvent
    data object ClosePanels : ShellEvent
    data class FocusZone(val zoneId: String) : ShellEvent
    data class SelectScene(val sceneId: String, val returningToMusic: Boolean = false) : ShellEvent
    data class TransactionUpdated(
        val generation: Long,
        val phase: TransactionPhase,
        val appliedSceneId: String? = null,
        val detail: String? = null,
        val presentation: ScenePresentation? = null,
        val retry: CockpitCommand? = null
    ) : ShellEvent
    data class OemCameraChanged(val active: Boolean) : ShellEvent
    data class CameraLaunchChanged(val pending: Boolean) : ShellEvent
    data class ComandLaunchChanged(val pending: Boolean) : ShellEvent
    data class ComandDisplayChanged(val active: Boolean) : ShellEvent
    data class AccSleepChanged(val sleeping: Boolean) : ShellEvent
    data class DisplayAwakeChanged(val awake: Boolean) : ShellEvent
    data class SystemCallChanged(val active: Boolean) : ShellEvent
    data class VehicleAlertChanged(val alert: VerifiedVehicleAlert?) : ShellEvent
    data class VolumeAdjustingChanged(val active: Boolean) : ShellEvent
    data class MusicVisibilityObserved(val visibility: ObservedVisibility) : ShellEvent
    data class MediaPlaybackChanged(
        val playing: Boolean,
        val title: String,
        val artist: String
    ) : ShellEvent
    data class LayoutSnapshotChanged(val snapshot: DisplayLayoutSnapshot) : ShellEvent
    data class NavPackageChanged(val packageName: String) : ShellEvent
    data class MediaPackageChanged(val packageName: String) : ShellEvent
    data class MotionModeChanged(val mode: MotionMode) : ShellEvent
    data class LastFocusRecorded(val focusId: String?) : ShellEvent
}

object ShellReducer {
    fun reduce(state: ShellStateV3, event: ShellEvent): ShellStateV3 = when (event) {
        is ShellEvent.OpenPanel -> {
            if (state.windowChangesSuspended && event.panel != ShellPanel.NONE) {
                state
            } else {
                val nextPanel = if (
                    state.activePanel == event.panel &&
                    event.panel != ShellPanel.NONE &&
                    event.panel != ShellPanel.ZONE_ACTIONS &&
                    event.panel != ShellPanel.APP_TARGET_PICKER
                ) {
                    ShellPanel.NONE
                } else {
                    event.panel
                }
                state.copy(
                    activePanel = nextPanel,
                    sceneEditorParent = if (nextPanel == ShellPanel.SCENE_EDITOR && state.activePanel == ShellPanel.SETTINGS) {
                        ShellPanel.SETTINGS
                    } else {
                        ShellPanel.SCENE_PICKER
                    },
                    zoneActionsTargetId = event.zoneTargetId.takeIf {
                        nextPanel == ShellPanel.ZONE_ACTIONS || nextPanel == ShellPanel.APPLICATIONS
                    },
                    pendingTargetPackage = if (nextPanel == ShellPanel.APP_TARGET_PICKER) event.pendingPackage else null,
                    appTargetFromCatalog = nextPanel == ShellPanel.APP_TARGET_PICKER &&
                        (state.activePanel == ShellPanel.APPLICATIONS || state.appTargetFromCatalog)
                )
            }
        }
        ShellEvent.ClosePanels -> state.copy(
            activePanel = ShellPanel.NONE,
            zoneActionsTargetId = null,
            pendingTargetPackage = null,
            appTargetFromCatalog = false
        )
        is ShellEvent.FocusZone -> state.copy(activeZoneId = event.zoneId)
        is ShellEvent.SelectScene -> {
            if (state.windowChangesSuspended) state
            else state.copy(
                selectedSceneId = event.sceneId,
                activePanel = ShellPanel.NONE,
                zoneActionsTargetId = null,
                transactionGeneration = state.transactionGeneration + 1L,
                transactionPhase = TransactionPhase.PREPARING,
                returningToMusic = event.returningToMusic,
                transactionDetail = null,
                sceneRetry = null
            )
        }
        is ShellEvent.TransactionUpdated -> {
            if (event.generation != state.transactionGeneration || !state.isSceneTransitionActive) {
                state
            } else {
                val confirmedSceneId = event.appliedSceneId.takeIf { event.phase == TransactionPhase.COMMITTED }
                val presentation = event.presentation.takeIf { event.phase == TransactionPhase.COMMITTED }
                state.copy(
                    transactionPhase = event.phase,
                    returningToMusic = state.returningToMusic && event.phase.inProgress,
                    musicZoneVisibility = presentation?.musicVisibility ?: state.musicZoneVisibility,
                    activeNavPackage = presentation?.navPackage ?: state.activeNavPackage,
                    activeMediaPackage = presentation?.mediaPackage ?: state.activeMediaPackage,
                    activeZoneId = presentation?.focusedZoneId ?: state.activeZoneId,
                    maximizedZoneId = if (event.phase == TransactionPhase.COMMITTED) presentation?.maximizedZoneId
                        else state.maximizedZoneId,
                    appliedSceneId = confirmedSceneId ?: state.appliedSceneId,
                    lastSplitSceneId = confirmedSceneId?.takeIf(BuiltInProfiles::isSplitScene) ?: state.lastSplitSceneId,
                    transactionDetail = event.detail,
                    sceneRetry = when (event.phase) {
                        TransactionPhase.DEGRADED -> event.retry ?: CockpitCommand.SwitchScene(state.selectedSceneId)
                        TransactionPhase.FAILED -> event.retry
                        else -> null
                    }
                )
            }
        }
        is ShellEvent.OemCameraChanged -> state.copy(
            oemCameraActive = event.active,
            cameraLaunchPending = state.cameraLaunchPending && !event.active
        ).withPriority(event.active, "oem_camera")
        is ShellEvent.CameraLaunchChanged -> state.copy(cameraLaunchPending = event.pending)
            .withPriority(event.pending, "camera_launch")
        is ShellEvent.ComandLaunchChanged -> state.copy(comandLaunchPending = event.pending)
            .withPriority(event.pending, "comand_launch")
        is ShellEvent.ComandDisplayChanged -> state.copy(
            comandDisplayActive = event.active,
            comandLaunchPending = state.comandLaunchPending && !event.active
        ).withPriority(event.active, "comand_display")
        is ShellEvent.AccSleepChanged -> state.copy(accSleeping = event.sleeping)
            .withPriority(event.sleeping, "acc_sleep")
        is ShellEvent.DisplayAwakeChanged -> state.copy(displayAwake = event.awake)
            .withPriority(!event.awake, "display_asleep")
        is ShellEvent.SystemCallChanged -> state.copy(systemCallActive = event.active)
            .withPriority(event.active, "system_call")
        is ShellEvent.VehicleAlertChanged -> state.copy(verifiedVehicleAlert = event.alert)
        is ShellEvent.VolumeAdjustingChanged -> state.copy(volumeAdjusting = event.active)
        is ShellEvent.MusicVisibilityObserved -> state.copy(musicZoneVisibility = event.visibility)
        is ShellEvent.MediaPlaybackChanged -> state.copy(
            playingYandexMusic = event.playing,
            mediaTitle = event.title,
            mediaArtist = event.artist
        )
        is ShellEvent.LayoutSnapshotChanged -> state.copy(layoutSnapshot = event.snapshot)
        is ShellEvent.NavPackageChanged -> state.copy(activeNavPackage = event.packageName)
        is ShellEvent.MediaPackageChanged -> state.copy(activeMediaPackage = event.packageName)
        is ShellEvent.MotionModeChanged -> state.copy(motionMode = event.mode)
        is ShellEvent.LastFocusRecorded -> state.copy(lastFocusId = event.focusId)
    }

    private fun ShellStateV3.withPriority(active: Boolean, detail: String): ShellStateV3 =
        if (!active) this else copy(
            activePanel = ShellPanel.NONE,
            zoneActionsTargetId = null,
            pendingTargetPackage = null,
            appTargetFromCatalog = false,
            selectedSceneId = appliedSceneId,
            returningToMusic = false,
            transactionPhase = if (isSceneTransitionActive) TransactionPhase.FAILED else transactionPhase,
            transactionDetail = if (isSceneTransitionActive) detail else transactionDetail
        )

    /**
     * Handles Back consistently across L2 -> L1 -> Maximized -> Cockpit.
     * Returns Pair(newState, consumed).
     */
    fun onBackPressed(state: ShellStateV3): Pair<ShellStateV3, Boolean> {
        if (state.windowChangesSuspended) {
            return state to false
        }
        return when (state.activePanel) {
            ShellPanel.SCENE_EDITOR -> state.copy(activePanel = state.sceneEditorParent) to true
            ShellPanel.DIAGNOSTICS -> state.copy(activePanel = ShellPanel.SETTINGS) to true
            ShellPanel.SETTINGS -> state.copy(activePanel = ShellPanel.QUICK_CONTROLS) to true
            ShellPanel.ZONE_ACTIONS -> state.copy(
                activePanel = ShellPanel.SCENE_PICKER,
                zoneActionsTargetId = null
            ) to true
            ShellPanel.APP_TARGET_PICKER -> state.copy(
                activePanel = if (state.appTargetFromCatalog) ShellPanel.APPLICATIONS else ShellPanel.NONE,
                pendingTargetPackage = null,
                appTargetFromCatalog = false
            ) to true
            ShellPanel.APPLICATIONS -> state.copy(
                activePanel = if (state.zoneActionsTargetId != null) ShellPanel.ZONE_ACTIONS else ShellPanel.NONE,
                pendingTargetPackage = null
            ) to true
            ShellPanel.SCENE_PICKER,
            ShellPanel.VEHICLE_CENTER,
            ShellPanel.QUICK_CONTROLS -> state.copy(
                activePanel = ShellPanel.NONE,
                zoneActionsTargetId = null,
                pendingTargetPackage = null
            ) to true
            ShellPanel.NONE -> state to false
        }
    }
}
