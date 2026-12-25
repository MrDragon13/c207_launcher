package com.c207.drive.journal.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.c207.drive.journal.ServiceItem

object BoardJournalMigrations {
    // No schema migrations needed for v5->v5. Keep explicit object so API is defined.
    val ALL: Array<Migration> = emptyArray()
}

object BoardJournalRoomBootstrap {
    private val expectedSchema: Map<String, Set<String>> = mapOf(
        "kv_state" to setOf("key", "value"),
        "trips" to setOf(
            "id", "started_at_ms", "ended_at_ms", "start_odo_km", "end_odo_km", "distance_km",
            "duration_sec", "moving_sec", "idle_sec", "avg_speed_kmh", "max_speed_kmh",
            "avg_rpm", "max_rpm", "max_coolant_c", "min_battery_v", "fuel_start_l",
            "fuel_end_l", "fuel_used_l", "avg_l100", "outside_temp_avg_c", "ac_share",
            "mean_gas_pct", "heavy_gas_share", "high_rpm_share", "coast_share",
            "cold_drive_km", "is_short_cold", "is_weekend", "hard_accel_count",
            "hard_brake_count", "wheel_slip_count", "lat_g_max", "speed_bins_json",
            "elev_gain_m", "elev_loss_m", "start_lat", "start_lon", "end_lat", "end_lon",
            "route_cluster_id", "calc_version", "ac_observed", "gas_observed",
            "started_after_boot_delay"
        ),
        "refuels" to setOf(
            "id", "timestamp_ms", "odometer_km", "liters_before", "liters_after",
            "liters_added", "distance_since_prev_km", "tank_l100", "price_per_liter",
            "total_cost", "note", "calc_version"
        ),
        "crank_events" to setOf(
            "id", "timestamp_ms", "rest_voltage_v", "min_crank_voltage_v",
            "crank_duration_ms", "alt_recovery_ms", "idle_load_min_v",
            "outside_temp_c", "coolant_start_c"
        ),
        "parking_sessions" to setOf(
            "id", "parked_at_ms", "woke_at_ms", "voltage_park_v", "voltage_wake_v",
            "duration_hours", "drain_mv_per_hour", "outside_temp_c"
        ),
        "warmup_events" to setOf(
            "id", "timestamp_ms", "start_coolant_c", "outside_temp_c", "sec_to_70c",
            "sec_to_85c", "km_to_85c", "steady_coolant_median_c"
        ),
        "accel_runs" to setOf(
            "id", "run_type", "timestamp_ms", "manual", "duration_ms", "split_30_ms",
            "split_60_ms", "split_80_ms", "distance_m", "peak_g", "outside_temp_c",
            "coolant_c", "fuel_l", "max_rpm", "avg_gas_pct", "ac_on", "slope_pct",
            "wheel_slip", "is_valid", "trace"
        ),
        "service_items" to setOf(
            "id", "name", "category", "last_date_ms", "last_odo_km", "last_engine_hours",
            "interval_km", "interval_hours", "interval_days", "use_assyst"
        ),
        "journal_entries" to setOf(
            "id", "timestamp_ms", "odometer_km", "category", "code", "title", "details", "cost"
        ),
        "route_clusters" to setOf(
            "id", "label", "start_lat", "start_lon", "end_lat", "end_lon", "trip_count",
            "avg_duration_sec", "best_duration_sec", "avg_l100", "winter_l100", "summer_l100"
        ),
        "wheel_ratio_history" to setOf(
            "id", "timestamp_ms", "odometer_km", "is_calibration", "ratio_fl", "ratio_fr",
            "ratio_rl", "ratio_rr", "front_rear_ratio", "gps_speed_ratio", "sample_count"
        ),
        "contour_events" to setOf(
            "id", "timestamp_ms", "odometer_km", "contour", "is_open"
        ),
    )

    private fun hasExpectedSchema(db: SQLiteDatabase): Boolean {
        val existingTables = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table'", null
        ).use { c ->
            buildSet {
                while (c.moveToNext()) add(c.getString(0))
            }
        }
        if (!existingTables.containsAll(expectedSchema.keys)) return false
        for ((table, expectedColumns) in expectedSchema) {
            val cols = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                val nameIdx = c.getColumnIndex("name")
                buildSet {
                    while (c.moveToNext()) {
                        if (nameIdx >= 0) add(c.getString(nameIdx))
                    }
                }
            }
            if (!cols.containsAll(expectedColumns)) return false
        }
        return true
    }

    fun ensureRoomIdentityIfNeeded(context: Context, dbName: String = BoardJournalDatabase.DB_NAME) {
        val file = context.getDatabasePath(dbName)
        if (!file.exists()) return
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val version = db.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            if (version != 5) return // not the expected legacy v5 DB; let Room report mismatch (no destructive fallback)
            val hasRoomMaster = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='room_master_table'", null
            ).use { it.moveToFirst() }
            if (hasRoomMaster) return
            if (!hasExpectedSchema(db)) return // incomplete/corrupt v5 schema; let Room handle validation
            // Non-destructive bootstrap ONLY for missing Room identity metadata on a verified v5 schema.
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '${BoardJournalDatabase.ROOM_IDENTITY_HASH}')"
            )
        }
    }
}

@Database(
    entities = [
        TripEntity::class, RefuelEntity::class, CrankEventEntity::class, ParkingSessionEntity::class,
        WarmupEventEntity::class, AccelRunEntity::class, ServiceItemEntity::class, JournalEntryEntity::class,
        RouteClusterEntity::class, WheelRatioEntity::class, ContourEventEntity::class, KvStateEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class BoardJournalDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao

    companion object {
        const val DB_NAME: String = "board_journal.db"
        // Must match the identity hash of THIS Room schema. Updated when schema changes.
        const val ROOM_IDENTITY_HASH: String = "7c5cbd9b573466f9e60509007b439c85"

        fun open(
            context: Context,
            dbName: String = DB_NAME,
            allowMainThreadQueries: Boolean = false
        ): BoardJournalDatabase {
            BoardJournalRoomBootstrap.ensureRoomIdentityIfNeeded(context, dbName)
            val builder = Room.databaseBuilder(context, BoardJournalDatabase::class.java, dbName)
                .addMigrations(*BoardJournalMigrations.ALL)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        seedDefaultServiceItems(db)
                    }
                })
            if (allowMainThreadQueries) {
                builder.allowMainThreadQueries()
            }
            return builder.build() // NO fallbackToDestructiveMigration*
        }

        private fun seedDefaultServiceItems(db: SupportSQLiteDatabase) {
            val defaults = listOf(
                ServiceItem(name = "Моторное масло и фильтр", category = "oil", intervalKm = 10000f, intervalHours = 250f, intervalDays = 365, useAssyst = true),
                ServiceItem(name = "Воздушный и салонный фильтры", category = "filter", intervalKm = 15000f, intervalDays = 365),
                ServiceItem(name = "Тормозная жидкость", category = "brake", intervalDays = 730),
                ServiceItem(name = "Свечи зажигания (M276)", category = "other", intervalKm = 60000f, intervalDays = 1460),
                ServiceItem(name = "Сезонный шиномонтаж", category = "tires", intervalDays = 180),
                ServiceItem(name = "Страховка (ОСАГО / КАСКО)", category = "insurance", intervalDays = 365)
            )
            defaults.forEach { item ->
                val cv = android.content.ContentValues().apply {
                    put("name", item.name)
                    put("category", item.category)
                    item.lastDateMs?.let { put("last_date_ms", it) }
                    item.lastOdoKm?.let { put("last_odo_km", it) }
                    item.lastEngineHours?.let { put("last_engine_hours", it) }
                    item.intervalKm?.let { put("interval_km", it) }
                    item.intervalHours?.let { put("interval_hours", it) }
                    item.intervalDays?.let { put("interval_days", it) }
                    put("use_assyst", if (item.useAssyst) 1 else 0)
                }
                db.insert("service_items", android.database.sqlite.SQLiteDatabase.CONFLICT_NONE, cv)
            }
        }
    }
}
