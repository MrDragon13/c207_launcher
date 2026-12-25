package com.c207.drive.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugDiagnosticsOwnerTest {
    @Test
    fun `stopHttp is idempotent when never started`() {
        val owner = DebugDiagnosticsOwner(ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined)
        owner.stopHttp()
        owner.stopHttp()
        assertFalse(owner.isHttpRunning())
    }

    @Test
    fun `startHttpIfEnabled does not clobber attachUi callback`() {
        val owner = DebugDiagnosticsOwner(
            ioDispatcher = kotlinx.coroutines.Dispatchers.IO,
            mainPoster = { it.run() },
            httpPort = 0
        )
        try {
            var uiCalls = 0
            var startCbCalls = 0

            owner.attachUi { uiCalls++ }
            owner.startHttpIfEnabled(
                enabled = true,
                snapshot = { "{}" },
                onStateChanged = { startCbCalls++ }
            )
            assertTrue(owner.isHttpRunning())
            assertEquals(1, uiCalls)
            assertEquals(1, startCbCalls)

            owner.stopHttp()
            assertFalse(owner.isHttpRunning())
            assertEquals("attachUi callback must still be invoked after stopHttp", 2, uiCalls)
            assertEquals(1, startCbCalls)
        } finally {
            owner.release()
        }
    }
}
