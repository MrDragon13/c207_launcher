package com.c207.drive.vehicle

import android.content.Context
import android.provider.Settings

/**
 * Boot-scoped snapshot cache for the current trip (`Settings.Global.BOOT_COUNT`).
 *
 * Uses a flat zero-dependency `key=value` format so it is fast on the head unit
 * and directly testable on the JVM without Android `org.json` stubs.
 */
class VehicleTripCache(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val appContext = context.applicationContext

    fun save(status: VehicleStatus) {
        if (!status.hasCarReadings) return
        prefs.edit().putString(KEY_SNAPSHOT, encode(status, currentBootCount())).apply()
    }

    fun restore(repo: VehicleStateRepository): Boolean {
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return false
        val map = parse(raw)
        if (map["boot"]?.toIntOrNull() != currentBootCount()) {
            clear()
            return false
        }
        applyTo(map, repo)
        return true
    }

    fun clear() {
        prefs.edit().remove(KEY_SNAPSHOT).apply()
    }

    private fun currentBootCount(): Int =
        runCatching { Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, 0) }
            .getOrDefault(0)

    companion object {
        private const val PREFS_NAME = "c207_trip_cache"
        private const val KEY_SNAPSHOT = "last_snapshot"

        fun encode(status: VehicleStatus, bootCount: Int): String = buildString {
            fun add(k: String, v: Any?) { if (v != null) append(k).append('=').append(v).append('\n') }
            add("boot", bootCount)
            add("gear", status.gearLabel)
            add("rpm", status.rpm)
            add("outside", status.outsideTempC)
            add("coolant", status.coolantTempC)
            add("voltage", status.batteryVoltage)
            add("fuel", status.fuelPercent)
            add("range", status.rangeKm)
            add("park", status.parkGear)
            add("beltAlert", status.seatbeltAlert)
            add("doorDriver", status.driverDoorOpen)
            add("doorPass", status.passengerDoorOpen)
            add("lowBeam", status.lowBeam)
            add("highBeam", status.highBeam)
            add("frontFog", status.frontFogOn)
            add("rearFog", status.rearFogOn)
            add("steer", status.steeringAngleDeg)
            add("gas", status.gasPedalPercent)
            add("ign", status.ignitionState)
            status.climate?.takeIf { it.hasVerifiedReading() }?.let { c ->
                add("c_left", c.leftTempC)
                add("c_right", c.rightTempC)
                add("c_fan", c.fanLevel)
                add("c_fanR", c.rightFanLevel)
                add("c_ac", c.acOn)
                add("c_auto", c.autoOn)
                add("c_recirc", c.recircOn)
                add("c_dual", c.dualOn)
                add("c_defrost", c.frontDefrost)
                add("c_eco", c.ecoOn)
                add("c_fanAuto", c.fanAuto)
                add("c_fanAutoR", c.rightFanAuto)
                add("c_verified", c.verified)
            }
        }

        fun parse(raw: String): Map<String, String> = raw.lineSequence()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) null else line.substring(0, idx) to line.substring(idx + 1)
            }.toMap()

        fun applyTo(map: Map<String, String>, repo: VehicleStateRepository) {
            map["gear"]?.let(repo::onGearLabel)
            map["rpm"]?.toIntOrNull()?.let(repo::onCanRpm)
            map["outside"]?.toFloatOrNull()?.let(repo::onOutsideTemp)
            map["coolant"]?.toIntOrNull()?.let(repo::onCoolantTemp)
            map["voltage"]?.toFloatOrNull()?.let(repo::onBatteryVoltage)
            val park = map["park"]?.toBooleanStrictOrNull()
            val beltAlert = map["beltAlert"]?.toBooleanStrictOrNull()
            val lowBeam = map["lowBeam"]?.toBooleanStrictOrNull()
            val highBeam = map["highBeam"]?.toBooleanStrictOrNull()
            if (park != null || beltAlert != null || lowBeam != null || highBeam != null) {
                repo.onCanReading(CanReading.Controls(
                    belt = beltAlert?.let { !it },
                    park = park,
                    lowBeam = lowBeam,
                    highBeam = highBeam,
                    verifiedSubtype16 = true
                ))
            }
            if (map["c_verified"]?.toBooleanStrictOrNull() == true) {
                repo.onClimate(ClimateState(
                    leftTempC = map["c_left"]?.toFloatOrNull(),
                    rightTempC = map["c_right"]?.toFloatOrNull(),
                    fanLevel = map["c_fan"]?.toIntOrNull(),
                    rightFanLevel = map["c_fanR"]?.toIntOrNull(),
                    acOn = map["c_ac"]?.toBooleanStrictOrNull(),
                    autoOn = map["c_auto"]?.toBooleanStrictOrNull(),
                    recircOn = map["c_recirc"]?.toBooleanStrictOrNull(),
                    dualOn = map["c_dual"]?.toBooleanStrictOrNull(),
                    frontDefrost = map["c_defrost"]?.toBooleanStrictOrNull(),
                    ecoOn = map["c_eco"]?.toBooleanStrictOrNull(),
                    fanAuto = map["c_fanAuto"]?.toBooleanStrictOrNull(),
                    rightFanAuto = map["c_fanAutoR"]?.toBooleanStrictOrNull(),
                    verified = true
                ))
            }
            map["doorDriver"]?.toBooleanStrictOrNull()?.let(repo::onDriverDoor)
            map["fuel"]?.toIntOrNull()?.takeIf { it in 0..100 }?.let { pct ->
                val liters = kotlin.math.round(pct * RawCanC207Decoder.C207_TANK_LITERS / 100f).toInt().coerceIn(0, 72)
                repo.onRawCanFrame(0x10c, byteArrayOf(0, liters.toByte()))
            }
            map["doorPass"]?.toBooleanStrictOrNull()?.let { open ->
                val b5 = if (open) 0x02 else 0x00
                repo.onRawCanFrame(0x02f, byteArrayOf(0, 0, 0, 0, 0, b5.toByte(), b5.toByte()))
            }
            val frontFog = map["frontFog"]?.toBooleanStrictOrNull() ?: false
            val rearFog = map["rearFog"]?.toBooleanStrictOrNull() ?: false
            if (map.containsKey("frontFog") || map.containsKey("rearFog")) {
                val b1 = (if (lowBeam == true) 0x04 else 0) or (if (frontFog) 0x02 else 0) or (if (rearFog) 0x20 else 0)
                repo.onRawCanFrame(0x069, byteArrayOf(0x04, b1.toByte()))
            }
            map["steer"]?.toFloatOrNull()?.let { deg ->
                val raw12 = kotlin.math.round(deg / -0.5f).toInt().coerceIn(-2048, 2047) and 0x0FFF
                repo.onRawCanFrame(0x003, byteArrayOf(((raw12 shr 8) and 0x0F).toByte(), (raw12 and 0xFF).toByte(), 0, 0))
            }
            map["gas"]?.toIntOrNull()?.takeIf { it in 0..100 }?.let { pct ->
                val rawGas = kotlin.math.round(pct * 255f / 100f).toInt().coerceIn(0, 255)
                repo.onRawCanFrame(0x105, byteArrayOf(0, 0, 0, 0, rawGas.toByte(), 0))
            }
            map["ign"]?.let { ign ->
                val code = when (ign) {
                    "OFF" -> 0xCF
                    "ACC" -> 0xC2
                    "ON" -> 0xCC
                    "CRANK" -> 0x07
                    else -> null
                }
                if (code != null) repo.onRawCanFrame(0x001, byteArrayOf(code.toByte()))
            }
        }
    }
}
