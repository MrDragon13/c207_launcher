package com.c207.drive.ui.shell

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.view.ViewGroup
import android.widget.Toast
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.VehicleState
import com.c207.drive.journal.BoardJournalOverlay
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.ui.controllers.PlatformActionsController
import com.c207.drive.ui.controllers.VdHostController
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import com.c207.drive.vdlab.VirtualDisplayLabActivity
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.VehicleStatus

/**
 * Coordinates the 8 focused UI controllers for the exact-parity cockpit shell,
 * keeping `MainActivity` strictly a thin composition root (≤ 200 LOC).
 */
internal class CockpitShellBinder(
    private val activity: Activity,
    private val settingsProvider: () -> DriveSettings,
    private val updateSettings: ((DriveSettings) -> DriveSettings) -> Unit,
    private val vdHostController: VdHostController,
    private val boardJournalService: BoardJournalService,
    private val debugToolsController: DebugToolsController,
    private val platformActions: PlatformActionsController,
    private val iEventServiceBridge: IEventServiceBridge,
    private val latestVehicleState: () -> VehicleState,
    private val recentAppsProvider: () -> List<String>,
    private val onRecordRecentApp: (String) -> Unit,
    private val onComandRequested: () -> Unit,
    private val onClockToggleSpeed: () -> Unit,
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

    fun attach(): CockpitShellHost {
        shellHost = CockpitShellHost(activity, object : CockpitShellHost.Callbacks {
            override fun onBack() { handleBackAction() }
            override fun onBackLongPress() {
                runCatching {
                    activity.startActivity(
                        Intent("com.android.systemui.recents.TOGGLE_RECENTS")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
            override fun onApps() {
                catalogController.setExpanded(false)
                catalogController.reloadInstalledApps()
                shellHost.showOverlay(catalogController.startMenuPanel, shellHost.dockApps, floatingCloseFromLeft = false)
            }
            override fun onScene() {
                sceneMenuController.bindActiveScene(
                    BuiltInProfiles.byId(settingsProvider().activeProfileId),
                    settingsProvider().defaultNavPackage,
                    "Мини-плеер"
                )
                shellHost.showOverlay(sceneMenuController.scenePickerPanel, shellHost.dockScene, floatingCloseFromLeft = false)
            }
            override fun onComand() { onComandRequested() }
            override fun onQuickControls() {
                shellHost.showOverlay(quickAndSettings.quickControlsPanel, shellHost.dockQuickControls, floatingCloseFromLeft = true)
            }
            override fun onVehicleCenter() {
                vehicleCenterController.render(VehicleStatus.from(latestVehicleState()), settingsProvider())
                shellHost.showOverlay(vehicleCenterController.vehicleCenterPanel, shellHost.dockVehicle)
            }
            override fun onSystemShade() {
                runCatching {
                    activity.getSystemService("statusbar")?.let {
                        it.javaClass.getMethod("expandNotificationsPanel").invoke(it)
                    }
                }
            }
            override fun onScrimDismiss() { shellHost.dismissOverlays() }
            override fun onCatalogSearchToggle() { catalogController.toggleSearchVisibility() }
            override fun onMediaPrev() = Unit
            override fun onMediaPlayPause() = Unit
            override fun onMediaNext() = Unit
            override fun onMediaOpen() {
                launchAppInZone(settingsProvider().preferredMediaPackage ?: "ru.yandex.music")
            }
            override fun onStatusCapsuleClick() {
                shellHost.showOverlay(vehicleCenterController.vehicleCenterPanel, shellHost.dockVehicle)
            }
            override fun onClockToggleSpeed() { onClockToggleSpeed() }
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
                launchAppInZone(settingsProvider().preferredMediaPackage ?: "ru.yandex.music")
            }
            override fun onMediaPrev() = Unit
            override fun onMediaPlayPause() = Unit
            override fun onMediaNext() = Unit
            override fun onMediaLike() = Unit
            override fun onMediaDislike() = Unit
            override fun onMediaSeekTo(progressFraction: Float) = Unit
            override fun onOpenVehicleCenter() {
                vehicleCenterController.render(VehicleStatus.from(latestVehicleState()), settingsProvider())
                shellHost.showOverlay(vehicleCenterController.vehicleCenterPanel, shellHost.dockVehicle)
            }
            override fun onOpenBoardJournalCurrent() { journalHost.show(BoardJournalOverlay.Tab.CURRENT) }
        })

        catalogController = AppCatalogController(
            context = activity,
            root = shellHost.root,
            pinnedProvider = { settingsProvider().favoritePackages.orEmpty().toSet() },
            recentProvider = recentAppsProvider,
            callbacks = object : AppCatalogController.Callbacks {
                override fun onLaunchInZone(packageName: String, zoneId: String?) {
                    onRecordRecentApp(packageName)
                    launchAppInZone(packageName, zoneId)
                    shellHost.dismissOverlays()
                }
                override fun onLaunchFullscreen(packageName: String) {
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
                    shellHost.updateFloatingControls(catalogController.startMenuPanel, floatingCloseFromLeft = null, showCatalogControls = expanded)
                }
            }
        )

        sceneMenuController = SceneMenuController(
            shellHost.root,
            { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE },
            object : SceneMenuController.Callbacks {
                override fun onSelectScene(profileId: String) { applyActiveProfile(profileId, persist = true); shellHost.dismissOverlays() }
                override fun onOpenWorkspaceStudio() { shellHost.showOverlay(sceneMenuController.workspaceStudioPanel, shellHost.dockScene, floatingCloseFromLeft = null) }
                override fun onCloseSceneMenu() { shellHost.dismissOverlays() }
                override fun onRetryScene() { applyActiveProfile(settingsProvider().activeProfileId, persist = false) }
                override fun onRestoreScene() { vdHostController.restoreCurrentScene() }
                override fun onApplyCustomSplit(profileId: String, leftPercent: Int) {
                    applyActiveProfile(if (profileId == "custom") "city_70_30" else profileId, persist = true)
                    shellHost.dismissOverlays()
                }
                override fun onChooseNavApp() { openFullCatalog() }
                override fun onChooseMediaApp() { openFullCatalog() }
                override fun onZoneMaximizeToggle(zoneId: String) { shellHost.dismissOverlays() }
                override fun onZoneChooseApp(zoneId: String) { openFullCatalog() }
                override fun onZoneRestartApp(zoneId: String) { vdHostController.vdHost?.restartZoneApp(zoneId); shellHost.dismissOverlays() }
                override fun onZoneSwap(zoneId: String, otherZoneId: String) { shellHost.dismissOverlays() }
                override fun onOpenZoneActions(zoneId: String) { openZoneActions(zoneId) }
            }
        )

        vehicleCenterController = VehicleCenterController(shellHost.root, object : VehicleCenterController.Callbacks {
            override fun onCloseVehicleCenter() { shellHost.dismissOverlays() }
            override fun onOpenBoardJournal() {
                shellHost.dismissOverlays()
                journalHost.show(BoardJournalOverlay.Tab.OVERVIEW)
            }
        })

        journalHost = BoardJournalHost(
            context = activity,
            service = boardJournalService,
            container = shellHost.overlayPanels,
            onHighFreqWheelChanged = { /* forwarded to McuLogObserver when active */ }
        )

        quickAndSettings = QuickControlsAndSettingsController(
            shellHost.root,
            settingsProvider,
            { updated -> updateSettings { updated } },
            object : QuickControlsAndSettingsController.Callbacks {
                override fun onBrightnessChanged(percent: Int) { platformActions.applyBrightness(percent) }
                override fun onScreenOff() { platformActions.screenOff() }
                override fun onPreferredWifiClick() { platformActions.connectPreferredWifi() }
                override fun onPreferredWifiLongClick() { platformActions.openAllSettings() }
                override fun onOpenSettingsV3() {
                    quickAndSettings.renderSettings(settingsProvider())
                    shellHost.showOverlay(quickAndSettings.settingsV3Panel, shellHost.dockQuickControls, floatingCloseFromLeft = false)
                }
                override fun onOpenHeadUnitSettings() { platformActions.openHeadUnitSettings() }
                override fun onOpenAndroidSettings() { platformActions.openAllSettings() }
                override fun onChooseHomeApp() {
                    runCatching { activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) }
                }
                override fun onOpenSceneEditor() {
                    shellHost.showOverlay(sceneMenuController.workspaceStudioPanel, shellHost.dockScene, floatingCloseFromLeft = null)
                }
                override fun onSyncCarTime() { toast("Синхронизация времени запрошена") }
                override fun onCheckLocalApk() { toast("Проверка локального APK…") }
                override fun onBackupSettings() { toast("Экспорт настроек…") }
                override fun onRestoreSettings() { toast("Восстановление из файла…") }
                override fun onOpenDiagnostics() {
                    val info = buildString {
                        appendLine(debugToolsController.debugStatusLine())
                        appendLine(iEventServiceBridge.summaryStatus())
                        appendLine(vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized")
                    }
                    quickAndSettings.renderDiagnostics(info, iEventServiceBridge.recentEventsDump(120), debugToolsController.isRecording())
                    shellHost.showOverlay(quickAndSettings.diagnosticsPanel, shellHost.dockQuickControls, floatingCloseFromLeft = false)
                }
                override fun onToggleWifiAdb() { platformActions.toggleWifiAdb() }
                override fun onOpenWireGuard() {
                    activity.packageManager.getLaunchIntentForPackage("com.wireguard.android")?.let { activity.startActivity(it) }
                }
                override fun onSaveDiagLog() { debugToolsController.exportDiagnostics(shareAfter = false) }
                override fun onShareDiagLog() { debugToolsController.exportDiagnostics(shareAfter = true) }
                override fun onToggleEvtCallbacks() = Unit
                override fun onDemoArtworkMotion() = Unit
                override fun onOpenVdLab() {
                    activity.startActivity(Intent(activity, VirtualDisplayLabActivity::class.java))
                }
                override fun onToggleDebugRecord() = Unit
                override fun onCloseOverlay() { shellHost.dismissOverlays() }
                override fun onApplyAppearance(theme: CockpitTheme, appearance: CockpitAppearance, accent: AccentTheme, motionMode: MotionMode) {
                    shellHost.applyTheme(theme, appearance, accent, motionMode)
                }
                override fun onToggleDebugHttp(enabled: Boolean) { debugToolsController.syncHttp() }
                override fun onNightDriveChanged(active: Boolean) = Unit
            }
        )

        inputRouter = CockpitInputRouter(object : CockpitInputRouter.Callbacks {
            override fun onTwoFingerSwipe(direction: Int) = Unit
            override fun onThreeFingerSwipeDown() { shellHost.dismissOverlays() }
            override fun onBackKey(): Boolean = handleBackAction()
            override fun onMediaNext() = Unit
            override fun onMediaPrev() = Unit
            override fun onMediaPlayPause() = Unit
        })
        return shellHost
    }

    private fun openFullCatalog() {
        catalogController.setExpanded(true)
        catalogController.reloadInstalledApps()
        shellHost.showOverlay(catalogController.startMenuPanel, shellHost.dockApps, showCatalogControls = true)
    }

    fun applyActiveProfile(profileId: String, persist: Boolean) {
        val profile = BuiltInProfiles.byId(profileId)
        val layout = DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE
        stageController.layoutForProfile(profile, layout, showNavStandby = true)
        shellHost.updateSceneIcon(profile)
        val singleNav = profile.zones.size == 1 && profile.zones.first().id == "nav"
        shellHost.setContextSlot(if (singleNav) CockpitShellHost.ContextSlotMode.MEDIA_PILL else CockpitShellHost.ContextSlotMode.CLOCK)
        vdHostController.requestExplicitProfile(profile.id)
        if (persist) updateSettings { it.copy(activeProfileId = profile.id) }
    }

    private fun launchAppInZone(packageName: String, zoneId: String? = null) {
        val targetZone = zoneId ?: "nav"
        val profile = BuiltInProfiles.byId(settingsProvider().activeProfileId)
        val rect = DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE.zoneRects(profile).firstOrNull { it.zoneId == targetZone }
        val vd = vdHostController.vdHost
        if (vd != null && rect != null) {
            vd.applyZones(
                mapOf(targetZone to (packageName to Rect(rect.left, rect.top, rect.right, rect.bottom))),
                emptyMap()
            )
        } else {
            activity.packageManager.getLaunchIntentForPackage(packageName)?.let { activity.startActivity(it) }
        }
    }

    private fun openZoneActions(zoneId: String) {
        val profile = BuiltInProfiles.byId(settingsProvider().activeProfileId)
        sceneMenuController.bindZoneActions(
            zoneId,
            zoneId.uppercase(),
            profile.title,
            false,
            profile.zones.filter { it.id != zoneId }.map { it.id to it.id.uppercase() }
        )
        shellHost.showOverlay(sceneMenuController.zoneActionsPanel, shellHost.dockScene, floatingCloseFromLeft = null)
    }

    fun renderVehicle(status: VehicleStatus, state: VehicleState) {
        stageController.renderVehicle(status, settingsProvider())
        vehicleCenterController.render(status, settingsProvider())
        journalHost.updateLiveState(state)
    }

    fun handleBackAction(): Boolean {
        if (quickAndSettings.isNightDriveActive) { quickAndSettings.exitNightDrive(); return true }
        if (journalHost.isVisible) { journalHost.hide(); return true }
        if (shellHost.isOverlayVisible()) { shellHost.dismissOverlays(); return true }
        return false
    }

    fun release() {
        journalHost.release()
    }

    private fun toast(message: String) {
        if (!activity.isDestroyed) Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}
