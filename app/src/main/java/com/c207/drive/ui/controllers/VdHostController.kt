package com.c207.drive.ui.controllers

import android.content.Context
import android.graphics.Rect
import android.widget.FrameLayout
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.settings.DriveSettings
import com.c207.drive.windowing.VirtualDisplayZoneHost
import com.c207.drive.windowing.ZoneFrameOverlay
import com.c207.drive.windowing.ZoneTransitionVeilOverlay

class VdHostController(
    private val context: Context,
    private val settingsProvider: () -> DriveSettings,
) {
    var vdHost: VirtualDisplayZoneHost? = null
        private set
    private var zoneWindowController: ZoneWindowController? = null
    private var zoneFrameOverlay: ZoneFrameOverlay? = null
    private var veilOverlay: ZoneTransitionVeilOverlay? = null
    private var sceneGeneration: Long = 0L
    private var lastAppliedWindows: Map<String, Pair<String, Rect>> = emptyMap()

    fun createContainer(): FrameLayout {
        val container = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        if (vdHost == null) {
            val host = VirtualDisplayZoneHost(
                context,
                container,
                onZoneTouched = { zoneId -> vdHost?.setFocusedZone(zoneId) },
                onZoneClosed = { zoneId -> vdHost?.hideZone(zoneId) }
            )
            host.setDensityDpi(settingsProvider().vdDpi)
            vdHost = host
            zoneWindowController = ZoneWindowController(
                host = host,
                profileProvider = { id -> BuiltInProfiles.byId(id) },
                isOperationCurrent = { gen -> gen == sceneGeneration }
            )
            container.post { applyDefaultSceneIfPossible(host) }
        }
        return container
    }

    fun applyDefaultSceneIfPossible(host: VirtualDisplayZoneHost? = vdHost) {
        applyProfile(settingsProvider().activeProfileId, host)
    }

    fun applyProfile(profileId: String, host: VirtualDisplayZoneHost? = vdHost) {
        if (host == null) return
        val controller = zoneWindowController ?: return
        val settings = settingsProvider()
        val profile = BuiltInProfiles.byId(profileId)
        val metrics = context.resources.displayMetrics
        val w = metrics.widthPixels.coerceAtLeast(1)
        val h = metrics.heightPixels.coerceAtLeast(1)
        val expected = linkedMapOf<String, Pair<String, Rect>>()
        val zones = profile.zones
        if (zones.size >= 2) {
            val leftZone = zones[0]
            val rightZone = zones[1]
            val leftW = (w * (leftZone.fractionPercent / 100f)).toInt().coerceIn(1, (w - 1).coerceAtLeast(1))
            val nav = settings.defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }
            val media = settings.preferredMediaPackage?.takeIf { it.isNotBlank() } ?: "com.yandex.music"
            expected[leftZone.id] = nav to Rect(0, 0, leftW, h)
            expected[rightZone.id] = media to Rect(leftW, 0, w, h)
        } else if (zones.size == 1) {
            val z = zones[0]
            val nav = settings.defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }
            expected[z.id] = nav to Rect(0, 0, w, h)
        }
        if (expected.isNotEmpty()) {
            val gen = ++sceneGeneration
            val previous = lastAppliedWindows
            runCatching {
                controller.applySceneTransition(
                    expected = expected,
                    activities = emptyMap(),
                    previousVisible = previous,
                    rollbackActivities = emptyMap(),
                    generation = gen,
                    onCommit = {
                        activeProfileId = profile.id
                        lastAppliedWindows = expected
                    },
                    onRollback = { recovered ->
                        if (!recovered) activeProfileId = null
                    }
                )
            }
        }
    }

    fun restoreCurrentScene() {
        applyProfile(activeProfileId ?: settingsProvider().activeProfileId)
    }

    var activeProfileId: String? = null
        private set

    fun stop() {
        zoneWindowController?.stop()
    }

    fun release() {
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
        zoneWindowController = null
        activeProfileId = null
        lastAppliedWindows = emptyMap()
    }
}
