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
                isOperationCurrent = { true }
            )
            container.post { applyDefaultSceneIfPossible(host) }
        }
        return container
    }

    fun applyDefaultSceneIfPossible(host: VirtualDisplayZoneHost? = vdHost) {
        val hst = host ?: return
        val metrics = context.resources.displayMetrics
        val w = metrics.widthPixels.coerceAtLeast(1)
        val h = metrics.heightPixels.coerceAtLeast(1)
        val leftW = (w * 0.7f).toInt().coerceIn(1, (w - 1).coerceAtLeast(1))
        val settings = settingsProvider()
        val nav = settings.defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }
        val media = settings.preferredMediaPackage?.takeIf { it.isNotBlank() } ?: "com.yandex.music"
        val expected = linkedMapOf(
            "nav" to (nav to Rect(0, 0, leftW, h)),
            "media" to (media to Rect(leftW, 0, w, h))
        )
        runCatching { hst.applyZones(expected) }
    }

    fun release() {
        runCatching { vdHost?.release() }
        zoneFrameOverlay?.hideAll()
        veilOverlay?.hideAllImmediate()
        runCatching { zoneFrameOverlay?.release() }
        zoneFrameOverlay = null
        veilOverlay = null
        vdHost = null
        zoneWindowController = null
    }
}
