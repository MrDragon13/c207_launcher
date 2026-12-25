package com.c207.drive.vehicle.domain

import com.c207.drive.core.model.CentralLockState
import com.c207.drive.core.model.DriveMode
import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.vehicle.RawCanC207Decoder
import com.c207.drive.vehicle.VinAccumulator
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.round

data class VehicleReducerResult(
    val state: VehicleState,
    val effects: List<VehicleReducerEffect> = emptyList(),
    val context: ReducerContextUpdate = ReducerContextUpdate()
)

sealed interface VehicleReducerEffect {
    data class LockPulse(
        val command: RawCanC207Decoder.CentralLockCommand,
        val source: String,
        val canId: Int,
        val nowMs: Long
    ) : VehicleReducerEffect

    data class LogUnknownLock(val payloadHex: String) : VehicleReducerEffect
}

data class ReducerContext(
    val windowSmartLogic: Boolean = true,
    val doorDriverSources: Map<String, Boolean> = emptyMap(),
    val doorPassengerSources: Map<String, Boolean> = emptyMap(),
    val modeButtonPressed: Boolean = false,
    val interiorLightEvidenceAtMs: Long = Long.MIN_VALUE,
    val brakeFastObservedAtMs: Long = Long.MIN_VALUE,
    val stopLightsCandidateSinceMs: Long? = null,
    val stopLightsDebouncedOn: Boolean = false,
    val oilPendingC: Int? = null,
    val oilPendingCount: Int = 0,
    val vinObservation: VinAccumulator.Observation? = null
)

data class ReducerContextUpdate(
    val doorDriverSources: Map<String, Boolean>? = null,
    val doorPassengerSources: Map<String, Boolean>? = null,
    val modeButtonPressed: Boolean? = null,
    val interiorLightEvidenceAtMs: Long? = null,
    val brakeFastObservedAtMs: Long? = null,
    val stopLightsCandidateSinceMs: Long? = null,
    val stopLightsCandidateSinceMsSet: Boolean = false,
    val stopLightsDebouncedOn: Boolean? = null,
    val oilPendingC: Int? = null,
    val oilPendingCSet: Boolean = false,
    val oilPendingCount: Int? = null
)

object VehicleSignalReducer {
    private const val INTERIOR_LIGHT_OFF_HOLD_MS = 15_000L
    private const val STOP_LIGHTS_DEBOUNCE_MS = 250L
    private const val BRAKE_FAST_FALLBACK_MS = 2_000L
    private const val WINDOW_OPEN_MIN_POSITION = 0x50
    private const val OIL_GLITCH_MAX_DELTA = 2

    fun reduceDecoded(
        state: VehicleState,
        reading: RawCanC207Decoder.Reading,
        canId: Int,
        bus: Int,
        nowMs: Long,
        windowSmartLogic: Boolean
    ): VehicleReducerResult {
        return reduce(state, reading, canId, bus, nowMs, ReducerContext(windowSmartLogic = windowSmartLogic))
    }

    fun reduce(
        state: VehicleState,
        reading: RawCanC207Decoder.Reading,
        canId: Int,
        bus: Int,
        nowMs: Long,
        ctx: ReducerContext
    ): VehicleReducerResult {
        val tag = "c207_can${bus}_0x${canId.toString(16).padStart(4, '0')}"
        val effects = mutableListOf<VehicleReducerEffect>()
        var ctxUpdate = ReducerContextUpdate()
        var s = state

        fun <T> applyIfNotValid(old: VehicleSignal<T>, value: T?, verified: Boolean = false, sampled: Boolean = false): VehicleSignal<T> {
            if (value == null) return old
            if (!SourcePriorityPolicy.shouldApplyIncoming(old, tag, verified)) return old
            val quality = if (verified) SignalQuality.VALID else SignalQuality.PROVISIONAL
            if (old.value == value && old.source == tag && old.quality == quality && !sampled) return old
            return VehicleSignal(value, quality, tag, nowMs, RawCanC207Decoder.DECODER_VERSION)
        }

        /** Signals reported by several CAN1 frames: any listed source may refresh the value. */
        fun <T> applyMultiSource(old: VehicleSignal<T>, value: T?, vararg sourceSuffixes: String): VehicleSignal<T> {
            if (value == null) return old
            if (!SourcePriorityPolicy.canRefreshMultiSource(old, tag, sourceSuffixes.toSet())) return old
            if (old.value == value && old.source == tag && old.quality == SignalQuality.VALID) return old
            return VehicleSignal(value, SignalQuality.VALID, tag, nowMs, RawCanC207Decoder.DECODER_VERSION)
        }

        fun mergeDoor(sources: Map<String, Boolean>, source: String, open: Boolean): Pair<VehicleSignal<Boolean>, Map<String, Boolean>> {
            val next = sources.toMutableMap()
            next[source] = open
            val openSource = next.entries.firstOrNull { it.value }?.key
            return VehicleSignal.valid(openSource != null, openSource ?: "merged_doors", nowMs, "live_c207") to next
        }

        fun resolveWindowOpen(position: Int?, legacyOpen: Boolean, frameValid: Boolean): Boolean? =
            if (!frameValid) null else if (ctx.windowSmartLogic) position != null && position >= WINDOW_OPEN_MIN_POSITION else legacyOpen

        fun applyCentralLock(command: RawCanC207Decoder.CentralLockCommand) {
            val next = if (command == RawCanC207Decoder.CentralLockCommand.LOCK) {
                CentralLockState.LOCKED
            } else {
                CentralLockState.UNLOCKED
            }
            val label = if (command == RawCanC207Decoder.CentralLockCommand.LOCK) "заперт" else "отперт"
            effects += VehicleReducerEffect.LockPulse(command, tag, canId, nowMs)
            s = s.copy(
                centralLock = VehicleSignal.valid(next, tag, nowMs, RawCanC207Decoder.DECODER_VERSION),
                lastLockEvent = VehicleSignal.valid(label, tag, nowMs, RawCanC207Decoder.DECODER_VERSION)
            )
        }

        s = when (reading) {
            is RawCanC207Decoder.Reading.Ignition -> {
                if (reading.brakePedalPressed != null) {
                    ctxUpdate = ctxUpdate.copy(brakeFastObservedAtMs = nowMs)
                }
                s.copy(
                    ignitionState = applyIfNotValid(s.ignitionState, reading.state.name),
                    brakePedalCan1 = applyMultiSource(
                        s.brakePedalCan1, reading.brakePedalPressed,
                        "_0x0001", "_0x0388", "_0x041f"
                    )
                )
            }
            is RawCanC207Decoder.Reading.DoorSummary -> {
                reading.lockCommand?.let { applyCentralLock(it) }
                s = s.copy(doorAnyOpen = applyIfNotValid(s.doorAnyOpen, reading.anyOpen, verified = true))
                val open = resolveWindowOpen(
                    reading.driverFrontWindowPosition,
                    reading.driverFrontWindowLegacyOpen,
                    reading.driverFrontWindowFrameValid
                )
                if (open != null) s.copy(windowDriverFront = applyIfNotValid(s.windowDriverFront, open, verified = true)) else s
            }
            is RawCanC207Decoder.Reading.CentralLockPulse -> {
                applyCentralLock(reading.command)
                s
            }
            is RawCanC207Decoder.Reading.LockFrameUnknown -> {
                effects += VehicleReducerEffect.LogUnknownLock(reading.payloadHex)
                s.copy(
                    lastLockEvent = VehicleSignal.valid(
                        "неизвестный вариант",
                        tag,
                        nowMs,
                        RawCanC207Decoder.DECODER_VERSION
                    )
                )
            }
            is RawCanC207Decoder.Reading.Steering -> s.copy(
                steeringAngleDeg = applyIfNotValid(s.steeringAngleDeg, reading.angleDeg)
            )
            is RawCanC207Decoder.Reading.HighBeamAndPark -> s.copy(
                highBeam = if (s.highBeam.source.endsWith("_0x0045")) VehicleSignal.valid(reading.highBeam, tag, nowMs, RawCanC207Decoder.DECODER_VERSION)
                    else applyIfNotValid(s.highBeam, reading.highBeam, verified = true),
                parkGear = applyIfNotValid(s.parkGear, reading.parkEngaged)
            )
            is RawCanC207Decoder.Reading.DoorFlags -> {
                val (driver, driverMap) = mergeDoor(ctx.doorDriverSources, "0x002f", reading.driverOpen)
                val (passenger, passengerMap) = mergeDoor(ctx.doorPassengerSources, "0x002f", reading.passengerOpen)
                ctxUpdate = ctxUpdate.copy(doorDriverSources = driverMap, doorPassengerSources = passengerMap)
                s.copy(doorDriver = driver, doorPassenger = passenger)
            }
            is RawCanC207Decoder.Reading.BodyStatus -> s.copy(
                hood = reading.hoodOpen?.let { applyIfNotValid(s.hood, it, verified = true) } ?: s.hood,
                rearDefrost = applyIfNotValid(s.rearDefrost, reading.rearDefrost, verified = true),
                brakeActive = applyMultiSource(s.brakeActive, reading.brakeLightsOn, "_0x0007", "_0x010c")
            )
            is RawCanC207Decoder.Reading.SeatComfort -> s.copy(
                driverSeatHeat = applyIfNotValid(s.driverSeatHeat, reading.driverHeat, verified = true),
                driverSeatVent = applyIfNotValid(s.driverSeatVent, reading.driverVent, verified = true),
                passengerSeatHeat = applyIfNotValid(s.passengerSeatHeat, reading.passengerHeat, verified = true),
                passengerSeatVent = applyIfNotValid(s.passengerSeatVent, reading.passengerVent, verified = true)
            )
            is RawCanC207Decoder.Reading.ClimateAirflow -> s.copy(
                climateDirCode = applyIfNotValid(s.climateDirCode, reading.driverDirCode, verified = true),
                climatePassengerDirCode = applyIfNotValid(s.climatePassengerDirCode, reading.passengerDirCode, verified = true),
                frontDefrost = applyMultiSource(s.frontDefrost, reading.maxDefrost, "_0x00bb", "_0x020b"),
                climateAutoCan1 = applyMultiSource(s.climateAutoCan1, reading.autoOn, "_0x00bb", "_0x020b"),
                climateFanAutoCan1 = applyIfNotValid(s.climateFanAutoCan1, reading.fanAuto, verified = true),
                climateFanLevelCan1 = applyIfNotValid(s.climateFanLevelCan1, reading.fanLevel, verified = true)
            )
            is RawCanC207Decoder.Reading.ClimateZone -> s.copy(
                climateZoneSplit = applyIfNotValid(s.climateZoneSplit, reading.zoneSplit, verified = true)
            )
            is RawCanC207Decoder.Reading.DriveDynamics -> {
                ctxUpdate = ctxUpdate.copy(brakeFastObservedAtMs = nowMs)
                s = s.copy(
                    economyMode = applyIfNotValid(s.economyMode, reading.economyMode, verified = true),
                    holdActive = applyIfNotValid(s.holdActive, reading.holdActive, verified = true),
                    ecoStartStop = applyIfNotValid(s.ecoStartStop, reading.ecoStartStop, verified = true),
                    brakePedalCan1 = applyMultiSource(
                        s.brakePedalCan1, reading.brakePedal,
                        "_0x0001", "_0x0388", "_0x041f"
                    )
                )
                val modeUpdate = driveModeOnModeBit(s.driveMode.value ?: DriveMode.E, reading.economyMode)
                if (modeUpdate != null) {
                    s = s.copy(driveMode = VehicleSignal.valid(modeUpdate, tag, nowMs, RawCanC207Decoder.DECODER_VERSION))
                }
                s
            }
            is RawCanC207Decoder.Reading.ModeButton -> {
                val rising = reading.pressed && !ctx.modeButtonPressed
                ctxUpdate = ctxUpdate.copy(modeButtonPressed = reading.pressed)
                if (rising) {
                    val next = driveModeOnButtonPulse(s.driveMode.value ?: DriveMode.E)
                    if (next != null) {
                        s = s.copy(driveMode = VehicleSignal.valid(next, tag, nowMs, RawCanC207Decoder.DECODER_VERSION))
                    }
                }
                s
            }
            is RawCanC207Decoder.Reading.WindowPosition -> {
                val open = resolveWindowOpen(reading.position, reading.legacyOpen, reading.frameValid)
                if (open == null) s
                else when (canId) {
                    0x0004 -> s.copy(windowPassengerFront = applyIfNotValid(s.windowPassengerFront, open, verified = true))
                    0x010d -> s.copy(windowDriverRear = applyIfNotValid(s.windowDriverRear, open, verified = true))
                    0x010e -> s.copy(windowPassengerRear = applyIfNotValid(s.windowPassengerRear, open, verified = true))
                    else -> s
                }
            }
            is RawCanC207Decoder.Reading.MirrorsFolded -> s.copy(
                mirrorsFolded = applyIfNotValid(s.mirrorsFolded, reading.folded, verified = true)
            )
            is RawCanC207Decoder.Reading.InteriorLight -> {
                val doorOpen = listOf(s.doorDriver, s.doorPassenger, s.doorAnyOpen)
                    .any { it.isUsable() && it.value == true }
                val evidence = doorOpen || reading.level >= 0x08
                val evidenceAt = if (evidence) nowMs else ctx.interiorLightEvidenceAtMs
                if (evidenceAt != ctx.interiorLightEvidenceAtMs) {
                    ctxUpdate = ctxUpdate.copy(interiorLightEvidenceAtMs = evidenceAt)
                }
                val on = evidence || (evidenceAt != Long.MIN_VALUE && nowMs - evidenceAt <= INTERIOR_LIGHT_OFF_HOLD_MS)
                s.copy(
                    interiorLightOn = VehicleSignal.valid(on, tag, nowMs, RawCanC207Decoder.DECODER_VERSION),
                    interiorLightLevel = VehicleSignal.valid(reading.level, tag, nowMs, RawCanC207Decoder.DECODER_VERSION)
                )
            }
            is RawCanC207Decoder.Reading.CoolantTemp -> {
                reading.tempC?.let { coolant ->
                    // 0x231 is secondary (Xentry correlation showed 0x355.b0 closer to cluster).
                    s = s.copy(
                        coolantSecondaryC = VehicleSignal.provisional(
                            coolant, tag, nowMs, RawCanC207Decoder.DECODER_VERSION
                        )
                    )
                    if (!s.coolantTempC.isUsable()) {
                        s = s.copy(
                            coolantTempC = VehicleSignal.provisional(
                                coolant, tag, nowMs, RawCanC207Decoder.DECODER_VERSION
                            )
                        )
                    }
                }
                s
            }
            is RawCanC207Decoder.Reading.EngineTemperatures -> {
                reading.oilTempC?.let { oil ->
                    val (newSignal, newPending, newCount) = acceptOilTemp(s.oilTempC, oil, nowMs, tag, ctx.oilPendingC, ctx.oilPendingCount)
                    if (newSignal != null) s = s.copy(oilTempC = newSignal)
                    ctxUpdate = ctxUpdate.copy(oilPendingC = newPending, oilPendingCSet = true, oilPendingCount = newCount)
                }
                reading.temp355B1C?.let { temp355B1 ->
                    // 0x355.b1 is a temperature candidate only (diagnostics). Never map to gearbox gear/HUD.
                    s = s.copy(
                        temp355B1C = VehicleSignal.provisional(
                            temp355B1, tag, nowMs, RawCanC207Decoder.DECODER_VERSION
                        )
                    )
                }
                reading.coolantSecondaryC?.let { primaryFrom355 ->
                    // 0x355.b0 is primary coolant (matches Xentry/cluster better than 0x231.b1).
                    s = s.copy(
                        coolantTempC = VehicleSignal.valid(
                            primaryFrom355, tag, nowMs, RawCanC207Decoder.DECODER_VERSION
                        )
                    )
                }
                s
            }
            is RawCanC207Decoder.Reading.ParkingLights -> s.copy(
                parkingLightLeft = applyIfNotValid(s.parkingLightLeft, reading.leftOnly, verified = true),
                parkingLightRight = applyIfNotValid(s.parkingLightRight, reading.rightOnly, verified = true)
            )
            is RawCanC207Decoder.Reading.ParkingSensors -> {
                val off = reading.pdcOff
                fun level(old: VehicleSignal<Int>, value: Int?): VehicleSignal<Int> =
                    if (off || value == null) VehicleSignal.unavailable("c207_0x02ee_pdc")
                    else applyIfNotValid(old, value, verified = true)
                s.copy(
                    pdcOff = applyIfNotValid(s.pdcOff, off, verified = true),
                    pdcFrontLeft = level(s.pdcFrontLeft, reading.frontLeft),
                    pdcFrontRight = level(s.pdcFrontRight, reading.frontRight),
                    pdcRearLeft = level(s.pdcRearLeft, reading.rearLeft),
                    pdcRearRight = level(s.pdcRearRight, reading.rearRight)
                )
            }
            is RawCanC207Decoder.Reading.Sunroof -> s.copy(
                sunroofState = applyIfNotValid(s.sunroofState, reading.state, verified = true)
            )
            is RawCanC207Decoder.Reading.DriverControls -> s.copy(
                leftTurn = applyIfNotValid(s.leftTurn, reading.leftBlinker),
                rightTurn = applyIfNotValid(s.rightTurn, reading.rightBlinker),
                limActive = applyIfNotValid(s.limActive, reading.limActive, verified = true),
                wiperStage = applyIfNotValid(s.wiperStage, reading.wiperStage, verified = true),
                highBeam = if (s.highBeam.source.endsWith("_0x0006")) s.highBeam
                    else applyIfNotValid(s.highBeam, reading.highBeamToggle || reading.highBeamMomentary)
            )
            is RawCanC207Decoder.Reading.Lights -> s.copy(
                lowBeam = applyIfNotValid(s.lowBeam, reading.mainLightsOn, verified = true),
                lights = applyIfNotValid(s.lights, reading.backlightOn),
                frontFog = applyIfNotValid(s.frontFog, reading.frontFogOn),
                rearFog = applyIfNotValid(s.rearFog, reading.rearFogOn),
                autoHighBeam = applyIfNotValid(s.autoHighBeam, reading.autoHighBeam, verified = true)
            )
            is RawCanC207Decoder.Reading.Engine -> s.copy(
                rpm = applyIfNotValid(s.rpm, reading.rpm, sampled = true),
                coolantTempC = applyIfNotValid(s.coolantTempC, reading.coolantTempC),
                gasPedalPercent = applyIfNotValid(s.gasPedalPercent, round(reading.gasPedalRaw * 100f / 255f).toInt().coerceIn(0, 100))
            )
            is RawCanC207Decoder.Reading.OutsideTemp -> s.copy(
                outsideTempC = applyIfNotValid(s.outsideTempC, reading.tempC),
                odometerKm = applyIfNotValid(s.odometerKm, reading.odometerKm?.takeIf { candidate ->
                    val old = s.odometerKm
                    val previous = old.value
                    val maxDelta = 0.25f + ((nowMs - old.observedAtElapsedMs).coerceAtLeast(0L) / 1000f) * 300f / 3600f
                    previous == null || candidate >= previous && candidate - previous <= maxDelta
                }, verified = true)
            )
            is RawCanC207Decoder.Reading.WheelSpeeds -> {
                // speed resolution is owned by repository; reducer only notes the value via state not changed here.
                s
            }
            is RawCanC207Decoder.Reading.Fuel -> s.copy(
                fuelPercent = applyIfNotValid(s.fuelPercent, reading.percent, verified = true),
                fuelLiters = applyIfNotValid(s.fuelLiters, reading.liters, verified = true),
                rawFuel = applyIfNotValid(s.rawFuel, reading.liters?.let { "$it L (0x10c confirmed)" } ?: "${reading.percent}% (provisional)"),
                gearFromCan1 = applyIfNotValid(s.gearFromCan1, reading.gear, verified = false),
                brakeActive = applyMultiSource(s.brakeActive, reading.brakePressed, "_0x0007", "_0x010c")
            )
            is RawCanC207Decoder.Reading.Seatbelts -> s.copy(
                seatbeltAlert = applyIfNotValid(s.seatbeltAlert, reading.driverAlert),
                passengerSeatbeltAlert = applyIfNotValid(s.passengerSeatbeltAlert, reading.passengerAlert, verified = true)
            )
            is RawCanC207Decoder.Reading.BatteryVoltage -> s.copy(
                batteryVoltage = applyIfNotValid(s.batteryVoltage, reading.volts, verified = true)
            )
            is RawCanC207Decoder.Reading.BrakePedalCan1 -> {
                // 0x041f is slow (~0.55 Hz) and stale during HOLD; only use it as a
                // fallback when neither 0x0001 nor 0x0388 has been seen recently.
                if (ctx.brakeFastObservedAtMs == Long.MIN_VALUE ||
                    nowMs - ctx.brakeFastObservedAtMs > BRAKE_FAST_FALLBACK_MS
                ) {
                    s = s.copy(
                        brakePedalCan1 = applyMultiSource(
                            s.brakePedalCan1, reading.pressed,
                            "_0x0001", "_0x0388", "_0x041f"
                        )
                    )
                }
                s
            }
            is RawCanC207Decoder.Reading.ClimateTempSetpoints -> s.copy(
                climateTempDriverC = applyIfNotValid(s.climateTempDriverC, reading.driverTempC, verified = true),
                climateTempPassengerC = applyIfNotValid(s.climateTempPassengerC, reading.passengerTempC, verified = true),
                frontDefrost = applyMultiSource(s.frontDefrost, reading.maxDefrost, "_0x00bb", "_0x020b"),
                climateAutoCan1 = applyMultiSource(s.climateAutoCan1, reading.autoOn, "_0x00bb", "_0x020b")
            )
            is RawCanC207Decoder.Reading.VinFragment -> {
                val obs = ctx.vinObservation
                if (obs != null) {
                    s.copy(
                        vinMasked = VehicleSignal.valid(obs.masked, tag, nowMs, RawCanC207Decoder.DECODER_VERSION),
                        vinMatchesHistory = VehicleSignal.valid(obs.matchesHistory, tag, nowMs, RawCanC207Decoder.DECODER_VERSION)
                    )
                } else s
            }
        }

        // Post-rule: brake-lights-only debounce (pure computation).
        val (brakeLightsOnly, nextCandidateSince, nextDebouncedOn) = computeBrakeLightsOnly(
            s = s,
            now = nowMs,
            candidateSinceMs = ctx.stopLightsCandidateSinceMs,
            debouncedOn = ctx.stopLightsDebouncedOn
        )
        if (brakeLightsOnly != null) s = s.copy(brakeLightsOnly = brakeLightsOnly)
        if (nextCandidateSince != ctx.stopLightsCandidateSinceMs) {
            ctxUpdate = ctxUpdate.copy(stopLightsCandidateSinceMs = nextCandidateSince, stopLightsCandidateSinceMsSet = true)
        }
        if (nextDebouncedOn != ctx.stopLightsDebouncedOn) {
            ctxUpdate = ctxUpdate.copy(stopLightsDebouncedOn = nextDebouncedOn)
        }

        return VehicleReducerResult(s, effects, ctxUpdate)
    }

    private fun driveModeOnModeBit(current: DriveMode, eBit: Boolean): DriveMode? {
        if (!eBit) return null
        return if (current != DriveMode.E) DriveMode.E else null
    }

    private fun driveModeOnButtonPulse(current: DriveMode): DriveMode? {
        val next = when (current) {
            DriveMode.E -> DriveMode.S
            DriveMode.S -> DriveMode.A
            DriveMode.A -> DriveMode.M
            DriveMode.M -> DriveMode.E
            DriveMode.UNKNOWN -> DriveMode.UNKNOWN
        }
        return if (next != current) next else null
    }

    private fun acceptOilTemp(
        old: VehicleSignal<Int>,
        raw: Int,
        now: Long,
        tag: String,
        oilPendingC: Int?,
        oilPendingCount: Int
    ): Triple<VehicleSignal<Int>?, Int?, Int> {
        val current = old.value.takeIf { old.isUsable() }
        if (current == null || abs(raw - current) <= OIL_GLITCH_MAX_DELTA) {
            val next = if (current != raw || old.source != tag) {
                VehicleSignal.provisional(raw, tag, now, RawCanC207Decoder.DECODER_VERSION)
            } else null
            return Triple(next, null, 0)
        } else {
            val (pending, count) = if (oilPendingC == raw) raw to (oilPendingCount + 1) else raw to 1
            return if (count >= 2) {
                Triple(VehicleSignal.provisional(raw, tag, now, RawCanC207Decoder.DECODER_VERSION), null, 0)
            } else {
                Triple(null, pending, count)
            }
        }
    }

    private fun computeBrakeLightsOnly(
        s: VehicleState,
        now: Long,
        candidateSinceMs: Long?,
        debouncedOn: Boolean
    ): Triple<VehicleSignal<Boolean>?, Long?, Boolean> {
        val condition = s.brakeActive.isUsable() && s.brakeActive.value == true &&
            s.brakePedalCan1.value != true && s.holdActive.value != true
        return if (!condition) {
            val newSignal = if (debouncedOn || s.brakeLightsOnly.quality == SignalQuality.UNAVAILABLE) {
                VehicleSignal.valid(false, "c207_stop_lights_only", now, RawCanC207Decoder.DECODER_VERSION)
            } else null
            Triple(newSignal, null, false)
        } else {
            val since = candidateSinceMs ?: now
            val on = now - since >= STOP_LIGHTS_DEBOUNCE_MS
            val newSignal = if (on != debouncedOn) {
                VehicleSignal.valid(on, "c207_stop_lights_only", now, RawCanC207Decoder.DECODER_VERSION)
            } else null
            Triple(newSignal, since, on)
        }
    }
}
