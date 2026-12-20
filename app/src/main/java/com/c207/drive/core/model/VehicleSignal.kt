package com.c207.drive.core.model

import com.c207.drive.vehicle.ClimateState

enum class SignalQuality {
    VALID,
    PROVISIONAL,
    STALE,
    UNAVAILABLE,
    UNVERIFIED
}

data class VehicleSignal<T>(
    val value: T?,
    val quality: SignalQuality,
    val source: String,
    val observedAtElapsedMs: Long = 0L,
    val decoderVersion: String? = null
) {
    fun isUsable(): Boolean = (quality == SignalQuality.VALID || quality == SignalQuality.PROVISIONAL) && value != null

    companion object {
        fun <T> unavailable(source: String = "none"): VehicleSignal<T> =
            VehicleSignal(value = null, quality = SignalQuality.UNAVAILABLE, source = source)

        fun <T> unverified(value: T?, source: String, observedAtElapsedMs: Long = 0L): VehicleSignal<T> =
            VehicleSignal(value = value, quality = SignalQuality.UNVERIFIED, source = source, observedAtElapsedMs = observedAtElapsedMs)

        fun <T> provisional(
            value: T,
            source: String,
            observedAtElapsedMs: Long,
            decoderVersion: String = "c207_can_provisional_v1"
        ): VehicleSignal<T> =
            VehicleSignal(
                value = value,
                quality = SignalQuality.PROVISIONAL,
                source = source,
                observedAtElapsedMs = observedAtElapsedMs,
                decoderVersion = decoderVersion
            )

        fun <T> valid(value: T, source: String, observedAtElapsedMs: Long, decoderVersion: String? = null): VehicleSignal<T> =
            VehicleSignal(value = value, quality = SignalQuality.VALID, source = source, observedAtElapsedMs = observedAtElapsedMs, decoderVersion = decoderVersion)
    }
}

data class VehicleState(
    val speedKmh: VehicleSignal<Int> = VehicleSignal.unavailable("none"),
    val rpm: VehicleSignal<Int> = VehicleSignal.unavailable("none"),
    val parkGear: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_park_decoder"),
    val seatbeltAlert: VehicleSignal<Boolean> = VehicleSignal.unavailable("zxw_seatbelt"),
    val doorDriver: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_door_decoder"),
    val doorPassenger: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_door_decoder"),
    val steeringAngleDeg: VehicleSignal<Float> = VehicleSignal.unavailable("no_can_steer_decoder"),
    val gasPedalPercent: VehicleSignal<Int> = VehicleSignal.unavailable("no_can_gas_decoder"),
    val frontFog: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_fog_decoder"),
    val rearFog: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_fog_decoder"),
    val ignitionState: VehicleSignal<String> = VehicleSignal.unavailable("no_can_ignition_decoder"),
    val trunk: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_trunk_decoder"),
    val hood: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_hood_decoder"),
    val lights: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_lights_decoder"),
    val lowBeam: VehicleSignal<Boolean> = VehicleSignal.unavailable("zxw_low_beam"),
    val highBeam: VehicleSignal<Boolean> = VehicleSignal.unavailable("zxw_high_beam"),
    val autoHighBeam: VehicleSignal<Boolean> = VehicleSignal.unavailable("zxw_auto_high_beam"),
    val leftTurn: VehicleSignal<Boolean> = VehicleSignal.unavailable("zxw_left_turn"),
    val rightTurn: VehicleSignal<Boolean> = VehicleSignal.unavailable("zxw_right_turn"),
    val rangeKm: VehicleSignal<Int> = VehicleSignal.unavailable("zxw_range"),
    val rawFuel: VehicleSignal<String> = VehicleSignal.unavailable("zxw_fuel_raw"),
    val rawConsumption: VehicleSignal<String> = VehicleSignal.unavailable("zxw_consumption_raw"),
    val fuelPercent: VehicleSignal<Int> = VehicleSignal.unavailable("no_can_fuel_decoder"),
    val coolantTempC: VehicleSignal<Int> = VehicleSignal.unavailable("no_can_coolant_decoder"),
    val outsideTempC: VehicleSignal<Float> = VehicleSignal.unavailable("no_can_outside_temp_decoder"),
    val odometerKm: VehicleSignal<Float> = VehicleSignal.unavailable("no_can_odometer_decoder"),
    val tripDistanceKm: VehicleSignal<Float> = VehicleSignal.unavailable("c207_trip_calc"),
    val avgConsumptionL100: VehicleSignal<Float> = VehicleSignal.unavailable("c207_trip_calc"),
    val batteryVoltage: VehicleSignal<Float> = VehicleSignal.unavailable("no_can_voltage_decoder"),
    val gearLabel: VehicleSignal<String> = VehicleSignal.unavailable("no_can_gear_decoder"),
    val climate: VehicleSignal<ClimateState> = VehicleSignal.unavailable("no_air_data_decoder"),
    val camera360Active: VehicleSignal<Boolean> = VehicleSignal.unavailable("zxw_360_cam"),
    val rawCanHex: VehicleSignal<String> = VehicleSignal.unavailable("zxw_mcu_can"),
    val weatherTempC: Int? = null,
    val weatherLabel: String = ""
)
