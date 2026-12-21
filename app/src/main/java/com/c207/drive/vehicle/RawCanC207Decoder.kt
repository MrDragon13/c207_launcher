package com.c207.drive.vehicle

import kotlin.math.roundToInt

/**
 * C207 (`207.355` E 300 Coupé, M276, W204/W212/IC204 architecture) raw CAN1/CAN2 decoder.
 *
 * Cross-referenced from three independent sources:
 * 1. Live `GT7HPro-CAR` captures (`2026-12-20`, CAN1_base 6,113 + CAN1_act 20,091 + CAN2_act 5,412 frames).
 * 2. `commaai/opendbc` `mercedes_benz_e350_2010.dbc` (6/16 frame IDs matched).
 * 3. `r00li/CarCluster` `MercedesW204Cluster.cpp` (10/18 IC204 frame IDs matched).
 *
 * The repository assigns quality to individual decoded observations. Provisional signals
 * MUST NOT overwrite `SignalQuality.VALID` signals from verified OEM paths.
 */
object RawCanC207Decoder {
    const val DECODER_VERSION = "c207_can_provisional_v2"
    const val C207_TANK_LITERS = 66f

    enum class IgnitionState { OFF, ACC, ON, CRANK }

    sealed interface Reading {
        /** 0x001 (CAN1/CAN2): b0 = 0xCF off, 0xC2 acc, 0xCC ignition on, 0x07/0xC4/0xC5 crank. */
        data class Ignition(val state: IgnitionState) : Reading

        /** 0x002 (CAN1): b0 = 0x01 closed, 0x02 open (W204 cluster). */
        data class DoorSummary(val anyOpen: Boolean) : Reading

        /** 0x003 (CAN1, STEER_SENSOR): 12-bit signed Motorola steering angle (-0.5 deg/bit) & rate (+0.5 deg/s). */
        data class Steering(val angleDeg: Float, val rateDegPerSec: Float) : Reading

        /** 0x006 (CAN1, IC204): b0 bit 6 (0x40) = high beam, b4 bit 1 (0x02) = parking brake. */
        data class HighBeamAndPark(val highBeam: Boolean, val parkEngaged: Boolean) : Reading

        /** 0x02f (CAN1): b5 bit 1 (0x02) = cleanest 2-state passenger-door toggle on C207. */
        data class PassengerDoor(val open: Boolean) : Reading

        /** 0x41e (CAN1): b4 bit 7 (0x80) = confirmed hood open/closed on C207 (`0x70` closed, `0xf0` open). */
        data class Hood(val open: Boolean) : Reading

        /** 0x045 (CAN1, DRIVER_CONTROLS): blinkers, high beam, and steering-wheel buttons (b4..b5). */
        data class DriverControls(
            val leftBlinker: Boolean,
            val rightBlinker: Boolean,
            val highBeamToggle: Boolean,
            val highBeamMomentary: Boolean,
            val wheelButtonB4: Int,
            val wheelButtonB5: Int
        ) : Reading

        /** 0x069 (CAN1, IC204 LIGHTS): backlight, low/main beam, front/rear fog. */
        data class Lights(
            val backlightOn: Boolean,
            val mainLightsOn: Boolean,
            val frontFogOn: Boolean,
            val rearFogOn: Boolean
        ) : Reading

        /**
         * 0x105 (CAN1, GAS_PEDAL): RPM (b0..b1 BE), coolant candidate (b2 - 40),
         * combined/driver gas (b3..b4), diagnostic load (b5, r=-0.738 vs RPM — NOT voltage).
         */
        data class Engine(
            val rpm: Int?,
            val coolantTempC: Int?,
            val combinedGasRaw: Int,
            val gasPedalRaw: Int,
            val loadRaw: Int
        ) : Reading

        /** 0x19f (CAN1/CAN2): b2 * 0.5 - 40.0 °C (exact +3.5 °C match); b5..b7 BE24 * 0.1 km odometer (120699.1 -> 120701.8 km). */
        data class OutsideTemp(val tempC: Float?, val odometerKm: Float? = null) : Reading

        /** 0x203 (CAN1/CAN2, WHEEL_SPEEDS): 4-wheel speed in km/h (0.0375 mph/bit * 1.60934). */
        data class WheelSpeeds(
            val frontLeftKmh: Float,
            val frontRightKmh: Float,
            val rearLeftKmh: Float,
            val rearRightKmh: Float
        ) : Reading {
            val averageKmh: Int get() = ((frontLeftKmh + frontRightKmh + rearLeftKmh + rearRightKmh) / 4f).roundToInt()
        }

        /** 0x010c (CAN1): b1 = fuel liters (57 L at 18:57 -> 66 L full tank at 22:37; 0xFF = invalid sentinel). */
        data class Fuel(val percent: Int, val rawByte0: Int, val liters: Int? = null) : Reading

        /** 0x375 (CAN1, SEATBELT_SENSORS): b2 bit 0 = driver latched, bit 2 = passenger latched (active-low). */
        data class Seatbelts(val driverAlert: Boolean, val passengerAlert: Boolean) : Reading

        /** 0x205 (CAN1/CAN2): b1 * 0.1 V (confirmed on 19:01:55 crank capture: 14.8→12.5→11.1→14.8 V). */
        data class BatteryVoltage(val volts: Float, val chargingStateRaw: Int? = null) : Reading
    }

    private const val MPH_BIT_TO_KMH = 0.0375f * 1.609344f

    fun decode(canId: Int, data: ByteArray?): Reading? {
        if (data == null || data.isEmpty()) return null
        fun b(i: Int): Int = data[i].toInt() and 0xFF
        fun s12(highIdx: Int, lowIdx: Int): Int {
            val raw = ((b(highIdx) and 0x0F) shl 8) or b(lowIdx)
            return if ((raw and 0x800) != 0) raw - 0x1000 else raw
        }
        fun wheelKmh(highIdx: Int, lowIdx: Int): Float {
            val raw11 = ((b(highIdx) and 0x07) shl 8) or b(lowIdx)
            return raw11 * MPH_BIT_TO_KMH
        }

        return when (canId) {
            0x001 -> {
                val state = when (b(0)) {
                    0xCF -> IgnitionState.OFF
                    0xC2 -> IgnitionState.ACC
                    0xCC -> IgnitionState.ON
                    0x07, 0xC4, 0xC5 -> IgnitionState.CRANK
                    else -> return null
                }
                Reading.Ignition(state)
            }

            0x002 -> when (b(0)) {
                0x01 -> Reading.DoorSummary(anyOpen = false)
                0x02 -> Reading.DoorSummary(anyOpen = true)
                else -> null
            }

            0x003 -> if (data.size >= 4) {
                Reading.Steering(
                    angleDeg = s12(0, 1) * 0.5f,
                    rateDegPerSec = s12(2, 3) * 0.5f
                )
            } else null

            0x006 -> if (data.size >= 5) {
                Reading.HighBeamAndPark(
                    highBeam = (b(0) and 0x40) != 0,
                    parkEngaged = (b(4) and 0x02) != 0
                )
            } else null

            0x02f -> if (data.size >= 7) {
                Reading.PassengerDoor(open = (b(5) and 0x02) != 0)
            } else null

            0x41e -> if (data.size >= 5) {
                Reading.Hood(open = (b(4) and 0x80) != 0)
            } else null

            0x045 -> if (data.size >= 6) {
                val flags = b(2)
                Reading.DriverControls(
                    leftBlinker = (flags and 0x01) != 0,
                    rightBlinker = (flags and 0x02) != 0,
                    highBeamToggle = (flags and 0x04) != 0,
                    highBeamMomentary = (flags and 0x08) != 0,
                    wheelButtonB4 = b(4),
                    wheelButtonB5 = b(5)
                )
            } else null

            0x069 -> if (data.size >= 2) {
                val flags = b(1)
                Reading.Lights(
                    backlightOn = (b(0) and 0x04) != 0,
                    mainLightsOn = (flags and 0x04) != 0,
                    frontFogOn = (flags and 0x02) != 0,
                    rearFogOn = (flags and 0x20) != 0
                )
            } else null

            0x105 -> if (data.size >= 6) {
                val rpm = BroadcastSanitizer.sanitizeRpm((b(0) shl 8) or b(1))
                val coolant = Ntg45TelemetrySanitizer.sanitizeCoolantTempC(b(2) - 40)
                Reading.Engine(
                    rpm = rpm,
                    coolantTempC = coolant,
                    combinedGasRaw = b(3),
                    gasPedalRaw = b(4),
                    loadRaw = b(5)
                )
            } else null

            0x19f -> if (data.size >= 3) {
                val temp = Ntg45TelemetrySanitizer.sanitizeOutsideTempC(b(2) * 0.5f - 40.0f)
                val odometerKm = if (data.size >= 8) {
                    val rawOdo = (b(5) shl 16) or (b(6) shl 8) or b(7)
                    if (rawOdo in 1..0xFFFFFE) rawOdo * 0.1f else null
                } else null
                if (temp == null && odometerKm == null) null else Reading.OutsideTemp(tempC = temp, odometerKm = odometerKm)
            } else null

            0x203 -> if (data.size >= 8) {
                Reading.WheelSpeeds(
                    frontLeftKmh = wheelKmh(0, 1),
                    frontRightKmh = wheelKmh(2, 3),
                    rearLeftKmh = wheelKmh(4, 5),
                    rearRightKmh = wheelKmh(6, 7)
                )
            } else null

            0x205 -> if (data.size >= 5) {
                Ntg45TelemetrySanitizer.sanitizeBatteryVoltage(b(1) * 0.1f)
                    ?.let { Reading.BatteryVoltage(volts = it, chargingStateRaw = b(4)) }
            } else null

            0x10c -> if (data.size >= 2) {
                val liters = b(1)
                if (liters !in 0..72) null
                else {
                    val pct = ((liters * 100f) / C207_TANK_LITERS).roundToInt().coerceIn(0, 100)
                    Reading.Fuel(percent = pct, rawByte0 = liters, liters = liters)
                }
            } else null

            0x321 -> {
                // Disproved on 2026-12-20: showed 0x55 (85) earlier and 0x0a (10) on a full 66 L tank.
                null
            }

            0x375 -> if (data.size >= 3) {
                val flags = b(2)
                val passengerOccupied = (b(1) and 0x10) == 0
                Reading.Seatbelts(
                    driverAlert = (flags and 0x01) != 0,
                    passengerAlert = passengerOccupied && (flags and 0x04) != 0
                )
            } else null

            else -> null
        }
    }
}
