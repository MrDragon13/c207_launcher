package com.c207.drive.vehicle

import com.c207.drive.vehicle.domain.VehicleSignalSemantics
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
    const val DECODER_VERSION = "c207_can_provisional_v3"
    const val C207_TANK_LITERS = 66f

    enum class IgnitionState { OFF, ACC, ON, CRANK }
    enum class CentralLockCommand { LOCK, UNLOCK }

    sealed interface Reading {
        /** 0x001 (CAN1/CAN2): b0 = 0xCF off, 0xC2 acc, 0xCC ignition on, 0x07/0xC4/0xC5 crank; b1 bit 1 (0x02) = brake pedal pressed. */
        data class Ignition(val state: IgnitionState, val brakePedalPressed: Boolean? = null) : Reading

        /** 0x03fc (CAN1): b0 bit 0x20 set = drive-mode button pressed pulse (CC→EC). */
        data class ModeButton(val pressed: Boolean) : Reading

        /** 0x002 (CAN1): b0 bit1 = any door open, bit5 = lock pulse, bit4 = unlock pulse; window position from b2/b3 (0x8F = service frame). */
        data class DoorSummary(
            val anyOpen: Boolean,
            val lockCommand: CentralLockCommand? = null,
            val driverFrontWindowPosition: Int? = null,
            val driverFrontWindowLegacyOpen: Boolean = false,
            val driverFrontWindowFrameValid: Boolean = true
        ) : Reading

        /** 0x012d (CAN1): b2=0x20/b3=0xAA-or-00 = lock pulse, b2=0x50/b3=0x55-or-00 = unlock pulse. */
        data class CentralLockPulse(val command: CentralLockCommand) : Reading

        /** 0x012d (CAN1) with a lock/unlock-looking b3 but an unknown b2 (e.g. 01 62 A0 AA ...): logged, never applied. */
        data class LockFrameUnknown(val payloadHex: String) : Reading

        /** Window position frames 0x0004 / 0x010d / 0x010e: position = ((high & 0x03) << 8) | low; high == 0x8F is a service frame. */
        data class WindowPosition(val position: Int?, val legacyOpen: Boolean, val frameValid: Boolean) : Reading

        /** 0x03d1 (CAN1): mirrors only; b1 & 0x0C == 0x04 means folded. */
        data class MirrorsFolded(val folded: Boolean) : Reading

        /**
         * 0x031f (CAN1, ~8 Hz): b7 = interior dome light brightness level 0..0x1f
         * (lit ~0x0d..0x1f; door-open pulses/drift 1..7 must not flicker the indicator).
         * Special frame `00 00 FF FE FF FE 00 E0` is ignored.
         */
        data class InteriorLight(val on: Boolean, val level: Int = 0) : Reading

        /**
         * 0x0231 (CAN1): b1 = engine coolant temperature in °C (confirmed live:
         * follows the dashboard ramp 68→84→…→92; b0 is status, b2/b5..b7 = FF).
         */
        data class CoolantTemp(val tempC: Int?) : Reading

        /**
         * 0x0355 (CAN1): b0−40 = secondary coolant/head temperature, b1−40 = provisional diagnostic
         * temperature candidate (`temp355B1C`, never mapped to gearbox/ATF), b2−40 = engine oil
         * temperature (confirmed live; all-FF before start).
         */
        data class EngineTemperatures(val oilTempC: Int?, val coolantSecondaryC: Int?, val temp355B1C: Int? = null) : Reading

        /**
         * 0x004b (CAN1): b0 = parking-light mode (0x80 regular both, 0x04 left only,
         * 0x02 right only); other values are not side-parking states.
         */
        data class ParkingLights(val leftOnly: Boolean, val rightOnly: Boolean) : Reading

        /**
         * 0x02ee (CAN1): b0 bit 7 (0x80) = PDC OFF; b6/b3 nibbles = per-sensor proximity
         * levels 0..7 (nibble − 2) in R/D respectively (`0x00` byte = unavailable in P).
         */
        data class ParkingSensors(
            val pdcOff: Boolean,
            val frontLeft: Int? = null,
            val frontRight: Int? = null,
            val rearLeft: Int? = null,
            val rearRight: Int? = null
        ) : Reading

        /** 0x034d (CAN1, 2 Hz): b0 & 0x03 = sunroof (`0` closed, `1` open, `2` vent). */
        data class Sunroof(val state: Int) : Reading

        /** 0x003 (CAN1, STEER_SENSOR): 12-bit signed Motorola steering angle (-0.5 deg/bit) & rate (+0.5 deg/s). */
        data class Steering(val angleDeg: Float, val rateDegPerSec: Float) : Reading

        /** 0x006 (CAN1, IC204): b0 bit 6 (0x40) = high beam, b4 bit 1 (0x02) = parking brake. */
        data class HighBeamAndPark(val highBeam: Boolean, val parkEngaged: Boolean) : Reading

        /** 0x02f (CAN1): b5 bit0 = driver door open, bit1 = passenger door open (01 01 / 02 02 observed; 0x04/0x30 are not doors). */
        data class DoorFlags(val driverOpen: Boolean, val passengerOpen: Boolean) : Reading

        /** 0x007 (CAN1): b1 & 0x0c (`0x04` closed, `0x08` open, `0x0c` glitch) = hood; b2 & 0x40 = rear defrost; b2 & 0x02 = brake lights/active. */
        data class BodyStatus(
            val hoodOpen: Boolean?,
            val rearDefrost: Boolean,
            val brakeLightsOn: Boolean
        ) : Reading

        /** 0x0369 (CAN1, 1 Hz): driver & passenger seat heat/ventilation (0..3 each). */
        data class SeatComfort(
            val driverHeat: Int,
            val driverVent: Int,
            val passengerHeat: Int,
            val passengerVent: Int
        ) : Reading

        /** 0x00bb (CAN1): airflow nibbles, AUTO/MAX, fan AUTO (b1 & 0x80) and fan level (b3 >> 4, valid 1..5). */
        data class ClimateAirflow(
            val driverDirCode: Int,
            val passengerDirCode: Int,
            val autoOn: Boolean,
            val maxDefrost: Boolean,
            val fanAuto: Boolean? = null,
            val fanLevel: Int? = null
        ) : Reading

        /** 0x00bc (CAN1): b5 bit 2 (0x04) active-low = dual-zone split (`0x02` ZONE ON, `0x06` SYNC). */
        data class ClimateZone(val zoneSplit: Boolean) : Reading

        /** 0x0388 (CAN1, 10 Hz): b0 & 0x10 = brake pedal, b2 & 0x04 = Economy mode (E vs S/M/A), b3 & 0x40 = ECO Start/Stop, b6 & 0x10 = HOLD. */
        data class DriveDynamics(
            val brakePedal: Boolean,
            val economyMode: Boolean,
            val holdActive: Boolean,
            val ecoStartStop: Boolean = false
        ) : Reading

        /** 0x045 (CAN1, DRIVER_CONTROLS): b0 & 0x40 = LIM/SPEEDTRONIC, b2 = blinkers/high-beam, b4..b5 buttons, b6 & 0x0F = wiper auto stage 0..4 (codes 0,1,2,5,6). */
        data class DriverControls(
            val leftBlinker: Boolean,
            val rightBlinker: Boolean,
            val highBeamToggle: Boolean,
            val highBeamMomentary: Boolean,
            val wheelButtonB4: Int,
            val wheelButtonB5: Int,
            val limActive: Boolean = false,
            val wiperStage: Int? = null
        ) : Reading

        /** 0x069 (CAN1, IC204 LIGHTS): backlight, low/main beam, front/rear fog, auto high beam (b1 & 0x08). */
        data class Lights(
            val backlightOn: Boolean,
            val mainLightsOn: Boolean,
            val frontFogOn: Boolean,
            val rearFogOn: Boolean,
            val autoHighBeam: Boolean = false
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

        /**
         * 0x010c (CAN1): b1 = fuel liters (57 L at 18:57 -> 66 L full tank at 22:37; 0xFF = invalid sentinel).
         * b0 = gear selector/brake status: P `00`, P+brake `01`, D `21`, R `49` (only 3 data points — provisional).
         */
        data class Fuel(
            val percent: Int,
            val rawByte0: Int,
            val liters: Int? = null,
            val gear: String? = null,
            val brakePressed: Boolean = false
        ) : Reading

        /** 0x375 (CAN1, SEATBELT_SENSORS): b2 bit 0 = driver latched, bit 2 = passenger latched (active-low). */
        data class Seatbelts(val driverAlert: Boolean, val passengerAlert: Boolean) : Reading

        /** 0x205 (CAN1/CAN2): b1 * 0.1 V (confirmed on 19:01:55 crank capture: 14.8→12.5→11.1→14.8 V). */
        data class BatteryVoltage(val volts: Float, val chargingStateRaw: Int? = null) : Reading

        /** 0x020b (CAN1, ~1 Hz): b0 = driver climate temp setpoint (raw/10 + 11 → °C), b1 = passenger setpoint, b4 = flags (00 manual, 03 AUTO, 07 AUTO+MAX). Confirmed on live captures (371 frames). */
        data class ClimateTempSetpoints(
            val driverTempC: Float,
            val passengerTempC: Float,
            val autoOn: Boolean,
            val maxDefrost: Boolean
        ) : Reading

        /** 0x041f (CAN1, ~1 Hz): b5 bit 7 (0x80) = brake pedal pressed (0x10 → 0x90). Confirmed by Antigravity capture. */
        data class BrakePedalCan1(val pressed: Boolean) : Reading

        /**
         * 0x0204 (CAN1, ~1 Hz): VIN split into 3 multiplexed ASCII frames, `b0` = 0/1/2 →
         * 7/7/3 characters in `b1..b7` (`0xFF` padding). The full VIN must never be logged
         * or shown; [VinAccumulator] reduces it to `WDD…last6` plus a history match flag.
         */
        data class VinFragment(val index: Int, val text: String) : Reading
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
                Reading.Ignition(
                    state = state,
                    brakePedalPressed = if (data.size >= 2) (b(1) and 0x02) != 0 else null
                )
            }

            0x03fc -> if (data.size >= 1) {
                Reading.ModeButton(pressed = (b(0) and 0x20) != 0)
            } else null

            0x002 -> {
                val flags = b(0)
                val frameValid = data.size >= 4 && b(2) != 0x8F
                Reading.DoorSummary(
                    anyOpen = (flags and 0x02) != 0,
                    lockCommand = when {
                        (flags and 0x20) != 0 -> CentralLockCommand.LOCK
                        (flags and 0x10) != 0 -> CentralLockCommand.UNLOCK
                        else -> null
                    },
                    driverFrontWindowPosition = if (frameValid) ((b(2) and 0x03) shl 8) or b(3) else null,
                    driverFrontWindowLegacyOpen = data.size >= 4 && b(3) > 1,
                    driverFrontWindowFrameValid = frameValid
                )
            }

            0x012d -> if (data.size >= 4) {
                val command = when {
                    b(2) == 0x20 && (b(3) == 0xAA || b(3) == 0x00) -> CentralLockCommand.LOCK
                    b(2) == 0x50 && (b(3) == 0x55 || b(3) == 0x00) -> CentralLockCommand.UNLOCK
                    else -> null
                }
                when {
                    command != null -> Reading.CentralLockPulse(command)
                    b(3) == 0xAA || b(3) == 0x55 ->
                        Reading.LockFrameUnknown(data.joinToString("") { "%02x".format(it) })
                    else -> null
                }
            } else null

            0x004 -> if (data.size >= 4) {
                val valid = b(2) != 0x8F
                Reading.WindowPosition(
                    position = if (valid) ((b(2) and 0x03) shl 8) or b(3) else null,
                    legacyOpen = (b(2) and 0x40) == 0,
                    frameValid = valid
                )
            } else null

            0x010d -> if (data.size >= 3) {
                val valid = b(1) != 0x8F
                Reading.WindowPosition(
                    position = if (valid) ((b(1) and 0x03) shl 8) or b(2) else null,
                    legacyOpen = (b(1) and 0x20) != 0,
                    frameValid = valid
                )
            } else null

            0x010e -> if (data.size >= 3) {
                val valid = b(1) != 0x8F
                Reading.WindowPosition(
                    position = if (valid) ((b(1) and 0x03) shl 8) or b(2) else null,
                    legacyOpen = (b(1) and 0x20) != 0,
                    frameValid = valid
                )
            } else null

            0x03d1 -> if (data.size >= 2) {
                Reading.MirrorsFolded(folded = (b(1) and 0x0C) == 0x04)
            } else null

            0x031f -> if (data.size >= 8) {
                // 00 00 FF FE FF FE 00 E0 is a service frame, not a lit lamp.
                if (b(0) == 0x00 && b(1) == 0x00 && b(2) == 0xFF) null
                else {
                    val level = b(7)
                    if (level > 0x1F) null else Reading.InteriorLight(on = level >= 0x08, level = level)
                }
            } else null

            0x231 -> if (data.size >= 2) {
                Reading.CoolantTemp(Ntg45TelemetrySanitizer.sanitizeCoolantTempC(b(1)))
            } else null

            0x355 -> if (data.size >= 3) {
                val oil = if (b(2) == 0xFF) null else Ntg45TelemetrySanitizer.sanitizeOilTempC(b(2) - 40)
                val secondary = if (b(0) == 0xFF) null else Ntg45TelemetrySanitizer.sanitizeCoolantTempC(b(0) - 40)
                val temp355B1 = if (b(1) == 0xFF) null else Ntg45TelemetrySanitizer.sanitizeTemp355B1C(b(1) - 40)
                if (oil == null && secondary == null && temp355B1 == null) null else Reading.EngineTemperatures(oil, secondary, temp355B1)
            } else null

            0x04b -> if (data.size >= 1) {
                val mode = b(0)
                Reading.ParkingLights(leftOnly = mode == 0x04, rightOnly = mode == 0x02)
            } else null

            0x02ee -> if (data.size >= 7) {
                // 0x99/0x99 is the MCU self-test frame emitted during cranking; not real obstacles.
                if (b(3) == 0x99 && b(6) == 0x99) null
                else {
                    fun level(byte: Int, high: Boolean): Int? {
                        val nibble = if (high) (byte shr 4) and 0x0F else byte and 0x0F
                        return if (nibble >= 2) (nibble - 2).coerceIn(0, 7) else null
                    }
                    Reading.ParkingSensors(
                        pdcOff = (b(0) and 0x80) != 0,
                        frontRight = level(b(3), high = true),
                        frontLeft = level(b(3), high = false),
                        rearRight = level(b(6), high = true),
                        rearLeft = level(b(6), high = false)
                    )
                }
            } else null

            0x034d -> if (data.size >= 1) {
                val raw = b(0) and 0x03
                if (raw <= 2) Reading.Sunroof(raw) else null
            } else null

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
                val flags = b(5)
                Reading.DoorFlags(driverOpen = (flags and 0x01) != 0, passengerOpen = (flags and 0x02) != 0)
            } else null

            0x007 -> if (data.size >= 3) {
                val hood = when (b(1) and 0x0c) {
                    0x08 -> true
                    0x04 -> false
                    else -> null
                }
                if (hood == null && (b(1) and 0x0c) == 0x0c) null
                else Reading.BodyStatus(
                    hoodOpen = hood,
                    rearDefrost = (b(2) and 0x40) != 0,
                    brakeLightsOn = (b(2) and 0x02) != 0
                )
            } else null

            0x0bb -> if (data.size >= 3) {
                Reading.ClimateAirflow(
                    driverDirCode = (b(0) shr 4) and 0x0F,
                    passengerDirCode = b(0) and 0x0F,
                    autoOn = (b(1) and 0x0c) != 0,
                    maxDefrost = (b(2) and 0x02) != 0,
                    fanAuto = (b(1) and 0x80) != 0,
                    fanLevel = if (data.size >= 4) (b(3) shr 4).takeIf { it in 1..5 } else null
                )
            } else null

            0x0bc -> if (data.size >= 6) {
                Reading.ClimateZone(zoneSplit = (b(5) and 0x04) == 0)
            } else null

            0x369 -> if (data.size >= 2) {
                Reading.SeatComfort(
                    driverHeat = (b(0) shr 3) and 0x03,
                    driverVent = (b(0) shr 5) and 0x03,
                    passengerHeat = b(1) and 0x03,
                    passengerVent = (b(1) shr 2) and 0x03
                )
            } else null

            0x388 -> if (data.size >= 7) {
                Reading.DriveDynamics(
                    brakePedal = (b(0) and 0x10) != 0,
                    economyMode = (b(2) and 0x04) != 0,
                    holdActive = (b(6) and 0x10) != 0,
                    ecoStartStop = (b(3) and 0x40) != 0
                )
            } else null

            0x045 -> if (data.size >= 6) {
                val flags = b(2)
                val wiperStage = if (data.size >= 7) {
                    when (b(6) and 0x0F) {
                        0x0 -> 0
                        0x1 -> 1
                        0x2 -> 2
                        0x5 -> 3
                        0x6 -> 4
                        else -> null
                    }
                } else null
                Reading.DriverControls(
                    leftBlinker = (flags and 0x01) != 0,
                    rightBlinker = (flags and 0x02) != 0,
                    highBeamToggle = (flags and 0x04) != 0,
                    highBeamMomentary = (flags and 0x08) != 0,
                    wheelButtonB4 = b(4),
                    wheelButtonB5 = b(5),
                    limActive = (b(0) and 0x40) != 0,
                    wiperStage = wiperStage
                )
            } else null

            0x069 -> if (data.size >= 2) {
                val flags = b(1)
                Reading.Lights(
                    backlightOn = (b(0) and 0x04) != 0,
                    mainLightsOn = (flags and 0x04) != 0,
                    frontFogOn = (flags and 0x02) != 0,
                    rearFogOn = (flags and 0x20) != 0,
                    autoHighBeam = (flags and 0x08) != 0
                )
            } else null

            0x105 -> if (data.size >= 6) {
                val rpm = BroadcastSanitizer.sanitizeRpm((b(0) shl 8) or b(1))
                // 0x105.b2 is constant 0x80/0x7F on this C207 (not coolant); do not show a fake 88 °C.
                val coolant: Int? = null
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

            0x020b -> if (data.size >= 5) {
                Reading.ClimateTempSetpoints(
                    driverTempC = b(0) * 0.1f + 11.0f,
                    passengerTempC = b(1) * 0.1f + 11.0f,
                    autoOn = (b(4) and 0x03) != 0,
                    maxDefrost = (b(4) and 0x04) != 0
                )
            } else null

            0x041f -> if (data.size >= 6) {
                Reading.BrakePedalCan1(pressed = (b(5) and 0x80) != 0)
            } else null

            0x204 -> {
                val index = b(0)
                if (data.size < 8 || index !in 0..2) null
                else {
                    val chars = StringBuilder(7)
                    var valid = true
                    for (i in 1..7) {
                        val c = b(i)
                        if (c == 0xFF || c == 0x00) break
                        if (c !in 0x20..0x7E) { valid = false; break }
                        chars.append(c.toChar())
                    }
                    val expected = if (index == 2) 3 else 7
                    if (!valid || chars.length != expected) null else Reading.VinFragment(index, chars.toString())
                }
            }

            0x10c -> if (data.size >= 2) {
                val liters = b(1)
                if (liters !in 0..72) null
                else {
                    val pct = VehicleSignalSemantics.fuelPercentFromLiters(liters)
                    val gear = when (b(0) and 0x60) {
                        0x00 -> "P"
                        0x20 -> "D"
                        0x40 -> "R"
                        else -> null
                    }
                    Reading.Fuel(
                        percent = pct,
                        rawByte0 = liters,
                        liters = liters,
                        gear = gear,
                        brakePressed = (b(0) and 0x01) != 0
                    )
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
