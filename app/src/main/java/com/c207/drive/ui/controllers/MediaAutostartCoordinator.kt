package com.c207.drive.ui.controllers

import android.os.SystemClock
import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.media.MusicAutostartGateway
import com.c207.drive.shell.v3.ObservedVisibility
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.shell.v3.VisibilityHysteresis

internal class MediaAutostartCoordinator(
    private val controller: MusicAutostartGateway,
    private val getState: () -> ShellStateV3,
    private val visibilityHysteresis: VisibilityHysteresis = VisibilityHysteresis(holdMs = 220L),
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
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

    fun onMusicVisibilityChanged(visible: Boolean, nowMs: Long = clockMs()): ObservedVisibility {
        val observed = if (visible) ObservedVisibility.VISIBLE else ObservedVisibility.HIDDEN
        val previous = visibilityHysteresis.current()
        val stable = visibilityHysteresis.update(observed, nowMs)
        if (previous != stable && stable == ObservedVisibility.HIDDEN && !getState().accSleeping) {
            controller.onLauncherReady()
        }
        return stable
    }

    fun currentMusicVisibility(): ObservedVisibility = visibilityHysteresis.current()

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
