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
        val boot = currentBootCount()
        if (boot < 0) return
        val encoded = encode(status, boot)
        if (prefs.getString(KEY_SNAPSHOT, null) != encoded) prefs.edit().putString(KEY_SNAPSHOT, encoded).apply()
    }

    fun restore(repo: VehicleStateRepository): Boolean {
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return false
        val map = parse(raw)
        val boot = currentBootCount()
        if (boot < 0 || map["boot"]?.toIntOrNull() != boot) {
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
        runCatching { Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1) }
            .getOrDefault(-1)

    companion object {
        private const val PREFS_NAME = "c207_trip_cache"
        private const val KEY_SNAPSHOT = "last_snapshot"

        fun encode(status: VehicleStatus, bootCount: Int): String = buildString {
            fun add(k: String, v: Any?) { if (v != null) append(k).append('=').append(v).append('\n') }
            add("boot", bootCount)
            add("gear", status.gearLabel)
            if (!status.speedFromGps) add("speed", status.speed)
            add("rpm", status.rpm)
            add("outside", status.outsideTempC)
            add("odo", status.odometerKm)
            add("coolant", status.coolantTempC)
            add("voltage", status.batteryVoltage)
            add("fuel", status.fuelPercent)
            add("range", status.rangeKm)
            add("park", status.parkGear)
            add("beltAlert", status.seatbeltAlert)
            add("beltPassAlert", status.passengerSeatbeltAlert)
            add("winDrvFront", status.windowDriverFrontOpen)
            add("winDrvRear", status.windowDriverRearOpen)
            add("winPassFront", status.windowPassengerFrontOpen)
            add("winPassRear", status.windowPassengerRearOpen)
            add("mirrorsFolded", status.mirrorsFolded)
            add("interiorLight", status.interiorLightOn)
            add("wiperStage", status.wiperStage)
            add("ecoStartStop", status.ecoStartStop)
            add("lim", status.limActive)
            add("pdcOff", status.pdcOff)
            add("pdcFL", status.pdcFrontLeft)
            add("pdcFR", status.pdcFrontRight)
            add("pdcRL", status.pdcRearLeft)
            add("pdcRR", status.pdcRearRight)
            add("sunroof", status.sunroofState)
            add("doorDriver", status.driverDoorOpen)
            add("doorPass", status.passengerDoorOpen)
            add("hood", status.hoodOpen)
            add("trunk", status.trunkOpen)
            add("lights", status.smallLight)
            add("lowBeam", status.lowBeam)
            add("highBeam", status.highBeam)
            add("autoHighBeam", status.autoHighBeam)
            add("leftTurn", status.leftTurn)
            add("rightTurn", status.rightTurn)
            add("frontFog", status.frontFogOn)
            add("rearFog", status.rearFogOn)
            add("steer", status.steeringAngleDeg)
            add("gas", status.gasPedalPercent)
            add("ign", status.ignitionState)
            status.climate?.takeIf { it.hasVerifiedReading() }?.let { c ->
                add("c_power", c.powerOn)
                add("c_left", c.leftTempC)
                add("c_leftLimit", c.leftLimit)
                add("c_rightLimit", c.rightLimit)
                add("c_right", c.rightTempC)
                add("c_fan", c.fanLevel)
                add("c_fanR", c.rightFanLevel)
                add("c_ac", c.acOn)
                add("c_auto", c.autoOn)
                add("c_recirc", c.recircOn)
                add("c_dual", c.dualOn)
                add("c_defrost", c.frontDefrost)
                add("c_rearDefrost", c.rearDefrost)
                add("c_sync", c.sync)
                add("c_airflow", c.airflowMode)
                add("c_airflowR", c.rightAirflowMode)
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
            fun bool(key: String) = map[key]?.toBooleanStrictOrNull()
            fun int(key: String) = map[key]?.toIntOrNull()
            fun float(key: String) = map[key]?.toFloatOrNull()?.takeIf { it.isFinite() }
            val climate = if (bool("c_verified") == true) ClimateState(
                powerOn = bool("c_power"), leftTempC = float("c_left"), rightTempC = float("c_right"),
                leftLimit = map["c_leftLimit"]?.takeIf { it == "LO" || it == "HI" },
                rightLimit = map["c_rightLimit"]?.takeIf { it == "LO" || it == "HI" },
                fanLevel = int("c_fan"), rightFanLevel = int("c_fanR"), acOn = bool("c_ac"),
                autoOn = bool("c_auto"), recircOn = bool("c_recirc"), dualOn = bool("c_dual"),
                frontDefrost = bool("c_defrost"), rearDefrost = bool("c_rearDefrost"), sync = bool("c_sync"),
                airflowMode = int("c_airflow"), rightAirflowMode = int("c_airflowR"), ecoOn = bool("c_eco"),
                fanAuto = bool("c_fanAuto"), rightFanAuto = bool("c_fanAutoR"), verified = true
            ) else null
            repo.restoreSnapshot(VehicleStatus(
                speed = int("speed"), speedFromGps = false, rpm = int("rpm"), gearLabel = map["gear"],
                outsideTempC = float("outside"), odometerKm = float("odo"), coolantTempC = int("coolant"), batteryVoltage = float("voltage"),
                fuelPercent = int("fuel"), rangeKm = int("range"), parkGear = bool("park"), seatbeltAlert = bool("beltAlert"),
                passengerSeatbeltAlert = bool("beltPassAlert"),
                windowDriverFrontOpen = bool("winDrvFront"), windowDriverRearOpen = bool("winDrvRear"),
                windowPassengerFrontOpen = bool("winPassFront"), windowPassengerRearOpen = bool("winPassRear"),
                mirrorsFolded = bool("mirrorsFolded"), interiorLightOn = bool("interiorLight"),
                wiperStage = int("wiperStage"), ecoStartStop = bool("ecoStartStop"), limActive = bool("lim"),
                pdcOff = bool("pdcOff"), pdcFrontLeft = int("pdcFL"), pdcFrontRight = int("pdcFR"),
                pdcRearLeft = int("pdcRL"), pdcRearRight = int("pdcRR"), sunroofState = int("sunroof"),
                driverDoorOpen = bool("doorDriver"), passengerDoorOpen = bool("doorPass"), hoodOpen = bool("hood"), trunkOpen = bool("trunk"),
                smallLight = bool("lights"), lowBeam = bool("lowBeam"), highBeam = bool("highBeam"),
                autoHighBeam = bool("autoHighBeam"), leftTurn = bool("leftTurn"), rightTurn = bool("rightTurn"),
                frontFogOn = bool("frontFog"), rearFogOn = bool("rearFog"), steeringAngleDeg = float("steer"),
                gasPedalPercent = int("gas"), ignitionState = map["ign"], climate = climate
            ))
        }
    }
}
