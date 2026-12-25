package com.c207.drive.ui.shell

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Process
import android.view.ViewGroup
import android.widget.Toast
import com.c207.drive.R
import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.VehicleState
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.core.model.ZoneSpec
import com.c207.drive.journal.BoardJournalOverlay
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.media.MediaSessionController
import com.c207.drive.media.MediaUiState
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.system.NetworkTimeProbe
import com.c207.drive.system.SensorProbe
import com.c207.drive.system.SettingsBackupManager
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.ui.RangeFormatter
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.ui.controllers.PlatformActionsController
import com.c207.drive.ui.controllers.VdHostController
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import com.c207.drive.vdlab.VirtualDisplayLabActivity
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.VehicleStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates the 8 focused UI controllers for the exact-parity cockpit shell,
 * keeping `MainActivity` a thin composition root (≤ 280 LOC) with zero stub callbacks.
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
    private val rawFrameCacheProvider: () -> com.c207.drive.vehicle.LiveFrameCache? = { null },
    private val onTransactionalSettingsImport: (DriveSettings, (Boolean) -> Unit) -> Unit = { loaded, done ->
        updateSettings { loaded }; done(true)
    },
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

    private data class NavigationGestureReturn(
        val sceneId: String,
        val previousMaximized: String?,
    )

    private var maximizedZoneId: String? = null
    private var activeZoneId: String = "nav"
    private var temporaryMusicSceneId: String? = null
    private var navigationGestureReturn: NavigationGestureReturn? = null
    private var pendingAppAssignZoneId: String? = null
    private var lastThirdPartyMediaActive: Boolean? = null
    private var sceneApplyFailed: Boolean = false
    private val isDebuggable: Boolean
        get() = (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    fun attach(): CockpitShellHost {
        shellHost = CockpitShellHost(activity, object : CockpitShellHost.Callbacks {
            override fun onBack() {
                if (!handleBackAction()) sendBackToActiveZone()
            }
            override fun onBackLongPress() { expandSystemRecents() }
            override fun onApps() { openApplicationsOverlay() }
            override fun onScene() {
                val s = settingsProvider()
                val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
                sceneMenuController.bindActiveScene(profile, s.defaultNavPackage, s.preferredMediaPackage ?: "Мини-плеер", s.customPrimaryPercent)
                sceneMenuController.setRecoveryVisible(visible = sceneApplyFailed, showRetry = sceneApplyFailed)
                shellHost.showOverlay(sceneMenuController.scenePickerPanel, shellHost.dockScene, floatingCloseFromLeft = false)
            }
            override fun onComand() { onComandRequested() }
            override fun onQuickControls() {
                platformActions.refreshQuickControlsState()
                shellHost.showOverlay(quickAndSettings.quickControlsPanel, shellHost.dockQuickControls, floatingCloseFromLeft = true)
            }
            override fun onVehicleCenter() {
                vehicleCenterController.render(VehicleStatus.from(latestVehicleState()), settingsProvider())
                shellHost.showOverlay(vehicleCenterController.vehicleCenterPanel, shellHost.dockVehicle)
            }
            override fun onSystemShade() { expandSystemShade() }
            override fun onScrimDismiss() { dismissShellOverlays() }
            override fun onCatalogSearchToggle() { catalogController.toggleSearchVisibility() }
            override fun onMediaPrev() { mediaSessionController.prev() }
            override fun onMediaPlayPause() { mediaSessionController.togglePlayPause() }
            override fun onMediaNext() { mediaSessionController.next() }
            override fun onMediaOpen() {
                openPreferredMedia()
            }
    override fun onStatusCapsuleClick() {
                if (shellHost.currentContextSlot == CockpitShellHost.ContextSlotMode.STATUS_CAPSULE && sceneApplyFailed) {
                    val s = settingsProvider()
                    val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
                    sceneMenuController.bindActiveScene(profile, s.defaultNavPackage, s.preferredMediaPackage ?: "Мини-плеер", s.customPrimaryPercent)
                    sceneMenuController.setRecoveryVisible(visible = true, showRetry = true)
                    shellHost.showOverlay(sceneMenuController.scenePickerPanel, shellHost.dockScene, floatingCloseFromLeft = false)
                } else {
                    vehicleCenterController.render(VehicleStatus.from(latestVehicleState()), settingsProvider())
                    shellHost.showOverlay(vehicleCenterController.vehicleCenterPanel, shellHost.dockVehicle)
                }
            }
            override fun onClockToggleSpeed() { onToggleClockSpeed() }
        })

        shellHost.workspaceLayer.addView(
            vdHostController.createContainer(),
            0,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        stageController = WorkspaceStageController(shellHost.root, object : WorkspaceStageController.Callbacks {
            override fun onLaunchNavigatorInZone() {
                launchAppInZone(settingsProvider().defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }, "nav")
            }
            override fun onOpenNavigationZoneActions() { openZoneActions("nav") }
            override fun onOpenMediaPlayer() {
                openPreferredMedia()
            }
            override fun onMediaPrev() { mediaSessionController.prev() }
            override fun onMediaPlayPause() { mediaSessionController.togglePlayPause() }
            override fun onMediaNext() { mediaSessionController.next() }
            override fun onMediaLike() { mediaSessionController.sendLike() }
            override fun onMediaDislike() { mediaSessionController.sendDislike() }
            override fun onMediaSeekTo(progressFraction: Float) {
                mediaSessionController.seekToPermille((progressFraction * 1000f).toInt().coerceIn(0, 1000))
            }
            override fun onOpenVehicleCenter() {
                vehicleCenterController.render(VehicleStatus.from(latestVehicleState()), settingsProvider())
                shellHost.showOverlay(vehicleCenterController.vehicleCenterPanel, shellHost.dockVehicle)
            }
            override fun onOpenBoardJournalCurrent() { journalHost.show(BoardJournalOverlay.Tab.CURRENT) }
            override fun onToggleFuelUnit() {
                updateSettings { it.copy(showFuelLiters = !it.showFuelLiters) }
                val st = latestVehicleState()
                renderVehicle(VehicleStatus.from(st), st)
            }
        }, motion = shellHost.motion)

        catalogController = AppCatalogController(
            context = activity,
            root = shellHost.root,
            pinnedProvider = { settingsProvider().favoritePackages.orEmpty().toSet() },
            recentProvider = recentAppsProvider,
            callbacks = object : AppCatalogController.Callbacks {
                override fun onLaunchInZone(packageName: String, zoneId: String?) {
                    if (packageName == "com.ivicar.avm") { onOpenCamera360(); shellHost.dismissOverlays(); return }
                    if (packageName == "com.szchoiceway.customerui") { onComandRequested(); shellHost.dismissOverlays(); return }
                    val target = zoneId ?: pendingAppAssignZoneId
                    pendingAppAssignZoneId = null
                    onRecordRecentApp(packageName)
                    val resolvedTarget = target ?: "nav"
                    updateSettings { s ->
                        val content = s.sceneContent(s.activeProfileId)
                        val updatedContent = if (resolvedTarget == "media") content.copy(mediaPackage = packageName) else content.copy(navPackage = packageName)
                        val base = if (resolvedTarget == "nav") s.copy(defaultNavPackage = packageName) else if (resolvedTarget == "media") s.copy(preferredMediaPackage = packageName) else s
                        base.withSceneContent(s.activeProfileId, updatedContent)
                    }
                    launchAppInZone(packageName, resolvedTarget)
                    shellHost.dismissOverlays()
                }
                override fun onLaunchFullscreen(packageName: String) {
                    if (packageName == "com.ivicar.avm") { onOpenCamera360(); shellHost.dismissOverlays(); return }
                    if (packageName == "com.szchoiceway.customerui") { onComandRequested(); shellHost.dismissOverlays(); return }
                    onRecordRecentApp(packageName)
                    activity.packageManager.getLaunchIntentForPackage(packageName)?.let { activity.startActivity(it) }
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
            },
            useCountsProvider = useCountsProvider,
            themeEngine = shellHost.themeEngine
        )

        sceneMenuController = SceneMenuController(
            shellHost.root,
            { currentLayout() },
            object : SceneMenuController.Callbacks {
                override fun onSelectScene(profileId: String) {
                    maximizedZoneId = null
                    applyActiveProfile(profileId, persist = true)
                    shellHost.dismissOverlays()
                }
                override fun onOpenWorkspaceStudio() {
                    val s = settingsProvider()
                    val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
                    sceneMenuController.bindActiveScene(profile, s.defaultNavPackage, s.preferredMediaPackage ?: "Мини-плеер", s.customPrimaryPercent)
                    shellHost.showOverlay(sceneMenuController.workspaceStudioPanel, shellHost.dockScene, floatingCloseFromLeft = null)
                }
                override fun onCloseSceneMenu() { dismissShellOverlays() }
                override fun onRetryScene() { applyActiveProfile(settingsProvider().activeProfileId, persist = false) }
                override fun onRestoreScene() { vdHostController.restoreCurrentScene() }
                override fun onApplyCustomSplit(profileId: String, leftPercent: Int) {
                    maximizedZoneId = null
                    val clamped = leftPercent.coerceIn(30, 85)
                    updateSettings { it.copy(activeProfileId = profileId, customPrimaryPercent = clamped) }
                    applyActiveProfile(profileId, persist = false, customLeftPercent = clamped)
                    shellHost.dismissOverlays()
                }
                override fun onApplyCustomSplitWithApps(profileId: String, leftPercent: Int, navPackage: String, mediaPackage: String?) {
                    maximizedZoneId = null
                    val clamped = leftPercent.coerceIn(30, 85)
                    updateSettings { s ->
                        val prev = s.sceneContent(profileId)
                        s.copy(
                            activeProfileId = profileId,
                            customPrimaryPercent = clamped,
                            defaultNavPackage = navPackage,
                            preferredMediaPackage = mediaPackage
                        ).withSceneContent(profileId, prev.copy(navPackage = navPackage, mediaPackage = mediaPackage))
                    }
                    applyActiveProfile(profileId, persist = false, customLeftPercent = clamped)
                    shellHost.dismissOverlays()
                }
                override fun onChooseNavApp() { pendingAppAssignZoneId = "nav"; openFullCatalog() }
                override fun onChooseMediaApp() { pendingAppAssignZoneId = "media"; openFullCatalog() }
                override fun onZoneMaximizeToggle(zoneId: String) {
                    maximizedZoneId = if (maximizedZoneId == zoneId) null else zoneId
                    applyActiveProfile(settingsProvider().activeProfileId, persist = false)
                    shellHost.dismissOverlays()
                }
                override fun onZoneChooseApp(zoneId: String) { pendingAppAssignZoneId = zoneId; openFullCatalog() }
                override fun onZoneRestartApp(zoneId: String) {
                    vdHostController.vdHost?.restartZoneApp(zoneId)
                    shellHost.dismissOverlays()
                }
                override fun onZoneSwap(zoneId: String, otherZoneId: String) {
                    val s = settingsProvider()
                    val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
                    val order = profile.zones.map { it.id }.toMutableList()
                    val i = order.indexOf(zoneId)
                    val j = order.indexOf(otherZoneId)
                    if (i >= 0 && j >= 0) {
                        val tmp = order[i]; order[i] = order[j]; order[j] = tmp
                        val content = s.sceneContent(s.activeProfileId)
                        updateSettings { it.withSceneContent(s.activeProfileId, content.copy(zoneOrder = order)) }
                    }
                    applyActiveProfile(s.activeProfileId, persist = false)
                    shellHost.dismissOverlays()
                }
                override fun onOpenZoneActions(zoneId: String) { openZoneActions(zoneId) }
            },
            themeEngine = shellHost.themeEngine,
            appLabelProvider = { pkg -> resolveAppLabel(pkg) },
            motion = shellHost.motion,
            appChoicesProvider = {
                if (catalogController.installedAppEntries().isEmpty()) catalogController.reloadInstalledApps()
                catalogController.installedAppEntries()
            }
        )

        vehicleCenterController = VehicleCenterController(shellHost.root, object : VehicleCenterController.Callbacks {
            override fun onCloseVehicleCenter() {
                vehicleCenterController.stopBlinker()
                shellHost.dismissOverlays()
            }
            override fun onOpenBoardJournal() {
                journalHost.show(BoardJournalOverlay.Tab.OVERVIEW)
            }
        })

        journalHost = BoardJournalHost(
            context = activity,
            service = boardJournalService,
            container = shellHost.overlayPanels,
            onRestoreBackup = onRequestJournalBackupPicker,
            onHighFreqWheelChanged = onHighFreqWheelChanged
        )

        quickAndSettings = QuickControlsAndSettingsController(
            root = shellHost.root,
            settingsProvider = settingsProvider,
            onSettingsMutated = { updated -> updateSettings { updated } },
            callbacks = object : QuickControlsAndSettingsController.Callbacks {
                override fun onBrightnessChanged(percent: Int) { platformActions.applyBrightness(percent) }
                override fun onScreenOff() { platformActions.screenOff() }
                override fun onPreferredWifiClick() { platformActions.connectPreferredWifi(wifiStatusProvider()) }
                override fun onPreferredWifiLongClick() { platformActions.openAllSettings() }
                override fun onOpenSettingsV3() {
                    quickAndSettings.updateHomeLauncherLabel(resolveCurrentHomeLabel())
                    quickAndSettings.renderSettings(settingsProvider())
                    shellHost.showOverlay(quickAndSettings.settingsV3Panel, shellHost.dockQuickControls, floatingCloseFromLeft = false)
                }
                override fun onOpenHeadUnitSettings() { platformActions.openHeadUnitSettings() }
                override fun onOpenAndroidSettings() { platformActions.openAllSettings() }
                override fun onChooseHomeApp() {
                    runCatching { activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) }
                }
                override fun onOpenSceneEditor() {
                    val s = settingsProvider()
                    val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
                    sceneMenuController.bindActiveScene(profile, s.defaultNavPackage, s.preferredMediaPackage ?: "Мини-плеер", s.customPrimaryPercent)
                    shellHost.showOverlay(sceneMenuController.workspaceStudioPanel, shellHost.dockScene, floatingCloseFromLeft = null)
                }
                override fun onSyncCarTime() { runNtpSync() }
                override fun onCheckLocalApk() { onRequestUpdateApkPicker() }
                override fun onBackupSettings() { runExportBackup() }
                override fun onRestoreSettings() { runRestoreBackup() }
                override fun onOpenDiagnostics() { refreshDiagnosticsPanel(); shellHost.showOverlay(quickAndSettings.diagnosticsPanel, shellHost.dockQuickControls, floatingCloseFromLeft = false) }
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
            },
            isDebuggable = isDebuggable,
            useExternalNightDim = true
        )

        inputRouter = CockpitInputRouter(object : CockpitInputRouter.Callbacks {
            override fun onTwoFingerSwipe(direction: Int) {
                handleNavigationGesture(towardsMap = direction > 0)
            }
            override fun onThreeFingerSwipeDown() {
                if (shellHost.isOverlayVisible()) shellHost.dismissOverlays()
            }
            override fun onThreeFingerSwipeZone(zoneId: String) {
                val closeMs = when (settingsProvider().motionMode) {
                    MotionMode.FULL -> 130L
                    MotionMode.REDUCED -> 60L
                    MotionMode.OFF -> 0L
                }
                vdHostController.vdHost?.closeZoneAnimated(zoneId, closeMs)
            }
            override fun zoneAtPoint(windowX: Float, windowY: Float): String? =
                vdHostController.vdHost?.visibleZoneAt(windowX, windowY)
            override fun isOverlayBlocked(): Boolean =
                shellHost.isOverlayVisible() || journalHost.isVisible || quickAndSettings.isNightDriveActive
            override fun onShadeSwipeDown() { expandSystemShade() }
            override fun onBackKey(): Boolean = if (handleBackAction()) true else { sendBackToActiveZone(); true }
            override fun onMediaNext() { if (!onHardwareMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT, "android", 0)) mediaSessionController.next() }
            override fun onMediaPrev() { if (!onHardwareMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS, "android", 0)) mediaSessionController.prev() }
            override fun onMediaPlayPause() { if (!onHardwareMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "android", 0)) mediaSessionController.togglePlayPause() }
            override fun onMediaPlay() { if (!onHardwareMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY, "android", 0)) mediaSessionController.play() }
            override fun onMediaPause() { if (!onHardwareMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, "android", 0)) mediaSessionController.pause() }
            override fun onFocusMove(forward: Boolean) {
                val focused = activity.currentFocus
                focused?.focusSearch(if (forward) android.view.View.FOCUS_RIGHT else android.view.View.FOCUS_LEFT)?.requestFocus()
            }
            override fun isMainView(): Boolean =
                !shellHost.isOverlayVisible() && !journalHost.isVisible && !quickAndSettings.isNightDriveActive
            override fun isDockKeysActive(): Boolean = dockKeysActive
            override fun claimDockKeyboard(fromTouch: Boolean): Boolean = this@CockpitShellBinder.claimDockKeyboard(fromTouch)
            override fun moveWorkspaceFocus(action: com.c207.drive.vehicle.KnobAction, fromDock: Boolean) =
                this@CockpitShellBinder.moveWorkspaceFocus(action, fromDock)
            override fun rotateFocus(action: com.c207.drive.vehicle.KnobAction): Boolean =
                this@CockpitShellBinder.rotateFocus(action)
            override fun onKnobMediaKey(keyCode: Int) {
                if (!onHardwareMediaKey(keyCode, "knob-broadcast", 0)) {
                    if (keyCode == android.view.KeyEvent.KEYCODE_MEDIA_NEXT) mediaSessionController.next()
                    else if (keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS) mediaSessionController.prev()
                }
            }
        })
        return shellHost
    }

    private var dockKeysActive: Boolean = false
    private val clearKnobFocusRunnable = Runnable { clearKnobFocusVisuals() }

    private fun touchKnobFocusTimer() {
        shellHost.root.removeCallbacks(clearKnobFocusRunnable)
        shellHost.root.postDelayed(clearKnobFocusRunnable, 15_000L)
    }

    private fun clearKnobFocusVisuals() {
        shellHost.root.removeCallbacks(clearKnobFocusRunnable)
        val focused = activity.window.decorView.findFocus()
        if (focused != null && focused !is android.widget.EditText) focused.clearFocus()
        for (target in workspaceFocusTargets()) {
            target.isFocusableInTouchMode = false
        }
    }

    private fun workspaceFocusTargets(): List<android.view.View> {
        val ids = listOf(
            R.id.btnLaunchNavigator, R.id.btnNavigationZoneActions,
            R.id.btnLike, R.id.btnPrev, R.id.btnPlayPause, R.id.btnNext, R.id.btnDislike,
            R.id.vehicleZoneCard,
            R.id.dockApps, R.id.dockScene, R.id.dockComand, R.id.dockQuickControls, R.id.dockVehicle
        )
        return ids.mapNotNull { id -> shellHost.root.findViewById<android.view.View>(id) }
            .filter { it.isShown && it.isEnabled }
    }

    private fun claimDockKeyboard(fromTouch: Boolean = false): Boolean {
        if (shellHost.isOverlayVisible() || journalHost.isVisible || quickAndSettings.isNightDriveActive) return false
        dockKeysActive = true
        val target = shellHost.dockVehicle
        return if (fromTouch) target.requestFocusFromTouch() else target.requestFocus()
    }

    private fun moveWorkspaceFocus(action: com.c207.drive.vehicle.KnobAction, fromDock: Boolean) {
        val targets = workspaceFocusTargets()
        if (targets.isEmpty()) return
        val current = activity.window.decorView.findFocus()
        fun center(v: android.view.View): Pair<Float, Float> {
            val loc = IntArray(2)
            v.getLocationInWindow(loc)
            return (loc[0] + v.width / 2f) to (loc[1] + v.height / 2f)
        }
        val anchor = current?.takeIf { it in targets }?.let(::center)
        val next = if (fromDock || anchor == null) {
            shellHost.root.findViewById<android.view.View>(R.id.btnPlayPause)?.takeIf { it in targets } ?: targets.first()
        } else {
            targets.filter { it !== current }.mapNotNull { target ->
                val (x, y) = center(target)
                val dx = x - anchor.first
                val dy = y - anchor.second
                val (along, across) = when (action) {
                    com.c207.drive.vehicle.KnobAction.LEFT -> -dx to kotlin.math.abs(dy)
                    com.c207.drive.vehicle.KnobAction.RIGHT -> dx to kotlin.math.abs(dy)
                    com.c207.drive.vehicle.KnobAction.UP -> -dy to kotlin.math.abs(dx)
                    com.c207.drive.vehicle.KnobAction.DOWN -> dy to kotlin.math.abs(dx)
                    else -> 0f to 0f
                }
                if (along <= 8f) null else target to (along + across * 3f)
            }.minByOrNull { it.second }?.first
        }
        if (next != null) {
            if (fromDock) dockKeysActive = false
            next.isFocusableInTouchMode = true
            next.requestFocusFromTouch()
            touchKnobFocusTimer()
        }
    }

    private fun rotateFocus(action: com.c207.drive.vehicle.KnobAction): Boolean {
        if (quickAndSettings.isNightDriveActive) return false
        val dock = !shellHost.isOverlayVisible() && !journalHost.isVisible
        if (dock && action == com.c207.drive.vehicle.KnobAction.DOWN) {
            moveWorkspaceFocus(com.c207.drive.vehicle.KnobAction.DOWN, fromDock = dockKeysActive)
            return true
        }
        val newlyClaimed = dock && !dockKeysActive
        if (newlyClaimed && !claimDockKeyboard(fromTouch = true)) return false
        val root: android.view.View = shellHost.activeOverlay ?: shellHost.root
        touchKnobFocusTimer()
        val current = root.findFocus()?.takeIf { it !== root && it.isShown && it.isEnabled }
        if (current == null) {
            val fallback = if (dock) shellHost.dockVehicle else collectFocusableViews(root).firstOrNull()
            fallback?.requestFocusFromTouch()
            return true
        }
        if (current is android.widget.SeekBar && current.id == R.id.seekArtworkMotion &&
            (action == com.c207.drive.vehicle.KnobAction.LEFT || action == com.c207.drive.vehicle.KnobAction.RIGHT)
        ) {
            val key = if (action == com.c207.drive.vehicle.KnobAction.LEFT) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
            val now = android.os.SystemClock.uptimeMillis()
            current.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, key, 0))
            current.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, key, 0))
            return true
        }
        if (action == com.c207.drive.vehicle.KnobAction.ENTER) {
            if (!newlyClaimed) {
                if (current.isClickable) current.performClick() else mediaSessionController.togglePlayPause()
            }
            return true
        }
        val forward = action == com.c207.drive.vehicle.KnobAction.ROTATE_RIGHT ||
            action == com.c207.drive.vehicle.KnobAction.RIGHT ||
            action == com.c207.drive.vehicle.KnobAction.DOWN
        val dir = if (forward) android.view.View.FOCUS_RIGHT else android.view.View.FOCUS_LEFT
        val next = current.focusSearch(dir)?.takeIf { it.isShown && it.isEnabled }
        if (next != null) {
            next.requestFocusFromTouch()
        } else {
            val all = if (dock) listOf(shellHost.dockApps, shellHost.dockScene, shellHost.dockComand, shellHost.dockQuickControls, shellHost.dockVehicle).filter { it.isShown && it.isEnabled }
            else collectFocusableViews(root)
            if (all.isNotEmpty()) {
                val idx = all.indexOf(current)
                val targetIdx = if (idx < 0) 0 else (idx + if (forward) 1 else -1 + all.size) % all.size
                all[targetIdx].requestFocusFromTouch()
            }
        }
        return true
    }

    private fun collectFocusableViews(root: android.view.View): List<android.view.View> {
        val out = mutableListOf<android.view.View>()
        fun walk(v: android.view.View) {
            if (!v.isShown || !v.isEnabled) return
            if (v !== root && (v.isClickable || v.isFocusable) && v !is android.view.ViewGroup) out += v
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        return out
    }

    fun ensureInitialLayout() {
        val s = settingsProvider()
        val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
        stageController.layoutForProfile(
            profile,
            currentLayout(),
            showNavStandby = vdHostController.vdHost?.activePackageForZone("nav") == null,
            navAppLabel = resolveAppLabel(s.defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }),
            showMediaWidget = vdHostController.vdHost?.activePackageForZone("media") == null
        )
    }

    private fun clockTickNow() {
        val status = VehicleStatus.from(latestVehicleState())
        val timeStr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date())
        quickAndSettings.updateNightDrive(timeStr, status.speed)
    }

    private fun handleNavigationGesture(towardsMap: Boolean) {
        val s = settingsProvider()
        if (towardsMap) {
            if (s.activeProfileId == BuiltInProfiles.ID_FOCUS_100 || maximizedZoneId == "nav") return
            navigationGestureReturn = NavigationGestureReturn(s.activeProfileId, maximizedZoneId)
            maximizedZoneId = "nav"
            applyActiveProfile(s.activeProfileId, persist = false)
        } else {
            val previous = navigationGestureReturn ?: return
            if (s.activeProfileId != previous.sceneId || maximizedZoneId != "nav") {
                navigationGestureReturn = null
                return
            }
            navigationGestureReturn = null
            maximizedZoneId = previous.previousMaximized
            applyActiveProfile(previous.sceneId, persist = false)
        }
    }

    private fun openPreferredMedia() {
        val s = settingsProvider()
        val pkg = s.preferredMediaPackage?.ifBlank { "ru.yandex.music" } ?: "ru.yandex.music"
        val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
        if (profile.supportsMediaApp) {
            temporaryMusicSceneId = s.activeProfileId
            activeZoneId = "media"
            launchAppInZone(pkg, "media")
        } else {
            onRecordRecentApp(pkg)
            activity.packageManager.getLaunchIntentForPackage(pkg)?.let { activity.startActivity(it) }
                ?: toast("Приложение $pkg не найдено")
        }
    }

    fun openApplicationsOverlay() {
        pendingAppAssignZoneId = null
        catalogController.setAssignMode(false)
        catalogController.setExpanded(false)
        catalogController.reloadInstalledApps()
        shellHost.showOverlay(catalogController.startMenuPanel, shellHost.dockApps, floatingCloseFromLeft = null, showCatalogControls = true, showCatalogSearch = false)
    }

    private fun dismissShellOverlays() {
        pendingAppAssignZoneId = null
        catalogController.setAssignMode(false)
        vehicleCenterController.stopBlinker()
        if (shellHost.activeOverlay === quickAndSettings.settingsV3Panel) {
            quickAndSettings.revertUnsavedAppearance()
        }
        shellHost.dismissOverlays()
    }

    fun onServiceConnectionChanged() {
        if (::quickAndSettings.isInitialized && shellHost.activeOverlay === quickAndSettings.diagnosticsPanel) {
            refreshDiagnosticsPanel()
        }
    }

    fun refreshDiagnosticEventsIfVisible() {
        if (::quickAndSettings.isInitialized && shellHost.activeOverlay === quickAndSettings.diagnosticsPanel) {
            val events = eventCenterDumpProvider().ifBlank { iEventServiceBridge.recentEventsDump(120) }
            quickAndSettings.renderDiagnosticEvents(events)
        }
    }

    fun stopBlinker() {
        if (::vehicleCenterController.isInitialized) vehicleCenterController.stopBlinker()
    }

    fun onZoneTouched(zoneId: String) {
        activeZoneId = zoneId
        vdHostController.vdHost?.setFocusedZone(zoneId)
    }

    fun onZoneClosed(zoneId: String) {
        if (zoneId == "media") temporaryMusicSceneId = null
        val s = settingsProvider()
        val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
        val vd = vdHostController.vdHost
        val navActive = vd?.activePackageForZone("nav") != null
        val mediaVdActive = vd?.activePackageForZone("media") != null
        if (zoneId == "media" && activeZoneId == "media" && navActive) {
            activeZoneId = "nav"
        } else if (zoneId == "nav" && activeZoneId == "nav" && mediaVdActive) {
            activeZoneId = "media"
        }
        vd?.setFocusedZone(activeZoneId)
        val navPkg = s.defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }
        stageController.layoutForProfile(
            profile,
            currentLayout(),
            showNavStandby = !navActive,
            navAppLabel = resolveAppLabel(navPkg),
            showMediaWidget = !mediaVdActive
        )
    }

    /**
     * Always injects system `KEYCODE_BACK` into the active visible VD zone
     * (including temporary cover-tap Music, where `VirtualDisplayZoneHost.sendKey`
     * polls `hideIfEmpty` so exiting the root Activity returns to the native widget).
     */
    private fun sendBackToActiveZone() {
        val vd = vdHostController.vdHost ?: return
        val targetZone = when {
            vd.activePackageForZone(activeZoneId) != null -> activeZoneId
            vd.activePackageForZone("nav") != null -> "nav"
            vd.activePackageForZone("media") != null -> "media"
            else -> return
        }
        vd.sendKey(targetZone, android.view.KeyEvent.KEYCODE_BACK)
    }

    private fun expandSystemShade() {
        runCatching {
            activity.getSystemService("statusbar")?.let {
                it.javaClass.getMethod("expandNotificationsPanel").invoke(it)
            }
        }
    }

    private fun expandSystemRecents() {
        val viaStatusBar = runCatching {
            val sbm = activity.getSystemService("statusbar") ?: return@runCatching false
            val cls = Class.forName("android.app.StatusBarManager")
            cls.getMethod("expandRecentsPanel").invoke(sbm)
            true
        }.getOrDefault(false)
        if (viaStatusBar) return
        runCatching {
            val im = activity.getSystemService(Activity.INPUT_SERVICE) as android.hardware.input.InputManager
            val inject = im.javaClass.getMethod(
                "injectInputEvent",
                android.view.InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            val now = android.os.SystemClock.uptimeMillis()
            val down = android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_APP_SWITCH, 0)
            val up = android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_APP_SWITCH, 0)
            inject.invoke(im, down, 0)
            inject.invoke(im, up, 0)
        }.onFailure { toast("Недавние приложения недоступны") }
    }

    private fun runNtpSync() {
        scope.launch(Dispatchers.IO) {
            val res = NetworkTimeProbe.queryNtp()
            withContext(Dispatchers.Main) {
                res.onSuccess { toast("Время сети: ${it.source}") }
                    .onFailure { toast(it.message ?: "Сетевое время недоступно") }
            }
        }
    }

    private fun runExportBackup() {
        scope.launch(Dispatchers.IO) {
            val target = settingsBackupManager.backupFile()
            val res = settingsBackupManager.exportToFile(settingsProvider(), target)
            withContext(Dispatchers.Main) {
                res.onSuccess { toast("Настройки сохранены: ${it.name}") }
                    .onFailure { toast("Ошибка экспорта: ${it.message}") }
            }
        }
    }

    private fun runRestoreBackup() {
        scope.launch(Dispatchers.IO) {
            val target = settingsBackupManager.backupFile()
            val prev = settingsProvider()
            val res = settingsBackupManager.importFromFile(target, prev)
            withContext(Dispatchers.Main) {
                res.onSuccess { loaded ->
                    onTransactionalSettingsImport(loaded) { ok ->
                        if (ok) {
                            applyActiveProfile(loaded.activeProfileId, persist = false, customLeftPercent = loaded.customPrimaryPercent)
                            toast("Настройки восстановлены")
                        } else {
                            toast("Импорт откатан: ошибка сохранения/сцены")
                        }
                    }
                }.onFailure { toast("Ошибка импорта: ${it.message}") }
            }
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        val raw = runCatching {
            val pm = activity.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        return AppDrawerCatalog.shortLabel(pkg, raw)
    }

    private fun resolveCurrentHomeLabel(): String? = runCatching {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val currentHome = activity.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        currentHome?.takeUnless { it.activityInfo.packageName == "android" }
            ?.loadLabel(activity.packageManager)?.toString()
    }.getOrNull()

    private fun refreshDiagnosticsPanel() {
        val probe = runCatching { wifiAdbAdapter.probeStatus(checkSocket = true) }.getOrNull()
        val adbPort = probe?.requestedPort?.toIntOrNull()
        val vs = latestVehicleState()
        val status = VehicleStatus.from(vs)
        val s = settingsProvider()
        val layout = currentLayout()
        val info = buildString {
            appendLine("UID: ${Process.myUid()} | Host: VD (DPI ${s.vdDpi}) | ${probe?.formatLine() ?: "ADB: n/a"} | NL: ${mediaSessionController.isListenerGranted()}")
            appendLine(debugToolsController.debugStatusLine())
            appendLine(iEventServiceBridge.summaryStatus())
            appendLine("Gear: ${vs.gearLabel.value} [${vs.gearLabel.quality}] | belt: ${vs.seatbeltAlert.value} [${vs.seatbeltAlert.quality}] | light: ${vs.lights.value}")
            appendLine("Range km: ${vs.rangeKm.value} | est=${status.rangeKmIsEstimate} | basis=${RangeFormatter.basisNote(status.rangeBasisL100) ?: "—"} | fuel raw: ${vs.rawFuel.value} | consumption raw: ${vs.rawConsumption.value}")
            appendLine("VIN: ${vs.vinMasked.value ?: "—"} [${vs.vinMasked.quality}]")
            appendLine(SensorProbe.memorySummary(activity))
            appendLine(vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized")
            appendLine("Scene: ${s.activeProfileId} | Dock: ${layout.topCommandBarBounds()}")
            appendLine("Snapshot: ${layout.widthPx}x${layout.heightPx} insetTop=${layout.effectiveInsetTop} | Motion: ${s.motionMode}")
            appendLine("Active Media: ${mediaSessionController.activePackage() ?: "none"}")
            append("Автозапуск музыки: ${autostartDiagnosticsProvider()}")
        }
        val events = eventCenterDumpProvider().ifBlank { iEventServiceBridge.recentEventsDump(120) }
        quickAndSettings.renderDiagnostics(info, events, debugToolsController.isRecording(), adbPort)
    }

    private fun openFullCatalog() {
        catalogController.setAssignMode(pendingAppAssignZoneId != null)
        catalogController.setExpanded(true)
        catalogController.reloadInstalledApps()
        shellHost.showOverlay(catalogController.startMenuPanel, shellHost.dockApps, showCatalogControls = true, showCatalogSearch = true)
    }

    private fun currentLayout(): DisplayLayoutSnapshot {
        val dm = activity.resources.displayMetrics
        return if (dm.widthPixels >= 800 && dm.heightPixels >= 400) {
            DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE.copy(widthPx = dm.widthPixels, heightPx = dm.heightPixels)
        } else {
            DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE
        }
    }

    private var customLeftPercentOverride: Int? = null

    fun resolveVdProfile(profileId: String): WorkspaceProfile =
        buildProfile(profileId, customLeftPercentOverride ?: settingsProvider().customPrimaryPercent)

    fun refreshDiagnosticsIfVisible() {
        if (::quickAndSettings.isInitialized && shellHost.activeOverlay === quickAndSettings.diagnosticsPanel) {
            refreshDiagnosticsPanel()
        }
    }

    fun buildDiagnosticsSummary(): String {
        val probe = runCatching { wifiAdbAdapter.probeStatus(checkSocket = true) }.getOrNull()
        val vs = latestVehicleState()
        val s = settingsProvider()
        return buildString {
            appendLine("UID: ${Process.myUid()} | Host: VD (DPI ${s.vdDpi}) | ${probe?.formatLine() ?: "ADB: n/a"} | NL: ${mediaSessionController.isListenerGranted()}")
            appendLine(debugToolsController.debugStatusLine())
            appendLine(iEventServiceBridge.summaryStatus())
            appendLine("Gear: ${vs.gearLabel.value} [${vs.gearLabel.quality}] | VIN: ${vs.vinMasked.value ?: "—"}")
            appendLine(vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized")
            append("Scene: ${s.activeProfileId} | Media: ${mediaSessionController.activePackage() ?: "none"}")
        }
    }

    private fun buildProfile(profileId: String, customLeftPercent: Int): WorkspaceProfile {
        val base = settingsProvider().profile(profileId, primaryPercent = customLeftPercent)
        val maxId = maximizedZoneId ?: return base
        val zone = base.zones.firstOrNull { it.id == maxId } ?: return base
        return base.copy(zones = listOf(zone.copy(fractionPercent = 100)))
    }

    fun applyActiveProfile(profileId: String, persist: Boolean, customLeftPercent: Int = settingsProvider().customPrimaryPercent) {
        customLeftPercentOverride = customLeftPercent
        if (temporaryMusicSceneId != null && temporaryMusicSceneId != profileId) {
            temporaryMusicSceneId = null
        }
        val profile = buildProfile(profileId, customLeftPercent)
        val navPkg = settingsProvider().defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }
        val vd = vdHostController.vdHost
        val vdActive = vd?.activePackageForZone("nav") != null
        val mediaVdActive = vd?.activePackageForZone("media") != null
        stageController.layoutForProfile(profile, currentLayout(), showNavStandby = !vdActive, navAppLabel = resolveAppLabel(navPkg), showMediaWidget = !mediaVdActive)
        shellHost.updateSceneIcon(profile)
        val singleNav = profile.zones.size == 1 && profile.zones.first().id == "nav"
        shellHost.setContextSlot(if (singleNav) CockpitShellHost.ContextSlotMode.MEDIA_PILL else CockpitShellHost.ContextSlotMode.CLOCK)
        vd?.setFocusedZone(activeZoneId)
        vdHostController.requestExplicitProfile(profile.id)
        if (persist) updateSettings { it.copy(activeProfileId = profile.id) }
        shellHost.dismissBootVeil(settingsProvider().motionMode)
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
        val isLight = appearance == CockpitAppearance.DAY
        vehicleCenterController.sportCockpitGauge.setPalette(
            track = if (isLight) 0x26000000 else 0x3CFFFFFF,
            accent = color,
            primary = if (isLight) 0xFF14181F.toInt() else 0xFFFFFFFF.toInt(),
            secondary = if (isLight) 0x9914181F.toInt() else 0xAAFFFFFF.toInt()
        )
        vehicleCenterController.carTelemetryOverlay.setPalette(
            accent = color,
            primary = if (isLight) 0xFF14181F.toInt() else 0xFFF1EEE8.toInt(),
            secondary = if (isLight) 0x9914181F.toInt() else 0xFFB5B0A6.toInt()
        )
        return color
    }

    fun renderMedia(state: MediaUiState) {
        if (::stageController.isInitialized) stageController.renderMedia(state, settingsProvider(), state.cover)
        if (::shellHost.isInitialized) shellHost.updateMediaPill(state.title, state.subtitle, state.isPlaying, state.cover, showDivider = true, activePackage = state.activePackage)
        if (::quickAndSettings.isInitialized) quickAndSettings.updateMusicSettingsPreview(state.cover, state.title, state.subtitle)
        val thirdPartyActive = state.isPlaying && !state.activePackage.isNullOrBlank() && state.activePackage != activity.packageName
        if (thirdPartyActive != lastThirdPartyMediaActive) {
            lastThirdPartyMediaActive = thirdPartyActive
            if (settingsProvider().thirdPartyMediaBroadcast) onThirdPartyMediaChanged(thirdPartyActive)
        }
    }

    private fun launchAppInZone(packageName: String, zoneId: String? = null) {
        val targetZone = zoneId ?: "nav"
        val profile = buildProfile(settingsProvider().activeProfileId, settingsProvider().customPrimaryPercent)
        val layout = currentLayout()
        val rects = layout.zoneRects(profile).associateBy { it.zoneId }
        val targetRect = rects[targetZone]
        val vd = vdHostController.vdHost
        if (vd != null && targetRect != null) {
            // Preserve all already-active zones so launching media NEVER collapses nav (matches main 8b17617).
            val nextZones = linkedMapOf<String, Pair<String, Rect>>()
            for (zone in profile.zones) {
                val r = rects[zone.id] ?: continue
                val existingPkg = vd.activePackageForZone(zone.id)
                if (existingPkg != null) {
                    nextZones[zone.id] = existingPkg to Rect(r.left, r.top, r.right, r.bottom)
                }
            }
            nextZones[targetZone] = packageName to Rect(targetRect.left, targetRect.top, targetRect.right, targetRect.bottom)
            val results = vd.applyZones(nextZones, emptyMap())
            activeZoneId = targetZone
            vd.setFocusedZone(targetZone)
            val failed = results[targetZone]?.error != null
            sceneApplyFailed = failed
            if (failed) {
                shellHost.updateStatusCapsule("Сбой зоны", friendlyZoneName(targetZone), showChevron = true, dotColor = 0xFFE6AD58.toInt())
                shellHost.setContextSlot(CockpitShellHost.ContextSlotMode.STATUS_CAPSULE)
            } else if (shellHost.currentContextSlot == CockpitShellHost.ContextSlotMode.STATUS_CAPSULE) {
                val singleNav = profile.zones.size == 1 && profile.zones.first().id == "nav"
                shellHost.setContextSlot(if (singleNav) CockpitShellHost.ContextSlotMode.MEDIA_PILL else CockpitShellHost.ContextSlotMode.CLOCK)
            }
            val navActive = "nav" in nextZones
            val mediaVdActive = "media" in nextZones
            val navPkg = settingsProvider().defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }
            stageController.layoutForProfile(profile, layout, showNavStandby = !navActive, navAppLabel = resolveAppLabel(navPkg), showMediaWidget = !mediaVdActive)
        } else {
            activity.packageManager.getLaunchIntentForPackage(packageName)?.let { activity.startActivity(it) }
        }
    }

    private fun friendlyZoneName(zoneId: String): String = when (zoneId) {
        "nav" -> "Навигатор"
        "media" -> "Медиа"
        "info", "vehicle" -> "Автомобиль"
        else -> zoneId.uppercase()
    }

    private fun openZoneActions(zoneId: String) {
        val profile = buildProfile(settingsProvider().activeProfileId, settingsProvider().customPrimaryPercent)
        sceneMenuController.bindZoneActions(
            zoneId,
            friendlyZoneName(zoneId),
            profile.title,
            maximizedZoneId == zoneId,
            profile.zones.filter { it.id != zoneId }.map { it.id to friendlyZoneName(it.id) }
        )
        shellHost.showOverlay(sceneMenuController.zoneActionsPanel, shellHost.dockScene, floatingCloseFromLeft = null)
    }

    fun renderVehicle(status: VehicleStatus, state: VehicleState) {
        stageController.renderVehicle(status, settingsProvider())
        vehicleCenterController.render(status, settingsProvider())
        journalHost.updateLiveState(state, rawFrameCacheProvider())
    }

    fun handleBackAction(): Boolean {
        if (quickAndSettings.isNightDriveActive) { quickAndSettings.exitNightDrive(); return true }
        if (journalHost.isVisible) { journalHost.hide(); return true }
        if (shellHost.activeOverlay === catalogController.startMenuPanel && catalogController.handleBackStep(zoneCatalog = pendingAppAssignZoneId != null)) {
            return true
        }
        if (shellHost.isOverlayVisible()) { dismissShellOverlays(); return true }
        if (maximizedZoneId == null) return false
        maximizedZoneId = null
        navigationGestureReturn = null
        applyActiveProfile(settingsProvider().activeProfileId, persist = false)
        return true
    }

    fun release() {
        shellHost.release()
        stageController.release()
        journalHost.release()
    }

    private fun toast(message: String) {
        if (!activity.isDestroyed && !activity.isFinishing) {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
    }
}
