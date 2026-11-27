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
    FAILED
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
    val activeZoneId: String = "nav",
    val maximizedZoneId: String? = null,
    val activePanel: ShellPanel = ShellPanel.NONE,
    val zoneActionsTargetId: String? = null,
    val pendingTargetPackage: String? = null,
    val oemCameraActive: Boolean = false,
    val systemCallActive: Boolean = false,
    val verifiedVehicleAlert: VerifiedVehicleAlert? = null,
    val volumeAdjusting: Boolean = false,
    val transactionPhase: TransactionPhase = TransactionPhase.IDLE,
    val transactionDetail: String? = null,
    val transactionGeneration: Long = 0L,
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
    val isUserPanelOpen: Boolean
        get() = activePanel != ShellPanel.NONE

    val isSceneTransitionActive: Boolean
        get() = transactionPhase == TransactionPhase.PREPARING ||
            transactionPhase == TransactionPhase.APPLYING ||
            transactionPhase == TransactionPhase.VERIFYING
}

sealed interface ShellEvent {
    data class OpenPanel(
        val panel: ShellPanel,
        val zoneTargetId: String? = null,
        val pendingPackage: String? = null
    ) : ShellEvent
    data object ClosePanels : ShellEvent
    data class FocusZone(val zoneId: String) : ShellEvent
    data class MaximizeZone(val zoneId: String) : ShellEvent
    data object RestoreMaximizedZone : ShellEvent
    data class SelectScene(val sceneId: String) : ShellEvent
    data class TransactionUpdated(
        val generation: Long,
        val phase: TransactionPhase,
        val appliedSceneId: String? = null,
        val detail: String? = null
    ) : ShellEvent
    data class OemCameraChanged(val active: Boolean) : ShellEvent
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
            if (state.oemCameraActive && event.panel != ShellPanel.NONE) {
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
                    zoneActionsTargetId = if (nextPanel == ShellPanel.ZONE_ACTIONS) event.zoneTargetId else null,
                    pendingTargetPackage = if (nextPanel == ShellPanel.APP_TARGET_PICKER) event.pendingPackage else null
                )
            }
        }
        ShellEvent.ClosePanels -> state.copy(
            activePanel = ShellPanel.NONE,
            zoneActionsTargetId = null,
            pendingTargetPackage = null
        )
        is ShellEvent.FocusZone -> state.copy(activeZoneId = event.zoneId)
        is ShellEvent.MaximizeZone -> {
            if (state.oemCameraActive) state
            else state.copy(
                maximizedZoneId = event.zoneId,
                activeZoneId = event.zoneId,
                activePanel = ShellPanel.NONE
            )
        }
        ShellEvent.RestoreMaximizedZone -> state.copy(maximizedZoneId = null)
        is ShellEvent.SelectScene -> {
            if (state.oemCameraActive) state
            else state.copy(
                selectedSceneId = event.sceneId,
                maximizedZoneId = null,
                activePanel = ShellPanel.NONE,
                transactionGeneration = state.transactionGeneration + 1L,
                transactionPhase = TransactionPhase.PREPARING,
                transactionDetail = null
            )
        }
        is ShellEvent.TransactionUpdated -> {
            if (event.generation < state.transactionGeneration) {
                // Stale callback rejected
                state
            } else {
                state.copy(
                    transactionPhase = event.phase,
                    appliedSceneId = event.appliedSceneId ?: state.appliedSceneId,
                    transactionDetail = event.detail
                )
            }
        }
        is ShellEvent.OemCameraChanged -> {
            if (event.active) {
                state.copy(
                    oemCameraActive = true,
                    activePanel = ShellPanel.NONE
                )
            } else {
                state.copy(oemCameraActive = false)
            }
        }
        is ShellEvent.SystemCallChanged -> state.copy(systemCallActive = event.active)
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

    /**
     * Handles Back consistently across L2 -> L1 -> Maximized -> Cockpit.
     * Returns Pair(newState, consumed).
     */
    fun onBackPressed(state: ShellStateV3): Pair<ShellStateV3, Boolean> {
        if (state.oemCameraActive) {
            return state to false
        }
        return when (state.activePanel) {
            ShellPanel.SCENE_EDITOR -> state.copy(activePanel = ShellPanel.SCENE_PICKER) to true
            ShellPanel.DIAGNOSTICS -> state.copy(activePanel = ShellPanel.SETTINGS) to true
            ShellPanel.SETTINGS -> state.copy(activePanel = ShellPanel.QUICK_CONTROLS) to true
            ShellPanel.ZONE_ACTIONS,
            ShellPanel.APP_TARGET_PICKER,
            ShellPanel.APPLICATIONS,
            ShellPanel.SCENE_PICKER,
            ShellPanel.VEHICLE_CENTER,
            ShellPanel.QUICK_CONTROLS -> state.copy(
                activePanel = ShellPanel.NONE,
                zoneActionsTargetId = null,
                pendingTargetPackage = null
            ) to true
            ShellPanel.NONE -> {
                if (state.maximizedZoneId != null) {
                    state.copy(maximizedZoneId = null) to true
                } else {
                    state to false
                }
            }
        }
    }
}
