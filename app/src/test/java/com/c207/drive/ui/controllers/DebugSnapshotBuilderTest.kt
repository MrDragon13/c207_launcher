package com.c207.drive.ui.controllers

import com.c207.drive.ui.controllers.DebugSnapshotPayload
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DebugSnapshotBuilderTest {
    @Test
    fun buildJson_containsLoopbackDebugFieldsAndVehicleValues() {
        val payload = DebugSnapshotPayload(
            ts = 1000L,
            speed = 55f,
            rpm = 2100f,
            gear = "D",
            coolant = 87f,
            oil = 92f,
            fuel = 43f,
            outside = 12f,
            battery = 13.8f,
        )
        val json = DebugSnapshotBuilder.buildJson(
            payload = payload,
            debugStatus = "ON 127.0.0.1:8765",
            debugPort = 8765,
            recordEnabled = true,
            recordPath = "/sdcard/diag.ndjson",
            recordLines = 7L,
        )
        assertTrue(json.contains("\"debug_status\":\"ON 127.0.0.1:8765\""))
        assertTrue(json.contains("\"debug_port\":8765"))
        assertTrue(json.contains("\"record_enabled\":true"))
        assertTrue(json.contains("\"record_lines\":7"))
        assertTrue(json.contains("\"speed_kmh\":55.0"))
    }
}
