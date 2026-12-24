package com.c207.drive.ui.controllers

import com.c207.drive.settings.DriveSettings
import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.DebugHttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DebugToolsControllerTest {
    @Test
    fun defaults_keepDebugHttpOffAndLoopbackPort() {
        val owner = DebugDiagnosticsOwner(ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined)
        val settings = DriveSettings()
        val ctrl = DebugToolsController(
            context = RuntimeEnvironment.getApplication(),
            diagnosticsOwner = owner,
            getSettings = { settings },
            setSettings = { },
            snapshotSupplier = { DebugSnapshotPayload(0L, 0f, 0f, "P", 0f, 0f, 0f, 0f, 0f) },
            debugStatusSupplier = { "Debug HTTP: OFF | REC: OFF" },
            onMessage = { },
        )
        assertFalse(ctrl.isHttpEnabledForTest())
        assertEquals(8765, DebugHttpServer.DEFAULT_PORT)
        assertEquals("127.0.0.1", DebugHttpServer.BIND_HOST)
    }
}
