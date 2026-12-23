package com.c207.drive.vehicle

import com.c207.drive.core.model.VehicleState

data class VehicleStatus(
    val speed: Int?,
    val speedFromGps: Boolean,
    val rpm: Int?,
    val staleSpeed: Int? = null,
    val speedStale: Boolean = false,
    val staleRpm: Int? = null,
    val rpmStale: Boolean = false,
    val speedMuted: Boolean = false,
    val rpmMuted: Boolean = false,
    val outsideMuted: Boolean = false,
    val coolantTempC: Int? = null,
    val oilTempC: Int? = null,
    val outsideTempC: Float? = null,
    val odometerKm: Float? = null,
    val tripDistanceKm: Float? = null,
    val avgConsumptionL100: Float? = null,
    val batteryVoltage: Float? = null,
    val gearLabel: String? = null,
    val fuelPercent: Int? = null,
    val rangeKm: Int? = null,
    val smallLight: Boolean? = null,
    val lowBeam: Boolean? = null,
    val highBeam: Boolean? = null,
    val autoHighBeam: Boolean? = null,
    val leftTurn: Boolean? = null,
    val rightTurn: Boolean? = null,
    val parkGear: Boolean? = null,
    val seatbeltAlert: Boolean? = null,
    val passengerSeatbeltAlert: Boolean? = null,
    val rearDefrost: Boolean? = null,
    val frontDefrost: Boolean? = null,
    val brakeActive: Boolean? = null,
    val brakeLightsOnly: Boolean? = null,
    val holdActive: Boolean? = null,
    val economyMode: Boolean? = null,
    val driverSeatHeat: Int? = null,
    val driverSeatVent: Int? = null,
    val passengerSeatHeat: Int? = null,
    val passengerSeatVent: Int? = null,
    val climateDirCode: Int? = null,
    val climateZoneSplit: Boolean? = null,
    val climateTempDriverC: Float? = null,
    val climateTempPassengerC: Float? = null,
    val climateAutoCan1: Boolean? = null,
    val brakePedalCan1: Boolean? = null,
    val gearFromCan1: String? = null,
    val windowDriverFrontOpen: Boolean? = null,
    val windowDriverRearOpen: Boolean? = null,
    val windowPassengerFrontOpen: Boolean? = null,
    val windowPassengerRearOpen: Boolean? = null,
    val mirrorsFolded: Boolean? = null,
    val interiorLightOn: Boolean? = null,
    val wiperStage: Int? = null,
    val ecoStartStop: Boolean? = null,
    val limActive: Boolean? = null,
    val pdcOff: Boolean? = null,
    val pdcFrontLeft: Int? = null,
    val pdcFrontRight: Int? = null,
    val pdcRearLeft: Int? = null,
    val pdcRearRight: Int? = null,
    val sunroofState: Int? = null,
    val driverDoorOpen: Boolean? = null,
    val passengerDoorOpen: Boolean? = null,
    val centralLock: com.c207.drive.core.model.CentralLockState? = null,
    val trunkOpen: Boolean? = null,
    val hoodOpen: Boolean? = null,
    val steeringAngleDeg: Float? = null,
    val gasPedalPercent: Int? = null,
    val frontFogOn: Boolean? = null,
    val rearFogOn: Boolean? = null,
    val parkingLightLeft: Boolean? = null,
    val parkingLightRight: Boolean? = null,
    val ignitionState: String? = null,
    val climate: ClimateState? = null,
    val rangeKmIsEstimate: Boolean = false,
    val rangeBasisL100: Float? = null,
    val climatePassengerDirCode: Int? = null
) {
    val displaySpeed: Int? get() = speed ?: staleSpeed
    val displayRpm: Int? get() = (rpm ?: staleRpm)?.let {
        // The OEM sends a final coast-down sample (37 rpm in the car trace)
        // before silence with ACC still on. Treat near-zero as stopped only
        // for presentation; raw telemetry remains available to diagnostics.
        if (it in 0..50) 0 else it
    }

    val hasCarReadings: Boolean
        get() = displayRpm != null || (displaySpeed != null && !speedFromGps) ||
            coolantTempC != null || oilTempC != null || outsideTempC != null || odometerKm != null || batteryVoltage != null ||
            gearLabel != null || fuelPercent != null || rangeKm != null || smallLight != null ||
            lowBeam != null || highBeam != null || frontFogOn != null || rearFogOn != null ||
            parkGear != null || seatbeltAlert != null || passengerSeatbeltAlert != null || driverDoorOpen != null ||
            climateTempDriverC != null || climateTempPassengerC != null || climateAutoCan1 != null ||
            brakePedalCan1 != null || gearFromCan1 != null ||
            windowDriverFrontOpen != null || windowDriverRearOpen != null || windowPassengerFrontOpen != null ||
            windowPassengerRearOpen != null || mirrorsFolded != null || interiorLightOn != null || wiperStage != null ||
            ecoStartStop != null || limActive != null || pdcOff != null || sunroofState != null ||
            passengerDoorOpen != null || trunkOpen != null || hoodOpen != null || steeringAngleDeg != null || gasPedalPercent != null ||
            ignitionState != null || (climate?.hasVerifiedReading() == true)

    companion object {
        fun from(state: VehicleState, nowMs: Long = 0L): VehicleStatus = VehicleStatus(
            speed = state.speedKmh.value.takeIf { state.speedKmh.isUsable() },
            speedFromGps = state.speedKmh.source == "gps",
            rpm = state.rpm.value.takeIf { state.rpm.isUsable() },
            staleSpeed = state.speedKmh.value.takeIf { state.speedKmh.quality == com.c207.drive.core.model.SignalQuality.STALE },
            speedStale = state.speedKmh.quality == com.c207.drive.core.model.SignalQuality.STALE,
            staleRpm = state.rpm.value.takeIf { state.rpm.quality == com.c207.drive.core.model.SignalQuality.STALE },
            rpmStale = state.rpm.quality == com.c207.drive.core.model.SignalQuality.STALE,
            coolantTempC = state.coolantTempC.value.takeIf { state.coolantTempC.isUsable() },
            oilTempC = state.oilTempC.value.takeIf { state.oilTempC.isUsable() },
            outsideTempC = state.outsideTempC.value.takeIf { state.outsideTempC.quality == com.c207.drive.core.model.SignalQuality.STALE || state.outsideTempC.isUsable() },
            speedMuted = state.speedKmh.quality == com.c207.drive.core.model.SignalQuality.STALE &&
                ((state.speedKmh.value ?: 0) > 0 || nowMs - state.speedKmh.observedAtElapsedMs >= VehicleStateRepository.DISPLAY_DIM_MS),
            rpmMuted = state.rpm.quality == com.c207.drive.core.model.SignalQuality.STALE && nowMs - state.rpm.observedAtElapsedMs >= VehicleStateRepository.DISPLAY_DIM_MS,
            outsideMuted = state.outsideTempC.quality == com.c207.drive.core.model.SignalQuality.STALE && nowMs - state.outsideTempC.observedAtElapsedMs >= VehicleStateRepository.DISPLAY_DIM_MS,
            odometerKm = state.odometerKm.value.takeIf { state.odometerKm.isUsable() },
            tripDistanceKm = state.tripDistanceKm.value.takeIf { state.tripDistanceKm.isUsable() },
            avgConsumptionL100 = state.avgConsumptionL100.value.takeIf { state.avgConsumptionL100.isUsable() },
            batteryVoltage = state.batteryVoltage.value.takeIf { state.batteryVoltage.isUsable() },
            gearLabel = state.gearLabel.value.takeIf { state.gearLabel.isUsable() },
            fuelPercent = state.fuelPercent.value.takeIf { state.fuelPercent.isUsable() },
            rangeKm = state.rangeKm.value.takeIf { state.rangeKm.isUsable() },
            smallLight = state.lights.value.takeIf { state.lights.isUsable() },
            lowBeam = state.lowBeam.value.takeIf { state.lowBeam.isUsable() },
            highBeam = state.highBeam.value.takeIf { state.highBeam.isUsable() },
            autoHighBeam = state.autoHighBeam.value.takeIf { state.autoHighBeam.isUsable() },
            leftTurn = state.leftTurn.value.takeIf { state.leftTurn.isUsable() },
            rightTurn = state.rightTurn.value.takeIf { state.rightTurn.isUsable() },
            parkGear = state.parkGear.value.takeIf { state.parkGear.isUsable() },
            seatbeltAlert = state.seatbeltAlert.value.takeIf { state.seatbeltAlert.isUsable() },
            passengerSeatbeltAlert = state.passengerSeatbeltAlert.value.takeIf { state.passengerSeatbeltAlert.isUsable() },
            rearDefrost = state.rearDefrost.value.takeIf { state.rearDefrost.isUsable() },
            frontDefrost = state.frontDefrost.value.takeIf { state.frontDefrost.isUsable() },
            brakeActive = state.brakeActive.value.takeIf { state.brakeActive.isUsable() },
            brakeLightsOnly = state.brakeLightsOnly.value.takeIf { state.brakeLightsOnly.isUsable() },
            holdActive = state.holdActive.value.takeIf { state.holdActive.isUsable() },
            economyMode = state.economyMode.value.takeIf { state.economyMode.isUsable() },
            driverSeatHeat = state.driverSeatHeat.value.takeIf { state.driverSeatHeat.isUsable() },
            driverSeatVent = state.driverSeatVent.value.takeIf { state.driverSeatVent.isUsable() },
            passengerSeatHeat = state.passengerSeatHeat.value.takeIf { state.passengerSeatHeat.isUsable() },
            passengerSeatVent = state.passengerSeatVent.value.takeIf { state.passengerSeatVent.isUsable() },
            climateDirCode = state.climateDirCode.value.takeIf { state.climateDirCode.isUsable() },
            climatePassengerDirCode = state.climatePassengerDirCode.value.takeIf { state.climatePassengerDirCode.isUsable() },
            climateZoneSplit = state.climateZoneSplit.value.takeIf { state.climateZoneSplit.isUsable() },
            climateTempDriverC = state.climateTempDriverC.value.takeIf { state.climateTempDriverC.isUsable() },
            climateTempPassengerC = state.climateTempPassengerC.value.takeIf { state.climateTempPassengerC.isUsable() },
            climateAutoCan1 = state.climateAutoCan1.value.takeIf { state.climateAutoCan1.isUsable() },
            brakePedalCan1 = state.brakePedalCan1.value.takeIf { state.brakePedalCan1.isUsable() },
            gearFromCan1 = state.gearFromCan1.value.takeIf { state.gearFromCan1.isUsable() },
            windowDriverFrontOpen = state.windowDriverFront.value.takeIf { state.windowDriverFront.isUsable() },
            windowDriverRearOpen = state.windowDriverRear.value.takeIf { state.windowDriverRear.isUsable() },
            windowPassengerFrontOpen = state.windowPassengerFront.value.takeIf { state.windowPassengerFront.isUsable() },
            windowPassengerRearOpen = state.windowPassengerRear.value.takeIf { state.windowPassengerRear.isUsable() },
            mirrorsFolded = state.mirrorsFolded.value.takeIf { state.mirrorsFolded.isUsable() },
            interiorLightOn = state.interiorLightOn.value.takeIf { state.interiorLightOn.isUsable() },
            wiperStage = state.wiperStage.value.takeIf { state.wiperStage.isUsable() },
            ecoStartStop = state.ecoStartStop.value.takeIf { state.ecoStartStop.isUsable() },
            limActive = state.limActive.value.takeIf { state.limActive.isUsable() },
            pdcOff = state.pdcOff.value.takeIf { state.pdcOff.isUsable() },
            pdcFrontLeft = state.pdcFrontLeft.value.takeIf { state.pdcFrontLeft.isUsable() },
            pdcFrontRight = state.pdcFrontRight.value.takeIf { state.pdcFrontRight.isUsable() },
            pdcRearLeft = state.pdcRearLeft.value.takeIf { state.pdcRearLeft.isUsable() },
            pdcRearRight = state.pdcRearRight.value.takeIf { state.pdcRearRight.isUsable() },
            sunroofState = state.sunroofState.value.takeIf { state.sunroofState.isUsable() },
            driverDoorOpen = state.doorDriver.value.takeIf { state.doorDriver.isUsable() },
            passengerDoorOpen = state.doorPassenger.value.takeIf { state.doorPassenger.isUsable() },
            centralLock = state.centralLock.value.takeIf { state.centralLock.isUsable() },
            trunkOpen = state.trunk.value.takeIf { state.trunk.isUsable() },
            hoodOpen = state.hood.value.takeIf { state.hood.isUsable() },
            steeringAngleDeg = state.steeringAngleDeg.value.takeIf { state.steeringAngleDeg.isUsable() },
            gasPedalPercent = state.gasPedalPercent.value.takeIf { state.gasPedalPercent.isUsable() },
            frontFogOn = state.frontFog.value.takeIf { state.frontFog.isUsable() },
            rearFogOn = state.rearFog.value.takeIf { state.rearFog.isUsable() },
            parkingLightLeft = state.parkingLightLeft.value.takeIf { state.parkingLightLeft.isUsable() },
            parkingLightRight = state.parkingLightRight.value.takeIf { state.parkingLightRight.isUsable() },
            ignitionState = state.ignitionState.value.takeIf { state.ignitionState.isUsable() },
            climate = state.climate.value.takeIf { state.climate.isUsable() && it?.hasVerifiedReading() == true },
            rangeKmIsEstimate = state.rangeKm.isUsable() &&
                state.rangeKm.source in setOf("c207_trip_calc", "trip_cache_estimate"),
            rangeBasisL100 = state.rangeBasisL100.value.takeIf { state.rangeBasisL100.isUsable() }
        )
    }
}
