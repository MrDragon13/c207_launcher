package com.c207.drive.vehicle

import com.c207.drive.SpeedSource
import com.c207.drive.core.model.SignalQuality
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
}
