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
    val passengerSeatbeltAlert: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x375_belt"),
    val rearDefrost: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0007_defrost"),
    val frontDefrost: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x00bb_defrost"),
    val brakeActive: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0007_brake"),
    val brakeLightsOnly: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_stop_lights_only"),
    val holdActive: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0388_hold"),
    val economyMode: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0388_mode"),
    val driveMode: VehicleSignal<DriveMode> = VehicleSignal.valid(DriveMode.E, "c207_boot_default", 0L),
    val driverSeatHeat: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x0369_seat"),
    val driverSeatVent: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x0369_seat"),
    val passengerSeatHeat: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x0369_seat"),
    val passengerSeatVent: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x0369_seat"),
    val climateDirCode: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x00bb_dir"),
    val climateZoneSplit: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x00bc_zone"),
    val climateTempDriverC: VehicleSignal<Float> = VehicleSignal.unavailable("c207_0x020b_climate"),
    val climateTempPassengerC: VehicleSignal<Float> = VehicleSignal.unavailable("c207_0x020b_climate"),
    val climateAutoCan1: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x020b_climate"),
    val brakePedalCan1: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x041f_brake"),
    val gearFromCan1: VehicleSignal<String> = VehicleSignal.unavailable("c207_0x010c_gear"),
    val windowDriverFront: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x03d1_0x0002_window"),
    val windowDriverRear: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x010d_derived_window"),
    val windowPassengerFront: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0004_window"),
    val windowPassengerRear: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x010e_window"),
    val mirrorsFolded: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x03d1_mirrors"),
    val interiorLightOn: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x031f_light"),
    val interiorLightLevel: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x031f_level"),
    val wiperStage: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x0045_wipers"),
    val ecoStartStop: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0388_eco"),
    val limActive: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0045_lim"),
    val pdcOff: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x02ee_pdc"),
    val pdcFrontLeft: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x02ee_pdc"),
    val pdcFrontRight: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x02ee_pdc"),
    val pdcRearLeft: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x02ee_pdc"),
    val pdcRearRight: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x02ee_pdc"),
    val sunroofState: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x034d_sunroof"),
    val doorDriver: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_door_decoder"),
    val doorPassenger: VehicleSignal<Boolean> = VehicleSignal.unavailable("no_can_door_decoder"),
    val doorAnyOpen: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0002_door_any"),
    val centralLock: VehicleSignal<CentralLockState> = VehicleSignal.valid(CentralLockState.UNLOCKED, "c207_boot_unlocked", 0L, "boot"),
    val lastLockEvent: VehicleSignal<String> = VehicleSignal.unavailable("c207_lock_event"),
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
    val parkingLightLeft: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x004b_parking"),
    val parkingLightRight: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x004b_parking"),
    val rangeKm: VehicleSignal<Int> = VehicleSignal.unavailable("zxw_range"),
    val rawFuel: VehicleSignal<String> = VehicleSignal.unavailable("zxw_fuel_raw"),
    val rawConsumption: VehicleSignal<String> = VehicleSignal.unavailable("zxw_consumption_raw"),
    val fuelPercent: VehicleSignal<Int> = VehicleSignal.unavailable("no_can_fuel_decoder"),
    val fuelLiters: VehicleSignal<Int> = VehicleSignal.unavailable("no_can_fuel_decoder"),
    val coolantTempC: VehicleSignal<Int> = VehicleSignal.unavailable("no_can_coolant_decoder"),
    val coolantSecondaryC: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x0355_secondary"),
    val oilTempC: VehicleSignal<Int> = VehicleSignal.unavailable("no_can_oil_decoder"),
    val temp355B1C: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x0355_b1_candidate"),
    val outsideTempC: VehicleSignal<Float> = VehicleSignal.unavailable("no_can_outside_temp_decoder"),
    val odometerKm: VehicleSignal<Float> = VehicleSignal.unavailable("no_can_odometer_decoder"),
    val tripDistanceKm: VehicleSignal<Float> = VehicleSignal.unavailable("c207_trip_calc"),
    val avgConsumptionL100: VehicleSignal<Float> = VehicleSignal.unavailable("c207_trip_calc"),
    val batteryVoltage: VehicleSignal<Float> = VehicleSignal.unavailable("no_can_voltage_decoder"),
    val gearLabel: VehicleSignal<String> = VehicleSignal.unavailable("no_can_gear_decoder"),
    val climate: VehicleSignal<ClimateState> = VehicleSignal.unavailable("no_air_data_decoder"),
    val camera360Active: VehicleSignal<Boolean> = VehicleSignal.unavailable("zxw_360_cam"),
    val rawCanHex: VehicleSignal<String> = VehicleSignal.unavailable("zxw_mcu_can"),
    val vinMasked: VehicleSignal<String> = VehicleSignal.unavailable("c207_0x0204_vin"),
    val vinMatchesHistory: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x0204_vin_history"),
    val weatherTempC: Int? = null,
    val weatherLabel: String = "",
    val rangeBasisL100: VehicleSignal<Float> = VehicleSignal.unavailable("c207_trip_calc"),
    val climatePassengerDirCode: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x00bb_dir"),
    val climateFanAutoCan1: VehicleSignal<Boolean> = VehicleSignal.unavailable("c207_0x00bb_fan"),
    val climateFanLevelCan1: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x00bb_fan")
)
