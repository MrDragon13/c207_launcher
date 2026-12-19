package com.c207.drive.vehicle

import com.c207.drive.SpeedSource
import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState

sealed interface CanReading {
    data class Dashboard(val speedKmh: Int?, val rpm: Int?, val outsideTempC: Float?) : CanReading
    data class Speed(val kmh: Int) : CanReading
    data class Rpm(val rpm: Int) : CanReading
    data class Seatbelt(val alerted: Boolean) : CanReading
    data class Raw(val bytes: ByteArray) : CanReading
}

class VehicleStateRepository(
    private var speedSource: SpeedSource = SpeedSource.AUTO_CAN_GPS,
    private val clockMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }
) {
    companion object {
        const val SPEED_TTL_MS = 2500L
        const val RPM_TTL_MS = 2500L
        const val TELEMETRY_TTL_MS = 15000L
        const val CAMERA_TTL_MS = 30000L
        /**
         * The 8902MOD channel is a shared event bus: the dashboard subtype is not
         * guaranteed every second. Holding its last value briefly avoids the
         * 2.5s TTL blink between frames while keeping the display honest.
         */
        const val DASHBOARD_HOLD_MS = 120000L
    }

    private var canSpeed: VehicleSignal<Int> = VehicleSignal.unavailable("zxw_can_speed")
    private var gpsSpeed: VehicleSignal<Int> = VehicleSignal.unavailable("gps")
    private var state: VehicleState = VehicleState()
    private var lastDashboardSpeed: Int? = null
    private var lastDashboardRpm: Int? = null
    private var zeroSpeedStreak = 0
    private var zeroRpmStreak = 0

    fun currentState(): VehicleState {
        refreshStaleness(clockMs())
        return state
    }

    fun onCanReading(reading: CanReading): VehicleState = when (reading) {
        is CanReading.Dashboard -> {
            val now = clockMs()
            reading.speedKmh?.let { value ->
                val accept = acceptDashboardInt(value, lastDashboardSpeed, zeroSpeedStreak)
                zeroSpeedStreak = if (accept) 0 else zeroSpeedStreak + 1
                if (accept) {
                    lastDashboardSpeed = value
                    canSpeed = VehicleSignal.valid(value, "zxw_8902_dashboard", now, "factory_25")
                }
            }
            reading.rpm?.let { value ->
                val current = state.rpm.value.takeIf { state.rpm.isUsable() }
                val accept = acceptDashboardInt(value, lastDashboardRpm ?: current, zeroRpmStreak)
                zeroRpmStreak = if (accept) 0 else zeroRpmStreak + 1
                if (accept) {
                    lastDashboardRpm = value
                    state = state.copy(rpm = VehicleSignal.valid(value, "zxw_8902_dashboard", now, "factory_25"))
                }
            }
            reading.outsideTempC?.let { state = state.copy(outsideTempC = VehicleSignal.valid(it, "zxw_8902_dashboard", now, "factory_25")) }
            recomputeSpeed()
        }
        is CanReading.Speed -> onCanSpeed(reading.kmh)
        is CanReading.Rpm -> onCanRpm(reading.rpm)
        is CanReading.Seatbelt -> onSeatbelt(reading.alerted)
        is CanReading.Raw -> onRawCanBytes(reading.bytes)
    }

    /**
     * A lone zero between real dashboard values is a firmware gap, not a
     * measurement: require a second consecutive zero before replacing a
     * non-zero speed/RPM. Genuine standstill sends zeros continuously.
     */
    private fun acceptDashboardInt(value: Int, previous: Int?, zeroStreak: Int): Boolean =
        !(value == 0 && (previous ?: 0) > 0 && zeroStreak < 1)

    private fun ttlFor(signal: VehicleSignal<*>, baseTtl: Long): Long =
        if (signal.source == "zxw_8902_dashboard") maxOf(baseTtl, DASHBOARD_HOLD_MS) else baseTtl

    fun nextExpiryElapsedMs(): Long? = listOfNotNull(
        expiry(canSpeed, ttlFor(canSpeed, SPEED_TTL_MS)),
        expiry(gpsSpeed, SPEED_TTL_MS),
        expiry(state.rpm, ttlFor(state.rpm, RPM_TTL_MS)),
        expiry(state.climate, 120000L),
        expiry(state.gearLabel, TELEMETRY_TTL_MS),
        expiry(state.parkGear, TELEMETRY_TTL_MS),
        expiry(state.coolantTempC, TELEMETRY_TTL_MS),
        expiry(state.outsideTempC, TELEMETRY_TTL_MS),
        expiry(state.batteryVoltage, TELEMETRY_TTL_MS),
        expiry(state.camera360Active, CAMERA_TTL_MS)
    ).minOrNull()

    private fun expiry(signal: VehicleSignal<*>, ttlMs: Long): Long? =
        if (signal.isUsable()) signal.observedAtElapsedMs + ttlMs + 1 else null

    fun updateSpeedSource(source: SpeedSource): VehicleState {
        speedSource = source
        return recomputeSpeed()
    }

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
        return recomputeSpeed()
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
        // Seatbelt semantics from ZXW are marked UNVERIFIED until confirmed on live C207 CAN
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
        state = state.copy(parkGear = VehicleSignal.valid(engaged, "zxw_event_park", clockMs(), "ntg45_v1"))
        return state
    }

    fun onClimate(climate: ClimateState): VehicleState {
        val sanitized = climate.copy(
            leftTempC = Ntg45TelemetrySanitizer.sanitizeClimateTempC(climate.leftTempC),
            rightTempC = Ntg45TelemetrySanitizer.sanitizeClimateTempC(climate.rightTempC),
            fanLevel = Ntg45TelemetrySanitizer.sanitizeFanLevel(climate.fanLevel)
        )
        val quality = if (sanitized.hasVerifiedReading()) SignalQuality.VALID else SignalQuality.UNVERIFIED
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

    fun refreshStaleness(nowElapsedMs: Long = clockMs()): VehicleState {
        canSpeed = applyTtl(canSpeed, nowElapsedMs, ttlFor(canSpeed, SPEED_TTL_MS))
        gpsSpeed = applyTtl(gpsSpeed, nowElapsedMs, SPEED_TTL_MS)
        state = state.copy(
            rpm = applyTtl(state.rpm, nowElapsedMs, ttlFor(state.rpm, RPM_TTL_MS)),
            climate = applyTtl(state.climate, nowElapsedMs, 120000L),
            gearLabel = applyTtl(state.gearLabel, nowElapsedMs, TELEMETRY_TTL_MS),
            parkGear = applyTtl(state.parkGear, nowElapsedMs, TELEMETRY_TTL_MS),
            coolantTempC = applyTtl(state.coolantTempC, nowElapsedMs, TELEMETRY_TTL_MS),
            outsideTempC = applyTtl(state.outsideTempC, nowElapsedMs, TELEMETRY_TTL_MS),
            batteryVoltage = applyTtl(state.batteryVoltage, nowElapsedMs, TELEMETRY_TTL_MS),
            camera360Active = applyTtl(state.camera360Active, nowElapsedMs, CAMERA_TTL_MS)
        )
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
