package com.c207.drive.ui.shell

import com.c207.drive.ui.climate.ClimateCanInput
import com.c207.drive.ui.climate.ClimateComposer
import com.c207.drive.ui.climate.CombinedClimate
import com.c207.drive.vehicle.VehicleStatus

internal fun VehicleStatus.combinedClimate(): CombinedClimate = ClimateComposer.compose(
    ClimateCanInput(
        climateDirCode, climatePassengerDirCode, climateAutoCan1, frontDefrost,
        climateZoneSplit, climateTempDriverC, climateTempPassengerC, climateFanAutoCan1, climateFanLevelCan1
    ),
    climate,
)

internal fun CombinedClimate.airflow(): String = when {
    powerOn == false -> "Климат выключен"
    maxDefrost -> "MAX"
    else -> ClimateComposer.airflowLabel(this) ?: fanLevel?.let { "ВЕНТ. $it" }.orEmpty()
}

internal fun CombinedClimate.modes(): String = if (powerOn == false) "" else buildList {
    addAll(ClimateComposer.modeFlags(this@modes).filterNot { it == airflow() })
    if (recircOn == true) add("Рециркуляция")
    if (rearDefrost == true) add("Обогрев стекла")
    if (fanSidesDiffer) add("Раздельный обдув")
}.joinToString(" · ")
