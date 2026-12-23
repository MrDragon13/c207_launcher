package com.c207.drive.ui.climate

import com.c207.drive.vehicle.ClimateState
import java.util.Locale

/** Exclusive zone mode: CAN ZONE wins over factory DUAL/SYNC, so at most one zone label is shown. */
enum class ZoneMode { NONE, ZONE, SYNC, DUAL, UNKNOWN }

data class ClimateCanInput(
    val driverDirCode: Int? = null,
    val passengerDirCode: Int? = null,
    val autoOn: Boolean? = null,
    val maxDefrost: Boolean? = null,
    val zoneSplit: Boolean? = null,
    val driverSetpointC: Float? = null,
    val passengerSetpointC: Float? = null,
    val fanAuto: Boolean? = null,
    val fanLevel: Int? = null
)

data class TempDisplay(val valueC: Float? = null, val limit: String? = null)

data class CombinedClimate(
    val available: Boolean = false,
    val powerOn: Boolean? = null,
    val acOn: Boolean? = null,
    val ecoOn: Boolean? = null,
    val recircOn: Boolean? = null,
    val rearDefrost: Boolean? = null,
    val autoOn: Boolean? = null,
    val maxDefrost: Boolean = false,
    val zoneMode: ZoneMode = ZoneMode.UNKNOWN,
    val driverTemp: TempDisplay = TempDisplay(),
    val passengerTemp: TempDisplay = TempDisplay(),
    val driverAirflow: String? = null,
    val passengerAirflow: String? = null,
    val fanLevel: Int? = null,
    val fanSidesDiffer: Boolean = false
)

/** Combines verified factory climate captures with raw CAN1 signals into one truthful model. */
object ClimateComposer {
    const val FAN_LEVEL_MAX = 5

    fun compose(can: ClimateCanInput, factory: ClimateState?): CombinedClimate {
        val f = factory?.takeIf { it.hasVerifiedReading() }
        val available = f != null || listOf(
            can.driverDirCode, can.passengerDirCode, can.autoOn, can.maxDefrost,
            can.zoneSplit, can.driverSetpointC, can.passengerSetpointC, can.fanAuto, can.fanLevel
        ).any { it != null }
        val auto = when {
            can.autoOn == true || can.fanAuto == true || f?.autoOn == true || f?.fanAuto == true || f?.rightFanAuto == true -> true
            can.autoOn == false || can.fanAuto == false || f?.autoOn == false -> false
            else -> null
        }
        val zone = when {
            can.zoneSplit == true -> ZoneMode.ZONE
            f?.dualOn == true -> ZoneMode.DUAL
            f?.sync == true -> ZoneMode.SYNC
            can.zoneSplit == false -> ZoneMode.NONE
            else -> ZoneMode.UNKNOWN
        }
        val driverTemp = when {
            f?.leftTempC != null || f?.leftLimit != null -> TempDisplay(f.leftTempC, f.leftLimit)
            can.driverSetpointC != null -> TempDisplay(can.driverSetpointC, null)
            else -> TempDisplay()
        }
        val passengerTemp = when {
            f?.rightTempC != null || f?.rightLimit != null -> TempDisplay(f.rightTempC, f.rightLimit)
            can.passengerSetpointC != null -> TempDisplay(can.passengerSetpointC, null)
            else -> TempDisplay()
        }
        return CombinedClimate(
            available = available,
            powerOn = f?.powerOn,
            acOn = f?.acOn,
            ecoOn = f?.ecoOn,
            recircOn = f?.recircOn,
            rearDefrost = f?.rearDefrost,
            autoOn = auto,
            maxDefrost = can.maxDefrost == true || f?.frontDefrost == true,
            zoneMode = zone,
            driverTemp = driverTemp,
            passengerTemp = passengerTemp,
            driverAirflow = dirLabel(can.driverDirCode) ?: factoryMaskLabel(f?.airflowMode),
            passengerAirflow = dirLabel(can.passengerDirCode) ?: factoryMaskLabel(f?.rightAirflowMode ?: f?.airflowMode),
            fanLevel = f?.fanLevel?.coerceIn(0, FAN_LEVEL_MAX)
                ?: can.fanLevel?.takeIf { it in 0..FAN_LEVEL_MAX },
            fanSidesDiffer = f?.rightFanLevel != null && f.fanLevel != null && f.rightFanLevel != f.fanLevel
        )
    }

    fun tempLabel(temp: TempDisplay): String =
        temp.limit ?: temp.valueC?.let {
            if (it % 1f == 0f) "${it.toInt()}°" else "%.1f°".format(Locale.US, it)
        } ?: "—°"

    fun dirLabel(code: Int?): String? = when (code) {
        0x1 -> "Стекло · Лицо"
        0x3 -> "Стекло · Лицо · Ноги"
        0x5 -> "Стекло · Ноги"
        0x6 -> "Ноги"
        0x8 -> "Лицо · Ноги"
        0x9 -> "Лицо"
        0xC -> "Стекло"
        else -> null
    }

    private fun factoryMaskLabel(mask: Int?): String? {
        if (mask == null) return null
        return listOfNotNull(
            "Стекло".takeIf { (mask and 4) != 0 },
            "Лицо".takeIf { (mask and 2) != 0 },
            "Ноги".takeIf { (mask and 1) != 0 }
        ).joinToString(" · ").takeIf { it.isNotEmpty() }
    }

    /** One label for the airflow row; AUTO wins because 0x00BB keeps the last manual code while AUTO is on. */
    fun airflowLabel(c: CombinedClimate): String? = when {
        c.autoOn == true -> "AUTO"
        c.driverAirflow == c.passengerAirflow -> c.driverAirflow
        c.driverAirflow != null && c.passengerAirflow != null -> "${c.driverAirflow} / ${c.passengerAirflow}"
        else -> c.driverAirflow ?: c.passengerAirflow
    }

    fun modeFlags(c: CombinedClimate): List<String> = listOfNotNull(
        "AC".takeIf { c.acOn == true },
        "AUTO".takeIf { c.autoOn == true },
        "ECO".takeIf { c.ecoOn == true },
        when (c.zoneMode) {
            ZoneMode.ZONE -> "ZONE"
            ZoneMode.DUAL -> "DUAL"
            ZoneMode.SYNC -> "SYNC"
            else -> null
        }
    )
}
