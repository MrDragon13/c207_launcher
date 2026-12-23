package com.c207.drive.system

import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.journal.SignalRow
import org.json.JSONArray
import org.json.JSONObject

object DebugSnapshotFormatter {

    fun format(state: VehicleState, candidates: List<SignalRow>, nowMs: Long): String {
        val root = JSONObject()
        root.put("nowMs", nowMs)
        root.put("state", stateJson(state))
        root.put("candidates", candidatesJson(candidates))
        return root.toString()
    }

    fun formatNdjsonLine(kind: String, payloadJson: String, nowMs: Long): String {
        val root = JSONObject()
        root.put("kind", kind)
        root.put("nowMs", nowMs)
        root.put("payload", JSONObject(payloadJson))
        return root.toString()
    }

    private fun stateJson(state: VehicleState): JSONObject {
        val obj = JSONObject()
        for ((name, signal) in signalFields(state)) {
            if (name == "rawCanHex") continue
            obj.put(name, signalJson(name, signal))
        }
        // Non-signal fields (safe, no PII)
        obj.put("weatherTempC", state.weatherTempC ?: JSONObject.NULL)
        obj.put("weatherLabel", state.weatherLabel)
        return obj
    }

    private fun signalJson(name: String, signal: VehicleSignal<*>): JSONObject {
        val obj = JSONObject()
        val rawValue = signal.value
        val safeValue = when {
            name == "vinMasked" -> rawValue?.toString()?.let { maskVin(it) }
            else -> rawValue
        }
        obj.put("value", jsonValue(safeValue))
        obj.put("quality", signal.quality.name)
        obj.put("source", signal.source)
        obj.put("observedAtElapsedMs", signal.observedAtElapsedMs)
        obj.put("decoderVersion", signal.decoderVersion ?: JSONObject.NULL)
        return obj
    }

    private fun jsonValue(value: Any?): Any {
        return when (value) {
            null -> JSONObject.NULL
            is Boolean, is Int, is Long, is Double, is Float, is String -> value
            is Enum<*> -> value.name
            else -> value.toString()
        }
    }

    private fun maskVin(value: String): String {
        val trimmed = value.trim()
        if (trimmed.length >= 17) {
            val last4 = trimmed.takeLast(4)
            return "*".repeat(trimmed.length - 4) + last4
        }
        // Already short/masked-ish; still avoid leaking a near-full VIN
        if (trimmed.length > 8) {
            val last4 = trimmed.takeLast(4)
            return "*".repeat(trimmed.length - 4) + last4
        }
        return trimmed
    }

    private fun candidatesJson(candidates: List<SignalRow>): JSONArray {
        val arr = JSONArray()
        for (c in candidates) {
            val obj = JSONObject()
            obj.put("label", c.label)
            obj.put("value", c.value)
            obj.put("detail", c.detail ?: JSONObject.NULL)
            obj.put("tone", c.tone.name)
            arr.put(obj)
        }
        return arr
    }

    private fun signalFields(state: VehicleState): List<Pair<String, VehicleSignal<*>>> = listOf(
        "speedKmh" to state.speedKmh,
        "rpm" to state.rpm,
        "parkGear" to state.parkGear,
        "seatbeltAlert" to state.seatbeltAlert,
        "passengerSeatbeltAlert" to state.passengerSeatbeltAlert,
        "rearDefrost" to state.rearDefrost,
        "frontDefrost" to state.frontDefrost,
        "brakeActive" to state.brakeActive,
        "brakeLightsOnly" to state.brakeLightsOnly,
        "holdActive" to state.holdActive,
        "economyMode" to state.economyMode,
        "driveMode" to state.driveMode,
        "driverSeatHeat" to state.driverSeatHeat,
        "driverSeatVent" to state.driverSeatVent,
        "passengerSeatHeat" to state.passengerSeatHeat,
        "passengerSeatVent" to state.passengerSeatVent,
        "climateDirCode" to state.climateDirCode,
        "climateZoneSplit" to state.climateZoneSplit,
        "climateTempDriverC" to state.climateTempDriverC,
        "climateTempPassengerC" to state.climateTempPassengerC,
        "climateAutoCan1" to state.climateAutoCan1,
        "brakePedalCan1" to state.brakePedalCan1,
        "gearFromCan1" to state.gearFromCan1,
        "windowDriverFront" to state.windowDriverFront,
        "windowDriverRear" to state.windowDriverRear,
        "windowPassengerFront" to state.windowPassengerFront,
        "windowPassengerRear" to state.windowPassengerRear,
        "mirrorsFolded" to state.mirrorsFolded,
        "interiorLightOn" to state.interiorLightOn,
        "interiorLightLevel" to state.interiorLightLevel,
        "wiperStage" to state.wiperStage,
        "ecoStartStop" to state.ecoStartStop,
        "limActive" to state.limActive,
        "pdcOff" to state.pdcOff,
        "pdcFrontLeft" to state.pdcFrontLeft,
        "pdcFrontRight" to state.pdcFrontRight,
        "pdcRearLeft" to state.pdcRearLeft,
        "pdcRearRight" to state.pdcRearRight,
        "sunroofState" to state.sunroofState,
        "doorDriver" to state.doorDriver,
        "doorPassenger" to state.doorPassenger,
        "doorAnyOpen" to state.doorAnyOpen,
        "centralLock" to state.centralLock,
        "steeringAngleDeg" to state.steeringAngleDeg,
        "gasPedalPercent" to state.gasPedalPercent,
        "frontFog" to state.frontFog,
        "rearFog" to state.rearFog,
        "ignitionState" to state.ignitionState,
        "trunk" to state.trunk,
        "hood" to state.hood,
        "lights" to state.lights,
        "lowBeam" to state.lowBeam,
        "highBeam" to state.highBeam,
        "autoHighBeam" to state.autoHighBeam,
        "leftTurn" to state.leftTurn,
        "rightTurn" to state.rightTurn,
        "parkingLightLeft" to state.parkingLightLeft,
        "parkingLightRight" to state.parkingLightRight,
        "rangeKm" to state.rangeKm,
        "rawFuel" to state.rawFuel,
        "rawConsumption" to state.rawConsumption,
        "fuelPercent" to state.fuelPercent,
        "coolantTempC" to state.coolantTempC,
        "coolantSecondaryC" to state.coolantSecondaryC,
        "oilTempC" to state.oilTempC,
        "gearboxTempC" to state.gearboxTempC,
        "outsideTempC" to state.outsideTempC,
        "odometerKm" to state.odometerKm,
        "tripDistanceKm" to state.tripDistanceKm,
        "avgConsumptionL100" to state.avgConsumptionL100,
        "batteryVoltage" to state.batteryVoltage,
        "gearLabel" to state.gearLabel,
        "climate" to state.climate,
        "camera360Active" to state.camera360Active,
        "rawCanHex" to state.rawCanHex,
        "vinMasked" to state.vinMasked,
        "vinMatchesHistory" to state.vinMatchesHistory,
        "rangeBasisL100" to state.rangeBasisL100,
        "climatePassengerDirCode" to state.climatePassengerDirCode,
        "climateFanAutoCan1" to state.climateFanAutoCan1,
        "climateFanLevelCan1" to state.climateFanLevelCan1
    )
}
