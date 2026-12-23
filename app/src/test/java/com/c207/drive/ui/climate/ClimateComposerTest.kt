package com.c207.drive.ui.climate

import com.c207.drive.vehicle.ClimateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClimateComposerTest {
    @Test fun `empty inputs are unavailable`() {
        val c = ClimateComposer.compose(ClimateCanInput(), null)
        assertFalse(c.available)
        assertNull(c.powerOn)
        assertNull(c.acOn)
        assertNull(c.ecoOn)
        assertNull(c.recircOn)
        assertNull(c.rearDefrost)
        assertNull(c.autoOn)
        assertFalse(c.maxDefrost)
        assertEquals(ZoneMode.UNKNOWN, c.zoneMode)
        assertEquals(TempDisplay(), c.driverTemp)
        assertEquals(TempDisplay(), c.passengerTemp)
        assertNull(c.driverAirflow)
        assertNull(c.passengerAirflow)
        assertNull(c.fanLevel)
        assertFalse(c.fanSidesDiffer)
        assertEquals("—°", ClimateComposer.tempLabel(c.driverTemp))
        assertTrue(ClimateComposer.modeFlags(c).isEmpty())

        // Unverified or blank factory captures behave as absent.
        val unverified = ClimateComposer.compose(
            ClimateCanInput(),
            ClimateState(powerOn = true, leftTempC = 21f, verified = false)
        )
        assertFalse(unverified.available)
        assertNull(unverified.powerOn)
        assertNull(unverified.driverAirflow)
        assertFalse(ClimateComposer.compose(ClimateCanInput(), ClimateState(verified = true)).available)
    }

    @Test fun `driver and passenger directions are independent`() {
        val c = ClimateComposer.compose(ClimateCanInput(driverDirCode = 0x3, passengerDirCode = 0x6), null)
        assertTrue(c.available)
        assertEquals("Стекло · Лицо · Ноги", c.driverAirflow)
        assertEquals("Ноги", c.passengerAirflow)

        val onlyDriver = ClimateComposer.compose(ClimateCanInput(driverDirCode = 0x9), null)
        assertEquals("Лицо", onlyDriver.driverAirflow)
        assertNull(onlyDriver.passengerAirflow)

        assertEquals("Стекло · Лицо", ClimateComposer.dirLabel(0x1))
        assertEquals("Стекло · Лицо · Ноги", ClimateComposer.dirLabel(0x3))
        assertEquals("Стекло · Ноги", ClimateComposer.dirLabel(0x5))
        assertEquals("Ноги", ClimateComposer.dirLabel(0x6))
        assertEquals("Лицо · Ноги", ClimateComposer.dirLabel(0x8))
        assertEquals("Лицо", ClimateComposer.dirLabel(0x9))
        assertEquals("Стекло", ClimateComposer.dirLabel(0xC))
        assertNull(ClimateComposer.dirLabel(0x0))
        assertNull(ClimateComposer.dirLabel(0x2))
        assertNull(ClimateComposer.dirLabel(null))
    }

    @Test fun `auto or max defrost from either source turns flag on`() {
        val fanAutoFactory = ClimateState(powerOn = true, autoOn = false, fanAuto = true, frontDefrost = false, verified = true)
        val fromFanAuto = ClimateComposer.compose(ClimateCanInput(), fanAutoFactory)
        assertEquals(true, fromFanAuto.autoOn)
        assertFalse(fromFanAuto.maxDefrost)

        val fromRightFanAuto = ClimateComposer.compose(
            ClimateCanInput(),
            ClimateState(acOn = true, rightFanAuto = true, verified = true)
        )
        assertEquals(true, fromRightFanAuto.autoOn)

        val fromFactoryAuto = ClimateComposer.compose(
            ClimateCanInput(),
            ClimateState(acOn = true, autoOn = true, verified = true)
        )
        assertEquals(true, fromFactoryAuto.autoOn)

        val fromCan = ClimateComposer.compose(ClimateCanInput(autoOn = true, maxDefrost = true), null)
        assertEquals(true, fromCan.autoOn)
        assertTrue(fromCan.maxDefrost)

        val fromFactoryMax = ClimateComposer.compose(
            ClimateCanInput(),
            ClimateState(acOn = true, frontDefrost = true, verified = true)
        )
        assertTrue(fromFactoryMax.maxDefrost)

        assertEquals(false, ClimateComposer.compose(ClimateCanInput(autoOn = false), null).autoOn)
        val factoryOff = ClimateComposer.compose(
            ClimateCanInput(),
            ClimateState(acOn = true, autoOn = false, verified = true)
        )
        assertEquals(false, factoryOff.autoOn)
    }

    @Test fun `zone mode never shows ZONE together with SYNC or DUAL`() {
        val dualSync = ClimateState(powerOn = true, acOn = true, dualOn = true, sync = true, ecoOn = true, verified = true)
        val noneFactory = ClimateState(powerOn = true, verified = true)

        // CAN zoneSplit=true wins over factory dualOn/sync.
        val zone = ClimateComposer.compose(ClimateCanInput(zoneSplit = true), dualSync)
        assertEquals(ZoneMode.ZONE, zone.zoneMode)
        assertEquals(listOf("ZONE"), ClimateComposer.modeFlags(zone).filter { it in setOf("ZONE", "DUAL", "SYNC") })

        // CAN zoneSplit=false with factory dualOn=true → DUAL; sync=true (no dual) → SYNC; neither → NONE.
        val dual = ClimateComposer.compose(ClimateCanInput(zoneSplit = false), dualSync)
        assertEquals(ZoneMode.DUAL, dual.zoneMode)
        assertEquals(listOf("DUAL"), ClimateComposer.modeFlags(dual).filter { it in setOf("ZONE", "DUAL", "SYNC") })

        val sync = ClimateComposer.compose(
            ClimateCanInput(zoneSplit = false),
            ClimateState(powerOn = true, sync = true, verified = true)
        )
        assertEquals(ZoneMode.SYNC, sync.zoneMode)
        assertEquals(listOf("SYNC"), ClimateComposer.modeFlags(sync).filter { it in setOf("ZONE", "DUAL", "SYNC") })

        val none = ClimateComposer.compose(ClimateCanInput(zoneSplit = false), noneFactory)
        assertEquals(ZoneMode.NONE, none.zoneMode)
        assertEquals(emptyList<String>(), ClimateComposer.modeFlags(none).filter { it in setOf("ZONE", "DUAL", "SYNC") })

        // CAN zoneSplit=null uses factory fallback.
        assertEquals(ZoneMode.DUAL, ClimateComposer.compose(ClimateCanInput(), dualSync).zoneMode)
        assertEquals(
            ZoneMode.SYNC,
            ClimateComposer.compose(ClimateCanInput(), ClimateState(powerOn = true, sync = true, verified = true)).zoneMode
        )
        assertEquals(ZoneMode.UNKNOWN, ClimateComposer.compose(ClimateCanInput(), noneFactory).zoneMode)
        assertEquals(ZoneMode.UNKNOWN, ClimateComposer.compose(ClimateCanInput(), null).zoneMode)

        // modeFlags contains at most one zone label across combinations, plus AC/AUTO/ECO.
        val combos = listOf(
            ClimateComposer.compose(ClimateCanInput(autoOn = true), dualSync),
            zone, dual, sync, none,
            ClimateComposer.compose(
                ClimateCanInput(zoneSplit = true),
                ClimateState(powerOn = true, sync = true, verified = true)
            )
        )
        for (c in combos) {
            assertTrue(ClimateComposer.modeFlags(c).count { it in setOf("ZONE", "DUAL", "SYNC") } <= 1)
        }
        assertEquals(
            listOf("AC", "AUTO", "ECO", "DUAL"),
            ClimateComposer.modeFlags(ClimateComposer.compose(ClimateCanInput(autoOn = true), dualSync))
        )
    }

    @Test fun `setpoints used only when factory temperature is missing`() {
        val factory = ClimateState(leftTempC = 21f, rightTempC = null, acOn = true, verified = true)
        val c = ClimateComposer.compose(ClimateCanInput(driverSetpointC = 20f, passengerSetpointC = 22f), factory)
        assertEquals(TempDisplay(21f, null), c.driverTemp)
        assertEquals(TempDisplay(22f, null), c.passengerTemp)
        assertEquals("21°", ClimateComposer.tempLabel(c.driverTemp))
        assertEquals("22°", ClimateComposer.tempLabel(c.passengerTemp))

        val canOnly = ClimateComposer.compose(ClimateCanInput(driverSetpointC = 20.5f, passengerSetpointC = 22f), null)
        assertTrue(canOnly.available)
        assertEquals(TempDisplay(20.5f, null), canOnly.driverTemp)
        assertEquals("20.5°", ClimateComposer.tempLabel(canOnly.driverTemp))
        assertEquals("22°", ClimateComposer.tempLabel(canOnly.passengerTemp))

        val limits = ClimateComposer.compose(
            ClimateCanInput(driverSetpointC = 20f, passengerSetpointC = 22f),
            ClimateState(leftLimit = "LO", rightLimit = "HI", acOn = true, verified = true)
        )
        assertEquals(TempDisplay(null, "LO"), limits.driverTemp)
        assertEquals("LO", ClimateComposer.tempLabel(limits.driverTemp))
        assertEquals(TempDisplay(null, "HI"), limits.passengerTemp)
        assertEquals("HI", ClimateComposer.tempLabel(limits.passengerTemp))
        assertEquals("—°", ClimateComposer.tempLabel(TempDisplay()))
    }

    @Test fun `airflow falls back to factory bitmask`() {
        val factory = ClimateState(airflowMode = 5, rightAirflowMode = 2, acOn = true, verified = true)
        val c = ClimateComposer.compose(ClimateCanInput(), factory)
        assertTrue(c.available)
        assertEquals("Стекло · Ноги", c.driverAirflow)
        assertEquals("Лицо", c.passengerAirflow)

        // Right mask falls back to the single factory mask when absent.
        val single = ClimateComposer.compose(
            ClimateCanInput(),
            ClimateState(airflowMode = 0x7, acOn = true, verified = true)
        )
        assertEquals("Стекло · Лицо · Ноги", single.driverAirflow)
        assertEquals("Стекло · Лицо · Ноги", single.passengerAirflow)

        // CAN direction overrides the factory mask per side.
        val mixed = ClimateComposer.compose(ClimateCanInput(driverDirCode = 0x9), factory)
        assertEquals("Лицо", mixed.driverAirflow)
        assertEquals("Лицо", mixed.passengerAirflow)

        val zero = ClimateComposer.compose(
            ClimateCanInput(),
            ClimateState(airflowMode = 0, acOn = true, verified = true)
        )
        assertNull(zero.driverAirflow)
        assertNull(zero.passengerAirflow)
    }

    @Test fun `fan level keeps five speeds and detects side difference`() {
        assertEquals(5, ClimateComposer.FAN_LEVEL_MAX)
        val factory = ClimateState(fanLevel = 12, rightFanLevel = 7, verified = true)
        val c = ClimateComposer.compose(ClimateCanInput(), factory)
        assertEquals(5, c.fanLevel)
        assertTrue(c.fanSidesDiffer)

        val same = ClimateComposer.compose(
            ClimateCanInput(),
            ClimateState(fanLevel = 5, rightFanLevel = 5, verified = true)
        )
        assertEquals(5, same.fanLevel)
        assertFalse(same.fanSidesDiffer)

        val noRight = ClimateComposer.compose(ClimateCanInput(), ClimateState(fanLevel = 4, verified = true))
        assertEquals(4, noRight.fanLevel)
        assertFalse(noRight.fanSidesDiffer)

        val clampedHigh = ClimateComposer.compose(ClimateCanInput(), ClimateState(fanLevel = 15, verified = true))
        assertEquals(5, clampedHigh.fanLevel)
        val clampedLow = ClimateComposer.compose(ClimateCanInput(), ClimateState(fanLevel = -2, verified = true))
        assertEquals(0, clampedLow.fanLevel)
    }

    @Test fun `can fan level and auto are fallback besides factory`() {
        val canOnly = ClimateComposer.compose(ClimateCanInput(fanLevel = 4), null)
        assertTrue(canOnly.available)
        assertEquals(4, canOnly.fanLevel)
        val factoryWins = ClimateComposer.compose(
            ClimateCanInput(fanLevel = 4),
            ClimateState(fanLevel = 2, verified = true)
        )
        assertEquals(2, factoryWins.fanLevel)
        assertEquals(true, ClimateComposer.compose(ClimateCanInput(fanAuto = true), null).autoOn)
        assertEquals(false, ClimateComposer.compose(ClimateCanInput(fanAuto = false), null).autoOn)
        assertEquals(true, ClimateComposer.compose(
            ClimateCanInput(fanAuto = true),
            ClimateState(autoOn = false, verified = true)
        ).autoOn)
    }

    @Test fun `factory-only reading still available and powerOn false passes through`() {
        val factory = ClimateState(
            powerOn = false, acOn = false, ecoOn = false, recircOn = false,
            rearDefrost = false, autoOn = false, leftTempC = 22f, rightTempC = 22f,
            fanLevel = 3, verified = true
        )
        val c = ClimateComposer.compose(ClimateCanInput(), factory)
        assertTrue(c.available)
        assertEquals(false, c.powerOn)
        assertEquals(false, c.acOn)
        assertEquals(false, c.ecoOn)
        assertEquals(false, c.recircOn)
        assertEquals(false, c.rearDefrost)
        assertEquals(false, c.autoOn)
        assertFalse(c.maxDefrost)
        assertEquals(3, c.fanLevel)
        assertFalse(c.fanSidesDiffer)
        assertEquals("22°", ClimateComposer.tempLabel(c.driverTemp))
        assertEquals("22°", ClimateComposer.tempLabel(c.passengerTemp))
        assertEquals(ZoneMode.UNKNOWN, c.zoneMode)
        assertTrue(ClimateComposer.modeFlags(c).isEmpty())
    }

    @Test fun `AUTO wins over the last manual airflow code`() {
        // real drive data: while AUTO was on, 0x00BB.b0 still carried 0x99 (manual code)
        val c = ClimateComposer.compose(ClimateCanInput(driverDirCode = 0x9, passengerDirCode = 0x9, autoOn = true), factory = null)
        assertEquals("AUTO", ClimateComposer.airflowLabel(c))
    }

    @Test fun `manual directions are unchanged when AUTO is off`() {
        val c = ClimateComposer.compose(ClimateCanInput(driverDirCode = 0x9, passengerDirCode = 0x9, autoOn = false), factory = null)
        assertEquals("Лицо", ClimateComposer.airflowLabel(c))
    }
}
