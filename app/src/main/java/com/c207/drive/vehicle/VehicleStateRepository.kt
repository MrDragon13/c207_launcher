package com.c207.drive.vehicle

import com.c207.drive.SpeedSource
import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState

sealed interface CanReading {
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
        const val CAMERA_TTL_MS = 30000L
    }

    private var canSpeed: VehicleSignal<Int> = VehicleSignal.unavailable("zxw_can_speed")
    private var gpsSpeed: VehicleSignal<Int> = VehicleSignal.unavailable("gps")
    private var state: VehicleState = VehicleState()

    fun currentState(): VehicleState {
        refreshStaleness(clockMs())
        return state
    }

    fun onCanReading(reading: CanReading): VehicleState = when (reading) {
        is CanReading.Speed -> onCanSpeed(reading.kmh)
        is CanReading.Rpm -> onCanRpm(reading.rpm)
        is CanReading.Seatbelt -> onSeatbelt(reading.alerted)
        is CanReading.Raw -> onRawCanBytes(reading.bytes)
    }

    fun nextExpiryElapsedMs(): Long? = listOfNotNull(
        expiry(canSpeed, SPEED_TTL_MS),
        expiry(gpsSpeed, SPEED_TTL_MS),
        expiry(state.rpm, RPM_TTL_MS),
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
        canSpeed = applyTtl(canSpeed, nowElapsedMs, SPEED_TTL_MS)
        gpsSpeed = applyTtl(gpsSpeed, nowElapsedMs, SPEED_TTL_MS)
        val nextRpm = applyTtl(state.rpm, nowElapsedMs, RPM_TTL_MS)
        state = state.copy(rpm = nextRpm, camera360Active = applyTtl(state.camera360Active, nowElapsedMs, CAMERA_TTL_MS))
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
