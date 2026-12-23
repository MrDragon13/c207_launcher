package com.c207.drive.journal

import com.c207.drive.core.model.CentralLockState
import com.c207.drive.core.model.DriveMode
import com.c207.drive.ui.climate.ClimateCanInput
import com.c207.drive.ui.climate.ClimateComposer
import com.c207.drive.vehicle.CentralLockLatch
import com.c207.drive.vehicle.DriveModeTracker
import com.c207.drive.vehicle.FactoryMcuFrame
import com.c207.drive.vehicle.LockLatchSnapshot
import com.c207.drive.vehicle.LockLatchStore
import com.c207.drive.vehicle.McuLogObserver
import com.c207.drive.vehicle.RawCanC207Decoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream

/**
 * Replays short slices of real 2026-12-23 drive captures through the production
 * McuLogLineParser -> FactoryMcuFrame.rawCan1D -> RawCanC207Decoder pipeline.
 * Fixtures are verbatim log lines (CAN 0x204/VIN excluded), gzipped to keep the repo small.
 */
class RealCanReplayCorpusTest {
    private class FakeLockStore : LockLatchStore {
        var snapshot: LockLatchSnapshot? = null
        override fun load() = snapshot
        override fun save(snapshot: LockLatchSnapshot) { this.snapshot = snapshot }
    }

    private fun replay(name: String, onReading: (Int, ByteArray, RawCanC207Decoder.Reading) -> Unit): Int {
        val stream = javaClass.classLoader!!.getResourceAsStream("replay/$name")!!
        val lines = GZIPInputStream(stream).bufferedReader().readLines()
        var decoded = 0
        for (line in lines) {
            val frame = McuLogObserver.parseReceived(line) ?: continue
            if ((frame[4].toInt() and 0xFF) != 0x1D) continue
            val (id, payload) = FactoryMcuFrame.rawCan1D(frame) ?: continue
            val reading = RawCanC207Decoder.decode(id, payload) ?: continue
            decoded++
            onReading(id, payload, reading)
        }
        return decoded
    }

    @Test fun `lock captures latch LOCKED`() {
        val latch = CentralLockLatch(FakeLockStore())
        var pulses = 0
        replay("locks_20261223.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.CentralLockPulse) {
                pulses++
                latch.onPulse(r.command, 81)
            }
        }
        assertTrue(pulses >= 1)
        assertEquals(CentralLockState.LOCKED, latch.state())
    }

    @Test fun `drive mode capture reconstructs S A M and E`() {
        val tracker = DriveModeTracker()
        val seen = mutableListOf<DriveMode>()
        var lastPressed = false
        replay("drive_modes_20261223.log.gz") { _, _, r ->
            when (r) {
                is RawCanC207Decoder.Reading.DriveDynamics -> tracker.onModeBit(r.economyMode)
                is RawCanC207Decoder.Reading.ModeButton -> {
                    // 0x03FC.b0 stays at 0xEC for several frames: only the rising edge is one press.
                    if (r.pressed && !lastPressed) seen += tracker.onButtonPulse().mode
                    lastPressed = r.pressed
                }
                else -> Unit
            }
        }
        assertEquals(listOf(DriveMode.S, DriveMode.A, DriveMode.M), seen)
        assertEquals(DriveMode.E, tracker.mode) // 0x0388 E bit returned at 15:02:41.722
    }

    @Test fun `climate capture toggles AUTO and AUTO wins the label`() {
        var sawAutoOn = false
        var sawAutoOff = false
        var lastDir: Int? = null
        replay("climate_auto_20261223.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.ClimateAirflow) {
                if (r.autoOn == true) sawAutoOn = true
                if (r.autoOn == false) sawAutoOff = true
                lastDir = r.driverDirCode
            }
        }
        assertTrue(sawAutoOn)
        assertTrue(sawAutoOff)
        val c = ClimateComposer.compose(ClimateCanInput(driverDirCode = lastDir, autoOn = true), factory = null)
        assertEquals("AUTO", ClimateComposer.airflowLabel(c))
    }

    @Test fun `door capture sees the driver door open and then closed`() {
        val seen = mutableListOf<Boolean?>()
        replay("doors_20261223.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.DoorFlags) seen += r.driverOpen
        }
        assertTrue(seen.contains(true))
        assertEquals(false, seen.last())
    }

    @Test fun `mirror fold and unfold captures decode folded state from 0x3D1`() {
        val folded = mutableListOf<Boolean>()
        replay("mirrors_folded_20261222.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.MirrorsFolded) folded += r.folded
        }
        val unfolded = mutableListOf<Boolean>()
        replay("mirrors_unfolded_20261222.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.MirrorsFolded) unfolded += r.folded
        }
        assertTrue(folded.isNotEmpty())
        assertTrue(folded.all { it })
        assertTrue(unfolded.isNotEmpty())
        assertTrue(unfolded.none { it })
    }

    @Test fun `interior light captures report lit level on and zero off`() {
        val onLevels = mutableListOf<Int>()
        replay("interior_light_on_20261222.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.InteriorLight) {
                assertTrue("expected lit interior light", r.on)
                onLevels += r.level
            }
        }
        val offReadings = mutableListOf<RawCanC207Decoder.Reading.InteriorLight>()
        replay("interior_light_off_20261222.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.InteriorLight) offReadings += r
        }
        assertTrue(onLevels.isNotEmpty())
        assertTrue("expected observed level 0x14", onLevels.any { it == 0x14 })
        assertTrue(onLevels.all { it in 0x08..0x1F })
        assertTrue(offReadings.isNotEmpty())
        assertTrue(offReadings.all { !it.on && it.level == 0 })
    }

    @Test fun `pdc captures decode front and rear proximity levels`() {
        val front = mutableListOf<RawCanC207Decoder.Reading.ParkingSensors>()
        replay("pdc_front_left_2_20261222.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.ParkingSensors) front += r
        }
        val rear = mutableListOf<RawCanC207Decoder.Reading.ParkingSensors>()
        replay("pdc_rear_l7_r4_20261222.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.ParkingSensors) rear += r
        }
        assertTrue(front.isNotEmpty())
        assertTrue(front.all { !it.pdcOff && it.frontLeft == 2 && it.frontRight == 0 && it.rearLeft == null && it.rearRight == null })
        assertTrue(rear.isNotEmpty())
        assertTrue(rear.all { !it.pdcOff && it.frontLeft == 0 && it.frontRight == 0 && it.rearLeft == 7 && it.rearRight == 4 })
    }

    @Test fun `pdc odd frame 92f0 decodes by nibble rules and is not treated as self-test`() {
        // Real 2026-12-23 ~14:44:30 slice (c207_drive_20261223_p1_a.log): 0x2EE frame
        // 0c 79 05 92 f0 04 00 00 (b3=0x92, b6=0x00) appears in a coherent sequence, not self-test 99/99.
        val odd = mutableListOf<RawCanC207Decoder.Reading.ParkingSensors>()
        replay("pdc_odd_front_right7_20261223.log.gz") { _, payload, r ->
            if (r is RawCanC207Decoder.Reading.ParkingSensors &&
                payload.size >= 7 && (payload[3].toInt() and 0xFF) == 0x92 && (payload[6].toInt() and 0xFF) == 0x00
            ) {
                odd += r
            }
        }
        assertTrue("expected odd 0x2EE frame b3=0x92 b6=0x00 in replay", odd.isNotEmpty())
        assertTrue(odd.all { !it.pdcOff && it.frontRight == 7 && it.frontLeft == 0 && it.rearLeft == null && it.rearRight == null })
    }

    @Test fun `driver window partial capture reports position from 0x002`() {
        val positions = mutableListOf<Int?>()
        val legacy = mutableListOf<Boolean>()
        replay("driver_window_partial_20261222.log.gz") { _, _, r ->
            if (r is RawCanC207Decoder.Reading.DoorSummary) {
                assertTrue(r.driverFrontWindowFrameValid)
                positions += r.driverFrontWindowPosition
                legacy += r.driverFrontWindowLegacyOpen
            }
        }
        assertTrue(positions.isNotEmpty())
        assertTrue("expected observed position 0x77", positions.any { it == 0x77 })
        assertTrue(legacy.any { it })
    }
}
