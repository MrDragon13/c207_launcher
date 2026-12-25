package com.c207.drive.journal

import com.c207.drive.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalsTabModelTest {
    @Test fun `groups are ordered and temperatures carry their sources`() {
        val state = VehicleState(
            coolantTempC = VehicleSignal.valid(100, "c207_can1_0x231", 1L, "v3"),
            oilTempC = VehicleSignal.valid(99, "c207_can1_0x355", 1L, "v3"),
            temp355B1C = VehicleSignal.provisional(101, "c207_can1_0x355", 1L, "v3")
        )
        val groups = SignalsTabModel.build(state)
        assertEquals(
            listOf("Температуры", "Климат", "Свет и поворотники", "Двери, окна, замок", "Двигатель и КПП", "Топливо, пробег и электрика", "Парктроник и тормоз", "Кузов и безопасность", "Прочее"),
            groups.map { it.title }
        )
        assertTrue(groups.all { it.collapsed })
        val temps = groups.first().rows
        assertEquals("100 °C", temps.first { it.label == "ОЖ (осн.)" }.value)
        val t355 = temps.first { it.label.contains("0x355.b1") }
        assertTrue(t355.label.contains("не КПП"))
        assertFalse(t355.label.contains("gearbox", ignoreCase = true))
        assertFalse(t355.label.contains("АКПП", ignoreCase = true))
        // Setpoints are climate controls, not measured temperatures.
        assertTrue(temps.none { it.label.startsWith("Климат ") })
        assertTrue(groups.first { it.title == "Климат" }.rows.any { it.label == "Климат вод." })
    }

    @Test fun `unavailable signals are shown as dashes with their source`() {
        val state = VehicleState()
        val doors = SignalsTabModel.build(state).first { it.title == "Двери, окна, замок" }.rows
        assertEquals("отперт", doors.first { it.label == "Замок" }.value) // boot default is a real VALID state
        val driver = doors.first { it.label == "Дверь водителя" }
        assertEquals("—", driver.value)
        assertTrue(driver.detail!!.contains("no_can_door_decoder"))
    }
    @Test fun lastLockEventIsExposedAsHumanText() {
        val state = VehicleState(
            lastLockEvent = VehicleSignal.valid("\u043D\u0435\u0438\u0437\u0432\u0435\u0441\u0442\u043D\u044B\u0439 \u0432\u0430\u0440\u0438\u0430\u043D\u0442", "c207_can1_0x012d", 1_000L, "v3")
        )
        val row = SignalsTabModel.build(state).flatMap { it.rows }
            .first { it.label == "\u041F\u043E\u0441\u043B\u0435\u0434\u043D\u0435\u0435 \u0441\u043E\u0431\u044B\u0442\u0438\u0435 \u0437\u0430\u043C\u043A\u0430" }
        assertEquals("\u043D\u0435\u0438\u0437\u0432\u0435\u0441\u0442\u043D\u044B\u0439 \u0432\u0430\u0440\u0438\u0430\u043D\u0442", row.value)
        assertTrue(row.detail!!.contains("c207_can1_0x012d"))
    }

    @Test fun `signature is stable for same groups and changes when a row changes`() {
        val groups = SignalsTabModel.build(VehicleState(coolantTempC = VehicleSignal.valid(90, "src", 1L, "v3")))
        val same = SignalsTabModel.build(VehicleState(coolantTempC = VehicleSignal.valid(90, "src", 1L, "v3")))
        val changed = SignalsTabModel.build(VehicleState(coolantTempC = VehicleSignal.valid(91, "src", 2L, "v3")))

        val sig = SignalsTabModel.signature(groups)
        assertEquals(sig, SignalsTabModel.signature(same))
        assertNotEquals(sig, SignalsTabModel.signature(changed))
    }

    @Test fun `signature decision skips render only when signature is unchanged`() {
        val groups = SignalsTabModel.build(VehicleState())
        val sig = SignalsTabModel.signature(groups)
        assertEquals(true, SignalsTabModel.needsSignalsRender(previousSignature = null, nextSignature = sig))
        assertEquals(true, SignalsTabModel.needsSignalsRender(previousSignature = "other", nextSignature = sig))
        assertEquals(false, SignalsTabModel.needsSignalsRender(previousSignature = sig, nextSignature = sig))
    }

    @Test fun `lim row shows mode label not activation`() {
        val off = SignalsTabModel.build(VehicleState(limActive = VehicleSignal.valid(false, "c207_can1_0x0045", 1L, "v3")))
            .flatMap { it.rows }.first { it.label.contains("LIM/TEMPO") }
        val on = SignalsTabModel.build(VehicleState(limActive = VehicleSignal.valid(true, "c207_can1_0x0045", 1L, "v3")))
            .flatMap { it.rows }.first { it.label.contains("LIM/TEMPO") }
        assertEquals("TEMPO", off.value)
        assertEquals("LIM", on.value)
    }
}
