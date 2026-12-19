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

    fun decode(subtype: Int, speed: Int?, miles: Boolean?, rpm: Int?, outside: String?): CanReading.Dashboard? {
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
        if (kmh == null && revolutions == null && temp == null) return null
        return CanReading.Dashboard(kmh, revolutions, temp)
    }
}
