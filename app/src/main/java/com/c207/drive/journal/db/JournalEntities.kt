package com.c207.drive.journal.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "kv_state")
data class KvStateEntity(
    @PrimaryKey @ColumnInfo(name = "key") val key: String,
    @ColumnInfo(name = "value") val value: String,
)

@Entity(
    tableName = "trips",
    indices = [
        Index(name = "idx_trips_started", value = ["started_at_ms"]),
        Index(name = "idx_trips_cluster", value = ["route_cluster_id"]),
    ]
)
data class TripEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "started_at_ms") val startedAtMs: Long,
    @ColumnInfo(name = "ended_at_ms") val endedAtMs: Long? = null,
    @ColumnInfo(name = "start_odo_km") val startOdoKm: Float? = null,
    @ColumnInfo(name = "end_odo_km") val endOdoKm: Float? = null,
    @ColumnInfo(name = "distance_km", defaultValue = "0") val distanceKm: Float = 0f,
    @ColumnInfo(name = "duration_sec", defaultValue = "0") val durationSec: Int = 0,
    @ColumnInfo(name = "moving_sec", defaultValue = "0") val movingSec: Int = 0,
    @ColumnInfo(name = "idle_sec", defaultValue = "0") val idleSec: Int = 0,
    @ColumnInfo(name = "avg_speed_kmh") val avgSpeedKmh: Float? = null,
    @ColumnInfo(name = "max_speed_kmh") val maxSpeedKmh: Float? = null,
    @ColumnInfo(name = "avg_rpm") val avgRpm: Float? = null,
    @ColumnInfo(name = "max_rpm") val maxRpm: Int? = null,
    @ColumnInfo(name = "max_coolant_c") val maxCoolantC: Int? = null,
    @ColumnInfo(name = "min_battery_v") val minBatteryV: Float? = null,
    @ColumnInfo(name = "fuel_start_l") val fuelStartL: Int? = null,
    @ColumnInfo(name = "fuel_end_l") val fuelEndL: Int? = null,
    @ColumnInfo(name = "fuel_used_l", defaultValue = "0") val fuelUsedL: Float = 0f,
    @ColumnInfo(name = "avg_l100") val avgL100: Float? = null,
    @ColumnInfo(name = "outside_temp_avg_c") val outsideTempAvgC: Float? = null,
    @ColumnInfo(name = "ac_share", defaultValue = "0") val acShare: Float = 0f,
    @ColumnInfo(name = "mean_gas_pct", defaultValue = "0") val meanGasPct: Float = 0f,
    @ColumnInfo(name = "heavy_gas_share", defaultValue = "0") val heavyGasShare: Float = 0f,
    @ColumnInfo(name = "high_rpm_share", defaultValue = "0") val highRpmShare: Float = 0f,
    @ColumnInfo(name = "coast_share", defaultValue = "0") val coastShare: Float = 0f,
    @ColumnInfo(name = "cold_drive_km", defaultValue = "0") val coldDriveKm: Float = 0f,
    @ColumnInfo(name = "is_short_cold", defaultValue = "0") val isShortCold: Int = 0,
    @ColumnInfo(name = "is_weekend", defaultValue = "0") val isWeekend: Int = 0,
    @ColumnInfo(name = "hard_accel_count", defaultValue = "0") val hardAccelCount: Int = 0,
    @ColumnInfo(name = "hard_brake_count", defaultValue = "0") val hardBrakeCount: Int = 0,
    @ColumnInfo(name = "wheel_slip_count", defaultValue = "0") val wheelSlipCount: Int = 0,
    @ColumnInfo(name = "lat_g_max") val latGMax: Float? = null,
    @ColumnInfo(name = "speed_bins_json") val speedBinsJson: String? = null,
    @ColumnInfo(name = "elev_gain_m") val elevGainM: Float? = null,
    @ColumnInfo(name = "elev_loss_m") val elevLossM: Float? = null,
    @ColumnInfo(name = "start_lat") val startLat: Double? = null,
    @ColumnInfo(name = "start_lon") val startLon: Double? = null,
    @ColumnInfo(name = "end_lat") val endLat: Double? = null,
    @ColumnInfo(name = "end_lon") val endLon: Double? = null,
    @ColumnInfo(name = "route_cluster_id") val routeClusterId: Long? = null,
    @ColumnInfo(name = "calc_version", defaultValue = "2") val calcVersion: Int = 2,
    @ColumnInfo(name = "ac_observed", defaultValue = "0") val acObserved: Int = 0,
    @ColumnInfo(name = "gas_observed", defaultValue = "0") val gasObserved: Int = 0,
    @ColumnInfo(name = "started_after_boot_delay", defaultValue = "0") val startedAfterBootDelay: Int = 0,
)

@Entity(
    tableName = "refuels",
    indices = [Index(name = "idx_refuels_ts", value = ["timestamp_ms"])]
)
data class RefuelEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "odometer_km") val odometerKm: Float,
    @ColumnInfo(name = "liters_before") val litersBefore: Int,
    @ColumnInfo(name = "liters_after") val litersAfter: Int,
    @ColumnInfo(name = "liters_added") val litersAdded: Int,
    @ColumnInfo(name = "distance_since_prev_km") val distanceSincePrevKm: Float? = null,
    @ColumnInfo(name = "tank_l100") val tankL100: Float? = null,
    @ColumnInfo(name = "price_per_liter") val pricePerLiter: Float? = null,
    @ColumnInfo(name = "total_cost") val totalCost: Float? = null,
    @ColumnInfo(name = "note") val note: String? = null,
    @ColumnInfo(name = "calc_version", defaultValue = "2") val calcVersion: Int = 2,
)

@Entity(tableName = "crank_events")
data class CrankEventEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "rest_voltage_v") val restVoltageV: Float? = null,
    @ColumnInfo(name = "min_crank_voltage_v") val minCrankVoltageV: Float? = null,
    @ColumnInfo(name = "crank_duration_ms") val crankDurationMs: Int? = null,
    @ColumnInfo(name = "alt_recovery_ms") val altRecoveryMs: Int? = null,
    @ColumnInfo(name = "idle_load_min_v") val idleLoadMinV: Float? = null,
    @ColumnInfo(name = "outside_temp_c") val outsideTempC: Float? = null,
    @ColumnInfo(name = "coolant_start_c") val coolantStartC: Int? = null,
)

@Entity(tableName = "parking_sessions")
data class ParkingSessionEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "parked_at_ms") val parkedAtMs: Long,
    @ColumnInfo(name = "woke_at_ms") val wokeAtMs: Long? = null,
    @ColumnInfo(name = "voltage_park_v") val voltageParkV: Float? = null,
    @ColumnInfo(name = "voltage_wake_v") val voltageWakeV: Float? = null,
    @ColumnInfo(name = "duration_hours") val durationHours: Float? = null,
    @ColumnInfo(name = "drain_mv_per_hour") val drainMvPerHour: Float? = null,
    @ColumnInfo(name = "outside_temp_c") val outsideTempC: Float? = null,
)

@Entity(tableName = "warmup_events")
data class WarmupEventEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "start_coolant_c") val startCoolantC: Int,
    @ColumnInfo(name = "outside_temp_c") val outsideTempC: Float? = null,
    @ColumnInfo(name = "sec_to_70c") val secTo70c: Int? = null,
    @ColumnInfo(name = "sec_to_85c") val secTo85c: Int? = null,
    @ColumnInfo(name = "km_to_85c") val kmTo85c: Float? = null,
    @ColumnInfo(name = "steady_coolant_median_c") val steadyCoolantMedianC: Float? = null,
)

@Entity(
    tableName = "accel_runs",
    indices = [Index(name = "idx_accel_best", value = ["run_type", "is_valid", "duration_ms"])]
)
data class AccelRunEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "run_type") val runType: String,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "manual") val manual: Int,
    @ColumnInfo(name = "duration_ms") val durationMs: Int,
    @ColumnInfo(name = "split_30_ms") val split30Ms: Int? = null,
    @ColumnInfo(name = "split_60_ms") val split60Ms: Int? = null,
    @ColumnInfo(name = "split_80_ms") val split80Ms: Int? = null,
    @ColumnInfo(name = "distance_m") val distanceM: Float? = null,
    @ColumnInfo(name = "peak_g") val peakG: Float? = null,
    @ColumnInfo(name = "outside_temp_c") val outsideTempC: Float? = null,
    @ColumnInfo(name = "coolant_c") val coolantC: Int? = null,
    @ColumnInfo(name = "fuel_l") val fuelL: Int? = null,
    @ColumnInfo(name = "max_rpm") val maxRpm: Int? = null,
    @ColumnInfo(name = "avg_gas_pct") val avgGasPct: Float? = null,
    @ColumnInfo(name = "ac_on") val acOn: Int? = null,
    @ColumnInfo(name = "slope_pct") val slopePct: Float? = null,
    @ColumnInfo(name = "wheel_slip", defaultValue = "0") val wheelSlip: Int = 0,
    @ColumnInfo(name = "is_valid", defaultValue = "1") val isValid: Int = 1,
    @ColumnInfo(name = "trace") val trace: String? = null,
)

@Entity(tableName = "service_items")
data class ServiceItemEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "category") val category: String,
    @ColumnInfo(name = "last_date_ms") val lastDateMs: Long? = null,
    @ColumnInfo(name = "last_odo_km") val lastOdoKm: Float? = null,
    @ColumnInfo(name = "last_engine_hours") val lastEngineHours: Float? = null,
    @ColumnInfo(name = "interval_km") val intervalKm: Float? = null,
    @ColumnInfo(name = "interval_hours") val intervalHours: Float? = null,
    @ColumnInfo(name = "interval_days") val intervalDays: Int? = null,
    @ColumnInfo(name = "use_assyst", defaultValue = "0") val useAssyst: Int = 0,
)

@Entity(
    tableName = "journal_entries",
    indices = [Index(name = "idx_entries_ts", value = ["timestamp_ms"])]
)
data class JournalEntryEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "odometer_km") val odometerKm: Float? = null,
    @ColumnInfo(name = "category") val category: String,
    @ColumnInfo(name = "code") val code: String? = null,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "details") val details: String? = null,
    @ColumnInfo(name = "cost") val cost: Float? = null,
)

@Entity(tableName = "route_clusters")
data class RouteClusterEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "label") val label: String? = null,
    @ColumnInfo(name = "start_lat") val startLat: Double,
    @ColumnInfo(name = "start_lon") val startLon: Double,
    @ColumnInfo(name = "end_lat") val endLat: Double,
    @ColumnInfo(name = "end_lon") val endLon: Double,
    @ColumnInfo(name = "trip_count", defaultValue = "0") val tripCount: Int = 0,
    @ColumnInfo(name = "avg_duration_sec") val avgDurationSec: Float? = null,
    @ColumnInfo(name = "best_duration_sec") val bestDurationSec: Int? = null,
    @ColumnInfo(name = "avg_l100") val avgL100: Float? = null,
    @ColumnInfo(name = "winter_l100") val winterL100: Float? = null,
    @ColumnInfo(name = "summer_l100") val summerL100: Float? = null,
)

@Entity(
    tableName = "wheel_ratio_history",
    indices = [Index(name = "idx_wheel_odo", value = ["odometer_km"])]
)
data class WheelRatioEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "odometer_km") val odometerKm: Float,
    @ColumnInfo(name = "is_calibration", defaultValue = "0") val isCalibration: Int = 0,
    @ColumnInfo(name = "ratio_fl") val ratioFl: Float,
    @ColumnInfo(name = "ratio_fr") val ratioFr: Float,
    @ColumnInfo(name = "ratio_rl") val ratioRl: Float,
    @ColumnInfo(name = "ratio_rr") val ratioRr: Float,
    @ColumnInfo(name = "front_rear_ratio") val frontRearRatio: Float,
    @ColumnInfo(name = "gps_speed_ratio") val gpsSpeedRatio: Float? = null,
    @ColumnInfo(name = "sample_count") val sampleCount: Int,
)

@Entity(
    tableName = "contour_events",
    indices = [Index(name = "idx_contour_ts", value = ["contour", "timestamp_ms"])]
)
data class ContourEventEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "odometer_km") val odometerKm: Float? = null,
    @ColumnInfo(name = "contour") val contour: String,
    @ColumnInfo(name = "is_open") val isOpen: Int,
)
