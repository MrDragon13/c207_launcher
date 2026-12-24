package com.c207.drive.ui.controllers

import android.content.res.Resources
import android.view.View
import android.view.ViewConfiguration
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

    fun render(state: ShellStateV3, previous: ShellStateV3?) {
        if (previous == null || overlayStateChanged(previous, state)) syncOverlayViews(state)
    }

    fun handleBack(): Boolean = handleCockpitBack()

    fun handlePanelBackKey(): Boolean {
        hooks.markPanelBackKeyHandling(true)
        try {
            return handleCockpitBack()
        } finally {
            hooks.markPanelBackKeyHandling(false)
        }
    }

    fun onPostResume() {
        if (hooks.isCockpitStarted() && store.state.activePanel == ShellPanel.NONE) {
            focusMainDisplayForShell()
            claimDockKeyboard(panelOpener ?: views.dockVehicle, fromTouch = true)
        }
    }

    fun onDisplayLayoutChanged(layout: DisplayLayoutSnapshot) {
        overlayHost.updateLayout(layout)
    }

    override fun release() {
        pendingSceneStatus?.let(uiScheduler::remove)
        pendingSceneStatus = null
        overlayHost.release()
    }

    fun overlayStateChanged(previous: ShellStateV3, current: ShellStateV3): Boolean =
        previous.activePanel != current.activePanel ||
            previous.zoneActionsTargetId != current.zoneActionsTargetId ||
            previous.sceneRetry != current.sceneRetry ||
            previous.pendingTargetPackage != current.pendingTargetPackage ||
            previous.windowChangesSuspended != current.windowChangesSuspended ||
            previous.isSceneTransitionActive != current.isSceneTransitionActive ||
            previous.maximizedZoneId != current.maximizedZoneId ||
            previous.appliedSceneId != current.appliedSceneId ||
            previous.activeNavPackage != current.activeNavPackage ||
            previous.activeMediaPackage != current.activeMediaPackage

    fun panelView(panel: ShellPanel): ViewGroup? = (when (panel) {
        ShellPanel.APPLICATIONS -> views.startMenuPanel
        ShellPanel.SCENE_PICKER -> views.scenePickerPanel
        ShellPanel.ZONE_ACTIONS -> views.zoneActionsPanel
        ShellPanel.VEHICLE_CENTER -> if (hooks.isBoardJournalVisible()) hooks.boardJournalRoot() ?: views.vehicleCenterPanel else views.vehicleCenterPanel
        ShellPanel.QUICK_CONTROLS -> views.quickControlsPanel
        ShellPanel.SETTINGS -> views.settingsV3Panel
        ShellPanel.DIAGNOSTICS -> views.diagnosticsPanel
        ShellPanel.SCENE_EDITOR -> views.workspaceStudioPanel
        ShellPanel.APP_TARGET_PICKER -> views.appTargetPickerPanel
        else -> null
    }) as? ViewGroup

    fun setPanelEntryFocus(state: ShellStateV3, panel: ViewGroup?) {
        panelDefaultFocus?.isFocusedByDefault = false
        val saved = panelFocusHistory[state.activePanel]?.takeIf { it.isShown && it.isEnabled && it.isFocusable }
        val entry = when (state.activePanel) {
            ShellPanel.APPLICATIONS -> panel?.findViewById<View>(R.id.catalogGrid)?.takeIf { it.isShown }
                ?: panel?.findViewById<View>(R.id.btnAllApps)
            ShellPanel.SCENE_PICKER -> hooks.scenePickerButton(state.appliedSceneId)
            ShellPanel.ZONE_ACTIONS -> panel?.findViewById<View>(R.id.btnZonePresentation)
            ShellPanel.VEHICLE_CENTER -> panel?.findViewById<View>(R.id.btnCloseVehicleCenter)
            ShellPanel.QUICK_CONTROLS -> panel?.findViewById<View>(R.id.btnOpenAllSettings)
            ShellPanel.SETTINGS -> hooks.selectedSettingsTab()
            ShellPanel.DIAGNOSTICS -> panel?.findViewById<View>(R.id.btnCloseDiagnostics)
            ShellPanel.SCENE_EDITOR -> panel?.findViewById<View>(R.id.btnCloseWorkspaceStudio)
            ShellPanel.APP_TARGET_PICKER -> panel?.findViewById<View>(R.id.btnCloseAppTarget)
            else -> null
        }
        panelDefaultFocus = saved ?: entry?.takeIf { it.isShown && it.isEnabled }
            ?: panel?.getFocusables(View.FOCUS_FORWARD)?.firstOrNull()
        panelDefaultFocus?.let {
            if (!it.isInTouchMode) it.requestFocus()
        }
    }

    fun handleCockpitBack(): Boolean {
        val state = store.state
        if (state.windowChangesSuspended || hooks.isWaitingForDisplayReturn()) return false
        if (hooks.isBoardJournalVisible()) {
            hooks.hideBoardJournal()
            return true
        }
        if (state.activePanel == ShellPanel.NONE) return false
        val consumed = store.onBackPressed()
        syncOverlayViews()
        return consumed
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

    fun claimDockKeyboard(anchor: View, fromTouch: Boolean = false): Boolean {
        val state = store.state
        if (!hooks.isCockpitStarted() || state.activePanel != ShellPanel.NONE || state.windowChangesSuspended ||
            state.isSceneTransitionActive || hooks.isWaitingForDisplayReturn() || !overlayHost.setDockKeyFocus(true)
        ) {
            return false
        }
        val focused = if (fromTouch) {
            views.dockFocusRoot.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            val ok = views.dockFocusRoot.requestFocusFromTouch()
            views.dockFocusRoot.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            ok
        } else {
            anchor.requestFocus()
        }
        if (!focused) overlayHost.setDockKeyFocus(false)
        return focused
    }

    fun focusMainDisplayForShell() {
        hooks.focusMainDisplayTask()
    }

    fun returnKeyboardToWorkspace() {
        if (!overlayHost.setDockKeyFocus(false)) return
        val state = store.state
        if (!hooks.isCockpitStarted() || state.activePanel != ShellPanel.NONE || state.windowChangesSuspended ||
            state.isSceneTransitionActive || hooks.isWaitingForDisplayReturn()
        ) return
    }

    fun updateDockContextSlot(slot: ContextSlotState) {
        if (slot.kind != ContextSlotKind.SCENE_TRANSITION) {
            cancelSceneStatus()
            renderDockContextSlot(slot)
            return
        }
        if (renderedContextSurface === views.dockMediaPill) {
            renderDockContextSlot(ContextSlotState(ContextSlotKind.EMPTY))
        }
        if (renderedContextSurface === views.dockStatusCapsule) {
            renderDockContextSlot(slot)
            return
        }
        if (pendingSceneStatus != null) return
        val generation = store.state.transactionGeneration
        val showStatus = Runnable {
            pendingSceneStatus = null
            val state = store.state
            if (hooks.isCockpitStarted() && state.transactionGeneration == generation &&
                store.currentContextSlot().kind == ContextSlotKind.SCENE_TRANSITION
            ) {
                renderDockContextSlot(store.currentContextSlot())
            }
        }
        pendingSceneStatus = showStatus
        uiScheduler.postDelayed(showStatus, 180L)
    }

    fun cancelSceneStatus() {
        pendingSceneStatus?.let(uiScheduler::remove)
        pendingSceneStatus = null
    }

    fun renderDockContextSlot(slot: ContextSlotState, instant: Boolean = false) {
        val showMedia = slot.kind == ContextSlotKind.MEDIA || slot.kind == ContextSlotKind.MEDIA_RETURN
        val showStatus = slot.kind == ContextSlotKind.VERIFIED_VEHICLE_ALERT ||
            slot.kind == ContextSlotKind.SCENE_TRANSITION ||
            slot.kind == ContextSlotKind.SCENE_RECOVERY ||
            slot.kind == ContextSlotKind.VOLUME

        if (showMedia) {
            val previousText = dockMediaTextKey
            val textMode = if (renderedContextSurface === views.dockMediaPill && !instant)
                store.state.motionMode else MotionMode.OFF
            if (previousText?.first != slot.title || textMode == MotionMode.OFF)
                motion.transitionMediaText(views.tvDockTrack, slot.title, textMode, totalMs = 1000L)
            if (previousText?.second != slot.subtitle || textMode == MotionMode.OFF)
                motion.transitionMediaText(views.tvDockArtist, slot.subtitle, textMode, totalMs = 1000L)
            dockMediaTextKey = slot.title to slot.subtitle
            val controls = if (slot.kind == ContextSlotKind.MEDIA) View.VISIBLE else View.GONE
            views.dockMediaPill.findViewById<View>(R.id.btnDockPrev).visibility = controls
            views.btnDockPlayPause.visibility = controls
            views.dockMediaPill.findViewById<View>(R.id.dockMediaDivider).visibility =
                if (controls == View.VISIBLE && hooks.settings().cockpitTheme == CockpitTheme.MODERN) View.VISIBLE else View.GONE
            views.dockMediaPill.findViewById<View>(R.id.btnDockNext).visibility = controls
        }

        if (showStatus) {
            views.tvContextTitle.text = slot.title
            views.tvContextSubtitle.text = slot.subtitle
        }
        val statusAction = slot.kind == ContextSlotKind.SCENE_RECOVERY || slot.kind == ContextSlotKind.VERIFIED_VEHICLE_ALERT
        views.dockStatusCapsule.isClickable = statusAction
        views.dockStatusCapsule.isFocusable = statusAction
        views.dockStatusCapsule.findViewById<View>(R.id.dockStatusChevron).visibility =
            if (statusAction && hooks.settings().cockpitTheme == CockpitTheme.MODERN) View.VISIBLE else View.GONE

        val surface = when {
            showMedia -> views.dockMediaPill
            showStatus -> views.dockStatusCapsule
            else -> views.dockIdleClockBar
        }
        if (surface === renderedContextSurface && !instant) return
        val state = store.state
        val mode = if (instant || renderedContextSurface == null) MotionMode.OFF else state.motionMode
        if (!showMedia) {
            motion.hideMediaCapsule(
                views.dockMediaPill, views.dockMediaBackdrop, views.ivDockCover, views.dockMediaActions, mode,
                musicWindowConfirmed = renderedContextSurface === views.dockMediaPill &&
                    state.musicZoneVisibility == com.c207.drive.shell.v3.ObservedVisibility.VISIBLE
            )
        }
        if (surface !== views.dockStatusCapsule) motion.hideCapsule(views.dockStatusCapsule, mode)
        if (surface !== views.dockIdleClockBar) motion.hideCapsule(views.dockIdleClockBar, mode)
        if (showMedia) {
            motion.showMediaCapsule(views.dockMediaPill, views.dockMediaBackdrop, views.ivDockCover, views.dockMediaActions, mode)
        } else {
            motion.showCapsule(surface, mode)
        }
        renderedContextSurface = surface
    }

    fun syncOverlayViews(state: ShellStateV3 = store.state) {
        val p = state.activePanel
        if (hooks.isBoardJournalVisible() &&
            (p != ShellPanel.VEHICLE_CENTER || state.windowChangesSuspended || state.accSleeping || hooks.isWaitingForDisplayReturn())) {
            hooks.hideBoardJournal()
        }
        val justClosedPanel = p == ShellPanel.NONE && renderedPanel != ShellPanel.NONE
        val justFinishedTransition = p == ShellPanel.NONE && renderedTransitionActive &&
            !state.isSceneTransitionActive
        renderedTransitionActive = state.isSceneTransitionActive
        val panelChanged = p != renderedPanel
        val previousPanel = renderedPanel
        renderedPanel = p
        if (panelChanged && previousPanel == ShellPanel.DIAGNOSTICS) hooks.setMonitoringEnabled(false)
        if (panelChanged && previousPanel == ShellPanel.SCENE_EDITOR) hooks.dismissStudioAppsPopup()
        val allPanels = listOf(
            views.startMenuPanel,
            views.scenePickerPanel,
            views.zoneActionsPanel,
            views.vehicleCenterPanel,
            views.quickControlsPanel,
            views.settingsV3Panel,
            views.diagnosticsPanel,
            views.workspaceStudioPanel,
            views.appTargetPickerPanel
        )
        val targetView = panelView(p)
        if (p == ShellPanel.SCENE_PICKER) {
            hooks.renderSceneRecoveryActions(state)
            hooks.renderSceneZoneLinks()
        }
        if (p == ShellPanel.ZONE_ACTIONS) hooks.renderZoneActions(state)
        if (panelChanged) {
            if (previousPanel == ShellPanel.NONE) panelFocusHistory.clear()
            else panelView(previousPanel)?.findFocus()?.let { panelFocusHistory[previousPanel] = it }
            for (panel in allPanels.filterIsInstance<ViewGroup>()) {
                panel.descendantFocusability = if (panel === targetView) {
                    ViewGroup.FOCUS_AFTER_DESCENDANTS
                } else {
                    ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            }
        }
        val panelAnchor = when (p) {
            ShellPanel.APPLICATIONS, ShellPanel.APP_TARGET_PICKER -> views.dockApps
            ShellPanel.SCENE_PICKER, ShellPanel.SCENE_EDITOR, ShellPanel.ZONE_ACTIONS -> views.dockScene
            ShellPanel.VEHICLE_CENTER -> views.dockVehicle
            ShellPanel.QUICK_CONTROLS, ShellPanel.SETTINGS, ShellPanel.DIAGNOSTICS -> views.dockQuickControls
            ShellPanel.NONE -> views.dockVehicle
        }

        if (!hooks.isCockpitStarted() || state.windowChangesSuspended || hooks.isWaitingForDisplayReturn()) {
            overlayHost.setPanelsVisible(false)
            allPanels.forEach { it.visibility = View.GONE }
            motion.toggleNative(views.catalogFloatingControls, false, MotionMode.OFF)
            motion.toggleNative(views.btnPanelFloatingClose, false, MotionMode.OFF)
            views.overlayScrim.visibility = View.GONE
        } else if (panelChanged && targetView == null) {
            motion.toggleNative(views.catalogFloatingControls, false, state.motionMode)
            motion.toggleNative(views.btnPanelFloatingClose, false, state.motionMode)
            val keyboardOpener = panelOpener?.takeIf {
                (hooks.isHandlingPanelBackKey() || panelView(previousPanel)?.isInTouchMode == false) &&
                    !state.isSceneTransitionActive
            }
            motion.hideAllPanels(allPanels, views.overlayScrim, state.motionMode) {
                val current = store.state
                if (!hooks.isNightDriveVisible() && current.activePanel == ShellPanel.NONE) {
                    overlayHost.setPanelsVisible(false)
                    hooks.syncZoneFrames()
                    hooks.pendingSceneAfterPanel()?.let { apply ->
                        hooks.removePendingSceneAfterPanel(apply)
                        hooks.postOnAnimation { uiScheduler.post(apply) }
                    }
                    if (keyboardOpener != null && current.transactionGeneration == state.transactionGeneration) {
                        claimDockKeyboard(keyboardOpener, fromTouch = true)
                    } else {
                        hooks.decorView().findFocus()?.clearFocus()
                        views.dockFocusRoot.clearFocus()
                        panelOpener = null
                    }
                }
            }
        } else if (panelChanged && targetView != null) {
            hooks.hideVeilImmediate()
            val mode = state.motionMode
            if (p == ShellPanel.SCENE_PICKER) hooks.renderScenePicker(state.appliedSceneId)
            if (p == ShellPanel.SCENE_EDITOR) hooks.editStudioScene(state.appliedSceneId)
            if (p == ShellPanel.VEHICLE_CENTER) hooks.renderVehicleHud()
            if (p == ShellPanel.QUICK_CONTROLS) hooks.refreshQuickBrightness()
            if (p == ShellPanel.DIAGNOSTICS) {
                hooks.setDiagnosticsToggleText()
                hooks.updateDiagnosticsView()
                hooks.renderDiagnosticEvents()
            }
            motion.toggleNative(views.catalogFloatingControls, p == ShellPanel.APPLICATIONS, mode, 200L)
            val floatingPanel = when (p) {
                ShellPanel.SCENE_PICKER -> views.scenePickerPanel
                ShellPanel.SETTINGS -> views.settingsV3Panel
                ShellPanel.QUICK_CONTROLS -> views.quickControlsPanel
                else -> null
            }
            motion.toggleNative(views.btnPanelFloatingClose, floatingPanel != null, mode, 200L)
            floatingPanel?.let { panel ->
                panel.post { positionPanelFloatingClose(panel, fromLeft = p == ShellPanel.QUICK_CONTROLS) }
            }
            if (p == ShellPanel.APPLICATIONS) {
                hooks.catalogOnPanelOpened(previousPanel, state)
                views.startMenuPanel.post { positionCatalogFloatingControls() }
            }
            overlayHost.setPanelsVisible(true)
            for (panel in allPanels) {
                if (panel !== targetView && panel.visibility == View.VISIBLE) {
                    motion.transitionOutPanel(panel, mode)
                }
            }
            motion.showPanel(targetView, views.overlayScrim, panelAnchor, mode)
        }

        if (p == ShellPanel.APP_TARGET_PICKER) hooks.renderAppTargetPicker(state)
        if (panelChanged && previousPanel == ShellPanel.APPLICATIONS) hooks.hideCatalogKeyboard()
        if (panelChanged && hooks.isCockpitStarted() && !state.windowChangesSuspended && !hooks.isWaitingForDisplayReturn()) {
            setPanelEntryFocus(state, targetView)
        }

        views.dockApps.isSelected = p == ShellPanel.APPLICATIONS || (p == ShellPanel.APP_TARGET_PICKER && state.appTargetFromCatalog)
        views.dockScene.isSelected = p == ShellPanel.SCENE_PICKER || p == ShellPanel.SCENE_EDITOR || p == ShellPanel.ZONE_ACTIONS
        views.dockVehicle.isSelected = p == ShellPanel.VEHICLE_CENTER
        views.dockQuickControls.isSelected = p == ShellPanel.QUICK_CONTROLS || p == ShellPanel.SETTINGS || p == ShellPanel.DIAGNOSTICS
        dockSelectionIndicator?.select(
            listOf(views.dockApps, views.dockScene, views.dockVehicle, views.dockQuickControls).firstOrNull { it.isSelected },
            state.motionMode
        )
        if ((justClosedPanel || justFinishedTransition) && hooks.isCockpitStarted() && !state.isSceneTransitionActive &&
            !state.windowChangesSuspended && !hooks.isWaitingForDisplayReturn()
        ) {
            uiScheduler.postDelayed({
                if (hooks.isCockpitStarted() && store.state.activePanel == ShellPanel.NONE &&
                    !store.state.windowChangesSuspended && !hooks.isWaitingForDisplayReturn() &&
                    store.state.transactionGeneration == state.transactionGeneration &&
                    !store.state.isSceneTransitionActive && !overlayHost.dockKeysActive
                ) {
                    focusMainDisplayForShell()
                    claimDockKeyboard(panelOpener ?: views.dockVehicle, fromTouch = true)
                }
            }, 220L)
        }
        hooks.syncZoneFrames()
    }

    fun positionPanelFloatingClose(panel: View, fromLeft: Boolean = false) {
        if (!::views.isInitialized || panel.width == 0 ||
            panel !== panelView(store.state.activePanel)) return
        val lp = views.btnPanelFloatingClose.layoutParams as? FrameLayout.LayoutParams ?: return
        val left = if (fromLeft) {
            (panel.left - 16 - views.btnPanelFloatingClose.width).coerceAtLeast(8)
        } else {
            panel.left + panel.width + 16
        }
        val top = panel.top
        if (lp.leftMargin != left || lp.topMargin != top) {
            val before = motion.layoutMotion.bounds(views.btnPanelFloatingClose)
            val nearby = kotlin.math.abs(lp.leftMargin - left) < 280
            lp.leftMargin = left
            lp.topMargin = top
            views.btnPanelFloatingClose.layoutParams = lp
            if (views.btnPanelFloatingClose.isShown) motion.layoutMotion.move(
                views.btnPanelFloatingClose, before.takeIf { nearby }, store.state.motionMode, 200L, resize = false
            )
        }
    }

    fun positionCatalogFloatingControls() {
        if (!::views.isInitialized || store.state.activePanel != ShellPanel.APPLICATIONS) return
        val lp = views.catalogFloatingControls.layoutParams as? FrameLayout.LayoutParams ?: return
        val left = views.startMenuPanel.left + views.startMenuPanel.width + 16
        val top = views.startMenuPanel.top
        if (lp.leftMargin != left || lp.topMargin != top) {
            val before = motion.layoutMotion.bounds(views.catalogFloatingControls)
            lp.leftMargin = left
            lp.topMargin = top
            views.catalogFloatingControls.layoutParams = lp
            if (views.catalogFloatingControls.isShown) motion.layoutMotion.move(
                views.catalogFloatingControls, before, store.state.motionMode, 200L, resize = false
            )
        }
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

    companion object {
        fun shouldRestorePanelAfterBack(panel: ShellPanel, historyNotEmpty: Boolean): Boolean {
            return panel != ShellPanel.NONE && historyNotEmpty
        }
    }
}


