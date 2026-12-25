package com.c207.drive.journal.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardJournalRoomBootstrapTest {

    private fun hasRoomMasterTable(context: Context, dbName: String): Boolean {
        val file = context.getDatabasePath(dbName)
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='room_master_table'",
                null
            ).use { it.moveToFirst() }
        }
    }

    @Test
    fun missingTable_doesNotStampRoomIdentityHash() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "bootstrap_missing_table.db"
        ctx.deleteDatabase(name)
        val path = ctx.getDatabasePath(name)
        path.parentFile?.mkdirs()

        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("PRAGMA user_version=5")
            db.execSQL("CREATE TABLE kv_state (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        }

        LegacyJournal.prepareExisting(ctx, name)
        assertFalse(
            "Missing tables must prevent stamping room_master_table",
            hasRoomMasterTable(ctx, name)
        )
        ctx.deleteDatabase(name)
    }

    @Test
    fun missingColumn_doesNotStampRoomIdentityHash() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "bootstrap_missing_column.db"
        ctx.deleteDatabase(name)
        val path = ctx.getDatabasePath(name)
        path.parentFile?.mkdirs()

        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("PRAGMA user_version=5")
            // trips missing started_after_boot_delay
            db.execSQL(
                """CREATE TABLE trips (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    started_at_ms INTEGER NOT NULL,
                    ended_at_ms INTEGER,
                    start_odo_km REAL,
                    end_odo_km REAL,
                    distance_km REAL DEFAULT 0,
                    duration_sec INTEGER DEFAULT 0,
                    moving_sec INTEGER DEFAULT 0,
                    idle_sec INTEGER DEFAULT 0,
                    avg_speed_kmh REAL,
                    max_speed_kmh REAL,
                    avg_rpm REAL,
                    max_rpm INTEGER,
                    max_coolant_c INTEGER,
                    min_battery_v REAL,
                    fuel_start_l INTEGER,
                    fuel_end_l INTEGER,
                    fuel_used_l REAL DEFAULT 0,
                    avg_l100 REAL,
                    outside_temp_avg_c REAL,
                    ac_share REAL DEFAULT 0,
                    mean_gas_pct REAL DEFAULT 0,
                    heavy_gas_share REAL DEFAULT 0,
                    high_rpm_share REAL DEFAULT 0,
                    coast_share REAL DEFAULT 0,
                    cold_drive_km REAL DEFAULT 0,
                    is_short_cold INTEGER DEFAULT 0,
                    is_weekend INTEGER DEFAULT 0,
                    hard_accel_count INTEGER DEFAULT 0,
                    hard_brake_count INTEGER DEFAULT 0,
                    wheel_slip_count INTEGER DEFAULT 0,
                    lat_g_max REAL,
                    speed_bins_json TEXT,
                    elev_gain_m REAL,
                    elev_loss_m REAL,
                    start_lat REAL, start_lon REAL,
                    end_lat REAL, end_lon REAL,
                    route_cluster_id INTEGER,
                    calc_version INTEGER NOT NULL DEFAULT 2,
                    ac_observed INTEGER NOT NULL DEFAULT 0,
                    gas_observed INTEGER NOT NULL DEFAULT 0
                )"""
            )
            db.execSQL("CREATE TABLE refuels (id INTEGER PRIMARY KEY AUTOINCREMENT, timestamp_ms INTEGER NOT NULL, odometer_km REAL NOT NULL, liters_before INTEGER NOT NULL, liters_after INTEGER NOT NULL, liters_added INTEGER NOT NULL, distance_since_prev_km REAL, tank_l100 REAL, price_per_liter REAL, total_cost REAL, note TEXT, calc_version INTEGER NOT NULL DEFAULT 2)")
            db.execSQL("CREATE TABLE crank_events (id INTEGER PRIMARY KEY AUTOINCREMENT, timestamp_ms INTEGER NOT NULL, rest_voltage_v REAL, min_crank_voltage_v REAL, crank_duration_ms INTEGER, alt_recovery_ms INTEGER, idle_load_min_v REAL, outside_temp_c REAL, coolant_start_c INTEGER)")
            db.execSQL("CREATE TABLE parking_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, parked_at_ms INTEGER NOT NULL, woke_at_ms INTEGER, voltage_park_v REAL, voltage_wake_v REAL, duration_hours REAL, drain_mv_per_hour REAL, outside_temp_c REAL)")
            db.execSQL("CREATE TABLE warmup_events (id INTEGER PRIMARY KEY AUTOINCREMENT, timestamp_ms INTEGER NOT NULL, start_coolant_c INTEGER NOT NULL, outside_temp_c REAL, sec_to_70c INTEGER, sec_to_85c INTEGER, km_to_85c REAL, steady_coolant_median_c REAL)")
            db.execSQL("CREATE TABLE accel_runs (id INTEGER PRIMARY KEY AUTOINCREMENT, run_type TEXT NOT NULL, timestamp_ms INTEGER NOT NULL, manual INTEGER NOT NULL, duration_ms INTEGER NOT NULL, split_30_ms INTEGER, split_60_ms INTEGER, split_80_ms INTEGER, distance_m REAL, peak_g REAL, outside_temp_c REAL, coolant_c INTEGER, fuel_l INTEGER, max_rpm INTEGER, avg_gas_pct REAL, ac_on INTEGER, slope_pct REAL, wheel_slip INTEGER DEFAULT 0, is_valid INTEGER DEFAULT 1, trace TEXT)")
            db.execSQL("CREATE TABLE service_items (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, category TEXT NOT NULL, last_date_ms INTEGER, last_odo_km REAL, last_engine_hours REAL, interval_km REAL, interval_hours REAL, interval_days INTEGER, use_assyst INTEGER DEFAULT 0)")
            db.execSQL("CREATE TABLE journal_entries (id INTEGER PRIMARY KEY AUTOINCREMENT, timestamp_ms INTEGER NOT NULL, odometer_km REAL, category TEXT NOT NULL, code TEXT, title TEXT NOT NULL, details TEXT, cost REAL)")
            db.execSQL("CREATE TABLE route_clusters (id INTEGER PRIMARY KEY AUTOINCREMENT, label TEXT, start_lat REAL NOT NULL, start_lon REAL NOT NULL, end_lat REAL NOT NULL, end_lon REAL NOT NULL, trip_count INTEGER DEFAULT 0, avg_duration_sec REAL, best_duration_sec INTEGER, avg_l100 REAL, winter_l100 REAL, summer_l100 REAL)")
            db.execSQL("CREATE TABLE wheel_ratio_history (id INTEGER PRIMARY KEY AUTOINCREMENT, timestamp_ms INTEGER NOT NULL, odometer_km REAL NOT NULL, is_calibration INTEGER DEFAULT 0, ratio_fl REAL NOT NULL, ratio_fr REAL NOT NULL, ratio_rl REAL NOT NULL, ratio_rr REAL NOT NULL, front_rear_ratio REAL NOT NULL, gps_speed_ratio REAL, sample_count INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE contour_events (id INTEGER PRIMARY KEY AUTOINCREMENT, timestamp_ms INTEGER NOT NULL, odometer_km REAL, contour TEXT NOT NULL, is_open INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE kv_state (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        }

        LegacyJournal.prepareExisting(ctx, name)
        assertFalse(
            "Missing column must prevent stamping room_master_table",
            hasRoomMasterTable(ctx, name)
        )
        ctx.deleteDatabase(name)
    }

    @Test
    fun completeSchema_isValidatedByRoomBeforeWritingIdentity() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "bootstrap_complete.db"
        ctx.deleteDatabase(name)
        val db = BoardJournalDatabase.open(ctx, name, allowMainThreadQueries = true)
        db.openHelper.writableDatabase.query("SELECT 1").close()
        db.close()

        // Strip room_master_table to simulate legacy v5 DB with full schema
        val path = ctx.getDatabasePath(name)
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DROP TABLE room_master_table")
        }

        LegacyJournal.prepareExisting(ctx, name)
        assertFalse(hasRoomMasterTable(ctx, name))
        val reopened = BoardJournalDatabase.open(ctx, name)
        reopened.openHelper.writableDatabase.query("SELECT 1").close()
        reopened.close()
        assertTrue(hasRoomMasterTable(ctx, name))
        ctx.deleteDatabase(name)
    }
}
