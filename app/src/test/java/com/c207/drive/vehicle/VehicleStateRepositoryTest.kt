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
    fun canSpeedKeepsRawSampleButRevokesLiveValueOnSilence() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanSpeed(72)
        assertEquals(SignalQuality.VALID, repo.currentState().speedKmh.quality)

        // Raw diagnostics survive loss of the source.
        now += VehicleStateRepository.SPEED_TTL_MS + 500L
        val held = repo.currentState()
        assertEquals(SignalQuality.STALE, held.speedKmh.quality)
        assertEquals(72, held.speedKmh.value)
        assertNull(VehicleStatus.from(held).displaySpeed)
        repo.onGpsSpeed(0)
        assertEquals(0, VehicleStatus.from(repo.currentState()).speed)
        repo.resetVehicleReadings()
        repo.restoreSnapshot(VehicleStatus(speed = 72, speedFromGps = false, rpm = 1800))
        assertNull(VehicleStatus.from(repo.currentState()).displaySpeed)
        repo.onGpsSpeed(0)
        assertEquals(0, VehicleStatus.from(repo.currentState()).speed)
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
    fun coastDownDisplaysZeroOnlyWhileFresh() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanReading(CanReading.Dashboard(0, 407, null))
        now += 400L
        repo.onCanReading(CanReading.Dashboard(0, 37, null))
        val stopped = VehicleStatus.from(repo.currentState(), now)
        assertEquals(37, stopped.rpm)
        assertEquals(0, stopped.displayRpm)
        now += 60_000L
        assertNull(VehicleStatus.from(repo.currentState()).displayRpm)
        assertEquals(37, repo.currentState().rpm.value)
        repo.onCanReading(CanReading.Dashboard(0, 720, null))
        assertEquals(720, VehicleStatus.from(repo.currentState(), now).displayRpm)
        repo.resetVehicleReadings()
        assertNull(VehicleStatus.from(repo.currentState(), now).displayRpm)
    }
    @Test
    fun dashboardSignalsExpireAfterSilence() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanReading(CanReading.Dashboard(64, 1800, 12f))
        now += 10 * 60_000L
        val held = repo.currentState()
        assertEquals(SignalQuality.STALE, held.speedKmh.quality)
        assertEquals(SignalQuality.STALE, held.rpm.quality)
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
        assertEquals(42, state.speedKmh.value)
        assertEquals("gps", state.speedKmh.source)
        assertEquals(SignalQuality.STALE, state.rpm.quality)
        assertNull(VehicleStatus.from(state, now).rpm)
        repo.resetVehicleReadings()
        assertNull(repo.currentState().speedKmh.value)
        assertNull(repo.currentState().rpm.value)
    }

    @Test
    fun repeatedSamplesExtendExpiryAndSilenceStopsScheduling() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onCanSpeed(72)
        val first = now + VehicleStateRepository.SPEED_TTL_MS + 1
        assertEquals(first, repo.nextExpiryElapsedMs())
        now += 1500L
        repo.onCanSpeed(72)
        repo.onCanRpm(1200)
        assertEquals(first + 1500L, repo.nextExpiryElapsedMs())
        now = first
        assertEquals(72, VehicleStatus.from(repo.currentState()).speed)
        now += 1500L
        val state = repo.currentState()
        assertEquals(SignalQuality.STALE, state.speedKmh.quality)
        assertEquals(SignalQuality.STALE, state.rpm.quality)
        assertNull(repo.nextExpiryElapsedMs())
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

    @Test fun `stop lights only chip is debounced and slow 041f cannot override fresh pedal`() {
        var now = 1_000L
        val repo = VehicleStateRepository { now }
        val bodyBrake = byteArrayOf(0xf0.toByte(), 0x05, 0x3a, 0x00, 0x3a, 0xd4.toByte(), 0xaf.toByte(), 0x7f)
        repo.onRawCanFrame(0x007, bodyBrake)
        assertFalse(repo.currentState().brakeLightsOnly.value == true)
        now += 200
        repo.onRawCanFrame(0x007, bodyBrake)
        assertFalse(repo.currentState().brakeLightsOnly.value == true)
        now += 100
        repo.onRawCanFrame(0x007, bodyBrake)
        assertEquals(true, repo.currentState().brakeLightsOnly.value)

        // Fast pedal source rises -> pedal blocks stop-only lamp.
        repo.onRawCanFrame(0x001, byteArrayOf(0xcc.toByte(), 0x02))
        assertTrue(repo.currentState().brakePedalCan1.value == true)
        repo.onRawCanFrame(0x007, bodyBrake)
        assertFalse(repo.currentState().brakeLightsOnly.value == true)

        // Fast pedal releases; a stale slow 041f true frame must not overwrite it.
        now += 100
        val afterRelease = repo.onRawCanFrame(0x388, byteArrayOf(0x05, 0xff.toByte(), 0x07, 0x30, 0x00, 0x8f.toByte(), 0x07, 0xff.toByte()))
        assertEquals(false, afterRelease.brakePedalCan1.value)
        val stale = repo.onRawCanFrame(0x041f, byteArrayOf(0xfd.toByte(), 0x20, 0x04, 0x0f, 0x20, 0x90.toByte(), 0x01, 0x06))
        assertEquals(false, stale.brakePedalCan1.value)
    }

    @Test fun `interior light stays on while door open and is held briefly after going off`() {
        var now = 1_000L
        val repo = VehicleStateRepository { now }
        val doorOpen = byteArrayOf(0x00, 0x30, 0x64, 0x3c, 0x04, 0x02, 0x02)
        val doorClosed = byteArrayOf(0x00, 0x30, 0x64, 0x3c, 0x04, 0x00, 0x00)
        val lowPulse = byteArrayOf(0x2e, 0x03, 0x00, 0x36, 0xff.toByte(), 0xfe.toByte(), 0x0d, 0x01)
        val bright = byteArrayOf(0x2e, 0x03, 0x00, 0x36, 0xff.toByte(), 0xfe.toByte(), 0x0d, 0x0e)
        val off = byteArrayOf(0x30, 0x03, 0x00, 0x36, 0xff.toByte(), 0xfe.toByte(), 0x0d, 0x00)

        repo.onRawCanFrame(0x02f, doorOpen)
        repo.onRawCanFrame(0x031f, lowPulse)
        assertEquals(true, repo.currentState().interiorLightOn.value)
        repo.onRawCanFrame(0x02f, doorClosed)
        now += 100
        repo.onRawCanFrame(0x031f, lowPulse)
        assertEquals(true, repo.currentState().interiorLightOn.value) // held
        now += VehicleStateRepository.INTERIOR_LIGHT_OFF_HOLD_MS + 100
        repo.onRawCanFrame(0x031f, lowPulse)
        assertEquals(false, repo.currentState().interiorLightOn.value)

        now += 100
        repo.onRawCanFrame(0x031f, bright)
        assertEquals(true, repo.currentState().interiorLightOn.value)
        now += 100
        repo.onRawCanFrame(0x031f, off)
        assertEquals(true, repo.currentState().interiorLightOn.value)
        now += VehicleStateRepository.INTERIOR_LIGHT_OFF_HOLD_MS + 100
        repo.onRawCanFrame(0x031f, off)
        assertEquals(false, repo.currentState().interiorLightOn.value)
    }

    @Test fun `interior light stays on during slow decay after doors close then turns off after hold`() {
        var now = 1_000L
        val repo = VehicleStateRepository { now }
        val doorOpen = byteArrayOf(0x00, 0x30, 0x64, 0x3c, 0x04, 0x02, 0x02)
        val doorClosed = byteArrayOf(0x00, 0x30, 0x64, 0x3c, 0x04, 0x00, 0x00)
        fun level(v: Int) = byteArrayOf(0x2e, 0x03, 0x00, 0x36, 0xff.toByte(), 0xfe.toByte(), 0x0d, v.toByte())

        // Welcome/door light: bright while door is open.
        repo.onRawCanFrame(0x02f, doorOpen)
        repo.onRawCanFrame(0x031f, level(0x14))
        assertEquals(true, repo.currentState().interiorLightOn.value)
        assertEquals(0x14, repo.currentState().interiorLightLevel.value)

        // Door closes, level decays slowly below the old >=8 threshold.
        repo.onRawCanFrame(0x02f, doorClosed)
        now += 2_000
        repo.onRawCanFrame(0x031f, level(6))
        assertEquals(true, repo.currentState().interiorLightOn.value)
        now += 2_000
        repo.onRawCanFrame(0x031f, level(4))
        assertEquals(true, repo.currentState().interiorLightOn.value)
        now += 2_000
        repo.onRawCanFrame(0x031f, level(2))
        assertEquals(true, repo.currentState().interiorLightOn.value)
        now += 2_000
        repo.onRawCanFrame(0x031f, level(1))
        assertEquals(true, repo.currentState().interiorLightOn.value)

        // After hold window with no new evidence, light goes off. Level remains visible.
        now += VehicleStateRepository.INTERIOR_LIGHT_OFF_HOLD_MS + 100
        repo.onRawCanFrame(0x031f, level(0))
        assertEquals(false, repo.currentState().interiorLightOn.value)
        assertEquals(0, repo.currentState().interiorLightLevel.value)
    }

    @Test fun `manual low interior light level without doors does not turn on`() {
        var now = 1_000L
        val repo = VehicleStateRepository { now }
        fun level(v: Int) = byteArrayOf(0x2e, 0x03, 0x00, 0x36, 0xff.toByte(), 0xfe.toByte(), 0x0d, v.toByte())

        repo.onRawCanFrame(0x031f, level(1))
        assertEquals(false, repo.currentState().interiorLightOn.value)
        assertEquals(1, repo.currentState().interiorLightLevel.value)

        now += 500
        repo.onRawCanFrame(0x031f, level(3))
        assertEquals(false, repo.currentState().interiorLightOn.value)
        assertEquals(3, repo.currentState().interiorLightLevel.value)

        now += 500
        repo.onRawCanFrame(0x031f, level(4))
        assertEquals(false, repo.currentState().interiorLightOn.value)
        assertEquals(4, repo.currentState().interiorLightLevel.value)
    }

    @Test fun `interior light level stays visible regardless of on state`() {
        var now = 1_000L
        val repo = VehicleStateRepository { now }
        fun level(v: Int) = byteArrayOf(0x2e, 0x03, 0x00, 0x36, 0xff.toByte(), 0xfe.toByte(), 0x0d, v.toByte())

        repo.onRawCanFrame(0x031f, level(0))
        assertEquals(false, repo.currentState().interiorLightOn.value)
        assertEquals(0, repo.currentState().interiorLightLevel.value)

        now += 100
        repo.onRawCanFrame(0x031f, level(4))
        assertEquals(false, repo.currentState().interiorLightOn.value)
        assertEquals(4, repo.currentState().interiorLightLevel.value)

        now += 100
        repo.onRawCanFrame(0x031f, level(12))
        assertEquals(true, repo.currentState().interiorLightOn.value)
        assertEquals(12, repo.currentState().interiorLightLevel.value)
    }

    @Test fun `coolant 0355 b0 is primary and 0231 is secondary fallback`() {
        var now = 10_000L
        val repo = VehicleStateRepository { now }
        repo.onRawCanFrame(0x231, byteArrayOf(0x49, 0x5c, 0xff.toByte(), 0x04, 0x06, 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
        // 0x231 is secondary now; primary remains unavailable, so it is also used as fallback.
        assertEquals(92, repo.currentState().coolantSecondaryC.value)
        assertEquals(92, repo.currentState().coolantTempC.value)
        now += 15_000L
        repo.onRawCanFrame(0x231, byteArrayOf(0x49, 0x62, 0xff.toByte(), 0x04, 0x06, 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
        assertEquals(98, repo.currentState().coolantSecondaryC.value)
        // Primary 355 takes over when present.
        val other = VehicleStateRepository { now }
        other.onRawCanFrame(0x355, byteArrayOf(0x87.toByte(), 0x4f, 0x81.toByte(), 0x81.toByte(), 0x64, 0x64, 0x01, 0x9a.toByte()))
        assertEquals(95, other.currentState().coolantTempC.value)
        assertEquals(89, other.currentState().oilTempC.value)
        other.onRawCanFrame(0x231, byteArrayOf(0x49, 0x5c, 0xff.toByte(), 0x04, 0x06, 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
        assertEquals(95, other.currentState().coolantTempC.value) // primary stays 355
        assertEquals(92, other.currentState().coolantSecondaryC.value)
    }

    @Test fun `smart windows ignore short drop and sentinel but show real openings`() {
        fun b(vararg v: Int) = v.map { it.toByte() }.toByteArray()
        val repo = VehicleStateRepository { 1_000L }
        // Short drops (doors): all four closed in smart mode.
        repo.onRawCanFrame(0x002, b(0x02, 0x80, 0xa0, 0x2f, 0x4f))
        repo.onRawCanFrame(0x004, b(0x02, 0x00, 0xa0, 0x2e, 0x4f))
        repo.onRawCanFrame(0x010d, b(0x00, 0xa0, 0x3d, 0x40))
        repo.onRawCanFrame(0x010e, b(0x00, 0xa0, 0x3f, 0x40))
        var st = repo.currentState()
        assertEquals(false, st.windowDriverFront.value)
        assertEquals(false, st.windowPassengerFront.value)
        assertEquals(false, st.windowDriverRear.value)
        assertEquals(false, st.windowPassengerRear.value)
        // Real openings.
        repo.onRawCanFrame(0x002, b(0x01, 0x80, 0x81, 0x43, 0x4f))
        repo.onRawCanFrame(0x004, b(0x01, 0x00, 0x81, 0x7c, 0x4f))
        repo.onRawCanFrame(0x010d, b(0x00, 0xa1, 0xd4, 0x40))
        repo.onRawCanFrame(0x010e, b(0x00, 0xa2, 0x05, 0x40))
        st = repo.currentState()
        assertEquals(true, st.windowDriverFront.value)
        assertEquals(true, st.windowPassengerFront.value)
        assertEquals(true, st.windowDriverRear.value)
        assertEquals(true, st.windowPassengerRear.value)
        // Sentinel frames must not change state.
        repo.onRawCanFrame(0x002, b(0x01, 0x80, 0x8f, 0xfc, 0x4f))
        repo.onRawCanFrame(0x010d, b(0x00, 0x8f, 0xff, 0x40))
        st = repo.currentState()
        assertEquals(true, st.windowDriverFront.value)
        assertEquals(true, st.windowDriverRear.value)
        // Closed baselines close again.
        repo.onRawCanFrame(0x002, b(0x01, 0x80, 0xc0, 0x00, 0x0f))
        repo.onRawCanFrame(0x004, b(0x01, 0x00, 0xc0, 0x00, 0x0f))
        repo.onRawCanFrame(0x010d, b(0x00, 0xc0, 0x00, 0x42))
        repo.onRawCanFrame(0x010e, b(0x00, 0xc0, 0x00, 0x42))
        st = repo.currentState()
        assertEquals(false, st.windowDriverFront.value)
        assertEquals(false, st.windowPassengerFront.value)
        assertEquals(false, st.windowDriverRear.value)
        assertEquals(false, st.windowPassengerRear.value)
        // Legacy mode: any movement counts as open.
        repo.updateWindowSmartLogic(false)
        repo.onRawCanFrame(0x002, b(0x02, 0x80, 0xa0, 0x2f, 0x4f))
        repo.onRawCanFrame(0x004, b(0x02, 0x00, 0xa0, 0x2e, 0x4f))
        repo.onRawCanFrame(0x010d, b(0x00, 0xa0, 0x3d, 0x40))
        repo.onRawCanFrame(0x010e, b(0x00, 0xa0, 0x3f, 0x40))
        st = repo.currentState()
        assertEquals(true, st.windowDriverFront.value)
        assertEquals(true, st.windowPassengerFront.value)
        assertEquals(true, st.windowDriverRear.value)
        assertEquals(true, st.windowPassengerRear.value)
        // Sentinel still ignored in legacy mode.
        repo.onRawCanFrame(0x010d, b(0x00, 0x8f, 0xff, 0x40))
        assertEquals(true, repo.currentState().windowDriverRear.value)
        // Back to smart: short drop closes again.
        repo.updateWindowSmartLogic(true)
        repo.onRawCanFrame(0x010d, b(0x00, 0xa0, 0x3d, 0x40))
        assertEquals(false, repo.currentState().windowDriverRear.value)
    }

    @Test fun `drive mode cycles by button edge and resyncs on E bit`() {
        var now = 1_000L
        val repo = VehicleStateRepository { now }
        fun dyn(economy: Boolean) = RawCanC207Decoder.Reading.DriveDynamics(brakePedal = false, economyMode = economy, holdActive = false)
        fun press() {
            repo.onDecodedCanFrame(0x03fc, RawCanC207Decoder.Reading.ModeButton(true))
            repo.onDecodedCanFrame(0x03fc, RawCanC207Decoder.Reading.ModeButton(true))
            repo.onDecodedCanFrame(0x03fc, RawCanC207Decoder.Reading.ModeButton(false))
        }
        assertEquals(com.c207.drive.core.model.DriveMode.E, repo.currentState().driveMode.value)
        press(); assertEquals(com.c207.drive.core.model.DriveMode.S, repo.currentState().driveMode.value)
        press(); assertEquals(com.c207.drive.core.model.DriveMode.A, repo.currentState().driveMode.value)
        press(); assertEquals(com.c207.drive.core.model.DriveMode.M, repo.currentState().driveMode.value)
        press(); assertEquals(com.c207.drive.core.model.DriveMode.E, repo.currentState().driveMode.value)
        // Race: non-E bit then button within 500 ms -> S, not UNKNOWN.
        repo.onDecodedCanFrame(0x0388, dyn(false))
        now += 16
        press()
        assertEquals(com.c207.drive.core.model.DriveMode.S, repo.currentState().driveMode.value)
        // E bit resyncs.
        repo.onDecodedCanFrame(0x0388, dyn(true))
        assertEquals(com.c207.drive.core.model.DriveMode.E, repo.currentState().driveMode.value)
        // A long gap between the E bit clearing and the pulse does not lose the press.
        now += 5_000
        repo.onDecodedCanFrame(0x0388, dyn(false))
        assertEquals(com.c207.drive.core.model.DriveMode.E, repo.currentState().driveMode.value)
        now += 10_000
        assertEquals(com.c207.drive.core.model.DriveMode.E, repo.currentState().driveMode.value)
        press()
        assertEquals(com.c207.drive.core.model.DriveMode.S, repo.currentState().driveMode.value)
        repo.onDecodedCanFrame(0x0388, dyn(true))
        assertEquals(com.c207.drive.core.model.DriveMode.E, repo.currentState().driveMode.value)
        repo.resetVehicleReadings()
        assertEquals(com.c207.drive.core.model.DriveMode.E, repo.currentState().driveMode.value)
    }

    @Test fun `0x355 b1 maps to diagnostics candidate and sentinel keeps previous`() {
        val repo = VehicleStateRepository { 1_000L }
        fun b(vararg v: Int) = v.map { it.toByte() }.toByteArray()
        repo.onRawCanFrame(0x355, b(0x85, 0x5f, 0x81, 0x81, 0x64, 0x64, 0x01, 0x6a))
        assertEquals(55, repo.currentState().temp355B1C.value)
        assertEquals(55, VehicleStatus.from(repo.currentState(), 1_000L).temp355B1C)
        repo.onRawCanFrame(0x355, b(0x85, 0xff, 0x81, 0x81, 0x64, 0x64, 0x01, 0x6a))
        assertEquals(55, repo.currentState().temp355B1C.value)
        repo.resetVehicleReadings()
        assertNull(repo.currentState().temp355B1C.value)
    }

    @Test fun `can fan auto and level map to status`() {
        val repo = VehicleStateRepository { 1_000L }
        fun b(vararg v: Int) = v.map { it.toByte() }.toByteArray()
        repo.onRawCanFrame(0x0bb, b(0x36, 0x8c, 0x6d, 0x37, 0x00))
        val st = repo.currentState()
        assertEquals(true, st.climateFanAutoCan1.value)
        assertEquals(3, st.climateFanLevelCan1.value)
        val status = VehicleStatus.from(st, 1_000L)
        assertEquals(true, status.climateFanAutoCan1)
        assertEquals(3, status.climateFanLevelCan1)
        assertEquals(3, st.climateDirCode.value)
    }

    @Test fun `door flags from 002f drive doors any door and interior light`() {
        var now = 1_000L
        val repo = VehicleStateRepository { now }
        fun b(vararg v: Int) = v.map { it.toByte() }.toByteArray()
        val lowPulse = b(0x2e, 0x03, 0x00, 0x36, 0xff, 0xfe, 0x0d, 0x01)
        repo.onRawCanFrame(0x02f, b(0x00, 0x30, 0x64, 0x3c, 0x04, 0x01, 0x01))
        assertEquals(true, repo.currentState().doorDriver.value)
        assertEquals(false, repo.currentState().doorPassenger.value)
        repo.onRawCanFrame(0x02f, b(0x00, 0x30, 0x64, 0x3c, 0x04, 0x02, 0x02))
        assertEquals(false, repo.currentState().doorDriver.value)
        assertEquals(true, repo.currentState().doorPassenger.value)
        repo.onRawCanFrame(0x02f, b(0x00, 0x30, 0x64, 0x3c, 0x04, 0x30, 0x00))
        assertEquals(false, repo.currentState().doorDriver.value)
        assertEquals(false, repo.currentState().doorPassenger.value)
        // Any-door from 0x0002 alone drives the interior-light latch.
        repo.onRawCanFrame(0x0002, b(0x02, 0x80, 0xc0, 0x00, 0x0f))
        assertEquals(true, repo.currentState().doorAnyOpen.value)
        repo.onRawCanFrame(0x031f, lowPulse)
        assertEquals(true, repo.currentState().interiorLightOn.value)
        repo.onRawCanFrame(0x0002, b(0x01, 0x80, 0xc0, 0x00, 0x0f))
        assertEquals(false, repo.currentState().doorAnyOpen.value)
        now += 100
        repo.onRawCanFrame(0x031f, lowPulse)
        assertEquals(true, repo.currentState().interiorLightOn.value)
        now += VehicleStateRepository.INTERIOR_LIGHT_OFF_HOLD_MS + 100
        repo.onRawCanFrame(0x031f, lowPulse)
        assertEquals(false, repo.currentState().interiorLightOn.value)
    }

    @Test fun `central lock starts unlocked and latches pulses then resets unlocked`() {
        val repo = VehicleStateRepository { 1_000L }
        assertEquals(com.c207.drive.core.model.CentralLockState.UNLOCKED, repo.currentState().centralLock.value)
        repo.onRawCanFrame(0x012d, byteArrayOf(0x01, 0x07, 0x20, 0xaa.toByte(), 0xf0.toByte(), 0x25, 0xb7.toByte(), 0x7c))
        assertEquals(com.c207.drive.core.model.CentralLockState.LOCKED, repo.currentState().centralLock.value)
        assertEquals(com.c207.drive.core.model.CentralLockState.LOCKED, VehicleStatus.from(repo.currentState(), 1_000L).centralLock)
        repo.onRawCanFrame(0x002, byteArrayOf(0x11, 0x80.toByte(), 0xc0.toByte(), 0x00, 0x0f))
        assertEquals(com.c207.drive.core.model.CentralLockState.UNLOCKED, repo.currentState().centralLock.value)
        repo.onRawCanFrame(0x002, byteArrayOf(0x21, 0x80.toByte(), 0xc0.toByte(), 0x00, 0x0f))
        assertEquals(com.c207.drive.core.model.CentralLockState.LOCKED, repo.currentState().centralLock.value)
        repo.resetVehicleReadings()
        assertEquals(com.c207.drive.core.model.CentralLockState.UNLOCKED, repo.currentState().centralLock.value)
    }

    @Test fun `unknown lock variant is observable but does not change central lock`() {
        val repo = VehicleStateRepository { 1_000L }
        assertEquals(com.c207.drive.core.model.CentralLockState.UNLOCKED, repo.currentState().centralLock.value)
        // Known lock pulse first.
        repo.onRawCanFrame(0x012d, byteArrayOf(0x01, 0x07, 0x20, 0xaa.toByte(), 0xf0.toByte(), 0x25, 0xb7.toByte(), 0x7c))
        val locked = repo.currentState()
        assertEquals(com.c207.drive.core.model.CentralLockState.LOCKED, locked.centralLock.value)
        assertEquals("\u0437\u0430\u043F\u0435\u0440\u0442", locked.lastLockEvent.value)
        assertEquals("c207_can1_0x012d", locked.lastLockEvent.source)
        // Unknown variant (real drive frame 01 62 A0 AA F0 25 B7 7C): must not change lock state.
        repo.onRawCanFrame(0x012d, byteArrayOf(0x01, 0x62, 0xA0.toByte(), 0xAA.toByte(), 0xF0.toByte(), 0x25, 0xB7.toByte(), 0x7C))
        val afterUnknown = repo.currentState()
        assertEquals(com.c207.drive.core.model.CentralLockState.LOCKED, afterUnknown.centralLock.value)
        assertEquals("\u043D\u0435\u0438\u0437\u0432\u0435\u0441\u0442\u043D\u044B\u0439 \u0432\u0430\u0440\u0438\u0430\u043D\u0442", afterUnknown.lastLockEvent.value)
        assertEquals("c207_can1_0x012d", afterUnknown.lastLockEvent.source)
        assertEquals(1_000L, afterUnknown.lastLockEvent.observedAtElapsedMs)
    }

    private fun mcuFrame(cmd: Int, vararg payload: Int): ByteArray {
        val body = mutableListOf(0xf2, 0x00, 0xa1, payload.size + 1, cmd)
        body += payload.toList()
        var sum = 0
        for (i in 1 until body.size) sum += body[i] and 0xFF
        body += (255 - (sum and 0xFF)) and 0xFF
        return body.map { it.toByte() }.toByteArray()
    }

    private fun closedDoors() = ByteArray(8) // 0x002F with b5 = b6 = 0

    @Test fun `a closed 0x002F frame cannot clear a door the MCU reports open`() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onRawCanBytes(mcuFrame(0x12, 0x10))          // MCU: driver door open
        repo.onRawCanFrame(0x002f, closedDoors())          // CAN: both closed
        assertEquals(true, repo.currentState().doorDriver.value)
        repo.onRawCanFrame(0x002f, closedDoors().also { it[5] = 0x01 }) // CAN: driver open
        repo.onRawCanBytes(mcuFrame(0x12, 0x00))           // MCU: closed
        assertEquals(true, repo.currentState().doorDriver.value)
        repo.onRawCanFrame(0x002f, closedDoors())          // both sources now say closed
        assertEquals(false, repo.currentState().doorDriver.value)
    }

    @Test fun `primary coolant and raw interior light level stay visible for diagnostics`() {
        var now = 1000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }
        repo.onRawCanFrame(0x355, byteArrayOf(0x94.toByte(), 0x8d.toByte(), 0x8b.toByte(), 0x81.toByte(), 0x0b, 0x3e, 0x01, 0xa6.toByte()))
        repo.onRawCanFrame(0x031f, byteArrayOf(0x2c, 0x03, 0x00, 0x25, 0xff.toByte(), 0xfe.toByte(), 0x0d, 0x09))
        assertEquals(108, repo.currentState().coolantTempC.value) // 0x355.b0 - 40 (primary)
        assertEquals(9, repo.currentState().interiorLightLevel.value)  // 0x031F.b7
    }

    @Test fun `repository facade preserves existing coolant and lock behavior`() {
        val repo = VehicleStateRepository(clockMs = { 1_000L })
        repo.onRawCanFrame(0x231, byteArrayOf(0x49, 0x5c, 0xff.toByte(), 0x04, 0x06, 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
        assertEquals(92, repo.currentState().coolantTempC.value)
    }
}