package com.c207.drive.ui.shell

import com.c207.drive.core.model.BuiltInProfiles
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.VehicleState
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.journal.BoardJournalOverlay
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.media.MediaSessionController
import com.c207.drive.media.MediaUiState
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.AdaptiveSurfacePolicy
import com.c207.drive.shell.v3.ContextSlotKind
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.shell.v3.VerifiedVehicleAlert
import com.c207.drive.system.SettingsBackupManager
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.R
import com.c207.drive.ui.art.VehicleArtworkRenderer
import com.c207.drive.ui.art.CarRenderView
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.ui.controllers.PlatformActionsController
import com.c207.drive.ui.controllers.VdHostController
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import com.c207.drive.vdlab.VirtualDisplayLabActivity
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.KnobAction
import com.c207.drive.vehicle.LiveFrameCache
import com.c207.drive.vehicle.VehicleStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.*

/**
 * Thin wiring hub connecting the cockpit UI controllers and coordinators:
 * - [KnobFocusController] (rotary/DPAD focus engine)
 * - [ZoneSceneCoordinator] (scenes, VD geometry, zone launches, Back injection)
 * - [ShellPlatformCoordinator] (NTP, backup/restore, shade/recents, diagnostics)
 */
internal class CockpitShellBinder(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val settingsProvider: () -> DriveSettings,
    private val updateSettings: ((DriveSettings) -> DriveSettings) -> Unit,
    private val vdHostController: VdHostController,
    private val boardJournalService: BoardJournalService,
    private val debugToolsController: DebugToolsController,
    private val platformActions: PlatformActionsController,
    private val settingsBackupManager: SettingsBackupManager,
    private val wifiAdbAdapter: WifiAdbAdapter,
    private val iEventServiceBridge: IEventServiceBridge,
    private val mediaSessionController: MediaSessionController,
    private val latestVehicleState: () -> VehicleState,
    private val recentAppsProvider: () -> List<String>,
    private val useCountsProvider: () -> Map<String, Long>,
    private val eventCenterDumpProvider: () -> String,
    private val onHighFreqWheelChanged: (Boolean) -> Unit,
    private val onRecordRecentApp: (String) -> Unit,
    private val onComandRequested: () -> Unit,
    private val onToggleClockSpeed: () -> Unit,
    private val autostartDiagnosticsProvider: () -> String = { "idle" },
    private val onRequestUpdateApkPicker: () -> Unit = {},
    private val onRequestJournalBackupPicker: () -> Unit = {},
    private val onOpenCamera360: () -> Unit = {},
    private val onHardwareMediaKey: (Int, String, Int) -> Boolean = { _, _, _ -> false },
    private val onThirdPartyMediaChanged: (Boolean) -> Unit = {},
    private val wifiStatusProvider: () -> String? = { null },
    private val rawFrameCacheProvider: () -> LiveFrameCache? = { null },
    private val onTransactionalSettingsImport: (DriveSettings, (Boolean) -> Unit) -> Unit = { loaded, done ->
        updateSettings { loaded }; done(true)
    },
    private val onSceneAppliedCallback: (String) -> Unit = {},
    private val turnSignalFresh: (Long) -> Boolean = { false },
    private val onMusicVisibilityChangedCallback: (Boolean) -> Unit = {},
) {
    lateinit var shellHost: CockpitShellHost
        private set
    lateinit var stageController: WorkspaceStageController
        private set
    lateinit var catalogController: AppCatalogController
        private set
    lateinit var sceneMenuController: SceneMenuController
        private set
    lateinit var vehicleCenterController: VehicleCenterController
        private set
    lateinit var journalHost: BoardJournalHost
        private set
    lateinit var quickAndSettings: QuickControlsAndSettingsController
        private set
    lateinit var inputRouter: CockpitInputRouter
        private set
    lateinit var knobFocusController: KnobFocusController
        private set
    lateinit var zoneSceneCoordinator: ZoneSceneCoordinator
        private set
    lateinit var platformCoordinator: ShellPlatformCoordinator
        private set

    private var pendingAppAssignZoneId: String? = null
    private var lastThirdPartyMediaActive: Boolean? = null
    private lateinit var vehicleArtwork: VehicleArtworkRenderer
    private var resumed = false
    private var lastContextSlotKind: ContextSlotKind = ContextSlotKind.EMPTY
    private val isDebuggable: Boolean
        get() = (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    fun attach(): CockpitShellHost {
        shellHost = CockpitShellHost(activity, createShellHostCallbacks())
        shellHost.workspaceLayer.addView(
            vdHostController.createContainer(),
            0,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        platformCoordinator = ShellPlatformCoordinator(
            activity = activity,
            scope = scope,
            settingsProvider = settingsProvider,
            settingsBackupManager = settingsBackupManager,
            wifiAdbAdapter = wifiAdbAdapter,
            iEventServiceBridge = iEventServiceBridge,
            mediaSessionController = mediaSessionController,
            debugToolsController = debugToolsController,
            vdHostController = vdHostController,
            latestVehicleState = latestVehicleState,
            eventCenterDumpProvider = eventCenterDumpProvider,
            autostartDiagnosticsProvider = autostartDiagnosticsProvider,
            layoutProvider = ::currentLayout,
            onTransactionalSettingsImport = onTransactionalSettingsImport,
            onToast = ::toast,
        )
        stageController = WorkspaceStageController(shellHost.root, createStageCallbacks(), motion = shellHost.motion)
        zoneSceneCoordinator = ZoneSceneCoordinator(
            activity = activity,
            settingsProvider = settingsProvider,
            updateSettings = updateSettings,
            vdHostController = vdHostController,
            shellHost = shellHost,
            stageController = stageController,
            layoutProvider = ::currentLayout,
            appLabelResolver = platformCoordinator::resolveAppLabel,
            onRecordRecentApp = onRecordRecentApp,
            onToast = ::toast,
            onSceneApplied = onSceneAppliedCallback,
            canApply = { foreground && !suspended },
            onChanged = ::updateContextSlot,
            onMusicVisibilityChanged = onMusicVisibilityChangedCallback,
        )
        catalogController = AppCatalogController(
            context = activity,
            root = shellHost.root,
            pinnedProvider = { settingsProvider().favoritePackages.orEmpty().toSet() },
            recentProvider = recentAppsProvider,
            callbacks = createCatalogCallbacks(),
            useCountsProvider = useCountsProvider,
            themeEngine = shellHost.themeEngine,
            settings = settingsProvider,
            scope = scope,
            saveTab = updateSettings,
        )
        sceneMenuController = SceneMenuController(
            shellHost.root,
            ::currentLayout,
            createSceneMenuCallbacks(),
            themeEngine = shellHost.themeEngine,
            appLabelProvider = platformCoordinator::resolveAppLabel,
            motion = shellHost.motion,
            sceneContent = { settingsProvider().sceneContent(it) },
            appChoicesProvider = {
                if (catalogController.installedAppEntries().isEmpty()) catalogController.reloadInstalledApps()
                catalogController.installedAppEntries()
            },
        )
        val standbyCar = shellHost.root.findViewById<CarRenderView>(R.id.navigationStandbyCar)
        vehicleArtwork = VehicleArtworkRenderer(activity) { front, side, animate ->
            val duration = if (animate) when (settingsProvider().motionMode) {
                MotionMode.FULL -> 280L
                MotionMode.REDUCED -> 120L
                MotionMode.OFF -> 0L
            } else 0L
            vehicleCenterController.vehicleHeroCar.setVehicleArtwork(front, duration)
            stageController.getZone3CarView().setVehicleArtwork(front, duration)
            standbyCar.setVehicleArtwork(side, duration)
        }
        vehicleCenterController = VehicleCenterController(shellHost.root, object : VehicleCenterController.Callbacks {
            override fun onCloseVehicleCenter() {
                shellHost.dismissOverlays()
            }
            override fun onOpenBoardJournal() {
                journalHost.show(BoardJournalOverlay.Tab.OVERVIEW)
            }
        }, sourceFresh = turnSignalFresh, canAnimate = { resumed && foreground && !suspended },
            artwork = { status, settings ->
                vehicleArtwork.update(status, settings.showSteeringArtwork, settings.steeringThresholdDeg)
            })
        journalHost = BoardJournalHost(
            context = activity,
            service = boardJournalService,
            container = shellHost.overlayPanels,
            onRestoreBackup = onRequestJournalBackupPicker,
            onHighFreqWheelChanged = onHighFreqWheelChanged,
        )
        quickAndSettings = QuickControlsAndSettingsController(
            root = shellHost.root,
            settingsProvider = settingsProvider,
            onSettingsMutated = { updated -> updateSettings { updated } },
            callbacks = createQuickControlsCallbacks(),
            isDebuggable = isDebuggable,
            useExternalNightDim = true,
        )
        shellHost.onOverlayChanged = { panel ->
            updateContextSlot()
            if (panel !== quickAndSettings.diagnosticsPanel) iEventServiceBridge.setMonitoringEnabled(false)
        }
        knobFocusController = KnobFocusController(
            activity = activity,
            shellHost = shellHost,
            isJournalVisible = { journalHost.isVisible },
            isNightDriveActive = { quickAndSettings.isNightDriveActive },
            onTogglePlayPauseFallback = { if (!suspended) mediaSessionController.togglePlayPause() },
        )
        inputRouter = CockpitInputRouter(createInputRouterCallbacks())
        return shellHost
    }

    private fun createShellHostCallbacks() = object : CockpitShellHost.Callbacks {
        override fun onBack() { if (!handleBackAction()) zoneSceneCoordinator.sendBackToActiveZone() }
        override fun onBackLongPress() { platformCoordinator.expandSystemRecents() }
        override fun onApps() { openApplicationsOverlay() }
        override fun onScene() { openScenePicker(showRecovery = zoneSceneCoordinator.sceneApplyFailed) }
        override fun onComand() { onComandRequested() }
        override fun onQuickControls() {
            platformActions.refreshQuickControlsState()
            shellHost.showOverlay(quickAndSettings.quickControlsPanel, shellHost.dockQuickControls, floatingCloseFromLeft = true)
        }
        override fun onVehicleCenter() { openVehicleCenterOverlay() }
        override fun onSystemShade() { platformCoordinator.expandSystemShade() }
        override fun onScrimDismiss() { dismissShellOverlays() }
        override fun onCatalogSearchToggle() { catalogController.toggleSearchVisibility() }
        override fun onMediaPrev() { if (!suspended) mediaSessionController.prev() }
        override fun onMediaPlayPause() { if (!suspended) mediaSessionController.togglePlayPause() }
        override fun onMediaNext() { if (!suspended) mediaSessionController.next() }
        override fun onMediaOpen() { zoneSceneCoordinator.openPreferredMedia(latestMedia?.activePackage) }
        override fun onStatusCapsuleClick() {
            when (lastContextSlotKind) {
                ContextSlotKind.SCENE_RECOVERY -> openScenePicker(showRecovery = true)
                ContextSlotKind.VERIFIED_VEHICLE_ALERT -> openVehicleCenterOverlay()
                else -> Unit
            }
        }
        override fun onClockToggleSpeed() { onToggleClockSpeed() }
    }

    private fun createStageCallbacks() = object : WorkspaceStageController.Callbacks {
        override fun onLaunchNavigatorInZone() {
            val pkg = settingsProvider().defaultNavPackage.ifBlank { ZoneSceneCoordinator.DEFAULT_NAV_PACKAGE }
            zoneSceneCoordinator.launchAppInZone(pkg, "nav")
        }
        override fun onOpenNavigationZoneActions() { openZoneActions("nav") }
        override fun onOpenMediaPlayer() { zoneSceneCoordinator.openPreferredMedia(ZoneSceneCoordinator.DEFAULT_MEDIA_PACKAGE) }
        override fun onMediaPrev() { if (!suspended) mediaSessionController.prev() }
        override fun onMediaPlayPause() { if (!suspended) mediaSessionController.togglePlayPause() }
        override fun onMediaNext() { if (!suspended) mediaSessionController.next() }
        override fun onMediaLike() { if (!suspended) mediaSessionController.sendLike() }
        override fun onMediaDislike() { if (!suspended) mediaSessionController.sendDislike() }
        override fun onMediaSeekTo(progressFraction: Float) {
            if (!suspended) mediaSessionController.seekToPermille((progressFraction * 1000f).toInt().coerceIn(0, 1000))
        }
        override fun onOpenVehicleCenter() { openVehicleCenterOverlay() }
        override fun onOpenBoardJournalCurrent() { journalHost.show(BoardJournalOverlay.Tab.CURRENT) }
        override fun onToggleFuelUnit() {
            updateSettings { it.copy(showFuelLiters = !it.showFuelLiters) }
            val st = latestVehicleState()
            renderVehicle(VehicleStatus.from(st), st)
        }
    }

    private fun createCatalogCallbacks() = object : AppCatalogController.Callbacks {
        override fun onLaunchInZone(packageName: String, zoneId: String?) {
            if (handleOemSpecialPackage(packageName)) return
            val target = zoneId ?: pendingAppAssignZoneId
            pendingAppAssignZoneId = null
            catalogController.setAssignMode(false)
            val resolvedTarget = target ?: "nav"
            if (resolvedTarget !in setOf("nav", "media")) return
            val scene = settingsProvider().activeProfileId
            if (settingsProvider().profile(scene).zones.none { it.id == resolvedTarget }) {
                zoneSceneCoordinator.launchFullscreen(packageName)
                shellHost.dismissOverlays()
                return
            }
            onRecordRecentApp(packageName)
            zoneSceneCoordinator.applyCandidate(reset = false, target = resolvedTarget, packageName = packageName) { s ->
                val content = s.sceneContent(s.activeProfileId)
                val updatedContent = if (resolvedTarget == "media") content.copy(mediaPackage = packageName) else content.copy(navPackage = packageName)
                val base = when (resolvedTarget) {
                    "nav" -> s.copy(defaultNavPackage = packageName)
                    "media" -> s.copy(preferredMediaPackage = packageName)
                    else -> s
                }
                base.withSceneContent(s.activeProfileId, updatedContent)
            }
            shellHost.dismissOverlays()
        }
        override fun onLaunchFullscreen(packageName: String) {
            if (handleOemSpecialPackage(packageName)) return
            zoneSceneCoordinator.launchFullscreen(packageName)
            shellHost.dismissOverlays()
        }
        override fun onTogglePinned(packageName: String) {
            updateSettings { s ->
                val current = s.favoritePackages.orEmpty()
                val next = if (packageName in current) current - packageName else current + packageName
                s.copy(favoritePackages = next)
            }
            catalogController.reloadInstalledApps()
        }
        override fun onOpenTargetPicker(packageName: String, label: String) {
            catalogController.bindTargetPicker(packageName, label)
            shellHost.showOverlay(catalogController.appTargetPickerPanel, shellHost.dockApps, floatingCloseFromLeft = null)
        }
        override fun onCloseTargetPicker() { shellHost.dismissOverlays() }
        override fun onCatalogModeChanged(expanded: Boolean) {
            shellHost.updateFloatingControls(catalogController.startMenuPanel, floatingCloseFromLeft = null, showCatalogControls = true, showCatalogSearch = expanded)
        }
    }

    private fun createSceneMenuCallbacks() = object : SceneMenuController.Callbacks {
        override fun onSelectScene(profileId: String) {
            zoneSceneCoordinator.maximizedZoneId = null
            zoneSceneCoordinator.applyActiveProfile(profileId, persist = true)
            shellHost.dismissOverlays()
        }
        override fun onOpenWorkspaceStudio() { openWorkspaceStudio() }
        override fun onCloseSceneMenu() { dismissShellOverlays() }
        override fun onRetryScene() { shellHost.dismissOverlays(); zoneSceneCoordinator.retryLast() }
        override fun onRestoreScene() { zoneSceneCoordinator.applyActiveProfile(settingsProvider().activeProfileId, false) }
        override fun onApplyCustomSplit(profileId: String, leftPercent: Int) {
            zoneSceneCoordinator.maximizedZoneId = null
            val clamped = leftPercent.coerceIn(50, 80)
            zoneSceneCoordinator.applyActiveProfile(profileId, persist = true, customLeftPercent = clamped)
            shellHost.dismissOverlays()
        }
        override fun onApplyCustomSplitWithApps(profileId: String, leftPercent: Int, navPackage: String, mediaPackage: String?) {
            zoneSceneCoordinator.maximizedZoneId = null
            val clamped = leftPercent.coerceIn(50, 80)
            zoneSceneCoordinator.applyCandidate { s ->
                val prev = s.sceneContent(profileId)
                s.copy(
                    activeProfileId = profileId,
                    customPrimaryPercent = if (profileId == BuiltInProfiles.ID_CUSTOM) clamped else s.customPrimaryPercent,
                    defaultNavPackage = navPackage,
                    preferredMediaPackage = mediaPackage,
                ).withSceneContent(profileId, prev.copy(navPackage = navPackage, mediaPackage = mediaPackage))
            }
            shellHost.dismissOverlays()
        }
        override fun onChooseNavApp() { pendingAppAssignZoneId = "nav"; openFullCatalog() }
        override fun onChooseMediaApp() { pendingAppAssignZoneId = "media"; openFullCatalog() }
        override fun onZoneMaximizeToggle(zoneId: String) {
            zoneSceneCoordinator.toggleZoneMaximize(zoneId)
            shellHost.dismissOverlays()
        }
        override fun onZoneChooseApp(zoneId: String) { pendingAppAssignZoneId = zoneId; openFullCatalog() }
        override fun onZoneRestartApp(zoneId: String) {
            if (vdHostController.vdHost?.restartZoneApp(zoneId) != true) toast("Не удалось перезапустить приложение")
            shellHost.dismissOverlays()
        }
        override fun onZoneSwap(zoneId: String, otherZoneId: String) {
            val s = settingsProvider()
            val profile = zoneSceneCoordinator.buildProfile(s.activeProfileId, s.customPrimaryPercent)
            val order = profile.zones.map { it.id }.toMutableList()
            val i = order.indexOf(zoneId)
            val j = order.indexOf(otherZoneId)
            if (i >= 0 && j >= 0) {
                val tmp = order[i]; order[i] = order[j]; order[j] = tmp
                val content = s.sceneContent(s.activeProfileId)
                zoneSceneCoordinator.applyCandidate(reset = false) { it.withSceneContent(s.activeProfileId, content.copy(zoneOrder = order)) }
            }
            shellHost.dismissOverlays()
        }
        override fun onOpenZoneActions(zoneId: String) { openZoneActions(zoneId) }
    }

    private fun createQuickControlsCallbacks() = object : QuickControlsAndSettingsController.Callbacks {
        override fun onBrightnessChanged(percent: Int) { platformActions.applyBrightness(percent) }
        override fun onScreenOff() { platformActions.screenOff() }
        override fun onPreferredWifiClick() { platformActions.connectPreferredWifi(wifiStatusProvider()) }
        override fun onPreferredWifiLongClick() { platformActions.openWifiSettings() }
        override fun onOpenSettingsV3() {
            quickAndSettings.updateHomeLauncherLabel(platformCoordinator.resolveCurrentHomeLabel())
            quickAndSettings.renderSettings(settingsProvider())
            shellHost.showOverlay(quickAndSettings.settingsV3Panel, shellHost.dockQuickControls, floatingCloseFromLeft = false)
        }
        override fun onOpenHeadUnitSettings() { platformActions.openHeadUnitSettings() }
        override fun onOpenAndroidSettings() { platformActions.openAllSettings() }
        override fun onChooseHomeApp() {
            runCatching { activity.startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
        }
        override fun onOpenSceneEditor() { openWorkspaceStudio() }
        override fun onSyncCarTime() { platformCoordinator.runNtpSync() }
        override fun onCheckLocalApk() { onRequestUpdateApkPicker() }
        override fun onBackupSettings() { platformCoordinator.runExportBackup() }
        override fun onRestoreSettings() { platformCoordinator.runRestoreBackup() }
        override fun onOpenDiagnostics() {
            shellHost.showOverlay(quickAndSettings.diagnosticsPanel, shellHost.dockQuickControls, floatingCloseFromLeft = false)
            refreshDiagnosticsPanel()
        }
        override fun onToggleWifiAdb() {
            quickAndSettings.setWifiAdbBusy(true)
            platformActions.toggleWifiAdb {
                quickAndSettings.setWifiAdbBusy(false)
                refreshDiagnosticsPanel()
            }
        }
        override fun onOpenWireGuard() {
            activity.packageManager.getLaunchIntentForPackage("com.wireguard.android")?.let { activity.startActivity(it) }
                ?: toast("WireGuard не установлен")
        }
        override fun onSaveDiagLog() { debugToolsController.exportDiagnostics(shareAfter = false) }
        override fun onShareDiagLog() { debugToolsController.exportDiagnostics(shareAfter = true) }
        override fun onToggleEvtCallbacks() {
            val next = !iEventServiceBridge.monitoringEnabled
            iEventServiceBridge.setMonitoringEnabled(next)
            toast(if (next) "Пассивное наблюдение SysVar включено" else "Наблюдение SysVar выключено")
            refreshDiagnosticsPanel()
        }
        override fun onDemoArtworkMotion() {
            shellHost.dismissOverlays()
            stageController.runArtworkMotionDemo(settingsProvider())
        }
        override fun onOpenVdLab() { activity.startActivity(Intent(activity, VirtualDisplayLabActivity::class.java)) }
        override fun onToggleDebugRecord() { debugToolsController.toggleRecorder(); refreshDiagnosticsPanel() }
        override fun onCloseOverlay() { dismissShellOverlays() }
        override fun onApplyAppearance(theme: CockpitTheme, appearance: CockpitAppearance, accent: AccentTheme, motionMode: MotionMode) {
            applyTheme(theme, appearance, accent, motionMode)
        }
        override fun onToggleDebugHttp(enabled: Boolean) { debugToolsController.syncHttp(); refreshDiagnosticsPanel() }
        override fun onNightDriveChanged(active: Boolean) {
            if (active) {
                clockTickNow()
                platformActions.applyNightDriveDim()
            } else {
                platformActions.restoreNightDriveBrightness()
            }
        }
    }

    private fun createInputRouterCallbacks() = object : CockpitInputRouter.Callbacks {
        override fun onTwoFingerSwipe(direction: Int) { zoneSceneCoordinator.handleNavigationGesture(towardsMap = direction > 0) }
        override fun onThreeFingerSwipeDown() { if (shellHost.isOverlayVisible()) shellHost.dismissOverlays() }
        override fun onThreeFingerSwipeZone(zoneId: String) { zoneSceneCoordinator.closeZoneAnimated(zoneId) }
        override fun zoneAtPoint(windowX: Float, windowY: Float): String? = vdHostController.vdHost?.visibleZoneAt(windowX, windowY)
        override fun isOverlayBlocked(): Boolean = shellHost.isOverlayVisible() || journalHost.isVisible || quickAndSettings.isNightDriveActive
        override fun onShadeSwipeDown() { platformCoordinator.expandSystemShade() }
        override fun onBackKey(): Boolean = if (handleBackAction()) true else { zoneSceneCoordinator.sendBackToActiveZone(); true }
        override fun onMediaNext() { onHardwareMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "android", 0) }
        override fun onMediaPrev() { onHardwareMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "android", 0) }
        override fun onMediaPlayPause() { onHardwareMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "android", 0) }
        override fun onMediaPlay() { onHardwareMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "android", 0) }
        override fun onMediaPause() { onHardwareMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "android", 0) }
        override fun onFocusMove(forward: Boolean) {
            activity.currentFocus?.focusSearch(if (forward) View.FOCUS_RIGHT else View.FOCUS_LEFT)?.requestFocus()
        }
        override fun isMainView(): Boolean = !shellHost.isOverlayVisible() && !journalHost.isVisible && !quickAndSettings.isNightDriveActive
        override fun isDockKeysActive(): Boolean = knobFocusController.dockKeysActive
        override fun claimDockKeyboard(fromTouch: Boolean): Boolean = knobFocusController.claimDockKeyboard(fromTouch)
        override fun moveWorkspaceFocus(action: KnobAction, fromDock: Boolean) = knobFocusController.moveWorkspaceFocus(action, fromDock)
        override fun rotateFocus(action: KnobAction): Boolean = knobFocusController.rotateFocus(action)
        override fun onKnobMediaKey(keyCode: Int) {
            onHardwareMediaKey(keyCode, "knob-broadcast", 0)
        }
    }

    private fun handleOemSpecialPackage(packageName: String): Boolean {
        if (packageName == "com.ivicar.avm") { onOpenCamera360(); shellHost.dismissOverlays(); return true }
        if (packageName == "com.szchoiceway.customerui") { onComandRequested(); shellHost.dismissOverlays(); return true }
        return false
    }

    private fun openVehicleCenterOverlay() {
        vehicleCenterController.render(VehicleStatus.from(latestVehicleState()), settingsProvider())
        shellHost.showOverlay(vehicleCenterController.vehicleCenterPanel, shellHost.dockVehicle)
    }

    private fun openScenePicker(showRecovery: Boolean) {
        val s = settingsProvider()
        val profile = zoneSceneCoordinator.buildProfile(s.activeProfileId, s.customPrimaryPercent)
        val content = s.sceneContent(s.activeProfileId)
        sceneMenuController.bindActiveScene(profile, content.navPackage, content.mediaPackage ?: "Мини-плеер", s.customPrimaryPercent)
        sceneMenuController.setRecoveryVisible(visible = showRecovery, showRetry = showRecovery)
        shellHost.showOverlay(sceneMenuController.scenePickerPanel, shellHost.dockScene, floatingCloseFromLeft = false)
    }

    private fun openWorkspaceStudio() {
        val s = settingsProvider()
        val profile = zoneSceneCoordinator.buildProfile(s.activeProfileId, s.customPrimaryPercent)
        val content = s.sceneContent(s.activeProfileId)
        sceneMenuController.bindActiveScene(profile, content.navPackage, content.mediaPackage ?: "Мини-плеер", s.customPrimaryPercent)
        shellHost.showOverlay(sceneMenuController.workspaceStudioPanel, shellHost.dockScene, floatingCloseFromLeft = null)
    }

    fun openApplicationsOverlay() {
        pendingAppAssignZoneId = null
        catalogController.setAssignMode(false)
        catalogController.setExpanded(false)
        catalogController.reloadInstalledApps()
        shellHost.showOverlay(catalogController.startMenuPanel, shellHost.dockApps, floatingCloseFromLeft = null, showCatalogControls = true, showCatalogSearch = false)
    }

    private fun openFullCatalog() {
        catalogController.setAssignMode(pendingAppAssignZoneId != null)
        catalogController.setExpanded(true)
        catalogController.reloadInstalledApps()
        shellHost.showOverlay(catalogController.startMenuPanel, shellHost.dockApps, showCatalogControls = true, showCatalogSearch = true)
    }

    private fun openZoneActions(zoneId: String) {
        val profile = zoneSceneCoordinator.buildProfile(settingsProvider().activeProfileId, settingsProvider().customPrimaryPercent)
        if (profile.zones.none { it.id == zoneId }) return
        sceneMenuController.bindZoneActions(
            zoneId,
            zoneSceneCoordinator.friendlyZoneName(zoneId),
            profile.title,
            zoneSceneCoordinator.maximizedZoneId == zoneId,
            profile.zones.filter { it.id != zoneId }.map { it.id to zoneSceneCoordinator.friendlyZoneName(it.id) },
            canRestart = vdHostController.vdHost?.activePackageForZone(zoneId) != null,
        )
        shellHost.showOverlay(sceneMenuController.zoneActionsPanel, shellHost.dockScene, floatingCloseFromLeft = null)
    }

    private fun dismissShellOverlays() {
        pendingAppAssignZoneId = null
        catalogController.setAssignMode(false)
        if (shellHost.activeOverlay === quickAndSettings.settingsV3Panel) quickAndSettings.revertUnsavedAppearance()
        shellHost.dismissOverlays()
    }

    private fun clockTickNow() {
        val status = VehicleStatus.from(latestVehicleState())
        val timeStr = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        quickAndSettings.updateNightDrive(timeStr, status.speed)
    }

    private fun currentLayout(): DisplayLayoutSnapshot {
        val dm = activity.resources.displayMetrics
        return if (dm.widthPixels >= 800 && dm.heightPixels >= 400) {
            DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE.copy(widthPx = dm.widthPixels, heightPx = dm.heightPixels)
        } else {
            DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE
        }
    }

    fun resolveVdProfile(profileId: String): WorkspaceProfile = zoneSceneCoordinator.resolveVdProfile(profileId)
    fun ensureInitialLayout() = zoneSceneCoordinator.ensureInitialLayout()
    fun applyActiveProfile(profileId: String, persist: Boolean, customLeftPercent: Int = settingsProvider().customPrimaryPercent) =
        zoneSceneCoordinator.applyActiveProfile(profileId, persist, customLeftPercent)
    fun onZoneTouched(zoneId: String) = zoneSceneCoordinator.onZoneTouched(zoneId)
    fun onZoneClosed(zoneId: String) = zoneSceneCoordinator.onZoneClosed(zoneId)
    fun buildDiagnosticsSummary(): String = platformCoordinator.buildDiagnosticsSummary()
    fun setResumed(active: Boolean) {
        resumed = active
        if (active && !suspended) refreshVehicle() else vehicleCenterController.stopBlinker()
    }

    private fun refreshVehicle() {
        val status = VehicleStatus.from(latestVehicleState())
        stageController.renderVehicle(status, settingsProvider())
        vehicleCenterController.render(status, settingsProvider())
    }
    fun onServiceConnectionChanged() = refreshDiagnosticsIfVisible()
    fun refreshDiagnosticsIfVisible() {
        if (::quickAndSettings.isInitialized && shellHost.activeOverlay === quickAndSettings.diagnosticsPanel) {
            refreshDiagnosticsPanel()
        }
    }
    fun refreshDiagnosticEventsIfVisible() {
        if (::quickAndSettings.isInitialized && shellHost.activeOverlay === quickAndSettings.diagnosticsPanel) {
            quickAndSettings.renderDiagnosticEvents(platformCoordinator.currentDiagnosticsEvents())
        }
    }
    private var probeJob: Job? = null
    private fun refreshDiagnosticsPanel() {
        if (shellHost.activeOverlay !== quickAndSettings.diagnosticsPanel) return
        probeJob?.cancel()
        probeJob = scope.launch {
            val probe = withContext(Dispatchers.IO) { wifiAdbAdapter.probeStatus(checkSocket = true) }
            if (shellHost.activeOverlay !== quickAndSettings.diagnosticsPanel || suspended) return@launch
            val (info, adbPort) = platformCoordinator.buildFullDiagnosticsInfo(probe)
            quickAndSettings.renderDiagnostics(info, platformCoordinator.currentDiagnosticsEvents(), debugToolsController.isRecording(), adbPort)
        }
    }

    fun applyTheme(theme: CockpitTheme, appearance: CockpitAppearance, accent: AccentTheme, motionMode: MotionMode): Int {
        val color = shellHost.applyTheme(theme, appearance, accent, motionMode)
        stageController.applyMediaTheme(theme == CockpitTheme.MODERN, color)
        catalogController.refreshThemeStyles()
        sceneMenuController.setAccentColor(color, motionMode)
        quickAndSettings.applyAccentColor(color)
        vehicleCenterController.applyAccentAndMotion(color, motionMode)
        vdHostController.setZoneFrameModernTrim(if (theme == CockpitTheme.MODERN) color else null)
        vdHostController.vdHost?.let { vd ->
            vd.borderAnimations = motionMode != MotionMode.OFF
            val vdBorder = if (theme == CockpitTheme.MODERN) (color and 0x00FFFFFF) or 0x66000000 else (color and 0x00FFFFFF) or 0x44000000
            vd.setBorderStyle(vdBorder, radiusPx = 26f, strokePx = 2)
        }
        val isLight = shellHost.themeEngine.dayPalette
        vehicleCenterController.sportCockpitGauge.setPalette(
            track = if (isLight) 0x26000000 else 0x3CFFFFFF,
            accent = color,
            primary = if (isLight) 0xFF14181F.toInt() else 0xFFFFFFFF.toInt(),
            secondary = if (isLight) 0x9914181F.toInt() else 0xAAFFFFFF.toInt(),
        )
        vehicleCenterController.carTelemetryOverlay.setPalette(
            accent = color,
            primary = if (isLight) 0xFF14181F.toInt() else 0xFFF1EEE8.toInt(),
            secondary = if (isLight) 0x9914181F.toInt() else 0xFFB5B0A6.toInt(),
        )
        if (resumed) refreshVehicle()
        return color
    }

    private var foreground = false
    private var geometryJob: Job? = null

    fun setForeground(active: Boolean) {
        foreground = active
        geometryJob?.cancel()
        if (active) geometryJob = scope.launch {
            while (isActive) {
                delay(1500L)
                if (!suspended && !shellHost.isOverlayVisible() && !journalHost.isVisible &&
                    !quickAndSettings.isNightDriveActive && zoneSceneCoordinator.presented != null) {
                    vdHostController.reconcile()
                }
                updateContextSlot()
            }
        }
    }

    suspend fun previewImport(candidate: DriveSettings): Boolean =
        suspendCancellableCoroutine { continuation ->
            zoneSceneCoordinator.applyCandidate(persist = false, done = { ok ->
                if (continuation.isActive) continuation.resumeWith(Result.success(ok))
            }) { candidate }
        }

    private var suspended = false
    private var latestMedia: MediaUiState? = null

    fun setSuspended(value: Boolean) {
        if (suspended == value) return
        suspended = value
        updateContextSlot()
        if (value) {
            clearMediaBroadcast()
            vehicleCenterController.stopBlinker()
        } else {
            if (resumed) refreshVehicle()
            latestMedia?.let(::renderMedia)
        }
    }

    private fun clearMediaBroadcast() {
        if (lastThirdPartyMediaActive == true) onThirdPartyMediaChanged(false)
        lastThirdPartyMediaActive = null
    }

    fun renderMedia(state: MediaUiState) {
        latestMedia = state
        updateContextSlot()
        if (suspended) return
        if (::stageController.isInitialized) stageController.renderMedia(state, settingsProvider(), state.cover)
        if (::shellHost.isInitialized) shellHost.updateMediaPill(state.title, state.subtitle, state.isPlaying, state.cover, showDivider = true, activePackage = state.activePackage, textDurationMs = settingsProvider().artworkTransitionMs.toLong())
        if (::quickAndSettings.isInitialized) quickAndSettings.updateMusicSettingsPreview(state.cover, state.title, state.subtitle)
        val thirdPartyActive = state.isPlaying && !state.activePackage.isNullOrBlank() && state.activePackage != activity.packageName
        if (thirdPartyActive != lastThirdPartyMediaActive) {
            lastThirdPartyMediaActive = thirdPartyActive
            if (settingsProvider().thirdPartyMediaBroadcast) onThirdPartyMediaChanged(thirdPartyActive)
        }
    }

    fun renderVehicle(status: VehicleStatus, state: VehicleState) {
        stageController.renderVehicle(status, settingsProvider())
        vehicleCenterController.render(status, settingsProvider())
        journalHost.updateLiveState(state, rawFrameCacheProvider())
        updateContextSlot()
    }

    private fun updateContextSlot() {
        if (!::zoneSceneCoordinator.isInitialized || !::quickAndSettings.isInitialized) return
        val vehicle = latestVehicleState()
        val now = android.os.SystemClock.elapsedRealtime()
        val open = listOf(vehicle.doorDriver, vehicle.doorPassenger).any {
            it.value == true && it.quality == com.c207.drive.core.model.SignalQuality.VALID &&
                it.source in setOf("0x002f", "mcu_12", "zxw_mcu_door_12") &&
                now - it.observedAtElapsedMs in 0L..5000L
        }
        val singleNav = zoneSceneCoordinator.presented?.zones?.singleOrNull()?.id == "nav"
        val panel = shellHost.activeOverlay != null || journalHost.isVisible || quickAndSettings.isNightDriveActive
        val state = ShellStateV3(
            displayAwake = !suspended,
            verifiedVehicleAlert = if (open) VerifiedVehicleAlert("door", "Открыта дверь", "Автомобиль", true) else null,
            activePanel = if (panel) com.c207.drive.shell.v3.ShellPanel.APPLICATIONS else com.c207.drive.shell.v3.ShellPanel.NONE,
            transactionPhase = if (vdHostController.inTransition) com.c207.drive.shell.v3.TransactionPhase.VERIFYING
                else com.c207.drive.shell.v3.TransactionPhase.IDLE,
            sceneRetry = if (zoneSceneCoordinator.sceneApplyFailed)
                com.c207.drive.shell.v3.CockpitCommand.SwitchScene(settingsProvider().activeProfileId) else null,
            playingYandexMusic = singleNav && latestMedia?.isPlaying == true && !zoneSceneCoordinator.sceneApplyFailed,
            musicZoneVisibility = if (singleNav) com.c207.drive.shell.v3.ObservedVisibility.HIDDEN
                else com.c207.drive.shell.v3.ObservedVisibility.VISIBLE,
        )
        val slot = AdaptiveSurfacePolicy.select(state)
        if (slot.kind == lastContextSlotKind) return
        lastContextSlotKind = slot.kind
        when (slot.kind) {
            ContextSlotKind.SCENE_TRANSITION, ContextSlotKind.SCENE_RECOVERY, ContextSlotKind.VERIFIED_VEHICLE_ALERT -> {
                val danger = slot.kind == ContextSlotKind.VERIFIED_VEHICLE_ALERT
                shellHost.updateStatusCapsule(slot.title, slot.subtitle,
                    showChevron = slot.kind != ContextSlotKind.SCENE_TRANSITION,
                    dotColor = if (danger) 0xFFE5534B.toInt() else 0xFFE6AD58.toInt())
                shellHost.setContextSlot(CockpitShellHost.ContextSlotMode.STATUS_CAPSULE)
            }
            ContextSlotKind.MEDIA -> shellHost.setContextSlot(CockpitShellHost.ContextSlotMode.MEDIA_PILL)
            else -> shellHost.setContextSlot(CockpitShellHost.ContextSlotMode.CLOCK)
        }
    }

    fun dispatchPhysicalKey(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled && !suspended) {
                val duration = event.eventTime - event.downTime
                if (duration >= android.view.ViewConfiguration.getLongPressTimeout()) platformCoordinator.expandSystemRecents()
                else inputRouter.onKeyDown(KeyEvent.KEYCODE_BACK)
            }
            return true
        }
        if (event.scanCode != 0 || event.source != android.view.InputDevice.SOURCE_KEYBOARD) return false
        val action = when (event.keyCode) {
            KeyEvent.KEYCODE_TAB -> KnobAction.ROTATE_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> KnobAction.ROTATE_LEFT
            KeyEvent.KEYCODE_MEDIA_NEXT -> KnobAction.UP
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> KnobAction.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> KnobAction.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> KnobAction.RIGHT
            else -> return false
        }
        if (!suspended && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) inputRouter.onKnobAction(action)
        return true
    }

    fun handleBackAction(): Boolean {
        if (shellHost.activeOverlay === quickAndSettings.diagnosticsPanel) {
            shellHost.showOverlay(quickAndSettings.settingsV3Panel, shellHost.dockQuickControls, false)
            return true
        }
        if (quickAndSettings.isNightDriveActive) { quickAndSettings.exitNightDrive(); return true }
        if (journalHost.isVisible) { journalHost.hide(); return true }
        if (shellHost.activeOverlay === catalogController.startMenuPanel &&
            catalogController.handleBackStep(zoneCatalog = pendingAppAssignZoneId != null)
        ) return true
        if (shellHost.isOverlayVisible()) { dismissShellOverlays(); return true }
        return zoneSceneCoordinator.clearMaximizeAndApply()
    }

    fun release() {
        geometryJob?.cancel()
        clearMediaBroadcast()
        if (::knobFocusController.isInitialized) knobFocusController.release()
        vehicleCenterController.stopBlinker()
        vehicleArtwork.close()
        shellHost.release()
        stageController.release()
        journalHost.release()
    }

    private fun toast(message: String) {
        if (!activity.isDestroyed && !activity.isFinishing) Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}
