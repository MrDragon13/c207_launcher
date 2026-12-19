package com.c207.drive.vehicle

import com.c207.drive.SpeedSource
import com.c207.drive.core.model.SignalQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun ttlExpiryTransitionsValidSignalToStale() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanSpeed(72)
        assertEquals(SignalQuality.VALID, repo.currentState().speedKmh.quality)

        now += VehicleStateRepository.SPEED_TTL_MS + 500L
        val stale = repo.currentState()
        assertEquals(SignalQuality.STALE, stale.speedKmh.quality)
        assertEquals(72, stale.speedKmh.value)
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
    fun dashboardSignalsAreHeldLongerThanTheDefaultTtl() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanReading(CanReading.Dashboard(64, 1800, 12f))
        now += VehicleStateRepository.SPEED_TTL_MS + 500L
        val held = repo.currentState()
        assertEquals(SignalQuality.VALID, held.speedKmh.quality)
        assertEquals(SignalQuality.VALID, held.rpm.quality)
        now += VehicleStateRepository.DASHBOARD_FRESH_MS
        val stale = repo.currentState()
        assertEquals(SignalQuality.STALE, stale.speedKmh.quality)
        assertEquals(SignalQuality.STALE, stale.rpm.quality)
    }

    @Test
    fun freshGpsReplacesExpiredDashboardAndAccClearsSamples() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanReading(CanReading.Dashboard(80, 2400, 6f))
        now += VehicleStateRepository.DASHBOARD_FRESH_MS + 1
        repo.onGpsSpeed(42)
        val state = repo.currentState()
        assertEquals(42, state.speedKmh.value)
        assertEquals("gps", state.speedKmh.source)
        assertEquals(SignalQuality.STALE, state.rpm.quality)
        assertEquals(false, VehicleStatus.from(state, now).rpmMuted)
        now += VehicleStateRepository.DISPLAY_DIM_MS
        assertEquals(true, VehicleStatus.from(repo.currentState(), now).rpmMuted)
        repo.resetVehicleReadings()
        assertNull(repo.currentState().speedKmh.value)
        assertNull(repo.currentState().rpm.value)
    }

    @Test
    fun expiryTracksTheOriginalSpeedSampleAcrossUnrelatedCanEvents() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanSpeed(72)
        val expires = now + VehicleStateRepository.SPEED_TTL_MS + 1
        assertEquals(expires, repo.nextExpiryElapsedMs())
        now += 1500L
        repo.onCanRpm(1200)
        assertEquals(expires, repo.nextExpiryElapsedMs())
        now = expires
        val state = repo.currentState()
        assertEquals(SignalQuality.STALE, state.speedKmh.quality)
        assertEquals(SignalQuality.VALID, state.rpm.quality)
        assertNull(VehicleStatus.from(state).speed)
        assertEquals(1200, VehicleStatus.from(state).rpm)
    }
}
