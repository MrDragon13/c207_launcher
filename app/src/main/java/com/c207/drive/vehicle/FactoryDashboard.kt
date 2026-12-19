package com.c207.drive.vehicle

import kotlin.math.roundToInt

/**
 * EventCenter firmware sends subtype 25 with typed speed/RPM/ambient extras.
 * The fuel value is deliberately left raw until its units are verified on the car.
 */
object FactoryDashboard {
    const val PREFIX = "com.szchoiceway.eventcenter.EventUtils.ZXW_SENDBROADCAST8902MOD"
    const val EXTRA = PREFIX + "_EXTRA"
    const val SPEED = PREFIX + "_ShunShiSuDu"
    const val SPEED_UNIT = PREFIX + "_SpeedUnit"
    const val RPM = PREFIX + "_fadongjizhuansu"
    const val TEMPERATURE = PREFIX + "_huanjinwendu"
    const val RANGE = PREFIX + "_xushilicheng"
    const val FUEL = PREFIX + "_youLiang"
    const val CONSUMPTION = PREFIX + "_youhao"
    const val PARK = PREFIX + "_shousha"
    const val BELT = PREFIX + "_anquandai"
    const val LIGHT = PREFIX + "_dadeng"

    fun decode(subtype: Int, speed: Int?, miles: Boolean?, rpm: Int?, outside: String?, range: String? = null, fuel: String? = null, consumption: String? = null): CanReading.Dashboard? {
        if (subtype != 25) return null
        val kmh = speed?.takeIf { miles != null && it >= 0 }?.let {
            if (miles == true) (it * 1.609344).roundToInt() else it
        }?.let(BroadcastSanitizer::sanitizeSpeed)
        val revolutions = rpm?.let(BroadcastSanitizer::sanitizeRpm)
        val temp = outside?.trim()?.replace(',', '.')?.let { value ->
            when {
                value.endsWith("℃") || value.endsWith("°C") -> value.dropLast(if (value.endsWith("℃")) 1 else 2).trim().toFloatOrNull()
                value.endsWith("℉") || value.endsWith("°F") -> value.dropLast(if (value.endsWith("℉")) 1 else 2).trim().toFloatOrNull()?.let { (it - 32f) / 1.8f }
                else -> null
            }
        }?.let(Ntg45TelemetrySanitizer::sanitizeOutsideTempC)
        val rangeKm = decodeRange(range)
        if (kmh == null && revolutions == null && temp == null && rangeKm == null && fuel == null && consumption == null) return null
        return CanReading.Dashboard(kmh, revolutions, temp, rangeKm, fuel?.take(24), consumption?.take(24), range != null)
    }

    fun decodeRange(raw: String?): Int? {
        val value = raw?.trim()?.lowercase() ?: return null
        val miles = value.endsWith("mile")
        val number = when {
            miles -> value.removeSuffix("mile")
            value.endsWith("km") -> value.removeSuffix("km")
            else -> return null
        }.trim().toIntOrNull()?.takeIf { it in 1..2000 } ?: return null
        return (if (miles) (number * 1.609344).roundToInt() else number).takeIf { it <= 2000 }
    }

    fun decodeGear(raw: Int?): String? = when (raw) {
        0 -> "P"
        1 -> "N"
        2 -> "D"
        3 -> "R"
        else -> null
    }
}
