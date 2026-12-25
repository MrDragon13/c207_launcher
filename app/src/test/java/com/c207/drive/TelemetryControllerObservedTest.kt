package com.c207.drive

import com.c207.drive.settings.SpeedSource
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.vehicle.RawCanC207Decoder
import com.c207.drive.vehicle.VehicleStateRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TelemetryControllerObservedTest {
    private fun driverControls() = RawCanC207Decoder.Reading.DriverControls(
        leftBlinker = true,
        rightBlinker = false,
        highBeamToggle = false,
        highBeamMomentary = false,
        wheelButtonB4 = 0,
        wheelButtonB5 = 0
    )

    private fun fuel() = RawCanC207Decoder.Reading.Fuel(percent = 50, rawByte0 = 33, liters = 33)

    @Test
    fun `driver controls observations report only the stale to fresh transition`() {
        var now = 1_000L
        val controller = TelemetryController(
            RuntimeEnvironment.getApplication(),
            SpeedSource.AUTO_CAN_GPS,
            {},
            clockMs = { now }
        )
        assertFalse(controller.isTurnSignalSourceFresh(now))

        val controls = driverControls()
        assertTrue(controller.onRawCanObserved(mapOf(0x045 to controls), now))
        assertTrue(controller.isTurnSignalSourceFresh(now))

        assertFalse(controller.onRawCanObserved(mapOf(0x045 to controls), now))

        now += VehicleStateRepository.TURN_SIGNAL_SOURCE_FRESH_MS + 1L
        assertFalse(controller.isTurnSignalSourceFresh(now))
        assertTrue(controller.onRawCanObserved(mapOf(0x045 to controls), now))
        assertTrue(controller.isTurnSignalSourceFresh(now))
    }

    @Test
    fun `fuel only observations return false and leave turn signal stale`() {
        var now = 1_000L
        val controller = TelemetryController(
            RuntimeEnvironment.getApplication(),
            SpeedSource.AUTO_CAN_GPS,
            {},
            clockMs = { now }
        )
        assertFalse(controller.onRawCanObserved(mapOf(0x10c to fuel()), now))
        assertFalse(controller.isTurnSignalSourceFresh(now))
    }

    @Test
    fun `suspended controller returns false and does not mark freshness`() {
        var now = 1_000L
        val controller = TelemetryController(
            RuntimeEnvironment.getApplication(),
            SpeedSource.AUTO_CAN_GPS,
            {},
            clockMs = { now }
        )
        controller.setAccSleeping(true)
        assertFalse(controller.onRawCanObserved(mapOf(0x045 to driverControls()), now))
        assertFalse(controller.isTurnSignalSourceFresh(now))
    }
}
