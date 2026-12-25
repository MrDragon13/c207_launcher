package com.c207.drive.ui

import com.c207.drive.vehicle.VehicleStatus

/** One HUD status pill: its label and severity level (1 active, 2 warning, 3 danger). */
data class StatusChip(val label: String, val level: Int)

/** Builds the ordered HUD status chips from a vehicle snapshot without touching Android views. */
object VehicleStatusChips {
    fun build(status: VehicleStatus): List<StatusChip> {
        val enginePill: StatusChip? = when {
            status.ignitionState == "CRANK" -> StatusChip("Запуск", 2)
            (status.rpm ?: 0) > 150 -> StatusChip("Двигатель", 1)
            status.ignitionState == "ON" -> StatusChip("Зажигание", 1)
            status.ignitionState == "ACC" -> StatusChip("ACC", 1)
            status.ignitionState == "OFF" -> StatusChip("Выкл.", 1)
            else -> null
        }
        val pdcChips = listOfNotNull(
            status.pdcFrontLeft?.takeIf { it >= 1 }?.let { StatusChip("Парктр. ПЛ $it", 2) },
            status.pdcFrontRight?.takeIf { it >= 1 }?.let { StatusChip("Парктр. ПП $it", 2) },
            status.pdcRearLeft?.takeIf { it >= 1 }?.let { StatusChip("Парктр. ЗЛ $it", 2) },
            status.pdcRearRight?.takeIf { it >= 1 }?.let { StatusChip("Парктр. ЗП $it", 2) }
        )
        return listOfNotNull(
            enginePill,
            StatusChip("Ручник", 1).takeIf { status.parkGear == true },
            StatusChip("HOLD", 2).takeIf { status.holdActive == true },
            StatusChip("Тормоз", 1).takeIf { status.brakePedalCan1 == true && status.holdActive != true },
            StatusChip("Стоп-сигналы", 1).takeIf { status.brakeLightsOnly == true },
            (status.driveMode?.takeIf {
                it != com.c207.drive.core.model.DriveMode.UNKNOWN
            }?.let { StatusChip(it.name, 1) })
                ?: StatusChip("E", 1).takeIf { status.economyMode == true },
            StatusChip("Обогр. задн.", 1).takeIf { status.rearDefrost == true },
            StatusChip("MAX Обдув", 1).takeIf { status.frontDefrost == true },
            status.driverSeatHeat?.takeIf { it > 0 }?.let { StatusChip("Подогр. вод. $it", 2) },
            status.driverSeatVent?.takeIf { it > 0 }?.let { StatusChip("Обдув вод. $it", 1) },
            status.passengerSeatHeat?.takeIf { it > 0 }?.let { StatusChip("Подогр. пасс. $it", 2) },
            status.passengerSeatVent?.takeIf { it > 0 }?.let { StatusChip("Обдув пасс. $it", 1) },
            StatusChip("Ремень", 2).takeIf { status.seatbeltAlert == true },
            StatusChip("Ремень пасс.", 2).takeIf { status.passengerSeatbeltAlert == true },
            StatusChip("Окно вод.", 1).takeIf { status.windowDriverFrontOpen == true },
            StatusChip("Окно вод. задн.", 1).takeIf { status.windowDriverRearOpen == true },
            StatusChip("Окно пасс.", 1).takeIf { status.windowPassengerFrontOpen == true },
            StatusChip("Окно пасс. задн.", 1).takeIf { status.windowPassengerRearOpen == true },
            StatusChip("Зеркала слож.", 1).takeIf { status.mirrorsFolded == true },
            status.wiperStage?.takeIf { it > 0 }?.let { StatusChip("Дворники AUTO $it", 1) },
            StatusChip("Свет салона", 1).takeIf { status.interiorLightOn == true },
            StatusChip("ECO Start/Stop", 1).takeIf { status.ecoStartStop == true },
            status.limActive?.let { if (it) StatusChip("Режим LIM", 1) else StatusChip("Режим TEMPO", 1) },
            StatusChip("PDC выкл", 1).takeIf { status.pdcOff == true },
            StatusChip("Люк откр", 1).takeIf { status.sunroofState == 1 },
            StatusChip("Люк проветр", 1).takeIf { status.sunroofState == 2 },
            StatusChip("Габарит Л", 1).takeIf { status.parkingLightLeft == true },
            StatusChip("Габарит П", 1).takeIf { status.parkingLightRight == true },
            StatusChip("Замок: отперт", 1).takeIf { status.centralLock == com.c207.drive.core.model.CentralLockState.UNLOCKED },
            StatusChip("Замок: заперт", 1).takeIf { status.centralLock == com.c207.drive.core.model.CentralLockState.LOCKED },
            StatusChip("Вод. дверь", 3).takeIf { status.driverDoorOpen == true },
            StatusChip("Пасс. дверь", 3).takeIf { status.passengerDoorOpen == true },
            StatusChip("Багажник", 3).takeIf { status.trunkOpen == true },
            StatusChip("Капот", 3).takeIf { status.hoodOpen == true },
            StatusChip("Ближний", 1).takeIf { status.lowBeam == true },
            StatusChip("Дальний", 1).takeIf { status.highBeam == true },
            StatusChip("ПТФ", 1).takeIf { status.frontFogOn == true },
            StatusChip("ЗПТФ", 3).takeIf { status.rearFogOn == true },
            StatusChip("←", 2).takeIf { status.leftTurn == true },
            StatusChip("→", 2).takeIf { status.rightTurn == true },
            status.steeringAngleDeg?.takeIf { kotlin.math.abs(it) >= 1f }?.let { StatusChip("Руль %.0f°".format(it), 1) },
            status.gasPedalPercent?.takeIf { it > 0 }?.let { StatusChip("Газ $it%", 1) }
        ) + pdcChips
    }
}
