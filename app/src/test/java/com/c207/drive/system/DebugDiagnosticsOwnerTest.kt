package com.c207.drive.system

import org.junit.Test

class DebugDiagnosticsOwnerTest {
    @Test
    fun `stopHttp is idempotent when never started`() {
        val owner = DebugDiagnosticsOwner(ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined)
        owner.stopHttp()
        owner.stopHttp()
        org.junit.Assert.assertFalse(owner.isHttpRunning())
    }
}
