package com.c207.drive.ui

import com.c207.drive.vehicle.VehicleStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleStatusChipsTest {
    @Test
    fun `economy off never shows SM and economy on shows E`() {
        val off = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, economyMode = false))
        assertFalse("S/M" in off)
        assertFalse("E" in off)

        val on = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, economyMode = true))
        assertTrue("E" in on)
        assertFalse("S/M" in on)
    }

    @Test fun `drive mode chips show current mode not codes`() {
        for (mode in listOf(com.c207.drive.core.model.DriveMode.E, com.c207.drive.core.model.DriveMode.S, com.c207.drive.core.model.DriveMode.A, com.c207.drive.core.model.DriveMode.M)) {
            val labels = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, driveMode = mode))
            assertTrue(mode.name in labels)
        }
        val unknown = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, driveMode = com.c207.drive.core.model.DriveMode.UNKNOWN))
        assertTrue(unknown.none { it in setOf("E", "S", "A", "M") })
    }

    @Test
    fun `eco start stop label reflects the function being enabled`() {
        val on = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, ecoStartStop = true))
        assertTrue("ECO Start/Stop" in on)
        assertFalse("ECO Stop" in on)

        val off = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, ecoStartStop = false))
        assertFalse("ECO Start/Stop" in off)
        assertFalse("ECO Stop" in off)
    }

    @Test
    fun `wiper stages are labelled as AUTO positions`() {
        for (stage in 1..4) {
            val labels = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, wiperStage = stage))
            assertTrue("Дворники AUTO $stage" in labels)
        }
        val off = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, wiperStage = null))
        assertTrue(off.none { it.startsWith("Дворники") })
        val zero = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, wiperStage = 0))
        assertTrue(zero.none { it.startsWith("Дворники") })
    }

    @Test
    fun `brake pedal stop lamps and hold are distinct`() {
        val hold = chips(
            VehicleStatus(
                speed = null,
                speedFromGps = false,
                rpm = null,
                holdActive = true,
                brakePedalCan1 = true,
                brakeActive = true
            )
        )
        val holdLabels = hold.map { it.label }
        assertTrue(StatusChip("HOLD", 2) in hold)
        assertFalse("Тормоз" in holdLabels)
        assertFalse("Стоп-сигналы" in holdLabels)

        val pedal = chips(
            VehicleStatus(
                speed = null,
                speedFromGps = false,
                rpm = null,
                holdActive = false,
                brakePedalCan1 = true,
                brakeActive = true
            )
        )
        val pedalLabels = pedal.map { it.label }
        assertTrue(StatusChip("Тормоз", 1) in pedal)
        assertFalse("Стоп-сигналы" in pedalLabels)

        val lamps = chips(
            VehicleStatus(
                speed = null,
                speedFromGps = false,
                rpm = null,
                holdActive = null,
                brakePedalCan1 = false,
                brakeActive = true,
                brakeLightsOnly = true
            )
        )
        val lampLabels = lamps.map { it.label }
        assertTrue(StatusChip("Стоп-сигналы", 1) in lamps)
        assertFalse("Тормоз" in lampLabels)

        for (case in listOf(hold, pedal, lamps)) {
            assertFalse("Тормоз CAN1" in case.map { it.label })
        }
    }

    @Test
    fun `debug climate and gear pills are not part of HUD chips`() {
        val labels = labels(
            VehicleStatus(
                speed = null,
                speedFromGps = false,
                rpm = null,
                climateTempDriverC = 21f,
                climateTempPassengerC = 22f,
                climateAutoCan1 = true,
                gearFromCan1 = "D"
            )
        )
        assertTrue(labels.none { it.contains("Клим.") })
        assertTrue(labels.none { it.contains("Передача") })
    }

    @Test
    fun `parking sensors show each side from level one without a generic max chip`() {
        val level2 = chips(
            VehicleStatus(
                speed = null, speedFromGps = false, rpm = null,
                pdcRearLeft = 2, pdcRearRight = 2
            )
        ).map { it.label }
        assertTrue("Парктр. ЗЛ 2" in level2)
        assertTrue("Парктр. ЗП 2" in level2)
        assertTrue(level2.none { it.startsWith("Парктр. 2") })

        val level43 = chips(
            VehicleStatus(
                speed = null, speedFromGps = false, rpm = null,
                pdcFrontLeft = 0, pdcFrontRight = 1, pdcRearLeft = 3, pdcRearRight = 4
            )
        ).map { it.label }
        assertTrue("Парктр. ЗП 4" in level43)
        assertTrue("Парктр. ЗЛ 3" in level43)
        assertTrue("Парктр. ПП 1" in level43)
        assertTrue(level43.none { it.startsWith("Парктр. 4") })
    }

    @Test
    fun `parking lights and interior light chips`() {
        val labels = labels(
            VehicleStatus(
                speed = null, speedFromGps = false, rpm = null,
                parkingLightLeft = true, parkingLightRight = false, interiorLightOn = true
            )
        )
        assertTrue("Габарит Л" in labels)
        assertFalse("Габарит П" in labels)
        assertTrue("Свет салона" in labels)
    }

    @Test
    fun `ordinary chips keep their labels and levels`() {
        val chips = chips(
            VehicleStatus(
                speed = null,
                speedFromGps = false,
                rpm = null,
                parkGear = true,
                driverDoorOpen = true,
                leftTurn = true,
                passengerSeatbeltAlert = true
            )
        )
        assertTrue(StatusChip("Ручник", 1) in chips)
        assertTrue(StatusChip("Вод. дверь", 3) in chips)
        assertTrue(StatusChip("←", 2) in chips)
        assertTrue(StatusChip("Ремень пасс.", 2) in chips)
    }

    @Test fun `central lock chips show unlocked and locked states`() {
        val unlocked = chips(VehicleStatus(speed = null, speedFromGps = false, rpm = null, centralLock = com.c207.drive.core.model.CentralLockState.UNLOCKED))
        assertTrue(StatusChip("Замок: отперт", 1) in unlocked)
        val locked = chips(VehicleStatus(speed = null, speedFromGps = false, rpm = null, centralLock = com.c207.drive.core.model.CentralLockState.LOCKED))
        assertTrue(StatusChip("Замок: заперт", 1) in locked)
        val unknown = labels(VehicleStatus(speed = null, speedFromGps = false, rpm = null, centralLock = null))
        assertTrue(unknown.none { it.startsWith("Замок:") })
    }

    private fun chips(status: VehicleStatus): List<StatusChip> = VehicleStatusChips.build(status)

    private fun labels(status: VehicleStatus): List<String> = chips(status).map { it.label }
}
