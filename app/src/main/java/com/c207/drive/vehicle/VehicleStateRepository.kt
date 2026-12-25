package com.c207.drive.vehicle

import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.SpeedSource
import com.c207.drive.vehicle.domain.FreshnessPolicy
import com.c207.drive.vehicle.domain.VehicleStateStore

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
    speedSource: SpeedSource = SpeedSource.AUTO_CAN_GPS,
    lockLatch: CentralLockLatch = CentralLockLatch(),
    bootCount: Int = -1,
    externalStore: VehicleStateStore? = null,
    private val clockMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    companion object {
        const val SPEED_TTL_MS = FreshnessPolicy.SPEED_TTL_MS
        const val RPM_TTL_MS = FreshnessPolicy.RPM_TTL_MS
        const val TELEMETRY_TTL_MS = FreshnessPolicy.TELEMETRY_TTL_MS
        const val CAMERA_TTL_MS = 30000L
        // Observed subtype-25 intervals can reach 6 seconds.
        const val DASHBOARD_FRESH_MS = FreshnessPolicy.DASHBOARD_FRESH_MS
        const val DISPLAY_DIM_MS = FreshnessPolicy.DISPLAY_DIM_MS
        // Observed 0x045 frequency is ~9 Hz; keep a conservative 3 s freshness window.
        const val TURN_SIGNAL_SOURCE_FRESH_MS = FreshnessPolicy.TURN_SIGNAL_SOURCE_FRESH_MS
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

    private val store = externalStore?.also { it.updateSpeedSource(speedSource) }
        ?: VehicleStateStore(speedSource, lockLatch, bootCount, clockMs)

    fun currentState(): VehicleState = store.currentState()
    fun onCanReading(reading: CanReading): VehicleState = store.onCanReading(reading)
    fun onRawCanFrame(canId: Int, data: ByteArray?, bus: Int = 1): VehicleState = store.onRawCanFrame(canId, data, bus)
    fun onDecodedCanFrame(canId: Int, reading: RawCanC207Decoder.Reading, bus: Int = 1): VehicleState =
        store.onDecodedCanFrame(canId, reading, bus)
    fun restoreSnapshot(snapshot: VehicleStatus): VehicleState = store.restoreSnapshot(snapshot)
    fun updateSpeedSource(source: SpeedSource): VehicleState = store.updateSpeedSource(source)
    fun updateWindowSmartLogic(enabled: Boolean) = store.updateWindowSmartLogic(enabled)
    fun resetVehicleReadings() = store.resetVehicleReadings()
    fun noteDriverControlsObserved(nowMs: Long) = store.noteDriverControlsObserved(nowMs)
    fun isTurnSignalSourceFresh(nowMs: Long): Boolean = store.isTurnSignalSourceFresh(nowMs)
    fun nextExpiryElapsedMs(): Long? = store.nextExpiryElapsedMs()
    fun refreshStaleness(nowElapsedMs: Long = clockMs()): VehicleState = store.refreshStaleness(nowElapsedMs)

    fun onCanSpeed(rawSpeed: Int): VehicleState = store.onCanSpeed(rawSpeed)
    fun onGpsSpeed(speedKmh: Int?): VehicleState = store.onGpsSpeed(speedKmh)
    fun onCanRpm(rawRpm: Int): VehicleState = store.onCanRpm(rawRpm)
    fun onSeatbelt(alert: Boolean): VehicleState = store.onSeatbelt(alert)
    fun onRawCanBytes(bytes: ByteArray?): VehicleState = store.onRawCanBytes(bytes)
    fun onTripFuelMetrics(
        tripDistanceKm: Float?,
        avgL100: Float?,
        estimatedRangeKm: Int?,
        rangeBasisL100: Float? = null
    ): VehicleState = store.onTripFuelMetrics(tripDistanceKm, avgL100, estimatedRangeKm, rangeBasisL100)
    fun onCoolantTemp(rawTempC: Int): VehicleState = store.onCoolantTemp(rawTempC)
    fun onOutsideTemp(rawTempC: Float): VehicleState = store.onOutsideTemp(rawTempC)
    fun onBatteryVoltage(rawVolts: Float): VehicleState = store.onBatteryVoltage(rawVolts)
    fun onGearLabel(rawGear: String?): VehicleState = store.onGearLabel(rawGear)
    fun onParkBrake(engaged: Boolean): VehicleState = store.onParkBrake(engaged)
    fun onDriverDoor(open: Boolean): VehicleState = store.onDriverDoor(open)
    fun onClimate(climate: ClimateState): VehicleState = store.onClimate(climate)
    fun onCamera360Changed(active: Boolean): VehicleState = store.onCamera360Changed(active)
    fun onWeatherUpdated(tempC: Int, label: String): VehicleState = store.onWeatherUpdated(tempC, label)
}