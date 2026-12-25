package com.c207.drive.system

import org.junit.Assert.assertTrue
import org.junit.Test

class WifiAdbAdapterTest {
    @Test
    fun statusLineFormatsRequestedPort() {
        val status = AdbProbeStatus("5555", daemonRunning = true, localPortReachable = true, externalVerified = false)
        assertTrue(status.formatLine().contains("5555"))
    }
}
