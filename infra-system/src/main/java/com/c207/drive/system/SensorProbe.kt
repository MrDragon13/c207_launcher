package com.c207.drive.system

import android.app.ActivityManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager

/**
 * Read-only hardware probe for memory pressure and onboard sensors
 * (bmp285_0 pressure/temp, ak0991x_0 magnetometer, stk3x3x_0 light) present in GT7HPro-CAR.
 */
object SensorProbe {
    fun memorySummary(context: Context): String {
        val am = context.getSystemService(ActivityManager::class.java) ?: return "RAM: unavailable"
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024L * 1024L)
        val totalMb = info.totalMem / (1024L * 1024L)
        return "RAM: $availMb / $totalMb MB free | lowMemory=${info.lowMemory}"
    }

    fun sensorSummary(context: Context): String {
        val sm = context.getSystemService(SensorManager::class.java) ?: return "Sensors: unavailable"
        val interesting = listOf(
            Sensor.TYPE_PRESSURE to "pressure",
            Sensor.TYPE_AMBIENT_TEMPERATURE to "ambient_temp",
            Sensor.TYPE_MAGNETIC_FIELD to "mag",
            Sensor.TYPE_LIGHT to "light"
        )
        return interesting.joinToString(" | ") { (type, label) ->
            val s = sm.getDefaultSensor(type)
            if (s != null) "$label=${s.name}" else "$label=none"
        }
    }
}
