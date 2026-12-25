package com.c207.drive.journal.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery

@Dao
interface JournalDao {
    @Query("SELECT value FROM kv_state WHERE key = :key LIMIT 1")
    fun getKv(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putKv(entity: KvStateEntity)

    @Query("SELECT * FROM trips ORDER BY started_at_ms DESC LIMIT :limit")
    fun queryTrips(limit: Int): List<TripEntity>

    @Query("SELECT * FROM trips WHERE id = :id LIMIT 1")
    fun queryTrip(id: Long): TripEntity?

    @Query("SELECT * FROM trips WHERE started_at_ms >= :sinceMs")
    fun queryTripsSince(sinceMs: Long): List<TripEntity>

    @Query("SELECT * FROM trips WHERE route_cluster_id = :clusterId ORDER BY started_at_ms DESC LIMIT 200")
    fun queryRouteTrips(clusterId: Long): List<TripEntity>

    @Query("SELECT * FROM trips WHERE calc_version >= 2 AND avg_l100 IS NOT NULL AND distance_km >= 10 ORDER BY started_at_ms DESC LIMIT :limit")
    fun queryTripsForRegression(limit: Int): List<TripEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertTrip(entity: TripEntity): Long

    @Query("UPDATE trips SET " +
        "started_at_ms=:startedAtMs, ended_at_ms=:endedAtMs, start_odo_km=:startOdoKm, end_odo_km=:endOdoKm, " +
        "distance_km=:distanceKm, duration_sec=:durationSec, moving_sec=:movingSec, idle_sec=:idleSec, " +
        "avg_speed_kmh=:avgSpeedKmh, max_speed_kmh=:maxSpeedKmh, avg_rpm=:avgRpm, max_rpm=:maxRpm, " +
        "max_coolant_c=:maxCoolantC, min_battery_v=:minBatteryV, fuel_start_l=:fuelStartL, fuel_end_l=:fuelEndL, " +
        "fuel_used_l=:fuelUsedL, avg_l100=:avgL100, outside_temp_avg_c=:outsideTempAvgC, ac_share=:acShare, " +
        "mean_gas_pct=:meanGasPct, heavy_gas_share=:heavyGasShare, high_rpm_share=:highRpmShare, coast_share=:coastShare, " +
        "cold_drive_km=:coldDriveKm, is_short_cold=:isShortCold, is_weekend=:isWeekend, hard_accel_count=:hardAccelCount, " +
        "hard_brake_count=:hardBrakeCount, wheel_slip_count=:wheelSlipCount, lat_g_max=:latGMax, speed_bins_json=:speedBinsJson, " +
        "elev_gain_m=:elevGainM, elev_loss_m=:elevLossM, start_lat=:startLat, start_lon=:startLon, end_lat=:endLat, end_lon=:endLon, " +
        "route_cluster_id=:routeClusterId, calc_version=:calcVersion, ac_observed=:acObserved, gas_observed=:gasObserved, started_after_boot_delay=:startedAfterBootDelay " +
        "WHERE id=:id")
    fun updateTrip(
        id: Long, startedAtMs: Long, endedAtMs: Long?, startOdoKm: Float?, endOdoKm: Float?, distanceKm: Float,
        durationSec: Int, movingSec: Int, idleSec: Int, avgSpeedKmh: Float?, maxSpeedKmh: Float?, avgRpm: Float?, maxRpm: Int?,
        maxCoolantC: Int?, minBatteryV: Float?, fuelStartL: Int?, fuelEndL: Int?, fuelUsedL: Float, avgL100: Float?,
        outsideTempAvgC: Float?, acShare: Float, meanGasPct: Float, heavyGasShare: Float, highRpmShare: Float, coastShare: Float,
        coldDriveKm: Float, isShortCold: Int, isWeekend: Int, hardAccelCount: Int, hardBrakeCount: Int, wheelSlipCount: Int,
        latGMax: Float?, speedBinsJson: String?, elevGainM: Float?, elevLossM: Float?, startLat: Double?, startLon: Double?,
        endLat: Double?, endLon: Double?, routeClusterId: Long?, calcVersion: Int, acObserved: Int, gasObserved: Int, startedAfterBootDelay: Int
    ): Int

    @Insert fun insertRefuel(entity: RefuelEntity): Long
    @Query("SELECT * FROM refuels ORDER BY timestamp_ms DESC LIMIT :limit")
    fun queryRefuels(limit: Int): List<RefuelEntity>
    @Query("UPDATE refuels SET price_per_liter=:pricePerLiter, total_cost=:totalCost WHERE id=:id")
    fun updateRefuelPrice(id: Long, pricePerLiter: Float?, totalCost: Float?)
    @Query("SELECT * FROM refuels WHERE id=:id LIMIT 1")
    fun queryRefuel(id: Long): RefuelEntity?
    @Query("UPDATE refuels SET liters_added=:liters, tank_l100=:tankL100, total_cost=:totalCost, note=:note WHERE id=:id")
    fun updateRefuelCorrection(id: Long, liters: Int, tankL100: Float?, totalCost: Float?, note: String?)

    @Insert fun insertCrank(entity: CrankEventEntity): Long
    @Query("SELECT * FROM crank_events ORDER BY timestamp_ms DESC LIMIT :limit")
    fun queryCranks(limit: Int): List<CrankEventEntity>

    @Insert fun insertParking(entity: ParkingSessionEntity): Long
    @Query("SELECT * FROM parking_sessions ORDER BY parked_at_ms DESC LIMIT :limit")
    fun queryParking(limit: Int): List<ParkingSessionEntity>

    @Insert fun insertWarmup(entity: WarmupEventEntity): Long
    @Query("SELECT * FROM warmup_events ORDER BY timestamp_ms DESC LIMIT :limit")
    fun queryWarmups(limit: Int): List<WarmupEventEntity>

    @Insert fun insertAccelRun(entity: AccelRunEntity): Long
    @Query("SELECT * FROM accel_runs ORDER BY timestamp_ms DESC LIMIT :limit")
    fun queryAccelRuns(limit: Int): List<AccelRunEntity>
    @Query("SELECT MIN(duration_ms) FROM accel_runs WHERE run_type = :runType AND is_valid = 1 AND trace IS NOT NULL AND trace != ''")
    fun bestAccelRunMs(runType: String): Int?

    @Insert fun insertServiceItem(entity: ServiceItemEntity): Long
    @Query("UPDATE service_items SET name=:name, category=:category, last_date_ms=:lastDateMs, last_odo_km=:lastOdoKm, last_engine_hours=:lastEngineHours, interval_km=:intervalKm, interval_hours=:intervalHours, interval_days=:intervalDays, use_assyst=:useAssyst WHERE id=:id")
    fun updateServiceItem(id: Long, name: String, category: String, lastDateMs: Long?, lastOdoKm: Float?, lastEngineHours: Float?, intervalKm: Float?, intervalHours: Float?, intervalDays: Int?, useAssyst: Int): Int
    @Query("SELECT * FROM service_items ORDER BY id ASC")
    fun queryServiceItems(): List<ServiceItemEntity>

    @Insert fun insertEntry(entity: JournalEntryEntity): Long
    @Query("SELECT * FROM journal_entries ORDER BY timestamp_ms DESC LIMIT :limit")
    fun queryEntries(limit: Int): List<JournalEntryEntity>
    @Query("SELECT * FROM journal_entries WHERE code = :code")
    fun queryEntriesByCode(code: String): List<JournalEntryEntity>
    @Query("UPDATE journal_entries SET timestamp_ms=:timestampMs, details=:details WHERE id=:id")
    fun updateEntryTimestampAndDetails(id: Long, timestampMs: Long, details: String?)
    @Query("SELECT COUNT(*) FROM journal_entries")
    fun countEntries(): Long

    @Insert fun insertCluster(entity: RouteClusterEntity): Long
    @Query("UPDATE route_clusters SET label=:label, start_lat=:startLat, start_lon=:startLon, end_lat=:endLat, end_lon=:endLon, trip_count=:tripCount, avg_duration_sec=:avgDurationSec, best_duration_sec=:bestDurationSec, avg_l100=:avgL100, winter_l100=:winterL100, summer_l100=:summerL100 WHERE id=:id")
    fun updateCluster(id: Long, label: String?, startLat: Double, startLon: Double, endLat: Double, endLon: Double, tripCount: Int, avgDurationSec: Float?, bestDurationSec: Int?, avgL100: Float?, winterL100: Float?, summerL100: Float?): Int
    @Query("SELECT * FROM route_clusters ORDER BY trip_count DESC")
    fun queryClusters(): List<RouteClusterEntity>
    @Query("UPDATE route_clusters SET trip_count=:tripCount, avg_duration_sec=:avgDurationSec, best_duration_sec=:bestDurationSec, avg_l100=:avgL100, winter_l100=:winterL100, summer_l100=:summerL100 WHERE id=:id")
    fun updateClusterStats(id: Long, tripCount: Int, avgDurationSec: Float?, bestDurationSec: Int?, avgL100: Float?, winterL100: Float?, summerL100: Float?)

    @Insert fun insertWheelRatio(entity: WheelRatioEntity): Long
    @Query("SELECT * FROM wheel_ratio_history WHERE is_calibration = 1 ORDER BY timestamp_ms DESC LIMIT 1")
    fun queryLatestWheelCalibration(): WheelRatioEntity?
    @Query("SELECT * FROM wheel_ratio_history WHERE is_calibration = 0 ORDER BY timestamp_ms DESC LIMIT 1")
    fun queryLatestWheelHistory(): WheelRatioEntity?
    @Query("SELECT * FROM wheel_ratio_history WHERE is_calibration = 0 ORDER BY timestamp_ms DESC LIMIT :limit")
    fun queryWheelHistory(limit: Int): List<WheelRatioEntity>

    @Insert fun insertContourEvent(entity: ContourEventEntity): Long
    @Query("SELECT * FROM contour_events WHERE id IN (SELECT MAX(id) FROM contour_events GROUP BY contour) ORDER BY timestamp_ms DESC")
    fun queryLatestContours(): List<ContourEventEntity>

    @RawQuery
    fun rawQuery(query: SupportSQLiteQuery): android.database.Cursor
}
