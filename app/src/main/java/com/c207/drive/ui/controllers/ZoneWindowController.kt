package com.c207.drive.ui.controllers

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Trace
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.windowing.TaskPlacementResult
import com.c207.drive.windowing.VirtualDisplayZoneHost
import com.c207.drive.windowing.ZoneFrameOverlay
import com.c207.drive.windowing.ZoneTransitionVeilOverlay

internal data class ZoneOverlayViews(
    val zoneFrameOverlay: ZoneFrameOverlay,
    val veilOverlay: ZoneTransitionVeilOverlay,
)

internal class ZoneWindowController(
    private val host: VirtualDisplayZoneHost,
    private val profileProvider: (String) -> WorkspaceProfile,
    private val isOperationCurrent: (Long) -> Boolean,
    private val layoutProvider: () -> DisplayLayoutSnapshot = { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE },
    private val workspaceBoundsProvider: () -> Pair<Rect, Rect> = { Rect() to Rect() },
    private val displayMetricsDensityProvider: () -> Float = { 1f },
    private val uiScheduler: Handler = Handler(Looper.getMainLooper()),
    private val onWindowFocusRequested: (String) -> Unit = {},
    private val onStatusMessage: (String) -> Unit = {},
    private val isActiveForGeometry: () -> Boolean = { true },
) : LifecycleBound {

    private var overlays: ZoneOverlayViews? = null

    fun bind(overlays: ZoneOverlayViews) {
        this.overlays = overlays
    }

    fun applySceneWindows(
        state: ShellStateV3,
        restoreZones: Set<String>,
        generation: Long,
        focusFirst: Boolean = false,
    ) {
        if (!isOperationCurrent(generation)) return
        val profile = presentedProfile(profileProvider(state.appliedSceneId), state.maximizedZoneId)
        val expected = expectedSceneWindows(profile, layoutProvider())
            .filterKeys { it in restoreZones }
        val activities = profile.zones.associate { zone ->
            zone.id to (zone.content as? ContentSpec.AndroidApp)?.activityName
        }
        val results = host.applyZones(expected, activities)
        if (focusFirst) {
            val focus = state.activeZoneId.takeIf { it in expected.keys } ?: expected.keys.firstOrNull()
            if (focus != null) {
                host.setFocusedZone(focus)
                onWindowFocusRequested(focus)
            }
        }
        host.awaitPlacement(results, { isOperationCurrent(generation) }) { verified ->
            onStatusMessage(if (verified) "vd_placement_verified" else "vd_placement_failed")
        }
    }

    fun applyWindows(
        expected: Map<String, Pair<String, Rect>>,
        activities: Map<String, String?>,
        generation: Long,
        onResult: (Boolean) -> Unit,
    ) {
        val results = host.applyZones(expected, activities)
        host.awaitPlacement(results, { isOperationCurrent(generation) }) { verified ->
            onResult(verified)
        }
    }

    fun reconcileSceneGeometry(state: ShellStateV3) {
        if (!isActiveForGeometry() || state.windowChangesSuspended || state.isSceneTransitionActive) return
        host.hideEmptyZones()
        if (activeSceneZonesMayBeAwake(state)) {
            host.reconcileExpectedZonesAwake("reconcile_geometry", true)
        }
    }

    fun visibleZones(state: ShellStateV3): Set<String> {
        val profile = presentedProfile(profileProvider(state.appliedSceneId), state.maximizedZoneId)
        val windows = expectedSceneWindows(profile, layoutProvider())
        return host.visibleZones(windows)
    }

    fun restoreAfterPriority(state: ShellStateV3) {
        val profile = presentedProfile(profileProvider(state.appliedSceneId), state.maximizedZoneId)
        val windows = expectedSceneWindows(profile, layoutProvider())
        val visible = windows.filterKeys { it in host.visibleZones(windows) }
        if (visible.isEmpty()) return
        val activities = profile.zones.associate { zone ->
            zone.id to (zone.content as? ContentSpec.AndroidApp)?.activityName
        }
        host.applyZones(visible, activities)
        val focus = state.activeZoneId.takeIf { it in visible.keys } ?: visible.keys.firstOrNull()
        if (focus != null) {
            host.setFocusedZone(focus)
            onWindowFocusRequested(focus)
        }
    }

    fun hideAll() {
        overlays?.veilOverlay?.hideAllImmediate()
        overlays?.zoneFrameOverlay?.hideAll()
        host.hideAll()
    }

    fun hideOverlaysImmediate() {
        overlays?.veilOverlay?.hideAllImmediate()
        overlays?.zoneFrameOverlay?.hideAll()
    }

    fun hideZone(zoneId: String) {
        host.hideZone(zoneId)
    }

    fun releaseInactiveZones(keepZones: Set<String>) {
        host.releaseInactiveZones(keepZones)
    }

    fun activePackageForZone(zoneId: String): String? = host.activePackageForZone(zoneId)

    fun setFocusedZone(zoneId: String?) {
        host.setFocusedZone(zoneId)
    }

    override fun release() {
        overlays?.veilOverlay?.hideAllImmediate()
        host.release()
        overlays?.zoneFrameOverlay?.release()
        overlays = null
    }

    fun activeSceneZonesMayBeAwake(state: ShellStateV3): Boolean =
        isActiveForGeometry() && !state.windowChangesSuspended && !state.accSleeping && !state.isSceneTransitionActive

    fun awaitSceneWindows(
        generation: Long,
        timeoutMs: Long,
        check: () -> Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        val verify = object : Runnable {
            override fun run() {
                if (!isOperationCurrent(generation)) return
                val verified = traceScene("C207.scene.verify", check)
                if (verified || SystemClock.uptimeMillis() >= deadline) {
                    traceScene("C207.scene.publish") { onResult(verified) }
                } else {
                    uiScheduler.postDelayed(this, 120L)
                }
            }
        }
        uiScheduler.post(verify)
    }

    fun zonesToRefocus(
        state: ShellStateV3,
        temporaryMusicSceneId: String?,
        isMusicHidden: (zoneId: String, pkg: String) -> Boolean,
    ): Set<String> {
        val profile = presentedProfile(profileProvider(state.appliedSceneId), state.maximizedZoneId)
        val windows = expectedSceneWindows(profile, layoutProvider())
        val music = windows["media"]
        return if (temporaryMusicSceneId == profile.id && music != null && isMusicHidden("media", music.first)) {
            windows.keys - "media"
        } else windows.keys
    }

    companion object {
        fun zonesToRefocus(
            previousMaximized: String?,
            currentMaximized: String?,
            previousSceneId: String,
            currentSceneId: String,
            zoneIds: Set<String>,
        ): Set<String> {
            if (previousMaximized == currentMaximized && previousSceneId == currentSceneId) return emptySet()
            return zoneIds
        }

        fun presentedProfile(profile: WorkspaceProfile, maximizedZoneId: String?): WorkspaceProfile {
            val zone = profile.zones.firstOrNull { it.id == maximizedZoneId } ?: return profile
            return profile.copy(zones = listOf(zone.copy(fractionPercent = 100)))
        }

        fun presentedProfile(
            profile: WorkspaceProfile,
            maximizedZoneId: String?,
            navFallbackPackage: String?,
        ): WorkspaceProfile {
            val zone = profile.zones.firstOrNull { it.id == maximizedZoneId }
                ?: if (maximizedZoneId == "nav" && navFallbackPackage != null) {
                    com.c207.drive.core.model.ZoneSpec(
                        id = "nav",
                        fractionPercent = 100,
                        content = ContentSpec.AndroidApp(navFallbackPackage),
                    )
                } else null
                ?: return profile
            return profile.copy(zones = listOf(zone.copy(fractionPercent = 100)))
        }

        fun expectedSceneWindows(
            profile: WorkspaceProfile,
            layout: DisplayLayoutSnapshot,
        ): Map<String, Pair<String, Rect>> {
            val packages = profile.zones.associate { zone ->
                zone.id to (zone.content as? ContentSpec.AndroidApp)?.packageName
            }
            return layout.zoneRects(profile).mapNotNull { zone ->
                val packageName = packages[zone.zoneId] ?: return@mapNotNull null
                zone.zoneId to (packageName to Rect(zone.left, zone.top, zone.right, zone.bottom))
            }.toMap()
        }

        private inline fun <T> traceScene(name: String, block: () -> T): T {
            Trace.beginSection(name)
            try {
                return block()
            } finally {
                Trace.endSection()
            }
        }
    }
}

