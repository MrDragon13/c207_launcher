package com.c207.drive.ui.controllers

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import com.c207.drive.core.model.VehicleState
import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.journal.SignalRow
import com.c207.drive.settings.DriveSettings
import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.DebugSnapshotFormatter
import com.c207.drive.system.DiagnosticsExporter
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class DebugToolsController(
    private val context: Context,
    private val diagnosticsOwner: DebugDiagnosticsOwner,
    private val getSettings: () -> DriveSettings,
    private val setSettings: (DriveSettings) -> Unit,
    private val onMessage: (String) -> Unit,
    private val stateSupplier: () -> VehicleState = { VehicleState() },
    private val candidatesSupplier: (Long) -> List<SignalRow> = { emptyList() },
    private val diagnosticsSummarySupplier: () -> String = { "" },
    private val diagnosticsEventsSupplier: () -> String = { "" },
    private val vdSummarySupplier: () -> String = { "" },
    private val eventServiceStatusSupplier: () -> String = { "IEventService: n/a" },
    private val eventServiceEventsSupplier: () -> String = { "no_events" },
    private val sysVarSnapshotSupplier: () -> String = { "" },
    private val sensorSnapshotSupplier: () -> String = { "" },
    private val memorySnapshotSupplier: () -> String = { "" },
    private val adbStatusSupplier: () -> String = { "" },
    private val runOnUi: (Runnable) -> Unit = { r ->
        val looper = Looper.getMainLooper()
        if (Looper.myLooper() == looper) r.run() else Handler(looper).post(r)
    },
    private val isUiAlive: () -> Boolean = { true },
    private val onStatusChanged: () -> Unit = {},
    private val onBeforeShare: () -> Unit = {},
) : LifecycleBound {

    private data class DebugRecordSnapshot(
        val state: VehicleState,
        val candidates: List<SignalRow>,
        val nowMs: Long,
        val httpEnabled: Boolean,
        val httpRunning: Boolean,
        val recording: Boolean,
        val recordFile: String?,
    )

    private val debugSnapshotRef = AtomicReference(
        DebugRecordSnapshot(
            state = VehicleState(),
            candidates = emptyList(),
            nowMs = 0L,
            httpEnabled = false,
            httpRunning = false,
            recording = false,
            recordFile = null,
        )
    )
    @Volatile private var lastDebugRecordAtMs: Long = 0L
    @Volatile private var lastDebugRecordSignature: String = ""
    private val debugRecordLineCount = AtomicLong(0L)
    @Volatile private var lastDiagReport: File? = null
    private val bgExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    fun toggleRecorder(): Boolean {
        if (diagnosticsOwner.recorder()?.isRunning() == true) stopDebugRecorder() else startDebugRecorder()
        refreshUi()
        return isRecording()
    }

    private val uiCallback: () -> Unit = {
        runOnUi {
            if (!isUiAlive()) return@runOnUi
            publishSnapshot(stateSupplier(), android.os.SystemClock.elapsedRealtime())
            updateDebugButtons()
            refreshInfoText()
        }
    }

    override fun start() {
        diagnosticsOwner.attachUi(uiCallback)
        refreshUi()
    }

    override fun stop() {
        // detach UI callbacks only
        diagnosticsOwner.detachIfCurrent(uiCallback, releasing = false)
    }

    override fun release() {
        // detach UI callbacks only; NEVER stop diagnostics owner
        diagnosticsOwner.detachIfCurrent(uiCallback, releasing = true)
        bgExecutor.shutdownNow()
    }

    fun onSettingsChanged(@Suppress("UNUSED_PARAMETER") settings: DriveSettings) {
        refreshUi()
        syncHttp()
    }

    fun publishSnapshot(state: VehicleState, nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        val recorder = diagnosticsOwner.recorder()
        val recorderRunning = recorder?.isRunning() == true
        val serverRunning = diagnosticsOwner.isHttpRunning()
        val needsCandidates = recorderRunning || serverRunning
        val candidates = if (needsCandidates) {
            runCatching { candidatesSupplier(nowMs) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val snap = DebugRecordSnapshot(
            state = state,
            candidates = candidates,
            nowMs = nowMs,
            httpEnabled = getSettings().debugHttpEnabled,
            httpRunning = serverRunning,
            recording = recorderRunning,
            recordFile = recorder?.currentFile()?.name
        )
        debugSnapshotRef.set(snap)
        maybeRecordDebugSnapshot(snap)
    }

    fun exportDiagnostics(shareAfter: Boolean) {
        val existing = lastDiagReport?.takeIf { shareAfter && it.exists() }
        if (existing != null) {
            shareDiagFile(existing)
            return
        }
        val summary = diagnosticsSummarySupplier()
        val events = diagnosticsEventsSupplier()
        onMessage("Сбор диагностики...")
        runCatching {
            bgExecutor.execute {
                val result = runCatching {
                DiagnosticsExporter.collectAndSave(
                    context = context,
                    summaryText = summary,
                    eventsText = events,
                    vdSummary = vdSummarySupplier(),
                    eventServiceStatus = eventServiceStatusSupplier(),
                    eventServiceEvents = eventServiceEventsSupplier(),
                    sysVarSnapshot = sysVarSnapshotSupplier(),
                    sensorSnapshot = sensorSnapshotSupplier(),
                    memorySnapshot = memorySnapshotSupplier(),
                    adbStatus = adbStatusSupplier()
                )
            }
            runOnUi {
                if (!isUiAlive()) return@runOnUi
                result.onSuccess { rep ->
                    lastDiagReport = rep.shareFile
                    val kb = (rep.sizeBytes / 1024L).coerceAtLeast(1L)
                    val where = if (rep.downloadsPath != null) "Download/${rep.shareFile.name}" else rep.shareFile.name
                    val ksuShort = if (rep.ksuUidOutput.contains("uid=0")) "ksu: root OK" else "ksu: ${rep.ksuUidOutput.take(28)}"
                    onMessage("ОК ${kb} КБ → $where ($ksuShort)")
                    if (shareAfter) shareDiagFile(rep.shareFile)
                }.onFailure { err ->
                    onMessage("Ошибка сбора диагностики: ${err.message}")
                }
            }
            }
        }.onFailure { err ->
            onMessage("Ошибка сбора диагностики: ${err.message}")
        }
    }

    fun syncHttp() {
        val snapshots = debugSnapshotRef
        diagnosticsOwner.startHttpIfEnabled(
            enabled = getSettings().debugHttpEnabled,
            snapshot = { buildDebugSnapshotJson(snapshots.get()) },
            onStateChanged = {
                runOnUi {
                    if (!isUiAlive()) return@runOnUi
                    publishSnapshot(stateSupplier(), android.os.SystemClock.elapsedRealtime())
                    updateDebugButtons()
                    refreshInfoText()
                }
            }
        )
        publishSnapshot(stateSupplier(), android.os.SystemClock.elapsedRealtime())
        updateDebugButtons()
    }

    fun stopHttp() {
        diagnosticsOwner.stopHttp {
            runOnUi {
                if (!isUiAlive()) return@runOnUi
                publishSnapshot(stateSupplier(), android.os.SystemClock.elapsedRealtime())
                updateDebugButtons()
                refreshInfoText()
            }
        }
        publishSnapshot(stateSupplier(), android.os.SystemClock.elapsedRealtime())
    }

    fun debugStatusLine(): String {
        val server = diagnosticsOwner.httpServer()
        val recorder = diagnosticsOwner.recorder()
        val serverState = if (server?.isRunning() == true) "ON :${server.listeningPort()}" else "OFF"
        val recState = if (recorder?.isRunning() == true) "ON (${recorder.currentFile()?.name ?: "-"})" else "OFF"
        val hint = if (getSettings().debugHttpEnabled) "adb forward tcp:8765 tcp:8765" else "adb forward tcp:8765 tcp:8765 (disabled)"
        return "Debug HTTP: $serverState | REC: $recState | $hint"
    }

    fun isHttpEnabledForTest(): Boolean = getSettings().debugHttpEnabled

    fun isRecording(): Boolean = diagnosticsOwner.recorder()?.isRunning() == true

    fun startRecording() {
        startDebugRecorder()
        updateDebugButtons()
        refreshInfoText()
    }

    fun stopRecording() {
        stopDebugRecorder()
        updateDebugButtons()
        refreshInfoText()
    }

    private fun startDebugRecorder() {
        if (diagnosticsOwner.recorder()?.isRunning() == true) return
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "debug")
        diagnosticsOwner.startRecorder(dir)
        lastDebugRecordAtMs = 0L
        lastDebugRecordSignature = ""
        debugRecordLineCount.set(0L)
        publishSnapshot(stateSupplier(), android.os.SystemClock.elapsedRealtime())
    }

    private fun stopDebugRecorder() {
        diagnosticsOwner.stopRecorder()
        publishSnapshot(stateSupplier(), android.os.SystemClock.elapsedRealtime())
    }

    /** ADB-friendly toggle: `adb shell am start -n com.c207.drive/.MainActivity -a com.c207.drive.action.DEBUG --ez http true --ez rec true` */
    fun handleDebugIntent(intent: android.content.Intent?) {
        if (intent?.action != "com.c207.drive.action.DEBUG") return
        if (intent.hasExtra("http")) {
            val enabled = intent.getBooleanExtra("http", getSettings().debugHttpEnabled)
            if (enabled != getSettings().debugHttpEnabled) {
                setSettings(getSettings().copy(debugHttpEnabled = enabled))
            }
            syncHttp()
        }
        if (intent.hasExtra("rec")) {
            val wantRec = intent.getBooleanExtra("rec", isRecording())
            val running = isRecording()
            if (wantRec && !running) startRecording() else if (!wantRec && running) stopRecording()
        }
        onMessage("Debug: http=${getSettings().debugHttpEnabled} rec=${isRecording()}")
    }

    private fun maybeRecordDebugSnapshot(snap: DebugRecordSnapshot) {
        val recorder = diagnosticsOwner.recorder() ?: return
        if (!recorder.isRunning()) return
        val signature = buildString {
            append(snap.state.speedKmh.value); append('|')
            append(snap.state.rpm.value); append('|')
            append(snap.state.gearLabel.value); append('|')
            append(snap.state.centralLock.value); append('|')
            append(snap.state.doorAnyOpen.value); append('|')
            append(snap.state.interiorLightOn.value); append('|')
            append(snap.state.leftTurn.value); append('|')
            append(snap.state.rightTurn.value); append('|')
            append(snap.state.lowBeam.value); append('|')
            append(snap.state.highBeam.value); append('|')
            append(snap.state.parkGear.value); append('|')
            append(snap.candidates.size)
        }
        val now = snap.nowMs
        val age = now - lastDebugRecordAtMs
        if (age < 1000L && signature == lastDebugRecordSignature) return
        if (age < 250L) return
        lastDebugRecordAtMs = now
        lastDebugRecordSignature = signature
        try {
            val payload = DebugSnapshotFormatter.format(snap.state, snap.candidates, snap.nowMs)
            val line = DebugSnapshotFormatter.formatNdjsonLine("state", payload, snap.nowMs)
            diagnosticsOwner.appendRecorderLine(line)
            debugRecordLineCount.incrementAndGet()
        } catch (_: Exception) {
        }
    }

    private fun updateDebugButtons() = Unit

    private fun refreshInfoText() {
        onStatusChanged()
    }

    private fun refreshUi() {
        updateDebugButtons()
        refreshInfoText()
    }

    private fun shareDiagFile(file: File) {
        runCatching {
            val intent = DiagnosticsExporter.buildShareIntent(context, file)
            onBeforeShare()
            if (context is android.app.Activity) {
                context.startActivity(android.content.Intent.createChooser(intent, "Отправить лог диагностики"))
            }
        }.onFailure { err ->
            onMessage("Не удалось открыть отправку: ${err.message}")
        }
    }
    private companion object {
        private fun buildDebugSnapshotJson(snap: DebugRecordSnapshot): String {
            val payload = DebugSnapshotFormatter.format(
                state = snap.state,
                candidates = snap.candidates,
                nowMs = snap.nowMs
            )
            return try {
                val root = org.json.JSONObject(payload)
                val dbg = org.json.JSONObject()
                dbg.put("httpEnabled", snap.httpEnabled)
                dbg.put("httpRunning", snap.httpRunning)
                dbg.put("recording", snap.recording)
                dbg.put("recordFile", snap.recordFile ?: org.json.JSONObject.NULL)
                root.put("debug", dbg)
                root.toString()
            } catch (_: Exception) {
                payload
            }
        }

    }
}
