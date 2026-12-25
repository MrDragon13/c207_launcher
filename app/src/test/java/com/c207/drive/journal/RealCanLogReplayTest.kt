package com.c207.drive.journal

import com.c207.drive.vehicle.FactoryMcuFrame
import com.c207.drive.vehicle.McuLogObserver
import com.c207.drive.vehicle.RawCanC207Decoder
import com.c207.drive.vehicle.VinAccumulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Replays real C207 `GT7HPro-CAR` CAN1 captures through the production
 * `McuLogObserver.parseReceived -> FactoryMcuFrame.rawCan1D -> RawCanC207Decoder`
 * pipeline and feeds the decoded stream into the Board Journal engines.
 */
class RealCanLogReplayTest {
    private val realLogFile = File(
        System.getenv("C207_CAN_REPLAY") ?:
        "C:\\Users\\Maksim\\.gemini\\antigravity\\brain\\77acfffe-293c-4abc-acd8-58a60e9ec533\\scratch\\can1_fulltank_2237.log"
    )

    @Test
    fun `replays real can1_fulltank_2237 capture with real timestamps`() {
        assumeTrue("Real CAN capture not present on this host", realLogFile.exists())

        val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val tripAgg = TripAggregator()
        val smart = SmartJourneyTracker()
        val refuel = RefuelDetector()
        val bt = BatteryAndThermalTracker()

        var framesParsed = 0
        var decodedCount = 0
        var lastOdo: Float? = null
        var lastFuel: Int? = null
        var lastBat: Float? = null
        var lastTemp: Float? = null
        var lastCoolant: Int? = null
        var lastRpm: Int? = null
        var lastSpeed: Float? = null
        var lastIgn: String? = null
        var lastSteer: Float? = null
        var lastGas: Int? = null
        var seen66L = false
        var seenBattery14V = false
        var refuelCount = 0
        var lastTs = 0L
        val vinAccumulator = VinAccumulator(OwnerHistorySeed.VIN_SHA256)
        var vinObservation: VinAccumulator.Observation? = null

        realLogFile.useLines(Charsets.UTF_16LE) { lines ->
            for (line in lines) {
                val frame = McuLogObserver.parseReceived(line) ?: continue
                framesParsed++
                val cmd = frame[4].toInt() and 0xFF
                if (cmd != 0x1D) continue
                val (id, payload) = FactoryMcuFrame.rawCan1D(frame) ?: continue
                val reading = RawCanC207Decoder.decode(id, payload) ?: continue
                decodedCount++

                val tsToken = line.take(18)
                val ts = runCatching { fmt.parse(tsToken)?.time }.getOrNull() ?: lastTs
                if (ts > 0L) lastTs = ts

                when (reading) {
                    is RawCanC207Decoder.Reading.Ignition -> lastIgn = reading.state.name
                    is RawCanC207Decoder.Reading.OutsideTemp -> {
                        lastTemp = reading.tempC
                        reading.odometerKm?.let { lastOdo = it }
                    }
                    is RawCanC207Decoder.Reading.Fuel -> {
                        reading.liters?.let {
                            lastFuel = it
                            if (it == 66) seen66L = true
                        }
                    }
                    is RawCanC207Decoder.Reading.BatteryVoltage -> {
                        lastBat = reading.volts
                        if (reading.volts in 13.5f..15.2f) seenBattery14V = true
                    }
                    is RawCanC207Decoder.Reading.Engine -> {
                        lastRpm = reading.rpm
                        lastCoolant = reading.coolantTempC
                        lastGas = ((reading.gasPedalRaw * 100f) / 255f).toInt().coerceIn(0, 100)
                    }
                    is RawCanC207Decoder.Reading.Steering -> lastSteer = reading.angleDeg
                    is RawCanC207Decoder.Reading.WheelSpeeds -> {
                        lastSpeed = (reading.frontLeftKmh + reading.frontRightKmh + reading.rearLeftKmh + reading.rearRightKmh) / 4f
                    }
                    is RawCanC207Decoder.Reading.VinFragment -> {
                        vinAccumulator.onFragment(reading.index, reading.text)?.let { vinObservation = it }
                    }
                    else -> Unit
                }

                if (lastTs > 0L) {
                    tripAgg.onSample(
                        nowMs = lastTs,
                        odometerKm = lastOdo,
                        speedKmh = lastSpeed,
                        rpm = lastRpm,
                        coolantC = lastCoolant,
                        batteryV = lastBat,
                        fuelLiters = lastFuel,
                        outsideTempC = lastTemp,
                        gasPct = lastGas,
                        acOn = false,
                        steeringAngleDeg = lastSteer
                    )
                    smart.onSample(lastTs, lastOdo, lastSpeed, lastRpm, lastFuel)
                    bt.onSample(lastTs, lastIgn, lastBat, lastRpm, lastCoolant, lastTemp, lastOdo, false, false)
                    if (refuel.onSample(lastTs, lastOdo, lastFuel) != null) refuelCount++
                }
            }
        }

        assertTrue("Expected real CAN frames parsed, got $framesParsed", framesParsed > 1000)
        assertTrue("Expected decoded supported readings, got $decodedCount", decodedCount > 100)
        assertTrue("Expected 66L full tank reading from 0x10c", seen66L)
        assertTrue("Expected 13.5-15.2V alternator voltage from 0x205", seenBattery14V)
        assertNotNull("Expected odometer from 0x19f", lastOdo)
        assertTrue("Expected realistic odometer (~120700 km), got $lastOdo", lastOdo!! in 120_000f..122_000f)
        assertEquals("Steady full-tank log must not invent spurious refuels", 0, refuelCount)
        assertTrue("Outside temp must be finite", lastTemp == null || lastTemp!!.isFinite())
        assertNotNull("Expected multiplexed 0x204 VIN fragments in the real capture", vinObservation)
        assertEquals(OwnerHistorySeed.VIN_MASK, vinObservation!!.masked)
        assertTrue("Real VIN should match the owner history seed without exposing it", vinObservation!!.matchesHistory)
    }

    @Test
    fun `epoch logcat timestamp parser extracts millis and rejects malformed lines`() {
        val sample = "1797839978.601  3163  3163 D SerialPortData: receiveData: 0xf2 0x00 0xa1 0x0c 0x1d 0x00 0x00 0x03 0xd3 0x00 0x00 0x04 0xc9 0x00 0x00 0x00 0x92"
        val ms = McuLogObserver.sourceTimestampMs(sample)
        assertNotNull(ms)
        assertEquals(1797839978601L, ms!!)
        assertNull(McuLogObserver.sourceTimestampMs("12-20 22:37:51.917 D SerialPortData: bad"))
    }

    @Test
    fun `out-of-order epoch timestamps do not corrupt 0-100 acceleration run`() {
        val engine = AccelerationTimerEngine()
        engine.arm(1000L, 0f)
        for (t in 1100L..1900L step 100L) engine.onSample(t, 0f, 0f, 0f, 0f)
        assertEquals(AccelPhase.ARMED, engine.liveState().phase)
        engine.onSample(2000L, 2f, 2f, 2f, 2f, gasPct = 100)
        // Jump backwards in time (clock skew)
        val afterSkew = engine.onSample(1500L, 50f, 50f, 50f, 50f, gasPct = 100)
        assertNull(afterSkew)
        assertFalse(engine.liveState().phase == AccelPhase.DONE)
    }

    @Test
    fun `fuel 0xFF sentinel is ignored and never triggers consumption or refuel`() {
        val raw = byteArrayOf(0x00, 0xFF.toByte(), 0xFF.toByte(), 0x07, 0x01, 0xC8.toByte(), 0x03, 0x7F)
        val decoded = RawCanC207Decoder.decode(0x10c, raw) as? RawCanC207Decoder.Reading.Fuel
        assertTrue(decoded == null || decoded.liters == null)
    }
}
