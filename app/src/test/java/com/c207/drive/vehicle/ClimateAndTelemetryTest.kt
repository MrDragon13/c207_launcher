package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import com.c207.drive.settings.SpeedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClimateAndTelemetryTest {
    @Test
    fun canSpeedTakesPriorityOverGpsAndGpsDropoutKeepsStaleValue() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }

        repo.onGpsSpeed(55)
        assertEquals(55, repo.currentState().speedKmh.value)
        assertEquals("gps", repo.currentState().speedKmh.source)

        repo.onCanSpeed(64)
        assertEquals(64, repo.currentState().speedKmh.value)
        assertEquals("zxw_can_speed", repo.currentState().speedKmh.source)

        // CAN keeps its last value (no update = unchanged); a GPS dropout can
        // neither expire nor zero it.
        now += VehicleStateRepository.SPEED_TTL_MS + 100L
        repo.onGpsSpeed(null)
        val st = repo.currentState()
        assertEquals(SignalQuality.VALID, st.speedKmh.quality)
        assertEquals(64, st.speedKmh.value)

        val vs = VehicleStatus.from(st)
        assertEquals(64, vs.speed)
        assertEquals(false, vs.speedStale)
    }

    @Test
    fun outOfRangeNtg45TelemetrySignalsAreRejected() {
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { 1000L }

        repo.onCoolantTemp(350)
        assertEquals(SignalQuality.UNAVAILABLE, repo.currentState().coolantTempC.quality)
        repo.onCoolantTemp(91)
        assertEquals(91, repo.currentState().coolantTempC.value)

        repo.onOutsideTemp(-120f)
        assertEquals(SignalQuality.UNAVAILABLE, repo.currentState().outsideTempC.quality)
        repo.onOutsideTemp(-4.5f)
        assertEquals(-4.5f, repo.currentState().outsideTempC.value)

        repo.onBatteryVoltage(28f)
        assertEquals(SignalQuality.UNAVAILABLE, repo.currentState().batteryVoltage.quality)
        repo.onBatteryVoltage(13.8f)
        assertEquals(13.8f, repo.currentState().batteryVoltage.value)

        repo.onGearLabel("X")
        assertEquals(SignalQuality.UNAVAILABLE, repo.currentState().gearLabel.quality)
        repo.onGearLabel("d")
        assertEquals("D", repo.currentState().gearLabel.value)
    }

    @Test
    fun climateSanitizerHandlesNullTruncatedAndOutOfRangeValues() {
        assertNull(Ntg45TelemetrySanitizer.captureUnverifiedClimate(null))
        assertNull(Ntg45TelemetrySanitizer.captureUnverifiedClimate(byteArrayOf()))

        val raw = Ntg45TelemetrySanitizer.captureUnverifiedClimate(byteArrayOf(0x01, 0x0A, 0x7F.toByte()))
        assertEquals("01 0A 7F", raw?.rawHex)
        assertFalse(raw!!.hasAnyReading())

        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { 2000L }
        repo.onClimate(ClimateState(powerOn = true, leftTempC = 21.5f, rightTempC = 50f, fanLevel = 25, verified = true))
        val c = repo.currentState().climate.value!!
        assertEquals(21.5f, c.leftTempC)
        assertNull(c.rightTempC)
        assertNull(c.fanLevel)
        assertEquals(SignalQuality.VALID, repo.currentState().climate.quality)
    }
}
