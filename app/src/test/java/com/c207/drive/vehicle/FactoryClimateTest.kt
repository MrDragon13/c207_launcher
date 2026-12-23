package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import com.c207.drive.settings.SpeedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FactoryClimateTest {

    private fun frame(
        flags5: Int = 0,
        flags6: Int = 0,
        leftRaw: Int = 13,
        rightRaw: Int = 14,
        fanRaw: Int = 4,
        lenOverride: Int? = null,
        header0: Int = 0xF2,
        cmd4: Int = 0x1C
    ): ByteArray {
        val body = byteArrayOf(
            header0.toByte(), 0x00, 0xA1.toByte(),
            (lenOverride ?: 6).toByte(),
            cmd4.toByte(),
            flags5.toByte(),
            flags6.toByte(),
            leftRaw.toByte(),
            rightRaw.toByte(),
            fanRaw.toByte(),
            0x00 // checksum placeholder (total 11 bytes = 6 + 5)
        )
        return body
    }

    @Test
    fun rejectsNullShortOversizedWrongHeaderAndBadLength() {
        assertNull(FactoryClimate.decode(null))
        assertNull(FactoryClimate.decode(byteArrayOf()))
        assertNull(FactoryClimate.decode(ByteArray(10)))
        assertNull(FactoryClimate.decode(ByteArray(257)))
        assertNull(FactoryClimate.decode(frame(header0 = 0xAA)))
        assertNull(FactoryClimate.decode(frame(cmd4 = 0x1D)))
        assertNull(FactoryClimate.decode(frame(lenOverride = 5)))
        assertNull(FactoryClimate.decode(frame(lenOverride = 7)))
    }

    @Test
    fun decodesIndependentFlagsAndStaysUnverified() {
        val c = FactoryClimate.decode(
            frame(flags5 = 0b1110_1011, flags6 = (0b101 shl 5) or 0b10000, fanRaw = 0xF6)
        )!!
        assertEquals(true, c.powerOn)
        assertEquals(true, c.acOn)
        assertEquals(true, c.recircOn)
        assertEquals(true, c.frontDefrost)
        assertEquals(true, c.rearDefrost)
        assertEquals(true, c.sync)
        assertEquals(true, c.autoOn)
        assertEquals(5, c.airflowMode)
        assertEquals(3, c.fanLevel) // low nibble 6 = 2 × speed => speed 3
        assertFalse(c.verified)
        assertTrue(c.hasAnyReading())
        assertFalse(c.hasVerifiedReading())

        val off = FactoryClimate.decode(frame(flags5 = 0, flags6 = 0, fanRaw = 0))!!
        assertEquals(false, off.powerOn)
        assertEquals(false, off.acOn)
        assertEquals(false, off.recircOn)
        assertEquals(false, off.frontDefrost)
        assertEquals(false, off.rearDefrost)
        assertEquals(false, off.sync)
        assertEquals(false, off.autoOn)
        assertEquals(0, off.airflowMode)
        assertEquals(0, off.fanLevel)
        assertNull(FactoryClimate.decode(frame(fanRaw = 0x0C))!!.fanLevel)
    }

    @Test
    fun decodesLoHiHalfDegreeStepsAndMatchesSanitizerRange() {
        val loHi = FactoryClimate.decode(frame(leftRaw = 0, rightRaw = 255))!!
        assertNull(loHi.leftTempC)
        assertEquals("LO", loHi.leftLimit)
        assertNull(loHi.rightTempC)
        assertEquals("HI", loHi.rightLimit)

        val steps = FactoryClimate.decode(frame(leftRaw = 1, rightRaw = 39))!!
        assertEquals(16.0f, steps.leftTempC)
        assertEquals(35.0f, steps.rightTempC)
        assertEquals(35.0f, Ntg45TelemetrySanitizer.sanitizeClimateTempC(steps.rightTempC))
        assertNull(Ntg45TelemetrySanitizer.sanitizeClimateTempC(35.5f))

        val mid = FactoryClimate.decode(frame(leftRaw = 13, rightRaw = 14))!!
        assertEquals(22.0f, mid.leftTempC)
        assertEquals(22.5f, mid.rightTempC)

        val garbage = FactoryClimate.decode(frame(leftRaw = 40, rightRaw = 200))!!
        assertNull(garbage.leftTempC)
        assertNull(garbage.leftLimit)
        assertNull(garbage.rightTempC)
        assertNull(garbage.rightLimit)
    }

    @Test
    fun capturedFactoryClimateFramesDecodeAndRejectCorruptChecksum() {
        fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()
        val first = hex("F2 00 A1 0A 1C C0 11 0B 0D 16 16 00 00 00 23")
        val second = hex("F2 00 A1 0A 1C C0 11 0D 0D 16 16 00 00 00 21")
        val before = FactoryClimate.decode(first)!!
        val after = FactoryClimate.decode(second)!!
        assertTrue(before.verified)
        assertTrue(after.verified)
        assertEquals(21f, before.leftTempC)
        assertEquals(22f, after.leftTempC)
        assertEquals(22f, after.rightTempC)
        assertEquals(3, after.fanLevel)
        assertEquals(3, after.rightFanLevel)
        assertTrue(after.rightFanAuto == true)
        assertTrue(after.acOn == true)
        assertTrue(after.fanAuto == true)
        val autoFan = FactoryClimate.decode(frame(fanRaw = 0x14))!!
        assertEquals(2, autoFan.fanLevel)
        assertTrue(autoFan.fanAuto == true)
        second[7] = 15
        assertFalse(FactoryClimate.decode(second)!!.verified)
        val repo = VehicleStateRepository { 1000L }
        repo.onCanReading(CanReading.Raw(first))
        assertEquals(SignalQuality.VALID, repo.currentState().climate.quality)
        repo.onCanReading(CanReading.Raw(second))
        assertEquals(21f, repo.currentState().climate.value!!.leftTempC)
    }

    @Test
    fun repositoryTracksFreshZeroVsMissingAndExpiresSignalsWithFakeClock() {
        var now = 10_000L
        val repo = VehicleStateRepository(SpeedSource.AUTO_CAN_GPS) { now }

        assertEquals(SignalQuality.UNAVAILABLE, repo.currentState().speedKmh.quality)
        assertNull(VehicleStatus.from(repo.currentState()).displaySpeed)

        // Fresh CAN 0 is VALID (distinct from UNAVAILABLE!)
        repo.onCanSpeed(0)
        repo.onCanRpm(750)
        repo.onGearLabel("P")
        repo.onParkBrake(true)
        repo.onClimate(ClimateState(powerOn = true, leftTempC = 22.0f, verified = true))

        val active = repo.currentState()
        assertEquals(SignalQuality.VALID, active.speedKmh.quality)
        assertEquals(0, active.speedKmh.value)
        assertEquals(SignalQuality.VALID, active.rpm.quality)
        assertEquals(SignalQuality.VALID, active.gearLabel.quality)
        assertEquals(SignalQuality.UNVERIFIED, active.parkGear.quality)
        assertTrue(active.climate.value!!.hasVerifiedReading())

        // CAN values never expire: the last received speed is still current, and
        // GPS cannot displace a live CAN value.
        now += VehicleStateRepository.SPEED_TTL_MS + 500L
        assertEquals(SignalQuality.VALID, repo.currentState().speedKmh.quality)
        assertEquals(0, repo.currentState().speedKmh.value)
        repo.onGpsSpeed(42)
        assertEquals(0, repo.currentState().speedKmh.value)
        assertEquals("zxw_can_speed", repo.currentState().speedKmh.source)

        // CAN returns -> takes priority over GPS again
        repo.onCanSpeed(48)
        assertEquals(48, repo.currentState().speedKmh.value)
        assertEquals("zxw_can_speed", repo.currentState().speedKmh.source)

        // Advance way past all TTLs -> CAN values are held as last known
        now += 120_000L
        assertEquals(SignalQuality.VALID, repo.currentState().rpm.quality)
        assertEquals(SignalQuality.VALID, repo.currentState().gearLabel.quality)
        assertEquals(SignalQuality.UNVERIFIED, repo.currentState().parkGear.quality)
        assertEquals(SignalQuality.VALID, repo.currentState().climate.quality)
    }

    @Test
    fun unverifiedClimateCannotCreateVehicleReadings() {
        val repo = VehicleStateRepository { 1000L }
        repo.onClimate(ClimateState(powerOn = false, leftTempC = 22f, verified = false))
        val state = repo.currentState()
        assertEquals(SignalQuality.UNVERIFIED, state.climate.quality)
        assertFalse(VehicleStatus.from(state).hasCarReadings)
        assertNull(VehicleStatus.from(state).climate)
        repo.onClimate(ClimateState(powerOn = true, leftTempC = 22f, verified = true))
        assertEquals(SignalQuality.VALID, repo.currentState().climate.quality)
        assertTrue(VehicleStatus.from(repo.currentState()).hasCarReadings)
    }
}
