package com.c207.drive.ui.controllers

import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.media.MusicAutostartGateway
import com.c207.drive.shell.v3.ShellStateV3

internal class MediaAutostartCoordinator(
    private val controller: MusicAutostartGateway,
    private val getState: () -> ShellStateV3,
) : LifecycleBound {

    override fun start() = Unit

    override fun stop() {
        controller.cancel()
    }

    fun onResume(accSleeping: Boolean) {
        if (accSleeping) return
        controller.onLauncherReady()
    }

    fun onSceneApplied(@Suppress("UNUSED_PARAMETER") sceneId: String) {
        if (getState().accSleeping) return
        controller.onLauncherReady()
    }

    fun onMusicVisibilityChanged(@Suppress("UNUSED_PARAMETER") visible: Boolean) {
        // Visibility hysteresis is computed by MainActivity; coordinator keeps the hook
        // so music-autostart wiring stays centralized without changing trigger policy.
    }

    fun onAccSleepStarted() {
        controller.onAccSleepStarted()
    }

    fun onAccWake() {
        if (getState().accSleeping) return
        controller.onLauncherReady()
    }

    fun onLauncherReady() {
        if (getState().accSleeping) return
        controller.onLauncherReady()
    }

    fun onUserPaused() {
        controller.onUserPaused()
    }

    fun onPlaybackStarted() {
        controller.onPlaybackStarted()
    }

    fun onSettingChanged() {
        controller.onSettingChanged()
    }

    fun cancel() {
        controller.cancel()
    }

    fun diagnosticsSummary(): String = controller.diagnosticsSummary()
}
