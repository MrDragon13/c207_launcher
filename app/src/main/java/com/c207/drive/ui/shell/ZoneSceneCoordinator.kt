package com.c207.drive.ui.shell

import android.app.Activity
import android.graphics.Rect
import android.view.KeyEvent
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.controllers.VdHostController

/**
 * Coordinates workspace scene profiles, VirtualDisplay zone geometry, maximize/restore
 * gestures, app launches inside VD zones, and system KEYCODE_BACK injection.
 */
internal class ZoneSceneCoordinator(
    private val activity: Activity,
    private val settingsProvider: () -> DriveSettings,
    private val updateSettings: ((DriveSettings) -> DriveSettings) -> Unit,
    private val vdHostController: VdHostController,
    private val shellHost: CockpitShellHost,
    private val stageController: WorkspaceStageController,
    private val layoutProvider: () -> DisplayLayoutSnapshot,
    private val appLabelResolver: (String) -> String,
    private val onRecordRecentApp: (String) -> Unit,
    private val onToast: (String) -> Unit,
    private val onSceneApplied: (String) -> Unit = {},
    private val onMusicVisibilityChanged: (Boolean) -> Unit = {},
) {
    private data class NavigationGestureReturn(val sceneId: String, val previousMaximized: String?)

    var activeZoneId: String = "nav"
    var maximizedZoneId: String? = null
    var temporaryMusicSceneId: String? = null
    var sceneApplyFailed: Boolean = false
        private set
    private var navigationGestureReturn: NavigationGestureReturn? = null
    private var customLeftPercentOverride: Int? = null

    fun resolveVdProfile(profileId: String): WorkspaceProfile =
        buildProfile(profileId, customLeftPercentOverride ?: settingsProvider().customPrimaryPercent)

    fun buildProfile(profileId: String, customLeftPercent: Int): WorkspaceProfile {
        val base = settingsProvider().profile(profileId, primaryPercent = customLeftPercent)
        val maxId = maximizedZoneId ?: return base
        val zone = base.zones.firstOrNull { it.id == maxId } ?: return base
        return base.copy(zones = listOf(zone.copy(fractionPercent = 100)))
    }

    fun applyActiveProfile(
        profileId: String,
        persist: Boolean,
        customLeftPercent: Int = settingsProvider().customPrimaryPercent,
    ) {
        customLeftPercentOverride = customLeftPercent
        if (temporaryMusicSceneId != null && temporaryMusicSceneId != profileId) {
            temporaryMusicSceneId = null
        }
        val profile = buildProfile(profileId, customLeftPercent)
        val navPkg = settingsProvider().defaultNavPackage.ifBlank { DEFAULT_NAV_PACKAGE }
        val vd = vdHostController.vdHost
        val vdActive = vd?.activePackageForZone("nav") != null
        val mediaVdActive = vd?.activePackageForZone("media") != null
        stageController.layoutForProfile(
            profile,
            layoutProvider(),
            showNavStandby = !vdActive,
            navAppLabel = appLabelResolver(navPkg),
            showMediaWidget = !mediaVdActive,
        )
        shellHost.updateSceneIcon(profile)
        val singleNav = profile.zones.size == 1 && profile.zones.first().id == "nav"
        shellHost.setContextSlot(
            if (singleNav) CockpitShellHost.ContextSlotMode.MEDIA_PILL
            else CockpitShellHost.ContextSlotMode.CLOCK
        )
        vd?.setFocusedZone(activeZoneId)
        vdHostController.requestExplicitProfile(profile.id)
        if (persist) updateSettings { it.copy(activeProfileId = profile.id) }
        onSceneApplied(profile.id)
        onMusicVisibilityChanged(mediaVdActive)
        shellHost.dismissBootVeil(settingsProvider().motionMode)
    }

    fun ensureInitialLayout() {
        val s = settingsProvider()
        val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
        val vd = vdHostController.vdHost
        stageController.layoutForProfile(
            profile,
            layoutProvider(),
            showNavStandby = vd?.activePackageForZone("nav") == null,
            navAppLabel = appLabelResolver(s.defaultNavPackage.ifBlank { DEFAULT_NAV_PACKAGE }),
            showMediaWidget = vd?.activePackageForZone("media") == null,
        )
    }

    fun handleNavigationGesture(towardsMap: Boolean) {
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

    fun toggleZoneMaximize(zoneId: String) {
        maximizedZoneId = if (maximizedZoneId == zoneId) null else zoneId
        navigationGestureReturn = null
        applyActiveProfile(settingsProvider().activeProfileId, persist = false)
    }

    fun clearMaximizeAndApply(): Boolean {
        if (maximizedZoneId == null) return false
        maximizedZoneId = null
        navigationGestureReturn = null
        applyActiveProfile(settingsProvider().activeProfileId, persist = false)
        return true
    }

    fun openPreferredMedia() {
        val s = settingsProvider()
        val pkg = s.preferredMediaPackage?.ifBlank { DEFAULT_MEDIA_PACKAGE } ?: DEFAULT_MEDIA_PACKAGE
        val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
        if (profile.supportsMediaApp) {
            temporaryMusicSceneId = s.activeProfileId
            activeZoneId = "media"
            launchAppInZone(pkg, "media")
        } else {
            onRecordRecentApp(pkg)
            activity.packageManager.getLaunchIntentForPackage(pkg)?.let { activity.startActivity(it) }
                ?: onToast("Приложение $pkg не найдено")
        }
    }

    fun launchAppInZone(packageName: String, zoneId: String? = null) {
        val targetZone = zoneId ?: "nav"
        val s = settingsProvider()
        val profile = buildProfile(s.activeProfileId, s.customPrimaryPercent)
        val layout = layoutProvider()
        val rects = layout.zoneRects(profile).associateBy { it.zoneId }
        val targetRect = rects[targetZone]
        val vd = vdHostController.vdHost
        if (vd != null && targetRect != null) {
            // Preserve all already-active zones so launching media never collapses nav.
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
                shellHost.updateStatusCapsule(
                    "Сбой зоны",
                    friendlyZoneName(targetZone),
                    showChevron = true,
                    dotColor = ALERT_AMBER,
                )
                shellHost.setContextSlot(CockpitShellHost.ContextSlotMode.STATUS_CAPSULE)
            } else if (shellHost.currentContextSlot == CockpitShellHost.ContextSlotMode.STATUS_CAPSULE) {
                val singleNav = profile.zones.size == 1 && profile.zones.first().id == "nav"
                shellHost.setContextSlot(
                    if (singleNav) CockpitShellHost.ContextSlotMode.MEDIA_PILL
                    else CockpitShellHost.ContextSlotMode.CLOCK
                )
            }
            val navActive = "nav" in nextZones
            val mediaVdActive = "media" in nextZones
            val navPkg = s.defaultNavPackage.ifBlank { DEFAULT_NAV_PACKAGE }
            stageController.layoutForProfile(
                profile,
                layout,
                showNavStandby = !navActive,
                navAppLabel = appLabelResolver(navPkg),
                showMediaWidget = !mediaVdActive,
            )
            onMusicVisibilityChanged(mediaVdActive)
        } else {
            activity.packageManager.getLaunchIntentForPackage(packageName)?.let { activity.startActivity(it) }
        }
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
        val navPkg = s.defaultNavPackage.ifBlank { DEFAULT_NAV_PACKAGE }
        stageController.layoutForProfile(
            profile,
            layoutProvider(),
            showNavStandby = !navActive,
            navAppLabel = appLabelResolver(navPkg),
            showMediaWidget = !mediaVdActive,
        )
        onMusicVisibilityChanged(mediaVdActive)
    }

    fun closeZoneAnimated(zoneId: String) {
        val closeMs = when (settingsProvider().motionMode) {
            MotionMode.FULL -> 130L
            MotionMode.REDUCED -> 60L
            MotionMode.OFF -> 0L
        }
        vdHostController.vdHost?.closeZoneAnimated(zoneId, closeMs)
    }

    /**
     * Always injects system KEYCODE_BACK into the active visible VD zone
     * (including temporary cover-tap Music, where VirtualDisplayZoneHost.sendKey
     * polls hideIfEmpty so exiting the root Activity returns to the native widget).
     */
    fun sendBackToActiveZone() {
        val vd = vdHostController.vdHost ?: return
        val targetZone = when {
            vd.activePackageForZone(activeZoneId) != null -> activeZoneId
            vd.activePackageForZone("nav") != null -> "nav"
            vd.activePackageForZone("media") != null -> "media"
            else -> return
        }
        vd.sendKey(targetZone, KeyEvent.KEYCODE_BACK)
    }

    fun friendlyZoneName(zoneId: String): String = when (zoneId) {
        "nav" -> "Навигатор"
        "media" -> "Медиа"
        "info", "vehicle" -> "Автомобиль"
        else -> zoneId.uppercase()
    }

    companion object {
        const val DEFAULT_NAV_PACKAGE = "ru.yandex.yandexnavi"
        const val DEFAULT_MEDIA_PACKAGE = "ru.yandex.music"
        private const val ALERT_AMBER = 0xFFE6AD58.toInt()
    }
}
