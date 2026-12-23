package com.c207.drive.journal

import com.c207.drive.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalsTabModelTest {
    @Test fun `groups are ordered and temperatures carry their sources`() {
        val state = VehicleState(
            coolantTempC = VehicleSignal.valid(100, "c207_can1_0x231", 1L, "v3"),
            oilTempC = VehicleSignal.valid(99, "c207_can1_0x355", 1L, "v3"),
            gearboxTempC = VehicleSignal.provisional(101, "c207_can1_0x355", 1L, "v3")
        )
        val groups = SignalsTabModel.build(state)
        assertEquals(
            listOf("Температуры", "Климат", "Свет и поворотники", "Двери, окна, замок", "Двигатель и КПП", "Топливо, пробег и электрика", "Парктроник и тормоз", "Кузов и безопасность", "Прочее"),
            groups.map { it.title }
        )
        assertTrue(groups.all { it.collapsed })
        val temps = groups.first().rows
        assertEquals("100 °C", temps.first { it.label == "ОЖ (осн.)" }.value)
        assertTrue(temps.first { it.label == "АКПП" }.detail!!.contains("предварительно"))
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
}
