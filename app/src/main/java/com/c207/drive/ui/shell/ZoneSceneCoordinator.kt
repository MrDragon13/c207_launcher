package com.c207.drive.ui.shell

import android.app.Activity
import com.c207.drive.core.model.ContentSpec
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
    private val canApply: () -> Boolean = { true },
    private val onChanged: () -> Unit = {},
    private val place: (WorkspaceProfile, DriveSettings, (Boolean?) -> Unit) -> Unit = vdHostController::transition,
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
    private var committed: WorkspaceProfile? = null
    private var committedMax: String? = null
    private var closed = emptySet<String>()
    private var overrides = emptyMap<String, String>()
    private var retry: (() -> Unit)? = null
    val presented get() = committed

    fun retryLast() { retry?.invoke() }

    fun resolveVdProfile(profileId: String): WorkspaceProfile =
        buildProfile(profileId, committed?.takeIf { it.id == profileId && it.zones.size > 1 }
            ?.zones?.firstOrNull { it.id == "nav" }?.fractionPercent ?: settingsProvider().customPrimaryPercent)

    fun buildProfile(profileId: String, customLeftPercent: Int): WorkspaceProfile =
        present(settingsProvider().profile(profileId, primaryPercent = customLeftPercent), maximizedZoneId)

    private fun present(base: WorkspaceProfile, maxId: String?): WorkspaceProfile {
        val zone = base.zones.firstOrNull { it.id == maxId } ?: return base
        return base.copy(zones = listOf(zone.copy(fractionPercent = 100)))
    }

    fun applyActiveProfile(
        profileId: String,
        persist: Boolean,
        customLeftPercent: Int = settingsProvider().customPrimaryPercent,
    ) {
        applyCandidate(reset = persist, persist = persist) { s ->
            s.copy(activeProfileId = profileId,
                customPrimaryPercent = if (profileId == BuiltInProfiles.ID_CUSTOM) customLeftPercent.coerceIn(50, 80) else s.customPrimaryPercent,
                lastSplitSceneId = if (BuiltInProfiles.isSplitScene(profileId)) profileId else s.lastSplitSceneId)
        }
    }

    fun applyCandidate(
        reset: Boolean = true,
        persist: Boolean = true,
        target: String? = null,
        packageName: String? = null,
        done: ((Boolean) -> Unit)? = null,
        transform: (DriveSettings) -> DriveSettings,
    ) {
        if (!canApply()) { done?.invoke(false); return }
        val candidate = transform(settingsProvider())
        val id = candidate.activeProfileId
        val fresh = reset || committed?.id != id
        val max = if (reset) null else maximizedZoneId
        val base = present(candidate.profile(id), max)
        val nextClosed = (if (fresh) emptySet() else closed).filterNot { it == target }.toSet()
        val nextOverrides = (if (fresh) emptyMap() else overrides).toMutableMap()
        if (target != null && packageName != null) nextOverrides[target] = packageName
        val profile = base.copy(zones = base.zones.map { zone ->
            val pkg = nextOverrides[zone.id]
            when {
                zone.id in nextClosed -> zone.copy(content = ContentSpec.Empty)
                pkg != null -> zone.copy(content = ContentSpec.AndroidApp(pkg))
                else -> zone
            }
        })
        place(profile, candidate) { verified ->
            if (verified == null) {
                maximizedZoneId = committedMax
                done?.invoke(false)
                return@place
            }
            sceneApplyFailed = !verified
            if (verified) {
                retry = null
                committed = base
                committedMax = max
                maximizedZoneId = max
                closed = nextClosed
                overrides = nextOverrides
                temporaryMusicSceneId = id.takeIf { "media" in overrides }
                if (reset) navigationGestureReturn = null
                activeZoneId = target ?: max ?: activeZoneId.takeIf { key -> base.zones.any { it.id == key } }
                    ?: base.zones.first().id
                if (persist) updateSettings(transform)
                render(base, candidate)
                onSceneApplied(id)
            } else {
                maximizedZoneId = committedMax
                retry = if (done == null) ({
                    maximizedZoneId = max
                    applyCandidate(reset, persist, target, packageName, transform = transform)
                }) else null
                val s = settingsProvider()
                render(committed ?: s.profile(s.activeProfileId), s)
            }
            shellHost.dismissBootVeil(candidate.motionMode)
            onChanged()
            done?.invoke(verified)
        }
        onChanged()
    }

    private fun render(profile: WorkspaceProfile, settings: DriveSettings) {
        val vd = vdHostController.vdHost
        val mediaActive = vd?.activePackageForZone("media") != null
        val pkg = settings.sceneContent(profile.id).navPackage.ifBlank { DEFAULT_NAV_PACKAGE }
        stageController.layoutForProfile(profile, layoutProvider(), vd?.activePackageForZone("nav") == null,
            appLabelResolver(pkg), !mediaActive, settings.motionMode)
        shellHost.updateSceneIcon(profile)
        vd?.setFocusedZone(activeZoneId)
        onMusicVisibilityChanged(mediaActive)
    }

    fun ensureInitialLayout() {
        val s = settingsProvider()
        render(committed ?: s.profile(s.activeProfileId), s)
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

    fun openPreferredMedia(activePackage: String? = null) {
        val s = settingsProvider()
        val pkg = activePackage?.takeIf { it.isNotBlank() } ?: s.sceneContent(s.activeProfileId).mediaPackage
            ?: s.preferredMediaPackage?.takeIf { it.isNotBlank() } ?: DEFAULT_MEDIA_PACKAGE
        if (buildProfile(s.activeProfileId, s.customPrimaryPercent).supportsMediaApp) launchAppInZone(pkg, "media")
        else launchFullscreen(pkg)
    }

    fun launchFullscreen(pkg: String) {
        if (!canApply()) return
        val intent = activity.packageManager.getLaunchIntentForPackage(pkg)
            ?: return onToast("Приложение $pkg не найдено")
        vdHostController.stop()
        val vd = vdHostController.vdHost
        val affected = setOf("nav", "media").filter { vd?.activePackageForZone(it) == pkg }.toSet()
        if (affected.isNotEmpty()) vd?.releaseInactiveZones(setOf("nav", "media") - affected)
        runCatching { activity.startActivity(intent) }
            .onSuccess { onRecordRecentApp(pkg) }
            .onFailure {
                onToast("Не удалось открыть $pkg")
                applyActiveProfile(settingsProvider().activeProfileId, false)
            }
    }

    fun launchAppInZone(packageName: String, zoneId: String? = null) {
        val target = zoneId ?: "nav"
        val s = settingsProvider()
        if (target == "vehicle") return
        if (buildProfile(s.activeProfileId, s.customPrimaryPercent).zones.none { it.id == target }) {
            launchFullscreen(packageName)
            return
        }
        applyCandidate(reset = false, persist = false, target = target, packageName = packageName) { it }
    }

    fun onZoneTouched(zoneId: String) {
        activeZoneId = zoneId
        vdHostController.vdHost?.setFocusedZone(zoneId)
    }

    fun onZoneClosed(zoneId: String) {
        closed = closed + zoneId
        overrides = overrides - zoneId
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
            mode = s.motionMode,
        )
        onMusicVisibilityChanged(mediaVdActive)
        onChanged()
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
    }
}
