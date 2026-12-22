package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import com.c207.drive.settings.SpeedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleStateRepositoryTest {
    @Test
    fun unknownOrZeroSpeedNeverInfersParkGearAndDoorsStayUnavailable() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }

        val initial = repo.currentState()
        assertEquals(SignalQuality.UNAVAILABLE, initial.speedKmh.quality)
        assertNull(initial.speedKmh.value)
        assertEquals(SignalQuality.UNAVAILABLE, initial.parkGear.quality)
        assertNull(initial.parkGear.value)
        assertEquals(SignalQuality.UNAVAILABLE, initial.doorDriver.quality)
        assertNull(initial.doorDriver.value)

        // Speed = 0 from CAN must NOT infer parkGear = true
        val zeroSpeed = repo.onCanSpeed(0)
        assertEquals(SignalQuality.VALID, zeroSpeed.speedKmh.quality)
        assertEquals(0, zeroSpeed.speedKmh.value)
        assertEquals(SignalQuality.UNAVAILABLE, zeroSpeed.parkGear.quality)
        assertNull(zeroSpeed.parkGear.value)
    }

    @Test
    fun canSpeedKeepsLastValueWithoutUpdates() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanSpeed(72)
        assertEquals(SignalQuality.VALID, repo.currentState().speedKmh.quality)

        // No update means unchanged, not expired.
        now += VehicleStateRepository.SPEED_TTL_MS + 500L
        val held = repo.currentState()
        assertEquals(SignalQuality.VALID, held.speedKmh.quality)
        assertEquals(72, held.speedKmh.value)
    }

    @Test
    fun dashboardZeroImmediatelyReplacesPreviousSpeedAndRpm() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanReading(CanReading.Dashboard(80, 2400, null))
        now += 300L
        // A received zero is a valid sample.
        val held = repo.onCanReading(CanReading.Dashboard(0, 0, null))
        assertEquals(0, held.speedKmh.value)
        assertEquals(0, held.rpm.value)
        now += 300L
        // Subsequent zero remains valid.
        val stopped = repo.onCanReading(CanReading.Dashboard(0, 0, null))
        assertEquals(0, stopped.speedKmh.value)
        assertEquals(0, stopped.rpm.value)
    }

    @Test
    fun coastDownSampleDisplaysZeroAndKeepsRawReadingUntilRestart() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanReading(CanReading.Dashboard(0, 407, null))
        now += 400L
        repo.onCanReading(CanReading.Dashboard(0, 37, null))
        now += 60_000L
        val stopped = VehicleStatus.from(repo.currentState(), now)
        assertEquals(37, stopped.rpm)
        assertEquals(0, stopped.displayRpm)
        repo.onCanReading(CanReading.Dashboard(0, 720, null))
        assertEquals(720, VehicleStatus.from(repo.currentState(), now).displayRpm)
        repo.resetVehicleReadings()
        assertNull(VehicleStatus.from(repo.currentState(), now).displayRpm)
    }
    @Test
    fun dashboardSignalsPersistIndefinitely() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanReading(CanReading.Dashboard(64, 1800, 12f))
        now += 10 * 60_000L
        val held = repo.currentState()
        assertEquals(SignalQuality.VALID, held.speedKmh.quality)
        assertEquals(SignalQuality.VALID, held.rpm.quality)
        assertEquals(64, held.speedKmh.value)
        assertEquals(1800, held.rpm.value)
    }

    @Test
    fun canSpeedOutranksGpsAndAccResetClearsSamples() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanReading(CanReading.Dashboard(80, 2400, 6f))
        now += VehicleStateRepository.DASHBOARD_FRESH_MS + 1
        repo.onGpsSpeed(42)
        val state = repo.currentState()
        // CAN is held as last known, so GPS never displaces it.
        assertEquals(80, state.speedKmh.value)
        assertEquals("zxw_8902_dashboard", state.speedKmh.source)
        assertEquals(SignalQuality.VALID, state.rpm.quality)
        assertEquals(false, VehicleStatus.from(state, now).rpmMuted)
        repo.resetVehicleReadings()
        assertNull(repo.currentState().speedKmh.value)
        assertNull(repo.currentState().rpm.value)
    }

    @Test
    fun canSignalsDoNotScheduleExpiry() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanSpeed(72)
        // Only the GPS source can expire; CAN signals are held indefinitely.
        assertNull(repo.nextExpiryElapsedMs())
        now += 1500L
        repo.onCanRpm(1200)
        assertNull(repo.nextExpiryElapsedMs())
        now += 10 * 60_000L
        val state = repo.currentState()
        assertEquals(SignalQuality.VALID, state.speedKmh.quality)
        assertEquals(SignalQuality.VALID, state.rpm.quality)
        assertEquals(72, VehicleStatus.from(state).speed)
        assertEquals(1200, VehicleStatus.from(state).rpm)
    }

    @Test
    fun `driver controls observations drive turn signal freshness and reset on acc`() {
        val repo = VehicleStateRepository { 5_000L }
        assertFalse(repo.isTurnSignalSourceFresh(5_000L))
        repo.noteDriverControlsObserved(4_000L)
        assertTrue(repo.isTurnSignalSourceFresh(5_000L))
        assertFalse(repo.isTurnSignalSourceFresh(7_001L))
        repo.resetVehicleReadings()
        assertFalse(repo.isTurnSignalSourceFresh(4_000L))
    }

    @Test fun `fuel frame in drive does not fake a pressed brake pedal`() {
        val repo = VehicleStateRepository { 1_000L }
        repo.onRawCanFrame(0x10c, byteArrayOf(0x21, 0x42)) // D, 66 L, b0&1 set while in D
        assertEquals(SignalQuality.UNAVAILABLE, repo.currentState().brakePedalCan1.quality)
    }

    @Test fun `brake pedal merges across 0001 0388 041f sources`() {
        val repo = VehicleStateRepository { 1_000L }
        repo.onDecodedCanFrame(0x041f, RawCanC207Decoder.Reading.BrakePedalCan1(true))
        assertEquals(true, repo.currentState().brakePedalCan1.value)
        repo.onDecodedCanFrame(0x0001, RawCanC207Decoder.Reading.Ignition(RawCanC207Decoder.IgnitionState.ON, brakePedalPressed = false))
        assertEquals(false, repo.currentState().brakePedalCan1.value)
    }

    @Test
    fun `trip fuel metrics mark calc range as estimate and clear both calc and cached estimate on null`() {
        val repo = VehicleStateRepository { 1_000L }
        repo.onTripFuelMetrics(tripDistanceKm = 0f, avgL100 = null, estimatedRangeKm = 528, rangeBasisL100 = 12.5f)
        val status = VehicleStatus.from(repo.currentState(), 1_000L)
        assertEquals(528, status.rangeKm)
        assertTrue(status.rangeKmIsEstimate)
        assertEquals(12.5f, status.rangeBasisL100!!, 0.001f)
        repo.onTripFuelMetrics(null, null, null, null)
        assertNull(VehicleStatus.from(repo.currentState(), 1_000L).rangeKm)

        // A cached estimate is also cleared when live fuel freshness lapses.
        repo.restoreSnapshot(VehicleStatus(speed = null, speedFromGps = false, rpm = null, rangeKm = 500, rangeKmIsEstimate = true))
        assertEquals(500, VehicleStatus.from(repo.currentState(), 1_000L).rangeKm)
        repo.onTripFuelMetrics(null, null, null, null)
        assertNull(VehicleStatus.from(repo.currentState(), 1_000L).rangeKm)
    }

    @Test
    fun `valid oem range is never marked or overwritten as estimate`() {
        val repo = VehicleStateRepository { 1_000L }
        repo.onCanReading(CanReading.Dashboard(speedKmh = null, rpm = null, outsideTempC = null, rangeKm = 610, rangeProvided = true))
        repo.onTripFuelMetrics(0f, null, 528, 12.5f)
        val status = VehicleStatus.from(repo.currentState(), 1_000L)
        assertEquals(610, status.rangeKm)
        assertFalse(status.rangeKmIsEstimate)
    }

    @Test fun `climate airflow stores both direction nibbles and max defrost merges from 020b`() {
        val repo = VehicleStateRepository { 1_000L }
        repo.onRawCanFrame(0x0bb, byteArrayOf(0x36, 0x80.toByte(), 0x6f)) // driver 3, passenger 6, MAX defrost
        var st = repo.currentState()
        assertEquals(3, st.climateDirCode.value); assertEquals(6, st.climatePassengerDirCode.value)
        assertTrue(st.frontDefrost.value == true)
        assertEquals(6, VehicleStatus.from(st, 1_000L).climatePassengerDirCode)
        repo.onRawCanFrame(0x020b, byteArrayOf(0x5A, 0x6E, 0x00, 0x00, 0x07)) // 20.0 / 22.0, AUTO+MAX
        st = repo.currentState()
        assertEquals(20.0f, st.climateTempDriverC.value!!, 0.01f)
        assertEquals(22.0f, st.climateTempPassengerC.value!!, 0.01f)
        assertTrue(st.climateAutoCan1.value == true)
        assertTrue(st.frontDefrost.value == true)
    }
}
