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
    val outsideTempC: Float? = null,
    val batteryVoltage: Float? = null,
    val gearLabel: String? = null,
    val fuelPercent: Int? = null,
    val parkGear: Boolean? = null,
    val climate: ClimateState? = null
) {
    val displaySpeed: Int? get() = speed ?: staleSpeed
    val displayRpm: Int? get() = rpm ?: staleRpm

    val hasCarReadings: Boolean
        get() = displayRpm != null || (displaySpeed != null && !speedFromGps) ||
            coolantTempC != null || outsideTempC != null || batteryVoltage != null ||
            gearLabel != null || fuelPercent != null || parkGear == true || (climate?.hasVerifiedReading() == true)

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
            outsideTempC = state.outsideTempC.value.takeIf { state.outsideTempC.quality == com.c207.drive.core.model.SignalQuality.STALE || state.outsideTempC.isUsable() },
            speedMuted = state.speedKmh.quality == com.c207.drive.core.model.SignalQuality.STALE &&
                ((state.speedKmh.value ?: 0) > 0 || nowMs - state.speedKmh.observedAtElapsedMs >= VehicleStateRepository.DISPLAY_DIM_MS),
            rpmMuted = state.rpm.quality == com.c207.drive.core.model.SignalQuality.STALE && nowMs - state.rpm.observedAtElapsedMs >= VehicleStateRepository.DISPLAY_DIM_MS,
            outsideMuted = state.outsideTempC.quality == com.c207.drive.core.model.SignalQuality.STALE && nowMs - state.outsideTempC.observedAtElapsedMs >= VehicleStateRepository.DISPLAY_DIM_MS,
            batteryVoltage = state.batteryVoltage.value.takeIf { state.batteryVoltage.isUsable() },
            gearLabel = state.gearLabel.value.takeIf { state.gearLabel.isUsable() },
            fuelPercent = state.fuelPercent.value.takeIf { state.fuelPercent.isUsable() },
            parkGear = state.parkGear.value.takeIf { state.parkGear.isUsable() },
            climate = state.climate.value.takeIf { state.climate.isUsable() && it?.hasVerifiedReading() == true }
        )
    }
}
