package com.c207.drive.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugHttpServerLifecycleTest {
    @Test
    fun `start stop is idempotent and binds loopback`() {
        val server = DebugHttpServer(port = 0, bindHost = "127.0.0.1", snapshot = { """{"ok":true}""" })
        server.start(); server.start()
        assertTrue(server.isRunning())
        assertTrue(server.listeningPort() > 0)
        server.stop(); server.stop()
        assertFalse(server.isRunning())
        assertEquals(-1, server.listeningPort())
    }

    @Test
    fun `health endpoint responds while running`() {
        val server = DebugHttpServer(port = 0, bindHost = "127.0.0.1", snapshot = { """{"v":1}""" })
        server.start()
        try {
            val conn = java.net.URL("http://127.0.0.1:${server.listeningPort()}/health").openConnection() as java.net.HttpURLConnection
            assertEquals(200, conn.responseCode)
        } finally {
            server.stop()
        }
    }
}
