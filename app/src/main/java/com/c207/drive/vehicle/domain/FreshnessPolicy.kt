package com.c207.drive.vehicle.domain

/**
 * Freshness/TTL policy for vehicle signals.
 *
 * Dashboard-sourced values arrive at lower cadence (subtype-25 can reach ~6 s),
 * so they get a floor of [DASHBOARD_FRESH_MS] regardless of the base TTL.
 */
object FreshnessPolicy {
    const val SPEED_TTL_MS = 2500L
    const val RPM_TTL_MS = 2500L
    const val TELEMETRY_TTL_MS = 15000L
    const val DASHBOARD_FRESH_MS = 10000L
    const val DISPLAY_DIM_MS = 120000L
    const val TURN_SIGNAL_SOURCE_FRESH_MS = 3000L

    fun ttlForSource(source: String, baseTtlMs: Long): Long {
        return if (source == "zxw_8902_dashboard" || source == "zxw_mcu_dashboard") {
            maxOf(baseTtlMs, DASHBOARD_FRESH_MS)
        } else {
            baseTtlMs
        }
    }
}
