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
    private val readVisible: (() -> Boolean)? = null,
    private val schedule: (Runnable, Long) -> Unit = { _, _ -> },
    private val cancelTask: (Runnable) -> Unit = {},
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
) : LifecycleBound {

    private var pending: Runnable? = null
    private var candidate: Boolean? = null
    private fun cancelVisibility() {
        pending?.let(cancelTask)
        pending = null
        candidate = null
        visibilityHysteresis.forceImmediate(visibilityHysteresis.current(), 0L)
    }

    override fun start() = Unit

    override fun stop() {
        cancelVisibility()
        controller.cancel()
    }

    fun onResume(accSleeping: Boolean) {
        if (accSleeping) return
        controller.onLauncherReady()
    }

    fun onSceneApplied(@Suppress("UNUSED_PARAMETER") sceneId: String) {
        if (getState().windowChangesSuspended) return
        controller.onLauncherReady()
    }

    fun onMusicVisibilityChanged(visible: Boolean, nowMs: Long = clockMs()): ObservedVisibility {
        val observed = if (visible) ObservedVisibility.VISIBLE else ObservedVisibility.HIDDEN
        if (candidate != visible) {
            pending?.let(cancelTask)
            pending = null
            candidate = visible
        }
        val previous = visibilityHysteresis.current()
        val stable = visibilityHysteresis.update(observed, nowMs)
        if (previous != stable && stable == ObservedVisibility.HIDDEN && !getState().windowChangesSuspended) {
            controller.onLauncherReady()
        }
        if (stable != observed && pending == null && !getState().windowChangesSuspended) {
            pending = Runnable {
                pending = null
                if (candidate == visible) onMusicVisibilityChanged(readVisible?.invoke() ?: visible)
            }.also { schedule(it, 220L) }
        }
        return stable
    }

    fun currentMusicVisibility(): ObservedVisibility = visibilityHysteresis.current()

    fun onAccSleepStarted() {
        cancelVisibility()
        controller.onAccSleepStarted()
    }

    fun onAccWake() {
        if (getState().windowChangesSuspended) return
        controller.onLauncherReady()
    }

    fun onLauncherReady() {
        if (getState().windowChangesSuspended) return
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
        cancelVisibility()
        controller.cancel()
    }

    fun diagnosticsSummary(): String = controller.diagnosticsSummary()
}
