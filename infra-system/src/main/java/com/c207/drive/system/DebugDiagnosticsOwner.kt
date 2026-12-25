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
    private val mainPoster: (Runnable) -> Unit = ::defaultMainPoster,
    private val httpPort: Int = DebugHttpServer.DEFAULT_PORT,
    private val onError: (String, Throwable) -> Unit = { msg, err ->
        runCatching { android.util.Log.w(TAG, msg, err) }
    },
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

    /** Releasing an older Activity must not detach the new Activity's callback. */
    fun detachIfCurrent(callback: () -> Unit, releasing: Boolean) {
        if (uiCallback != null && uiCallback !== callback) return
        if (releasing) detachCallbacks() else detachUi()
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
        snapshotProvider = snapshot
        if (!enabled) {
            val changed = stopHttpInternal()
            if (changed) notifyStateChanged(onStateChanged)
            return
        }
        val changed = synchronized(lock) {
            val current = server
            if (current != null && current.isRunning()) {
                false
            } else {
                server?.let { runCatching { it.stop() }.onFailure { err -> onError("stop previous http server", err) } }
                server = null
                val created = DebugHttpServer(
                    port = httpPort,
                    bindHost = "127.0.0.1",
                    snapshot = { snapshotProvider() },
                    ioDispatcher = ioDispatcher,
                )
                try {
                    created.start()
                    server = created
                    true
                } catch (t: Throwable) {
                    onError("start debug http server", t)
                    runCatching { created.stop() }.onFailure { err -> onError("cleanup failed http server", err) }
                    server = null
                    false
                }
            }
        }
        if (changed) notifyStateChanged(onStateChanged)
    }

    open fun stopHttp(onStateChanged: () -> Unit = NOOP) {
        val changed = stopHttpInternal()
        if (changed) notifyStateChanged(onStateChanged)
    }

    private fun stopHttpInternal(): Boolean {
        val toStop = synchronized(lock) {
            val current = server ?: return false
            server = null
            current
        }
        runCatching { toStop.stop() }.onFailure { onError("stop debug http server", it) }
        return true
    }

    open fun startRecorder(dir: File): DebugRecorder {
        val created = DebugRecorder(dir = dir)
        val old = synchronized(lock) {
            val prev = recorder
            recorder = created
            prev
        }
        old?.let { runCatching { it.stop() }.onFailure { err -> onError("stop previous recorder", err) } }
        created.start()
        return created
    }

    open fun stopRecorder() {
        val toStop = synchronized(lock) {
            val current = recorder ?: return
            recorder = null
            current
        }
        runCatching { toStop.stop() }.onFailure { onError("stop debug recorder", it) }
    }

    open fun appendRecorderLine(line: String) {
        val rec = recorder ?: return
        if (!rec.isRunning()) return
        scope.coroutineScope.launch {
            runCatching { rec.append(line) }.onFailure { onError("append recorder line", it) }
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

    private fun notifyStateChanged(onStateChanged: () -> Unit = NOOP) {
        val uiCb = uiCallback
        val hasAction = uiCb != null || onStateChanged !== NOOP
        if (!hasAction) return
        mainPoster(Runnable {
            uiCb?.takeIf { it === uiCallback }?.let { cb ->
                runCatching { cb() }.onFailure { onError("uiCallback failed", it) }
            }
            if (onStateChanged !== NOOP) {
                runCatching { onStateChanged() }.onFailure { onError("onStateChanged failed", it) }
            }
        })
    }

    private companion object {
        private const val TAG = "DebugDiagnosticsOwner"
        private val NOOP: () -> Unit = {}

        private fun defaultMainPoster(action: Runnable) {
            runCatching {
                val looper = Looper.getMainLooper()
                if (Looper.myLooper() == looper) {
                    action.run()
                } else {
                    Handler(looper).post(action)
                }
            }.onFailure {
                action.run()
            }
        }
    }
}
