package com.c207.drive.ui.controllers

import android.content.Context
import android.graphics.Rect
import android.view.ViewGroup
import android.widget.FrameLayout
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.settings.DriveSettings
import com.c207.drive.windowing.VirtualDisplayZoneHost
import com.c207.drive.windowing.ZoneFrameOverlay
import com.c207.drive.windowing.ZoneTransitionVeilOverlay
import java.util.concurrent.atomic.AtomicLong

class VdHostController(
    private val context: Context,
    private val settingsProvider: () -> DriveSettings,
    private val layoutProvider: () -> DisplayLayoutSnapshot = { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE },
    private val profileResolver: (String) -> WorkspaceProfile = { id -> BuiltInProfiles.byId(id) },
    private val onZoneClosedListener: ((String) -> Unit)? = null,
    private val onZoneTouchedListener: ((String) -> Unit)? = null,
) {
    var vdHost: VirtualDisplayZoneHost? = null
        private set
    private var rootContainer: FrameLayout? = null
    private var zoneWindowController: ZoneWindowController? = null
    private var zoneFrameOverlay: ZoneFrameOverlay? = null
    private var veilOverlay: ZoneTransitionVeilOverlay? = null
    private val sceneGeneration = AtomicLong(0L)
    private var lastAppliedWindows: Map<String, Pair<String, Rect>> = emptyMap()
    private var lastActivities: Map<String, String?> = emptyMap()
    private var pending: ((Boolean?) -> Unit)? = null
    val inTransition get() = pending != null
    private var pendingExplicitProfileId: String? = null

    var activeProfileId: String? = null
        private set

    fun createContainer(): FrameLayout {
        val existing = rootContainer
        if (existing != null && vdHost != null) {
            (existing.parent as? ViewGroup)?.removeView(existing)
            return existing
        }
        val container = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootContainer = container
        if (vdHost == null) {
            val host = VirtualDisplayZoneHost(
                context,
                container,
                onZoneTouched = { zoneId ->
                    vdHost?.setFocusedZone(zoneId)
                    onZoneTouchedListener?.invoke(zoneId)
                },
                onZoneClosed = { zoneId ->
                    vdHost?.hideZone(zoneId)
                    onZoneClosedListener?.invoke(zoneId)
                }
            )
            host.setDensityDpi(settingsProvider().vdDpi)
            vdHost = host
            val frameOverlay = runCatching { ZoneFrameOverlay(context) }.getOrNull()
            val transitionVeil = runCatching { ZoneTransitionVeilOverlay(context) }.getOrNull()
            zoneFrameOverlay = frameOverlay
            veilOverlay = transitionVeil
            val controller = ZoneWindowController(
                host = host,
                profileProvider = profileResolver,
                isOperationCurrent = { gen -> gen == sceneGeneration.get() },
                layoutProvider = layoutProvider
            )
            if (frameOverlay != null && transitionVeil != null) {
                controller.bind(ZoneOverlayViews(frameOverlay, transitionVeil))
            }
            zoneWindowController = controller
        }
        return container
    }

    fun requestExplicitProfile(profileId: String) {
        pendingExplicitProfileId = profileId
        applyProfile(profileId)
    }

    fun applyDefaultSceneIfPossible(host: VirtualDisplayZoneHost? = vdHost) {
        val target = pendingExplicitProfileId ?: activeProfileId ?: settingsProvider().activeProfileId
        applyProfile(target, host)
    }

    fun computeExpectedWindows(
        profile: WorkspaceProfile,
        layout: DisplayLayoutSnapshot = layoutProvider(),
        settings: DriveSettings = settingsProvider(),
    ): Map<String, Pair<String, Rect>> = resolveZonePackages(profile, layout, settings)

    private fun resolveZonePackages(
        profile: WorkspaceProfile,
        layout: DisplayLayoutSnapshot,
        settings: DriveSettings,
    ): Map<String, Pair<String, Rect>> {
        val resolved = linkedMapOf<String, Pair<String, Rect>>()
        val zonesById = profile.zones.associateBy { it.id }
        for (rect in layout.zoneRects(profile)) {
            val spec = zonesById[rect.zoneId] ?: continue
            val pkg = when (val content = spec.content) {
                is ContentSpec.AndroidApp -> content.packageName.ifBlank { fallbackPackageForZone(spec.id, settings) }
                else -> null
            } ?: continue
            resolved[rect.zoneId] = pkg to Rect(rect.left, rect.top, rect.right, rect.bottom)
        }
        return resolved
    }

    private fun fallbackPackageForZone(zoneId: String, settings: DriveSettings): String? {
        return when (zoneId) {
            "nav" -> settings.defaultNavPackage.takeIf { it.isNotBlank() }
            "media" -> settings.preferredMediaPackage?.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    fun applyProfile(profileId: String, host: VirtualDisplayZoneHost? = vdHost) {
        if (host !== vdHost) return
        transition(profileResolver(profileId), settingsProvider()) {}
    }

    /** true = verified, false = failed, null = superseded by lifecycle or another request. */
    fun transition(profile: WorkspaceProfile, settings: DriveSettings, complete: (Boolean?) -> Unit) {
        val host = vdHost ?: return complete(false)
        val controller = zoneWindowController ?: return complete(false)
        val expected = computeExpectedWindows(profile, layoutProvider(), settings)
        val activities = profile.zones.associate { it.id to (it.content as? ContentSpec.AndroidApp)?.activityName }
        val gen = sceneGeneration.incrementAndGet()
        // Preserve the last confirmed placement across a burst of competing requests.
        if (pending == null) {
            val visible = controller.visibleZoneIds(lastAppliedWindows)
            lastAppliedWindows = lastAppliedWindows.filterKeys { it in visible }
        }
        pending?.invoke(null)
        pending = complete
        val previous = lastAppliedWindows
        val oldDensity = settingsProvider().vdDpi
        fun finish(success: Boolean, recovered: Boolean = true) {
            if (gen != sceneGeneration.get() || pending == null) return
            pending = null
            pendingExplicitProfileId = null
            if (success) {
                activeProfileId = profile.id
                lastAppliedWindows = expected
                lastActivities = activities
            } else {
                host.setDensityDpi(oldDensity)
                if (!recovered) {
                    activeProfileId = null
                    lastAppliedWindows = emptyMap()
                    lastActivities = emptyMap()
                }
            }
            complete(success)
        }
        try {
            host.setDensityDpi(settings.vdDpi)
            controller.applySceneTransition(
                expected = expected,
                activities = activities,
                previousVisible = previous,
                rollbackActivities = lastActivities,
                generation = gen,
                onFirstResult = { if (!it) host.setDensityDpi(oldDensity) },
                onCommit = { finish(true) },
                onRollback = { recovered -> finish(false, recovered) },
            )
        } catch (error: RuntimeException) {
            if (pending == null) throw error
            android.util.Log.w("VdHost", "Scene placement failed", error)
            host.setDensityDpi(oldDensity)
            val rollback = runCatching { host.applyZones(previous, lastActivities) }.getOrNull()
            if (rollback == null) finish(false, false)
            else host.awaitPlacement(rollback, { gen == sceneGeneration.get() }) { finish(false, it) }
        }
    }

    fun reconcile() {
        if (!inTransition) zoneWindowController?.reconcileSceneGeometry(com.c207.drive.shell.v3.ShellStateV3())
    }

    fun restoreCurrentScene(pendingIntentProfileId: String? = null) {
        val target = pendingIntentProfileId?.takeIf { it.isNotBlank() }
            ?: pendingExplicitProfileId
            ?: activeProfileId
            ?: settingsProvider().activeProfileId
        applyProfile(target)
    }

    fun setZoneFrameModernTrim(accentColor: Int?) {
        zoneFrameOverlay?.useModernTrim(accentColor)
    }

    fun currentGeneration(): Long = sceneGeneration.get()

    fun stop() {
        sceneGeneration.incrementAndGet()
        val cancelled = pending
        pending = null
        pendingExplicitProfileId = null
        zoneWindowController?.stop()
        cancelled?.invoke(null)
    }

    fun release() {
        stop()
        val controller = zoneWindowController
        if (controller != null) {
            runCatching { controller.release() }
        } else {
            runCatching { vdHost?.release() }
        }
        zoneFrameOverlay?.hideAll()
        veilOverlay?.hideAllImmediate()
        runCatching { zoneFrameOverlay?.release() }
        zoneFrameOverlay = null
        veilOverlay = null
        vdHost = null
        rootContainer = null
        zoneWindowController = null
        activeProfileId = null
        pendingExplicitProfileId = null
        lastAppliedWindows = emptyMap()
    }
}
