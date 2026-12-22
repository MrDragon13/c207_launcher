package com.c207.drive

import com.c207.drive.settings.SpeedSource
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.vehicle.RawCanC207Decoder
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TelemetryControllerFreshnessTest {
    @Test
    fun `steady identical fuel observation keeps range alive and expiry clears it`() {
        val context = RuntimeEnvironment.getApplication()
        var now = 10_000L
        val tc = TelemetryController(context, SpeedSource.AUTO_CAN_GPS, {}) { now }
        tc.start()
        val batch = mapOf(
            0x19f to RawCanC207Decoder.Reading.OutsideTemp(tempC = 5f, odometerKm = 120_700f),
            0x10c to RawCanC207Decoder.Reading.Fuel(percent = 100, rawByte0 = 0x33, liters = 66, gear = "P", brakePressed = false)
        )
        tc.onRawCanBatch(batch)
        assertNotNull(tc.currentVehicleState().rangeKm.value)
        val fuel = RawCanC207Decoder.Reading.Fuel(percent = 100, rawByte0 = 0x33, liters = 66, gear = "P", brakePressed = false)
        now += 20_000L
        tc.onRawCanObserved(mapOf(0x10c to fuel), now) // identical reading, still an observation
        now += 5_000L
        ShadowLooper.idleMainLooper(30_250L, TimeUnit.MILLISECONDS)
        assertNotNull(tc.currentVehicleState().rangeKm.value) // expiry fired yet still within 30 s of last observation
        now += 40_000L
        ShadowLooper.idleMainLooper(1_500L, TimeUnit.MILLISECONDS)
        assertNull(tc.currentVehicleState().rangeKm.value)
        tc.stop()
    }
}
