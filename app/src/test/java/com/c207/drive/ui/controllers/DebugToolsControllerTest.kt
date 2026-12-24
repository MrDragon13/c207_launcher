package com.c207.drive.ui.controllers

import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.DebugHttpServer
import com.c207.drive.system.DebugRecorder
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DebugToolsControllerTest {

    private class FakeOwner(
        private val recorderToReturn: DebugRecorder? = null,
        private val httpRunning: Boolean = false,
    ) : DebugDiagnosticsOwner(Dispatchers.Unconfined) {
        var attachUiCalls = 0
        var detachUiCalls = 0
        var detachCallbacksCalls = 0
        var startHttpCalls = mutableListOf<Boolean>()
        var stopHttpCalls = 0
        var startRecorderCalls = 0
        var stopRecorderCalls = 0
        val appendedLines = mutableListOf<String>()
        var lastSnapshotProvider: (() -> String)? = null

        override fun attachUi(onStateChanged: () -> Unit) {
            attachUiCalls++
        }

        override fun detachUi() {
            detachUiCalls++
        }

        override fun detachCallbacks() {
            detachCallbacksCalls++
        }

        override fun startHttpIfEnabled(
            enabled: Boolean,
            snapshot: () -> String,
            onStateChanged: () -> Unit,
        ) {
            startHttpCalls += enabled
            lastSnapshotProvider = snapshot
        }

        override fun stopHttp(onStateChanged: () -> Unit) {
            stopHttpCalls++
        }

        override fun startRecorder(dir: File): DebugRecorder {
            startRecorderCalls++
            return super.startRecorder(dir)
        }

        override fun stopRecorder() {
            stopRecorderCalls++
        }

        override fun appendRecorderLine(line: String) {
            appendedLines += line
        }

        override fun recorder(): DebugRecorder? = recorderToReturn

        override fun isHttpRunning(): Boolean = httpRunning
    }

    private fun newController(
        owner: DebugDiagnosticsOwner,
        settings: DriveSettings = DriveSettings(),
        setSettings: (DriveSettings) -> Unit = {},
        state: VehicleState = VehicleState(),
    ): DebugToolsController {
        return DebugToolsController(
            context = RuntimeEnvironment.getApplication(),
            diagnosticsOwner = owner,
            getSettings = { settings },
            setSettings = setSettings,
            snapshotSupplier = { DebugSnapshotPayload(0L, 0f, 0f, "P", 0f, 0f, 0f, 0f, 0f) },
            debugStatusSupplier = { "Debug HTTP: OFF | REC: OFF" },
            onMessage = { },
            stateSupplier = { state },
            runOnUi = { it.run() },
            isUiAlive = { true },
        )
    }

    @Test
    fun defaults_keepDebugHttpOffAndLoopbackPort() {
        val owner = DebugDiagnosticsOwner(ioDispatcher = Dispatchers.Unconfined)
        val settings = DriveSettings()
        val ctrl = newController(owner = owner, settings = settings)
        assertFalse(ctrl.isHttpEnabledForTest())
        assertEquals(8765, DebugHttpServer.DEFAULT_PORT)
        assertEquals("127.0.0.1", DebugHttpServer.BIND_HOST)
    }

    @Test
    fun start_doesNotStartHttpOrRecorder() {
        val owner = FakeOwner()
        val ctrl = newController(owner)

        ctrl.start()

        assertEquals(1, owner.attachUiCalls)
        assertTrue(owner.startHttpCalls.isEmpty())
        assertEquals(0, owner.startRecorderCalls)
        assertEquals(0, owner.stopHttpCalls)
        assertEquals(0, owner.stopRecorderCalls)
    }

    @Test
    fun stop_and_release_doNotStopOwnerServerOrRecorder() {
        val dir = File(RuntimeEnvironment.getApplication().filesDir, "debug-test")
        val realRecorder = DebugRecorder(dir = dir).also { it.start() }
        val owner = FakeOwner(recorderToReturn = realRecorder, httpRunning = true)
        val ctrl = newController(owner)

        ctrl.start()
        ctrl.stop()
        ctrl.release()

        assertEquals(0, owner.stopHttpCalls)
        assertEquals(0, owner.stopRecorderCalls)
        assertTrue("owner recorder must remain running", realRecorder.isRunning())
        realRecorder.stop()
    }

    @Test
    fun release_detachesCallbacksOnly() {
        val dir = File(RuntimeEnvironment.getApplication().filesDir, "debug-test-release")
        val realRecorder = DebugRecorder(dir = dir).also { it.start() }
        val owner = FakeOwner(recorderToReturn = realRecorder, httpRunning = true)
        val ctrl = newController(owner)

        ctrl.start()
        ctrl.release()

        assertEquals(1, owner.detachCallbacksCalls)
        assertEquals(0, owner.detachUiCalls) // release uses detachCallbacks, not detachUi
        assertEquals(0, owner.stopHttpCalls)
        assertEquals(0, owner.stopRecorderCalls)
        assertEquals(0, owner.startRecorderCalls)
        assertTrue(owner.startHttpCalls.isEmpty())
        assertTrue(realRecorder.isRunning())
        realRecorder.stop()
    }

    @Test
    fun publishSnapshot_forwardsRecordLineOnlyWhenRecorderRunning() {
        val runningDir = File(RuntimeEnvironment.getApplication().filesDir, "debug-running")
        val runningRecorder = DebugRecorder(dir = runningDir).also { it.start() }
        val ownerRunning = FakeOwner(recorderToReturn = runningRecorder)
        val state = VehicleState(speedKmh = VehicleSignal.valid(42, "test_speed", 1_000L))
        val ctrlRunning = newController(owner = ownerRunning, state = state)

        ctrlRunning.publishSnapshot(state, nowMs = 10_000L)

        assertEquals(1, ownerRunning.appendedLines.size)
        assertTrue(ownerRunning.appendedLines[0].contains("\"kind\":\"state\""))

        val stoppedRecorder = DebugRecorder(dir = File(RuntimeEnvironment.getApplication().filesDir, "debug-stopped"))
        val ownerStopped = FakeOwner(recorderToReturn = stoppedRecorder)
        val ctrlStopped = newController(owner = ownerStopped, state = VehicleState())
        ctrlStopped.publishSnapshot(VehicleState(), nowMs = 10_000L)

        assertTrue(ownerStopped.appendedLines.isEmpty())
        runningRecorder.stop()
    }

    @Test
    fun syncHttp_delegatesBasedOnSetting() {
        val owner = FakeOwner()
        var settings = DriveSettings(debugHttpEnabled = true)
        val ctrl = DebugToolsController(
            context = RuntimeEnvironment.getApplication(),
            diagnosticsOwner = owner,
            getSettings = { settings },
            setSettings = { settings = it },
            snapshotSupplier = { DebugSnapshotPayload(0L, 0f, 0f, "P", 0f, 0f, 0f, 0f, 0f) },
            debugStatusSupplier = { "Debug HTTP: OFF | REC: OFF" },
            onMessage = { },
            stateSupplier = { VehicleState() },
            runOnUi = { it.run() },
            isUiAlive = { true },
        )

        ctrl.syncHttp()
        assertEquals(listOf(true), owner.startHttpCalls)

        settings = settings.copy(debugHttpEnabled = false)
        ctrl.syncHttp()
        assertEquals(listOf(true, false), owner.startHttpCalls)
    }
}
