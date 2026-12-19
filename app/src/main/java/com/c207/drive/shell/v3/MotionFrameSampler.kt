package com.c207.drive.shell.v3

import android.view.View
import android.view.ViewTreeObserver
import androidx.core.view.doOnAttach

/** Observes existing draws during transitions without requesting additional frames. */
internal class MotionFrameSampler {
    private val policy = MotionLoadPolicy()
    private val observedViews = mutableListOf<View>()
    private var sampleUntilNs = Long.MIN_VALUE
    private var refreshPeriodNs = 18_181_818L
    private val listener = ViewTreeObserver.OnDrawListener {
        val nowNs = System.nanoTime()
        if (nowNs < sampleUntilNs) policy.onDraw(nowNs, refreshPeriodNs)
    }

    fun observe(vararg views: View) {
        for (view in views) {
            observedViews.add(view)
            view.doOnAttach { it.viewTreeObserver.addOnDrawListener(listener) }
        }
    }

    fun watch(refreshPeriodNs: Long, durationMs: Long = 450L) {
        this.refreshPeriodNs = refreshPeriodNs
        val nowNs = System.nanoTime()
        if (nowNs >= sampleUntilNs) policy.beginBurst()
        sampleUntilNs = nowNs + durationMs * 1_000_000L
    }

    fun modeFor(preferred: MotionMode): MotionMode = policy.modeFor(preferred, System.nanoTime())

    fun reset() {
        sampleUntilNs = Long.MIN_VALUE
        policy.reset()
    }

    fun release() {
        reset()
        for (view in observedViews) {
            val observer = view.viewTreeObserver
            if (observer.isAlive) observer.removeOnDrawListener(listener)
        }
        observedViews.clear()
    }
}
