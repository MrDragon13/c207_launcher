package com.c207.drive.ui.controllers

import android.content.res.Resources
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.c207.drive.R
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.infra.concurrency.UiScheduler
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.theme.CockpitTheme
import com.c207.drive.shell.v3.CockpitCommand
import com.c207.drive.shell.v3.CockpitStore
import com.c207.drive.shell.v3.CommandProgress
import com.c207.drive.shell.v3.ContextSlotKind
import com.c207.drive.shell.v3.ContextSlotState
import com.c207.drive.shell.v3.MotionChoreographer
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.shell.v3.ShellEvent
import com.c207.drive.shell.v3.ShellOverlayWindowHost
import com.c207.drive.shell.v3.ShellPanel
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.ui.panels.DockSelectionIndicator

internal data class ShellViews(
    val dockFocusRoot: ViewGroup,
    val overlayScrim: View,
    val startMenuPanel: View,
    val scenePickerPanel: View,
    val zoneActionsPanel: View,
    val vehicleCenterPanel: View,
    val quickControlsPanel: View,
    val settingsV3Panel: View,
    val diagnosticsPanel: View,
    val workspaceStudioPanel: View,
    val appTargetPickerPanel: View,
    val catalogFloatingControls: View,
    val btnPanelFloatingClose: ImageButton,
    val dockApps: View,
    val dockScene: View,
    val dockVehicle: View,
    val dockQuickControls: View,
    val dockStatusCapsule: View,
    val dockIdleClockBar: View,
    val dockMediaPill: View,
    val dockMediaBackdrop: View,
    val dockMediaActions: View,
    val ivDockCover: ImageView,
    val tvDockTrack: TextView,
    val tvDockArtist: TextView,
    val tvContextTitle: TextView,
    val tvContextSubtitle: TextView,
    val btnDockPlayPause: ImageButton,
)

internal class CockpitShellHooks(
    var isCockpitStarted: () -> Boolean = { false },
    var isWaitingForDisplayReturn: () -> Boolean = { false },
    var isNightDriveVisible: () -> Boolean = { false },
    var isBoardJournalVisible: () -> Boolean = { false },
    var hideBoardJournal: () -> Unit = {},
    var boardJournalRoot: () -> ViewGroup? = { null },
    var dismissStudioAppsPopup: () -> Unit = {},
    var hideVeilImmediate: () -> Unit = {},
    var renderSceneRecoveryActions: (ShellStateV3) -> Unit = {},
    var renderSceneZoneLinks: () -> Unit = {},
    var renderZoneActions: (ShellStateV3) -> Unit = {},
    var renderScenePicker: (String) -> Unit = {},
    var editStudioScene: (String) -> Unit = {},
    var renderVehicleHud: () -> Unit = {},
    var refreshQuickBrightness: () -> Unit = {},
    var updateDiagnosticsView: () -> Unit = {},
    var renderDiagnosticEvents: () -> Unit = {},
    var setDiagnosticsToggleText: () -> Unit = {},
    var setMonitoringEnabled: (Boolean) -> Unit = {},
    var renderAppTargetPicker: (ShellStateV3) -> Unit = {},
    var hideCatalogKeyboard: () -> Unit = {},
    var catalogOnPanelOpened: (ShellPanel, ShellStateV3) -> Unit = { _, _ -> },
    var syncZoneFrames: () -> Unit = {},
    var settings: () -> DriveSettings = { error("hooks not configured") },
    var decorView: () -> View = { error("hooks not configured") },
    var resources: () -> Resources = { error("hooks not configured") },
    var selectedSettingsTab: () -> View? = { null },
    var scenePickerButton: (String) -> View? = { null },
    var isHandlingPanelBackKey: () -> Boolean = { false },
    var pendingSceneAfterPanel: () -> Runnable? = { null },
    var removePendingSceneAfterPanel: (Runnable) -> Unit = {},
    var postOnAnimation: (() -> Unit) -> Unit = { it() },
    var markPanelBackKeyHandling: (Boolean) -> Unit = {},
    var focusMainDisplayTask: () -> Boolean = { false },
    var expectedSceneWindowsForGesture: () -> Map<String, Pair<String, android.graphics.Rect>> = { emptyMap() },
    var visibleZoneIds: (Map<String, Pair<String, android.graphics.Rect>>) -> Set<String> = { emptySet() },
)

internal data class NavigationGestureReturn(
    val sceneId: String,
    val previousMaximized: String?,
    val visibleZones: Set<String>,
    val focusZoneId: String
)

internal class CockpitShellController(
    private val store: CockpitStore,
    private val overlayHost: ShellOverlayWindowHost,
    private val dispatch: (CockpitCommand) -> Unit,
) : LifecycleBound {

    private lateinit var motion: MotionChoreographer
    private lateinit var uiScheduler: UiScheduler
    val hooks = CockpitShellHooks()
    private var dispatchResultFn: (CockpitCommand) -> com.c207.drive.shell.v3.CommandResult = {
        dispatch(it)
        com.c207.drive.shell.v3.CommandResult(0L, it, CommandProgress.COMMITTED)
    }

    fun configure(
        motion: MotionChoreographer,
        uiScheduler: UiScheduler,
        dispatchResultFn: (CockpitCommand) -> com.c207.drive.shell.v3.CommandResult,
    ) {
        this.motion = motion
        this.uiScheduler = uiScheduler
        this.dispatchResultFn = dispatchResultFn
    }

    private lateinit var views: ShellViews
    private var dockSelectionIndicator: DockSelectionIndicator? = null

    var panelOpener: View? = null
    var panelDefaultFocus: View? = null
    var renderedPanel: ShellPanel = ShellPanel.NONE
    var renderedTransitionActive: Boolean = false
    var renderedContextSurface: View? = null
    var pendingSceneStatus: Runnable? = null
    var dockMediaTextKey: Pair<String, String>? = null
    val panelFocusHistory = mutableMapOf<ShellPanel, View>()

    var navigationGestureReturn: NavigationGestureReturn? = null
    var navigationGestureRestoring: Boolean = false
    var navigationGestureEntering: Boolean = false
    var pendingGestureClearGeneration: Long? = null

    fun bind(views: ShellViews, dockSelectionIndicator: DockSelectionIndicator) {
        this.views = views
        this.dockSelectionIndicator = dockSelectionIndicator
    }

    fun bind(views: ShellViews) {
        this.views = views
    }

    fun openPanelFromDock(anchor: View, command: CockpitCommand) {
        if (store.state.windowChangesSuspended || hooks.isWaitingForDisplayReturn()) return
        panelOpener = anchor
        store.dispatch(ShellEvent.LastFocusRecorded(hooks.resources().getResourceEntryName(anchor.id)))
        dispatch(command)
    }

    fun openNestedPanel(opener: View, command: CockpitCommand) {
        panelFocusHistory[store.state.activePanel] = opener
        dispatch(command)
    }

    fun handleNavigationGesture(towardsMap: Boolean) {
        val state = store.state
        if (state.windowChangesSuspended || hooks.isWaitingForDisplayReturn() || state.isSceneTransitionActive) return
        if (towardsMap) {
            if (state.appliedSceneId == BuiltInProfiles.ID_FOCUS_100 || state.maximizedZoneId == "nav") return
            val windows = hooks.expectedSceneWindowsForGesture()
            val visible = hooks.visibleZoneIds(windows)
            navigationGestureReturn = NavigationGestureReturn(
                state.appliedSceneId, state.maximizedZoneId, visible.toSet(), state.activeZoneId
            )
            navigationGestureRestoring = false
            navigationGestureEntering = true
            if (dispatchResultFn(CockpitCommand.MaximizeZone("nav")).progress == CommandProgress.BLOCKED) {
                navigationGestureReturn = null
                navigationGestureEntering = false
            }
        } else {
            val previous = navigationGestureReturn ?: return
            if (state.appliedSceneId != previous.sceneId || state.maximizedZoneId != "nav") {
                navigationGestureReturn = null
                return
            }
            navigationGestureRestoring = true
            val command = previous.previousMaximized?.let { CockpitCommand.MaximizeZone(it) }
                ?: CockpitCommand.RestoreZone("nav")
            if (dispatchResultFn(command).progress == CommandProgress.BLOCKED) navigationGestureRestoring = false
        }
    }

    override fun release() {
        pendingSceneStatus?.let(uiScheduler::remove)
        pendingSceneStatus = null
        overlayHost.release()
    }

    companion object {
        fun shouldRestorePanelAfterBack(panel: ShellPanel, historyNotEmpty: Boolean): Boolean {
            return panel != ShellPanel.NONE && historyNotEmpty
        }
    }
}
