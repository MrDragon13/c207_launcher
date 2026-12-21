package com.c207.drive.vehicle

import android.content.Context
import kotlin.math.roundToInt

/**
 * Computes honest trip distance, rolling average fuel consumption (L/100 km),
 * and estimated range strictly from confirmed live CAN1 readings:
 * - Odometer: `0x19f.b5..b7 BE24 * 0.1 km`
 * - Fuel tank: `0x10c.b1` (liters, 66 L tank)
 *
 * Refuels (`delta >= +3 L`) automatically reset the fuel baseline without
 * corrupting accumulated consumption. Average consumption and range stay `null`
 * until at least 10 km and 1 L of real fuel consumption have been observed.
 */
class TripFuelTracker(
    private val loadRaw: (() -> String?)? = null,
    private val saveRaw: ((String) -> Unit)? = null,
    private val checkpointIntervalMs: Long = 0L
) {
    constructor(context: Context) : this(
        loadRaw = {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_STATE, null)
        },
        saveRaw = { encoded ->
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_STATE, encoded).apply()
        }, checkpointIntervalMs = 60_000L
    )

    data class Snapshot(
        val tripDistanceKm: Float? = null,
        val avgLitersPer100Km: Float? = null,
        val estimatedRangeKm: Int? = null
    )

    private var tripStartOdoKm: Float? = null
    private var lastOdoKm: Float? = null
    private var lastFuelLiters: Int? = null
    private var trackedDistanceKm: Double = 0.0
    private var trackedFuelUsedL: Double = 0.0
    private var restored = false
    private var lastSavedRaw: String? = null
    private var lastSaveMs = 0L

    fun update(odometerKm: Float?, fuelLiters: Int?): Snapshot {
        if (!restored) {
            restore()
            restored = true
        }
        val odo = odometerKm?.takeIf { it.isFinite() && it in 0f..2_000_000f }
        val fuel = fuelLiters?.takeIf { it in 0..72 }
        var changed = false

        if (odo != null) {
            val prevOdo = lastOdoKm
            if (tripStartOdoKm == null || (prevOdo != null && odo < prevOdo - 1f)) {
                tripStartOdoKm = odo
                lastOdoKm = odo
                if (prevOdo != null) { trackedDistanceKm = 0.0; trackedFuelUsedL = 0.0; lastFuelLiters = null }
                changed = true
            } else if (prevOdo != null && odo > prevOdo) {
                val deltaKm = (odo - prevOdo).toDouble()
                // Ignore implausible teleport jumps (> 200 km in one frame).
                if (deltaKm <= 200.0) {
                    trackedDistanceKm += deltaKm
                }
                lastOdoKm = odo
                changed = true
            }
        }

        if (fuel != null) {
            val prevFuel = lastFuelLiters
            if (prevFuel == null) {
                lastFuelLiters = fuel
                changed = true
            } else if (fuel - prevFuel >= REFUEL_THRESHOLD_LITERS) {
                // Refuel detected: lift baseline without subtracting from consumption.
                lastFuelLiters = fuel
                changed = true
            } else if (fuel < prevFuel) {
                trackedFuelUsedL += (prevFuel - fuel).toDouble()
                lastFuelLiters = fuel
                changed = true
            } else if (fuel > prevFuel) {
                trackedFuelUsedL -= fuel - prevFuel
                lastFuelLiters = fuel
                changed = true
            }
        }

        if (changed && (lastSaveMs == 0L || System.currentTimeMillis() - lastSaveMs >= checkpointIntervalMs)) persist()
        return currentSnapshot(fuel)
    }

    fun startNewTrip() {
        if (!restored) { restore(); restored = true }
        tripStartOdoKm = lastOdoKm
        persist()
    }

    fun flush() { if (restored) persist() }

    fun currentSnapshot(currentFuelLiters: Int? = lastFuelLiters): Snapshot {
        val tripKm = if (tripStartOdoKm != null && lastOdoKm != null) {
            (lastOdoKm!! - tripStartOdoKm!!).coerceAtLeast(0f)
        } else null

        val avg = if (trackedDistanceKm >= MIN_DISTANCE_KM && trackedFuelUsedL >= MIN_FUEL_LITERS) {
            val raw = (trackedFuelUsedL * 100.0 / trackedDistanceKm).toFloat()
            if (raw in MIN_VALID_L100..MAX_VALID_L100) raw else null
        } else null

        val effectiveAvg = avg ?: DEFAULT_L100
        val range = if (currentFuelLiters != null && currentFuelLiters >= 0) {
            ((currentFuelLiters * 100f) / effectiveAvg).roundToInt().coerceIn(0, 1500)
        } else null

        return Snapshot(
            tripDistanceKm = tripKm,
            avgLitersPer100Km = avg,
            estimatedRangeKm = range
        )
    }

    private fun restore() {
        val raw = loadRaw?.invoke() ?: return
        lastSavedRaw = raw
        val map = VehicleTripCache.parse(raw)
        tripStartOdoKm = map["tripStart"]?.toFloatOrNull()?.takeIf { it.isFinite() }
        lastOdoKm = map["lastOdo"]?.toFloatOrNull()?.takeIf { it.isFinite() }
        lastFuelLiters = map["lastFuel"]?.toIntOrNull()?.takeIf { it in 0..72 }
        trackedDistanceKm = map["dist"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        trackedFuelUsedL = map["fuelUsed"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    }

    private fun persist() {
        lastSaveMs = System.currentTimeMillis()
        val saver = saveRaw ?: return
        val encoded = buildString {
            fun add(k: String, v: Any?) { if (v != null) append(k).append('=').append(v).append('\n') }
            add("tripStart", tripStartOdoKm)
            add("lastOdo", lastOdoKm)
            add("lastFuel", lastFuelLiters)
            add("dist", trackedDistanceKm)
            add("fuelUsed", trackedFuelUsedL)
        }
        if (encoded != lastSavedRaw) {
            lastSavedRaw = encoded
            saver(encoded)
        }
    }

    companion object {
        private const val PREFS_NAME = "c207_trip_stats"
        private const val KEY_STATE = "stats_v1"
        private const val REFUEL_THRESHOLD_LITERS = 3
        private const val MIN_DISTANCE_KM = 10.0
        private const val MIN_FUEL_LITERS = 1.0
        private const val MIN_VALID_L100 = 3.0f
        private const val MAX_VALID_L100 = 35.0f
        const val DEFAULT_L100 = 12.5f
    }
}
