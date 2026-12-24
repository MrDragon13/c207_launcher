package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.journal.OwnerHistorySeed
import com.c207.drive.settings.SpeedSource

sealed interface CanReading {
    data class Dashboard(val speedKmh: Int?, val rpm: Int?, val outsideTempC: Float?,
        val rangeKm: Int? = null, val rawFuel: String? = null, val rawConsumption: String? = null,
        val rangeProvided: Boolean = rangeKm != null, val source: String = "zxw_8902_dashboard") : CanReading
    data class Gear(val code: Int) : CanReading
    data class Controls(val gear: Int? = null, val smallLight: Boolean? = null,
        val lowBeam: Boolean? = null, val highBeam: Boolean? = null, val autoHighBeam: Boolean? = null,
        val belt: Boolean? = null, val park: Boolean? = null,
        val leftTurn: Boolean? = null, val rightTurn: Boolean? = null,
        val verifiedSubtype16: Boolean = false) : CanReading
    data class Speed(val kmh: Int) : CanReading
    data class Rpm(val rpm: Int) : CanReading
    data class Seatbelt(val alerted: Boolean) : CanReading
    data class Raw(val bytes: ByteArray) : CanReading
}

class VehicleStateRepository(
    private var speedSource: SpeedSource = SpeedSource.AUTO_CAN_GPS,
    private val lockLatch: CentralLockLatch = CentralLockLatch(),
    private val bootCount: Int = -1,
    private val clockMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }
) {
    companion object {
        const val SPEED_TTL_MS = 2500L
        const val RPM_TTL_MS = 2500L
        const val TELEMETRY_TTL_MS = 15000L
        const val CAMERA_TTL_MS = 30000L
        // Observed subtype-25 intervals can reach 6 seconds.
        const val DASHBOARD_FRESH_MS = 10000L
        const val DISPLAY_DIM_MS = 120000L
        // Observed 0x045 frequency is ~9 Hz; keep a conservative 3 s freshness window.
        const val TURN_SIGNAL_SOURCE_FRESH_MS = 3000L
        // Dashboard coolant display is damped; smooth raw 0x0231.b1 with a 15 s EMA.
        const val COOLANT_EMA_TAU_MS = 15_000.0
        const val OIL_GLITCH_MAX_DELTA = 2
        // Welcome/door light can decay below the >=8 "bright" threshold slowly; keep
        // the last evidenced-on state briefly so door pulses/decay do not flicker.
        const val INTERIOR_LIGHT_OFF_HOLD_MS = 15_000L
        const val STOP_LIGHTS_DEBOUNCE_MS = 250L
        const val BRAKE_FAST_FALLBACK_MS = 2_000L
        const val WINDOW_OPEN_MIN_POSITION = 0x50
    }

    private var canSpeed: VehicleSignal<Int> = VehicleSignal.unavailable("zxw_can_speed")
    private var gpsSpeed: VehicleSignal<Int> = VehicleSignal.unavailable("gps")
    private var state: VehicleState = VehicleState()
    private val turnSignalFreshness = SourceFreshness(TURN_SIGNAL_SOURCE_FRESH_MS)
    private var windowSmartLogic = true
    // Multiplexed 0x0204 VIN assembler; only the masked identity leaves it.
    private val vinAccumulator = VinAccumulator(OwnerHistorySeed.VIN_SHA256)
    private var coolantEma: Double? = null
    private var coolantEmaAtMs: Long = 0L
    private var oilPendingC: Int? = null
    private var oilPendingCount = 0
    private var interiorLightEvidenceAtMs: Long = Long.MIN_VALUE
    private var brakeFastObservedAtMs: Long = Long.MIN_VALUE
    private var stopLightsCandidateSinceMs: Long? = null
    private var stopLightsDebouncedOn = false
    private var modeButtonPressed = false
    private val driveModeTracker = DriveModeTracker()
    private val doorDriverSources = mutableMapOf<String, Boolean>()
    private val doorPassengerSources = mutableMapOf<String, Boolean>()

    /** OR of every source's last door value: one CAN frame must never clear another source's open door. */
    private fun mergeDoor(
        sources: MutableMap<String, Boolean>,
        source: String,
        open: Boolean,
        now: Long
    ): VehicleSignal<Boolean> {
        sources[source] = open
        val openSource = sources.entries.firstOrNull { it.value }?.key
        return VehicleSignal.valid(openSource != null, openSource ?: "merged_doors", now, "live_c207")
    }

    init {
        val lock = lockLatch.onProcessStart(bootCount)
        state = state.copy(
            centralLock = VehicleSignal.valid(lock, "c207_lock_latch", 0L, RawCanC207Decoder.DECODER_VERSION)
        )
    }

    fun currentState(): VehicleState {
        refreshStaleness(clockMs())
        return state
    }

    private fun setDriveMode(
        next: com.c207.drive.core.model.DriveMode,
        source: String,
        now: Long,
        reason: String
    ) {
        val current = state.driveMode.value
        if (current == next && state.driveMode.isUsable()) return
        runCatching {
            android.util.Log.d("C207Mode", "mode=$next source=$source reason=$reason")
        }
        state = state.copy(
            driveMode = VehicleSignal.valid(next, source, now, RawCanC207Decoder.DECODER_VERSION)
        )
    }

    fun onCanReading(reading: CanReading): VehicleState = when (reading) {
        is CanReading.Dashboard -> {
            val now = clockMs()
            val raw = reading.source == "zxw_mcu_dashboard"
            if (raw) refreshStaleness(now)
            reading.speedKmh?.let { value ->
                canSpeed = VehicleSignal.valid(value, "zxw_8902_dashboard", now, "factory_25")
            }
            reading.rpm?.takeIf { !raw || state.rpm.source != "zxw_8902_dashboard" || !state.rpm.isUsable() }?.let { value ->
                state = state.copy(rpm = VehicleSignal.valid(value, reading.source, now, "factory_25"))
            }
            reading.outsideTempC?.takeIf { !raw || state.outsideTempC.source != "zxw_8902_dashboard" || !state.outsideTempC.isUsable() }?.let {
                state = state.copy(outsideTempC = VehicleSignal.valid(it, reading.source, now, "factory_25"))
            }
            if (reading.rangeProvided) {
                if (reading.rangeKm != null) {
                    state = state.copy(rangeKm = VehicleSignal.valid(reading.rangeKm, "zxw_8902_range", now, "factory_25"))
                } else if (state.rangeKm.source != "c207_trip_calc") {
                    state = state.copy(rangeKm = VehicleSignal.unavailable("zxw_8902_range"))
                }
            }
            reading.rawFuel?.let { state = state.copy(rawFuel = VehicleSignal.unverified(it, reading.source + "_fuel", now)) }
            reading.rawConsumption?.let { state = state.copy(rawConsumption = VehicleSignal.unverified(it, reading.source + "_consumption", now)) }
            recomputeSpeed()
        }
        is CanReading.Gear -> onGearLabel(FactoryDashboard.decodeGear(reading.code))
        is CanReading.Controls -> onControls(reading)
        is CanReading.Speed -> onCanSpeed(reading.kmh)
        is CanReading.Rpm -> onCanRpm(reading.rpm)
        is CanReading.Seatbelt -> onSeatbelt(reading.alerted)
        is CanReading.Raw -> onRawCanBytes(reading.bytes)
    }

    private fun onControls(reading: CanReading.Controls): VehicleState {
        val now = clockMs()
        fun flag(value: Boolean?, old: VehicleSignal<Boolean>): VehicleSignal<Boolean> =
            value?.let { VehicleSignal.valid(it, "zxw_0x10_status", now, "factory_16") } ?: old
        // On C207, 0x10's smallLight/lowBeam/highBeam bits do not track the real
        // headlight switch (lowBeam stays 0; smallLight stays 1). Keep them
        // diagnostic-only so live CAN1 0x069/0x006 can drive headlight state.
        fun lightFlag(value: Boolean?, old: VehicleSignal<Boolean>): VehicleSignal<Boolean> =
            if (value == null || old.quality == SignalQuality.PROVISIONAL || old.quality == SignalQuality.VALID) old
            else VehicleSignal.unverified(value, "zxw_0x10_status", now)
        val light = lightFlag(reading.smallLight, state.lights)
        state = state.copy(lights = light,
            lowBeam = lightFlag(reading.lowBeam, state.lowBeam), highBeam = lightFlag(reading.highBeam, state.highBeam),
            autoHighBeam = flag(reading.autoHighBeam, state.autoHighBeam),
            leftTurn = flag(reading.leftTurn, state.leftTurn), rightTurn = flag(reading.rightTurn, state.rightTurn))
        reading.gear?.let { onGearLabel(FactoryDashboard.decodeGear(it)) }
        // The live subtype-16 test confirmed true = buckled, true = brake engaged.
        // Other unverified sources must not overwrite those validated readings.
        reading.belt?.let { buckled ->
            if (reading.verifiedSubtype16) state = state.copy(seatbeltAlert = VehicleSignal.valid(!buckled, "zxw_8902_belt", now, "live_c207"))
            else if (!state.seatbeltAlert.isUsable() || state.seatbeltAlert.source == "trip_cache") onSeatbelt(!buckled)
        }
        reading.park?.let { engaged ->
            if (reading.verifiedSubtype16) state = state.copy(parkGear = VehicleSignal.valid(engaged, "zxw_8902_park", now, "live_c207"))
            else if (!state.parkGear.isUsable() || state.parkGear.source == "trip_cache") onParkBrake(engaged)
        }
        return state
    }

    private fun ttlFor(signal: VehicleSignal<*>, baseTtl: Long): Long =
        if (signal.source == "zxw_8902_dashboard" || signal.source == "zxw_mcu_dashboard") maxOf(baseTtl, DASHBOARD_FRESH_MS) else baseTtl

    /** New ACC session: do not carry a previous journey's measurements into it. */
    fun resetVehicleReadings() {
        canSpeed = VehicleSignal.unavailable("zxw_can_speed")
        gpsSpeed = VehicleSignal.unavailable("gps")
        turnSignalFreshness.reset()
        coolantEma = null
        coolantEmaAtMs = 0L
        oilPendingC = null
        oilPendingCount = 0
        interiorLightEvidenceAtMs = Long.MIN_VALUE
        brakeFastObservedAtMs = Long.MIN_VALUE
        stopLightsCandidateSinceMs = null
        stopLightsDebouncedOn = false
        modeButtonPressed = false
        driveModeTracker.reset()
        doorDriverSources.clear()
        doorPassengerSources.clear()
        lockLatch.onAccSessionReset(bootCount)
        state = VehicleState(weatherTempC = state.weatherTempC, weatherLabel = state.weatherLabel)
    }

    fun noteDriverControlsObserved(nowMs: Long) {
        turnSignalFreshness.mark(nowMs)
    }

    fun isTurnSignalSourceFresh(nowMs: Long): Boolean = turnSignalFreshness.isFresh(nowMs)

    // Only GPS speed (not a CAN signal) still expires; CAN values are held as
    // last known: no update simply means the value did not change.
    fun nextExpiryElapsedMs(): Long? = listOfNotNull(
        expiry(gpsSpeed, SPEED_TTL_MS),
        visualExpiry(gpsSpeed)
    ).minOrNull()

    private fun expiry(signal: VehicleSignal<*>, ttlMs: Long): Long? =
        if (signal.isUsable()) signal.observedAtElapsedMs + ttlMs + 1 else null

    private fun visualExpiry(signal: VehicleSignal<*>): Long? =
        if (signal.quality == SignalQuality.STALE) (signal.observedAtElapsedMs + DISPLAY_DIM_MS + 1).takeIf { it > clockMs() } else null

    fun updateSpeedSource(source: SpeedSource): VehicleState {
        speedSource = source
        return recomputeSpeed()
    }

    fun updateWindowSmartLogic(enabled: Boolean) {
        windowSmartLogic = enabled
    }

    private fun resolveWindowOpen(position: Int?, legacyOpen: Boolean, frameValid: Boolean): Boolean? =
        if (!frameValid) null else if (windowSmartLogic) position != null && position >= WINDOW_OPEN_MIN_POSITION else legacyOpen

    fun onCanSpeed(rawSpeed: Int): VehicleState {
        val valid = BroadcastSanitizer.sanitizeSpeed(rawSpeed) ?: return currentState()
        val now = clockMs()
        canSpeed = VehicleSignal.valid(valid, "zxw_can_speed", now, "zxw_v1")
        return recomputeSpeed()
    }

    fun onGpsSpeed(speedKmh: Int?): VehicleState {
        val now = clockMs()
        gpsSpeed = if (speedKmh != null && speedKmh >= 0) {
            VehicleSignal.valid(speedKmh, "gps", now)
        } else if (gpsSpeed.quality == SignalQuality.VALID || gpsSpeed.quality == SignalQuality.STALE) {
            // City GPS dropout: preserve last reading as STALE instead of blanking/resetting to 0.
            gpsSpeed.copy(quality = SignalQuality.STALE)
        } else {
            VehicleSignal.unavailable("gps")
        }
        return currentState()
    }

    fun onCanRpm(rawRpm: Int): VehicleState {
        val valid = BroadcastSanitizer.sanitizeRpm(rawRpm) ?: return currentState()
        val now = clockMs()
        state = state.copy(
            rpm = VehicleSignal.valid(valid, "zxw_can_rpm", now, "zxw_v1")
        )
        return state
    }

    fun onSeatbelt(alert: Boolean): VehicleState {
        val now = clockMs()
        // Legacy standalone broadcasts still have unverified polarity.
        if (state.seatbeltAlert.isUsable()) return state
        state = state.copy(
            seatbeltAlert = VehicleSignal.unverified(alert, "zxw_can_seatbelt", now)
        )
        return state
    }

    fun onRawCanBytes(bytes: ByteArray?): VehicleState {
        val safe = BroadcastSanitizer.sanitizeCanBytes(bytes) ?: return currentState()
        val now = clockMs()
        val hex = safe.joinToString(" ") { "%02X".format(it) }
        state = state.copy(
            rawCanHex = VehicleSignal.unverified(hex, "zxw_mcu_can", now)
        )
        FactoryMcuFrame.openings(safe)?.let { openings ->
            state = state.copy(
                doorDriver = mergeDoor(doorDriverSources, "mcu_12", openings.driver, now),
                doorPassenger = mergeDoor(doorPassengerSources, "mcu_12", openings.passenger, now),
                hood = if (state.hood.isUsable() && state.hood.source.endsWith("_0x0007")) state.hood
                    else VehicleSignal.provisional(openings.hood, "zxw_mcu_door_12", now, "factory_openings"),
                trunk = VehicleSignal.provisional(openings.trunk, "zxw_mcu_door_12", now, "factory_openings")
            )
        }
        FactoryMcuFrame.controls(safe)?.let(::onControls)
        FactoryMcuFrame.dashboard(safe)?.let(::onCanReading)
        FactoryClimate.decode(safe)?.let(::onClimate)
        return state
    }

    /**
     * Applies raw CAN observations, with validated mappings promoted to VALID.
     * Verified OEM signals (`SignalQuality.VALID`) always keep higher priority
     * and are never overwritten by provisional raw CAN candidates.
     */
    fun onRawCanFrame(canId: Int, data: ByteArray?, bus: Int = 1): VehicleState {
        val reading = RawCanC207Decoder.decode(canId, data) ?: return currentState()
        return onDecodedCanFrame(canId, reading, bus)
    }

    fun onDecodedCanFrame(canId: Int, reading: RawCanC207Decoder.Reading, bus: Int = 1): VehicleState {
        val now = clockMs()
        val tag = "c207_can${bus}_0x${canId.toString(16).padStart(4, '0')}"
        fun <T> applyIfNotValid(old: VehicleSignal<T>, value: T?, verified: Boolean = false): VehicleSignal<T> {
            if (value == null || (old.quality == SignalQuality.VALID && old.source != tag)) return old
            val quality = if (verified) SignalQuality.VALID else SignalQuality.PROVISIONAL
            if (old.value == value && old.source == tag && old.quality == quality) return old
            return VehicleSignal(value, quality, tag, now, RawCanC207Decoder.DECODER_VERSION)
        }
        /** Signals reported by several CAN1 frames (brake pedal, climate AUTO): any listed source may refresh the value. */
        fun <T> applyMultiSource(old: VehicleSignal<T>, value: T?, vararg sourceSuffixes: String): VehicleSignal<T> {
            if (value == null) return old
            if (old.quality == SignalQuality.VALID && sourceSuffixes.none { old.source.endsWith(it) }) return old
            if (old.value == value && old.source == tag && old.quality == SignalQuality.VALID) return old
            return VehicleSignal(value, SignalQuality.VALID, tag, now, RawCanC207Decoder.DECODER_VERSION)
        }

        state = when (reading) {
            is RawCanC207Decoder.Reading.Ignition -> {
                if (reading.brakePedalPressed != null) brakeFastObservedAtMs = now
                state.copy(
                    ignitionState = applyIfNotValid(state.ignitionState, reading.state.name),
                    brakePedalCan1 = applyMultiSource(
                        state.brakePedalCan1, reading.brakePedalPressed,
                        "_0x0001", "_0x0388", "_0x041f"
                    )
                )
            }
            is RawCanC207Decoder.Reading.DoorSummary -> {
                reading.lockCommand?.let { applyCentralLock(it, tag, canId, now) }
                state = state.copy(
                    doorAnyOpen = applyIfNotValid(state.doorAnyOpen, reading.anyOpen, verified = true)
                )
                val open = resolveWindowOpen(
                    reading.driverFrontWindowPosition,
                    reading.driverFrontWindowLegacyOpen,
                    reading.driverFrontWindowFrameValid
                )
                if (open != null) {
                    state.copy(windowDriverFront = applyIfNotValid(state.windowDriverFront, open, verified = true))
                } else {
                    state
                }
            }
            is RawCanC207Decoder.Reading.CentralLockPulse -> {
                applyCentralLock(reading.command, tag, canId, now)
                state
            }
            is RawCanC207Decoder.Reading.LockFrameUnknown -> {
                runCatching {
                    android.util.Log.d("C207Lock", "unknown frame=${reading.payloadHex}")
                }
                state.copy(
                    lastLockEvent = VehicleSignal.valid(
                        "\u043D\u0435\u0438\u0437\u0432\u0435\u0441\u0442\u043D\u044B\u0439 \u0432\u0430\u0440\u0438\u0430\u043D\u0442",
                        tag,
                        now,
                        RawCanC207Decoder.DECODER_VERSION
                    )
                )
            }
            is RawCanC207Decoder.Reading.Steering -> state.copy(
                steeringAngleDeg = applyIfNotValid(state.steeringAngleDeg, reading.angleDeg)
            )
            is RawCanC207Decoder.Reading.HighBeamAndPark -> state.copy(
                highBeam = if (state.highBeam.source.endsWith("_0x0045")) VehicleSignal.valid(reading.highBeam, tag, now, RawCanC207Decoder.DECODER_VERSION)
                    else applyIfNotValid(state.highBeam, reading.highBeam, verified = true),
                parkGear = applyIfNotValid(state.parkGear, reading.parkEngaged)
            )
            is RawCanC207Decoder.Reading.DoorFlags -> state.copy(
                doorDriver = mergeDoor(doorDriverSources, "0x002f", reading.driverOpen, now),
                doorPassenger = mergeDoor(doorPassengerSources, "0x002f", reading.passengerOpen, now)
            )
            is RawCanC207Decoder.Reading.BodyStatus -> state.copy(
                hood = reading.hoodOpen?.let { applyIfNotValid(state.hood, it, verified = true) } ?: state.hood,
                rearDefrost = applyIfNotValid(state.rearDefrost, reading.rearDefrost, verified = true),
                brakeActive = applyMultiSource(state.brakeActive, reading.brakeLightsOn, "_0x0007", "_0x010c")
            )
            is RawCanC207Decoder.Reading.SeatComfort -> state.copy(
                driverSeatHeat = applyIfNotValid(state.driverSeatHeat, reading.driverHeat, verified = true),
                driverSeatVent = applyIfNotValid(state.driverSeatVent, reading.driverVent, verified = true),
                passengerSeatHeat = applyIfNotValid(state.passengerSeatHeat, reading.passengerHeat, verified = true),
                passengerSeatVent = applyIfNotValid(state.passengerSeatVent, reading.passengerVent, verified = true)
            )
            is RawCanC207Decoder.Reading.ClimateAirflow -> state.copy(
                climateDirCode = applyIfNotValid(state.climateDirCode, reading.driverDirCode, verified = true),
                climatePassengerDirCode = applyIfNotValid(state.climatePassengerDirCode, reading.passengerDirCode, verified = true),
                frontDefrost = applyMultiSource(state.frontDefrost, reading.maxDefrost, "_0x00bb", "_0x020b"),
                climateAutoCan1 = applyMultiSource(state.climateAutoCan1, reading.autoOn, "_0x00bb", "_0x020b"),
                climateFanAutoCan1 = applyIfNotValid(state.climateFanAutoCan1, reading.fanAuto, verified = true),
                climateFanLevelCan1 = applyIfNotValid(state.climateFanLevelCan1, reading.fanLevel, verified = true)
            )
            is RawCanC207Decoder.Reading.ClimateZone -> state.copy(
                climateZoneSplit = applyIfNotValid(state.climateZoneSplit, reading.zoneSplit, verified = true)
            )
            is RawCanC207Decoder.Reading.DriveDynamics -> {
                brakeFastObservedAtMs = now
                state = state.copy(
                    economyMode = applyIfNotValid(state.economyMode, reading.economyMode, verified = true),
                    holdActive = applyIfNotValid(state.holdActive, reading.holdActive, verified = true),
                    ecoStartStop = applyIfNotValid(state.ecoStartStop, reading.ecoStartStop, verified = true),
                    brakePedalCan1 = applyMultiSource(
                        state.brakePedalCan1, reading.brakePedal,
                        "_0x0001", "_0x0388", "_0x041f"
                    )
                )
                val modeUpdate = driveModeTracker.onModeBit(reading.economyMode)
                if (modeUpdate.changed) setDriveMode(modeUpdate.mode, tag, now, modeUpdate.reason)
                state
            }
            is RawCanC207Decoder.Reading.ModeButton -> {
                val rising = reading.pressed && !modeButtonPressed
                modeButtonPressed = reading.pressed
                if (rising) {
                    val update = driveModeTracker.onButtonPulse()
                    if (update.changed) setDriveMode(update.mode, tag, now, update.reason)
                }
                state
            }
            is RawCanC207Decoder.Reading.WindowPosition -> {
                val open = resolveWindowOpen(reading.position, reading.legacyOpen, reading.frameValid)
                if (open == null) {
                    state
                } else when (canId) {
                    0x0004 -> state.copy(windowPassengerFront = applyIfNotValid(state.windowPassengerFront, open, verified = true))
                    0x010d -> state.copy(windowDriverRear = applyIfNotValid(state.windowDriverRear, open, verified = true))
                    0x010e -> state.copy(windowPassengerRear = applyIfNotValid(state.windowPassengerRear, open, verified = true))
                    else -> state
                }
            }
            is RawCanC207Decoder.Reading.MirrorsFolded -> state.copy(
                mirrorsFolded = applyIfNotValid(state.mirrorsFolded, reading.folded, verified = true)
            )
            is RawCanC207Decoder.Reading.InteriorLight -> {
                val doorOpen = listOf(state.doorDriver, state.doorPassenger, state.doorAnyOpen)
                    .any { it.isUsable() && it.value == true }
                val evidence = doorOpen || reading.level >= 0x08
                if (evidence) interiorLightEvidenceAtMs = now
                val on = evidence || (interiorLightEvidenceAtMs != Long.MIN_VALUE &&
                    now - interiorLightEvidenceAtMs <= INTERIOR_LIGHT_OFF_HOLD_MS)
                state.copy(
                    interiorLightOn = VehicleSignal.valid(
                        on, tag, now, RawCanC207Decoder.DECODER_VERSION
                    ),
                    interiorLightLevel = VehicleSignal.valid(
                        reading.level, tag, now, RawCanC207Decoder.DECODER_VERSION
                    )
                )
            }
            is RawCanC207Decoder.Reading.CoolantTemp -> {
                reading.tempC?.let { coolant ->
                    // 0x231 is secondary (Xentry correlation showed 0x355.b0 closer to cluster).
                    state = state.copy(
                        coolantSecondaryC = VehicleSignal.provisional(
                            coolant, tag, now, RawCanC207Decoder.DECODER_VERSION
                        )
                    )
                    if (!state.coolantTempC.isUsable()) {
                        state = state.copy(
                            coolantTempC = VehicleSignal.provisional(
                                coolant, tag, now, RawCanC207Decoder.DECODER_VERSION
                            )
                        )
                    }
                }
                state
            }
            is RawCanC207Decoder.Reading.EngineTemperatures -> {
                reading.oilTempC?.let { acceptOilTemp(it, now, tag) }
                reading.gearboxTempC?.let { gearbox ->
                    state = state.copy(
                        gearboxTempC = VehicleSignal.provisional(
                            gearbox, tag, now, RawCanC207Decoder.DECODER_VERSION
                        )
                    )
                }
                reading.coolantSecondaryC?.let { primaryFrom355 ->
                    // 0x355.b0 is primary coolant (matches Xentry/cluster better than 0x231.b1).
                    state = state.copy(
                        coolantTempC = VehicleSignal.valid(
                            primaryFrom355, tag, now, RawCanC207Decoder.DECODER_VERSION
                        )
                    )
                }
                state
            }
            is RawCanC207Decoder.Reading.ParkingLights -> state.copy(
                parkingLightLeft = applyIfNotValid(state.parkingLightLeft, reading.leftOnly, verified = true),
                parkingLightRight = applyIfNotValid(state.parkingLightRight, reading.rightOnly, verified = true)
            )
            is RawCanC207Decoder.Reading.ParkingSensors -> {
                val off = reading.pdcOff
                fun level(old: VehicleSignal<Int>, value: Int?): VehicleSignal<Int> =
                    if (off || value == null) VehicleSignal.unavailable("c207_0x02ee_pdc")
                    else applyIfNotValid(old, value, verified = true)
                state.copy(
                    pdcOff = applyIfNotValid(state.pdcOff, off, verified = true),
                    pdcFrontLeft = level(state.pdcFrontLeft, reading.frontLeft),
                    pdcFrontRight = level(state.pdcFrontRight, reading.frontRight),
                    pdcRearLeft = level(state.pdcRearLeft, reading.rearLeft),
                    pdcRearRight = level(state.pdcRearRight, reading.rearRight)
                )
            }
            is RawCanC207Decoder.Reading.Sunroof -> state.copy(
                sunroofState = applyIfNotValid(state.sunroofState, reading.state, verified = true)
            )
            is RawCanC207Decoder.Reading.DriverControls -> state.copy(
                leftTurn = applyIfNotValid(state.leftTurn, reading.leftBlinker),
                rightTurn = applyIfNotValid(state.rightTurn, reading.rightBlinker),
                limActive = applyIfNotValid(state.limActive, reading.limActive, verified = true),
                wiperStage = applyIfNotValid(state.wiperStage, reading.wiperStage, verified = true),
                highBeam = if (state.highBeam.source.endsWith("_0x0006")) state.highBeam
                    else applyIfNotValid(state.highBeam, reading.highBeamToggle || reading.highBeamMomentary)
            )
            is RawCanC207Decoder.Reading.Lights -> state.copy(
                lowBeam = applyIfNotValid(state.lowBeam, reading.mainLightsOn, verified = true),
                lights = applyIfNotValid(state.lights, reading.backlightOn),
                frontFog = applyIfNotValid(state.frontFog, reading.frontFogOn),
                rearFog = applyIfNotValid(state.rearFog, reading.rearFogOn),
                autoHighBeam = applyIfNotValid(state.autoHighBeam, reading.autoHighBeam, verified = true)
            )
            is RawCanC207Decoder.Reading.Engine -> state.copy(
                rpm = applyIfNotValid(state.rpm, reading.rpm),
                coolantTempC = applyIfNotValid(state.coolantTempC, reading.coolantTempC),
                gasPedalPercent = applyIfNotValid(state.gasPedalPercent, kotlin.math.round(reading.gasPedalRaw * 100f / 255f).toInt().coerceIn(0, 100))
            )
            is RawCanC207Decoder.Reading.OutsideTemp -> state.copy(
                outsideTempC = applyIfNotValid(state.outsideTempC, reading.tempC),
                odometerKm = applyIfNotValid(state.odometerKm, reading.odometerKm?.takeIf { candidate ->
                    val old = state.odometerKm
                    val previous = old.value
                    val maxDelta = 0.25f + ((now - old.observedAtElapsedMs).coerceAtLeast(0L) / 1000f) * 300f / 3600f
                    previous == null || candidate >= previous && candidate - previous <= maxDelta
                }, verified = true)
            )
            is RawCanC207Decoder.Reading.WheelSpeeds -> {
                if (canSpeed.quality != SignalQuality.VALID) {
                    canSpeed = VehicleSignal.provisional(reading.averageKmh, tag, now, RawCanC207Decoder.DECODER_VERSION)
                }
                recomputeSpeed()
            }
            is RawCanC207Decoder.Reading.Fuel -> state.copy(
                fuelPercent = applyIfNotValid(state.fuelPercent, reading.percent, verified = true),
                fuelLiters = applyIfNotValid(state.fuelLiters, reading.liters, verified = true),
                rawFuel = applyIfNotValid(state.rawFuel, reading.liters?.let { "$it L (0x10c confirmed)" } ?: "${reading.percent}% (provisional)"),
                gearFromCan1 = applyIfNotValid(state.gearFromCan1, reading.gear, verified = false),
                brakeActive = applyMultiSource(state.brakeActive, reading.brakePressed, "_0x0007", "_0x010c")
            )
            is RawCanC207Decoder.Reading.Seatbelts -> state.copy(
                seatbeltAlert = applyIfNotValid(state.seatbeltAlert, reading.driverAlert),
                passengerSeatbeltAlert = applyIfNotValid(state.passengerSeatbeltAlert, reading.passengerAlert, verified = true)
            )
            is RawCanC207Decoder.Reading.BatteryVoltage -> state.copy(
                batteryVoltage = applyIfNotValid(state.batteryVoltage, reading.volts, verified = true)
            )
            is RawCanC207Decoder.Reading.BrakePedalCan1 -> {
                // 0x041f is slow (~0.55 Hz) and stale during HOLD; only use it as a
                // fallback when neither 0x0001 nor 0x0388 has been seen recently.
                if (brakeFastObservedAtMs == Long.MIN_VALUE ||
                    now - brakeFastObservedAtMs > BRAKE_FAST_FALLBACK_MS
                ) {
                    state = state.copy(
                        brakePedalCan1 = applyMultiSource(
                            state.brakePedalCan1, reading.pressed,
                            "_0x0001", "_0x0388", "_0x041f"
                        )
                    )
                }
                state
            }
            is RawCanC207Decoder.Reading.ClimateTempSetpoints -> state.copy(
                climateTempDriverC = applyIfNotValid(state.climateTempDriverC, reading.driverTempC, verified = true),
                climateTempPassengerC = applyIfNotValid(state.climateTempPassengerC, reading.passengerTempC, verified = true),
                frontDefrost = applyMultiSource(state.frontDefrost, reading.maxDefrost, "_0x00bb", "_0x020b"),
                climateAutoCan1 = applyMultiSource(state.climateAutoCan1, reading.autoOn, "_0x00bb", "_0x020b")
            )
            is RawCanC207Decoder.Reading.VinFragment -> vinAccumulator.onFragment(reading.index, reading.text)
                ?.let { obs ->
                    state.copy(
                        vinMasked = VehicleSignal.valid(obs.masked, tag, now, RawCanC207Decoder.DECODER_VERSION),
                        vinMatchesHistory = VehicleSignal.valid(obs.matchesHistory, tag, now, RawCanC207Decoder.DECODER_VERSION)
                    )
                } ?: state
        }
        updateBrakeLightsOnly(now)
        return state
    }

    private fun updateBrakeLightsOnly(now: Long) {
        val condition = state.brakeActive.isUsable() && state.brakeActive.value == true &&
            state.brakePedalCan1.value != true && state.holdActive.value != true
        if (!condition) {
            stopLightsCandidateSinceMs = null
            if (stopLightsDebouncedOn || state.brakeLightsOnly.quality == SignalQuality.UNAVAILABLE) {
                stopLightsDebouncedOn = false
                state = state.copy(
                    brakeLightsOnly = VehicleSignal.valid(
                        false, "c207_stop_lights_only", now, RawCanC207Decoder.DECODER_VERSION
                    )
                )
            }
        } else {
            val since = stopLightsCandidateSinceMs ?: now.also { stopLightsCandidateSinceMs = it }
            val on = now - since >= STOP_LIGHTS_DEBOUNCE_MS
            if (on != stopLightsDebouncedOn) {
                stopLightsDebouncedOn = on
                state = state.copy(
                    brakeLightsOnly = VehicleSignal.valid(
                        on, "c207_stop_lights_only", now, RawCanC207Decoder.DECODER_VERSION
                    )
                )
            }
        }
    }

    private fun applyCentralLock(command: RawCanC207Decoder.CentralLockCommand, tag: String, canId: Int, now: Long) {
        val next = if (command == RawCanC207Decoder.CentralLockCommand.LOCK) {
            com.c207.drive.core.model.CentralLockState.LOCKED
        } else {
            com.c207.drive.core.model.CentralLockState.UNLOCKED
        }
        val label = if (command == RawCanC207Decoder.CentralLockCommand.LOCK) {
            "\u0437\u0430\u043F\u0435\u0440\u0442"
        } else {
            "\u043E\u0442\u043F\u0435\u0440\u0442"
        }
        lockLatch.onPulse(command, bootCount)
        runCatching {
            android.util.Log.d(
                "C207Lock",
                "can=0x${canId.toString(16)} source=$tag event=$command state=$next"
            )
        }
        state = state.copy(
            centralLock = VehicleSignal.valid(next, tag, now, RawCanC207Decoder.DECODER_VERSION),
            lastLockEvent = VehicleSignal.valid(label, tag, now, RawCanC207Decoder.DECODER_VERSION)
        )
    }

    private fun acceptCoolant(raw: Int, now: Long, tag: String) {
        if (state.coolantTempC.quality == SignalQuality.VALID && state.coolantTempC.source != tag) return
        val previous = coolantEma
        val next = if (previous == null) raw.toDouble() else {
            val dt = (now - coolantEmaAtMs).coerceAtLeast(0L)
            val alpha = 1.0 - kotlin.math.exp(-dt / COOLANT_EMA_TAU_MS)
            previous + alpha * (raw - previous)
        }
        coolantEma = next
        coolantEmaAtMs = now
        val rounded = kotlin.math.round(next).toInt()
        state = state.copy(
            coolantTempC = VehicleSignal.provisional(
                rounded, tag, now, RawCanC207Decoder.DECODER_VERSION
            )
        )
    }

    private fun acceptOilTemp(raw: Int, now: Long, tag: String) {
        val current = state.oilTempC.value.takeIf { state.oilTempC.isUsable() }
        if (current == null || kotlin.math.abs(raw - current) <= OIL_GLITCH_MAX_DELTA) {
            oilPendingC = null
            oilPendingCount = 0
            if (current != raw || state.oilTempC.source != tag) {
                state = state.copy(
                    oilTempC = VehicleSignal.provisional(
                        raw, tag, now, RawCanC207Decoder.DECODER_VERSION
                    )
                )
            }
        } else {
            if (oilPendingC == raw) oilPendingCount++ else {
                oilPendingC = raw
                oilPendingCount = 1
            }
            if (oilPendingCount >= 2) {
                oilPendingC = null
                oilPendingCount = 0
                state = state.copy(
                    oilTempC = VehicleSignal.provisional(
                        raw, tag, now, RawCanC207Decoder.DECODER_VERSION
                    )
                )
            }
        }
    }

    /** Restore values directly as cached observations. Live sources may replace any field. */
    fun restoreSnapshot(snapshot: VehicleStatus): VehicleState {
        val now = clockMs()
        fun <T> cached(value: T?, old: VehicleSignal<T>): VehicleSignal<T> =
            if (value == null || old.isUsable()) old else VehicleSignal.provisional(value, "trip_cache", now, "cached_v2")
        if (!snapshot.speedFromGps) canSpeed = cached(snapshot.speed?.let(BroadcastSanitizer::sanitizeSpeed), canSpeed)
        val climate = snapshot.climate?.takeIf { it.hasVerifiedReading() }
        val cachedRange = snapshot.rangeKm?.takeIf { it in 1..2000 }
        val rangeSignal = when {
            state.rangeKm.isUsable() -> state.rangeKm
            cachedRange == null -> state.rangeKm
            else -> VehicleSignal.provisional(
                cachedRange,
                if (snapshot.rangeKmIsEstimate) "trip_cache_estimate" else "trip_cache",
                now,
                "cached_v2"
            )
        }
        state = state.copy(
            gearLabel = cached(Ntg45TelemetrySanitizer.sanitizeGearLabel(snapshot.gearLabel), state.gearLabel),
            rpm = cached(snapshot.rpm?.let(BroadcastSanitizer::sanitizeRpm), state.rpm),
            outsideTempC = cached(Ntg45TelemetrySanitizer.sanitizeOutsideTempC(snapshot.outsideTempC), state.outsideTempC),
            odometerKm = cached(snapshot.odometerKm?.takeIf { it.isFinite() && it in 0f..2_000_000f }, state.odometerKm),
            coolantTempC = cached(Ntg45TelemetrySanitizer.sanitizeCoolantTempC(snapshot.coolantTempC), state.coolantTempC),
            batteryVoltage = cached(Ntg45TelemetrySanitizer.sanitizeBatteryVoltage(snapshot.batteryVoltage), state.batteryVoltage),
            fuelPercent = cached(snapshot.fuelPercent?.takeIf { it in 0..100 }, state.fuelPercent),
            rangeKm = rangeSignal,
            rangeBasisL100 = cached(snapshot.rangeBasisL100?.takeIf { it.isFinite() && it in 3f..35f }, state.rangeBasisL100),
            parkGear = cached(snapshot.parkGear, state.parkGear),
            climateTempDriverC = cached(snapshot.climateTempDriverC?.takeIf { it.isFinite() && it in -20f..60f }, state.climateTempDriverC),
            climateTempPassengerC = cached(snapshot.climateTempPassengerC?.takeIf { it.isFinite() && it in -20f..60f }, state.climateTempPassengerC),
            climateAutoCan1 = cached(snapshot.climateAutoCan1, state.climateAutoCan1),
            gearFromCan1 = cached(snapshot.gearFromCan1?.takeIf { it in setOf("P", "D", "R") }, state.gearFromCan1),
            windowDriverFront = cached(snapshot.windowDriverFrontOpen, state.windowDriverFront),
            windowPassengerFront = cached(snapshot.windowPassengerFrontOpen, state.windowPassengerFront),
            windowPassengerRear = cached(snapshot.windowPassengerRearOpen, state.windowPassengerRear),
            mirrorsFolded = cached(snapshot.mirrorsFolded, state.mirrorsFolded),
            wiperStage = cached(snapshot.wiperStage, state.wiperStage),
            ecoStartStop = cached(snapshot.ecoStartStop, state.ecoStartStop),
            limActive = cached(snapshot.limActive, state.limActive),
            pdcOff = cached(snapshot.pdcOff, state.pdcOff),
            sunroofState = cached(snapshot.sunroofState, state.sunroofState),
            lights = cached(snapshot.smallLight, state.lights), lowBeam = cached(snapshot.lowBeam, state.lowBeam), highBeam = cached(snapshot.highBeam, state.highBeam),
            autoHighBeam = cached(snapshot.autoHighBeam, state.autoHighBeam),
            frontFog = cached(snapshot.frontFogOn, state.frontFog), rearFog = cached(snapshot.rearFogOn, state.rearFog),
            ignitionState = cached(snapshot.ignitionState?.takeIf { it in setOf("ON", "ACC", "OFF", "CRANK") }, state.ignitionState),
            climate = cached(climate, state.climate)
        )
        return recomputeSpeed()
    }

    fun onTripFuelMetrics(
        tripDistanceKm: Float?,
        avgL100: Float?,
        estimatedRangeKm: Int?,
        rangeBasisL100: Float? = null
    ): VehicleState {
        val now = clockMs()
        state = state.copy(
            tripDistanceKm = tripDistanceKm?.let { VehicleSignal.provisional(it, "c207_trip_calc", now, RawCanC207Decoder.DECODER_VERSION) } ?: VehicleSignal.unavailable("c207_trip_calc"),
            avgConsumptionL100 = avgL100?.let { VehicleSignal.provisional(it, "c207_trip_calc", now, RawCanC207Decoder.DECODER_VERSION) } ?: VehicleSignal.unavailable("c207_trip_calc"),
            rangeKm = if (estimatedRangeKm != null && state.rangeKm.quality != SignalQuality.VALID) {
                VehicleSignal.provisional(estimatedRangeKm, "c207_trip_calc", now, RawCanC207Decoder.DECODER_VERSION)
            } else if (estimatedRangeKm == null && state.rangeKm.source in setOf("c207_trip_calc", "trip_cache_estimate")) {
                VehicleSignal.unavailable("c207_trip_calc")
            } else state.rangeKm,
            rangeBasisL100 = if (estimatedRangeKm != null && rangeBasisL100 != null) {
                VehicleSignal.provisional(rangeBasisL100, "c207_trip_calc", now, RawCanC207Decoder.DECODER_VERSION)
            } else VehicleSignal.unavailable("c207_trip_calc")
        )
        return state
    }

    fun onCoolantTemp(rawTempC: Int): VehicleState {
        val valid = Ntg45TelemetrySanitizer.sanitizeCoolantTempC(rawTempC) ?: return currentState()
        state = state.copy(coolantTempC = VehicleSignal.valid(valid, "zxw_can_coolant", clockMs(), "ntg45_v1"))
        return state
    }

    fun onOutsideTemp(rawTempC: Float): VehicleState {
        val valid = Ntg45TelemetrySanitizer.sanitizeOutsideTempC(rawTempC) ?: return currentState()
        state = state.copy(outsideTempC = VehicleSignal.valid(valid, "zxw_can_outside_temp", clockMs(), "ntg45_v1"))
        return state
    }

    fun onBatteryVoltage(rawVolts: Float): VehicleState {
        val valid = Ntg45TelemetrySanitizer.sanitizeBatteryVoltage(rawVolts) ?: return currentState()
        state = state.copy(batteryVoltage = VehicleSignal.valid(valid, "zxw_can_voltage", clockMs(), "ntg45_v1"))
        return state
    }

    fun onGearLabel(rawGear: String?): VehicleState {
        val valid = Ntg45TelemetrySanitizer.sanitizeGearLabel(rawGear) ?: return currentState()
        state = state.copy(gearLabel = VehicleSignal.valid(valid, "zxw_can_gear", clockMs(), "ntg45_v1"))
        return state
    }

    fun onParkBrake(engaged: Boolean): VehicleState {
        if (state.parkGear.isUsable()) return state
        state = state.copy(parkGear = VehicleSignal.unverified(engaged, "zxw_event_park", clockMs()))
        return state
    }

    fun onDriverDoor(open: Boolean): VehicleState {
        state = state.copy(doorDriver = VehicleSignal.valid(open, "zxw_mcu_door_12", clockMs(), "live_c207"))
        return state
    }

    fun onClimate(climate: ClimateState): VehicleState {
        val sanitized = climate.copy(
            leftTempC = Ntg45TelemetrySanitizer.sanitizeClimateTempC(climate.leftTempC),
            rightTempC = Ntg45TelemetrySanitizer.sanitizeClimateTempC(climate.rightTempC),
            fanLevel = Ntg45TelemetrySanitizer.sanitizeFanLevel(climate.fanLevel),
            rightFanLevel = Ntg45TelemetrySanitizer.sanitizeFanLevel(climate.rightFanLevel)
        )
        val quality = if (sanitized.hasVerifiedReading()) SignalQuality.VALID else SignalQuality.UNVERIFIED
        if (quality == SignalQuality.UNVERIFIED && state.climate.isUsable()) return state
        state = state.copy(
            climate = VehicleSignal(
                value = sanitized,
                quality = quality,
                source = "zxw_air_data",
                observedAtElapsedMs = clockMs(),
                decoderVersion = "ntg45_v1"
            )
        )
        return state
    }

    fun onCamera360Changed(active: Boolean): VehicleState {
        val now = clockMs()
        state = state.copy(
            camera360Active = VehicleSignal.valid(active, "zxw_360_cam", now, "zxw_v1")
        )
        return state
    }

    fun onWeatherUpdated(tempC: Int, label: String): VehicleState {
        state = state.copy(weatherTempC = tempC, weatherLabel = label)
        return state
    }

    /**
     * Axiom for everything CAN-sourced: once data started arriving, no update
     * means the value is unchanged. Only GPS speed (a location signal, not CAN)
     * still expires; every CAN field keeps its last known value until a new ACC
     * session resets the repository.
     */
    fun refreshStaleness(nowElapsedMs: Long = clockMs()): VehicleState {
        gpsSpeed = applyTtl(gpsSpeed, nowElapsedMs, SPEED_TTL_MS)
        return recomputeSpeed()
    }

    private fun recomputeSpeed(): VehicleState {
        val resolved: VehicleSignal<Int> = when (speedSource) {
            SpeedSource.HIDDEN -> VehicleSignal.unavailable("hidden_by_user")
            SpeedSource.GPS_ONLY -> gpsSpeed
            SpeedSource.AUTO_CAN_GPS -> {
                if (canSpeed.isUsable()) canSpeed
                else if (gpsSpeed.isUsable()) gpsSpeed
                else if (canSpeed.quality == SignalQuality.STALE) canSpeed
                else if (gpsSpeed.quality == SignalQuality.STALE) gpsSpeed
                else VehicleSignal.unavailable("no_speed_signal")
            }
        }
        // P0 fix: parkGear is NEVER inferred from speed == 0 or null speed!
        state = state.copy(speedKmh = resolved)
        return state
    }

    private fun <T> applyTtl(signal: VehicleSignal<T>, nowMs: Long, ttlMs: Long): VehicleSignal<T> {
        if (signal.quality != SignalQuality.VALID) return signal
        return if (nowMs - signal.observedAtElapsedMs > ttlMs) {
            signal.copy(quality = SignalQuality.STALE)
        } else {
            signal
        }
    }
}
