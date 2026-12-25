package com.c207.drive.system

import android.os.Handler
import android.os.Looper
import com.c207.drive.infra.concurrency.AppScope
import com.c207.drive.domain.debug.DebugEndpoint
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

open class DebugDiagnosticsOwner(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DebugEndpoint {
    private val lock = Any()
    private val scope = AppScope(ioDispatcher)

    @Volatile private var server: DebugHttpServer? = null
    @Volatile private var recorder: DebugRecorder? = null
    @Volatile private var snapshotProvider: () -> String = { "{}" }
    @Volatile private var uiCallback: (() -> Unit)? = null

    open fun attachUi(onStateChanged: () -> Unit) {
        uiCallback = onStateChanged
    }

    open fun detachUi() {
        uiCallback = null
    }

    open fun detachCallbacks() {
        detachUi()
    }

    open fun startHttpIfEnabled(
        enabled: Boolean,
        snapshot: () -> String,
        onStateChanged: () -> Unit = NOOP,
    ) {
        if (onStateChanged !== NOOP) uiCallback = onStateChanged
        snapshotProvider = snapshot
        if (!enabled) {
            val changed = stopHttpInternal()
            if (changed) notifyStateChanged()
            return
        }
        val changed = synchronized(lock) {
            val current = server
            if (current != null && current.isRunning()) {
                false
            } else {
                server?.let { runCatching { it.stop() } }
                server = null
                val created = DebugHttpServer(
                    port = 8765,
                    bindHost = "127.0.0.1",
                    snapshot = { snapshotProvider() },
                    ioDispatcher = ioDispatcher,
                )
                try {
                    created.start()
                    server = created
                    true
                } catch (_: Throwable) {
                    runCatching { created.stop() }
                    server = null
                    false
                }
            }
        }
        if (changed) notifyStateChanged()
    }

    open fun stopHttp(onStateChanged: () -> Unit = NOOP) {
        if (onStateChanged !== NOOP) uiCallback = onStateChanged
        val changed = stopHttpInternal()
        if (changed) notifyStateChanged()
    }

    private fun stopHttpInternal(): Boolean {
        val toStop = synchronized(lock) {
            val current = server ?: return false
            server = null
            current
        }
        runCatching { toStop.stop() }
        return true
    }

    open fun startRecorder(dir: File): DebugRecorder {
        val created = DebugRecorder(dir = dir)
        val old = synchronized(lock) {
            val prev = recorder
            recorder = created
            prev
        }
        old?.let { runCatching { it.stop() } }
        created.start()
        return created
    }

    open fun stopRecorder() {
        val toStop = synchronized(lock) {
            val current = recorder ?: return
            recorder = null
            current
        }
        runCatching { toStop.stop() }
    }

    open fun appendRecorderLine(line: String) {
        val rec = recorder ?: return
        if (!rec.isRunning()) return
        scope.coroutineScope.launch {
            runCatching { rec.append(line) }
        }
    }

    override fun isRunning(): Boolean = server?.isRunning() == true

    open fun recorder(): DebugRecorder? = recorder

    open fun httpServer(): DebugHttpServer? = server

    open fun isHttpRunning(): Boolean = server?.isRunning() == true

    override fun release() {
        stopHttpInternal()
        stopRecorder()
        scope.release()
    }

    private fun notifyStateChanged() {
        val callback = uiCallback ?: return
        runCatching {
            val looper = Looper.getMainLooper()
            if (Looper.myLooper() == looper) {
                callback()
            } else {
                Handler(looper).post { runCatching { callback() } }
            }
        }.onFailure {
            runCatching { callback() }
        }
    }

    private companion object {
        private val NOOP: () -> Unit = {}
    }
}
