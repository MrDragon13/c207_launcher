package com.c207.drive.journal.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
@RunWith(RobolectricTestRunner::class)
class BoardJournalRoomMigrationTest {
    @Test
    fun opensLegacyV5DatabaseCreatedByLegacySchemaWithoutDataLoss() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "board_journal.db"
        ctx.deleteDatabase(name)

        // BINDING: create a REAL v5 DB fixture WITHOUT importing BoardJournalDb (test must survive BoardJournalDb.kt deletion).
        // Copy the v5 CREATE TABLE/INDEX statements from BoardJournalDb.kt into a test fixture constant or test resource
        // before deleting BoardJournalDb.kt. Keep this test permanently as the migration/parity proof.
        val db = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath(name), null)
        db.execSQL("PRAGMA user_version=5")
        LEGACY_V5_DDL.forEach { db.execSQL(it) } // LEGACY_V5_DDL = exact DDL copied from BoardJournalDb.kt (all 12 tables + indexes)
        // NOTE: legacy DB has no room_master_table identity hash. The open() implementation must handle this
        // non-destructively (pre-open bootstrap/wrapper) if Room rejects identity metadata; this test must cover that case.
        db.execSQL("INSERT INTO kv_state(key,value) VALUES('seed','1')")
        // Minimal valid inserts matching actual legacy schema.
        db.execSQL(
            "INSERT INTO trips(started_at_ms, distance_km, duration_sec, moving_sec, idle_sec) VALUES(1000, 1.0, 100, 100, 0)"
        )
        db.execSQL(
            "INSERT INTO journal_entries(timestamp_ms, category, title) VALUES(1500,'trip','test')"
        )
        db.close()

        val room = BoardJournalDatabase.open(ctx, name) // adapt to actual Room DB class name if different; no destructive fallback inside open()
        try {
            val tables = room.openHelper.writableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type='table' ORDER BY name"
            ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            // Real legacy v5 tables (from BoardJournalDb.kt):
            listOf(
                "trips", "refuels", "crank_events", "parking_sessions", "warmup_events",
                "accel_runs", "service_items", "journal_entries", "route_clusters",
                "wheel_ratio_history", "contour_events", "kv_state"
            ).forEach { assertTrue("missing table $it", tables.contains(it)) }

            // Verify read path on migrated/opened legacy DB via raw SQL (adapt to DAO methods if added).
            room.openHelper.readableDatabase.query("SELECT value FROM kv_state WHERE key='seed'").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("1", c.getString(0))
            }
            room.openHelper.readableDatabase.query("SELECT COUNT(*) FROM trips").use { c ->
                assertTrue(c.moveToFirst()); assertTrue(c.getInt(0) >= 1)
            }
            room.openHelper.readableDatabase.query("SELECT COUNT(*) FROM journal_entries").use { c ->
                assertTrue(c.moveToFirst()); assertTrue(c.getInt(0) >= 1)
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun productionOpenImportsRealMainFileOnceAndCanRetryAnInterruptedCopy() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = LegacyJournal.NAME
        ctx.deleteDatabase(name)
        ctx.deleteDatabase(BoardJournalDatabase.DB_NAME)
        val file = ctx.getDatabasePath(name)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.version = 5
            LEGACY_V5_DDL.forEach { db.execSQL(it) }
            db.execSQL("INSERT INTO trips(id,started_at_ms,distance_km) VALUES(37,1000,3.5)")
            db.execSQL("INSERT INTO kv_state VALUES('active_trip_id','37')")
            db.execSQL("INSERT INTO journal_entries(timestamp_ms,category,title) VALUES(1,'trip','C207')")
            db.execSQL("INSERT INTO trips(id,started_at_ms,distance_km) VALUES(38,2000,NULL)")
        }
        val failed = BoardJournalDatabase.open(ctx)
        try {
            assertTrue(runCatching { failed.openHelper.writableDatabase }.isFailure)
            assertTrue(file.exists())
        } finally {
            failed.close()
        }
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            it.execSQL("UPDATE trips SET distance_km=4.5 WHERE id=38")
        }
        repeat(2) {
            val room = BoardJournalDatabase.open(ctx)
            try {
                val db = room.openHelper.writableDatabase
                db.query("SELECT count(*),sum(distance_km) FROM trips").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(2, it.getInt(0))
                    assertEquals(8.0, it.getDouble(1), 0.0)
                }
                db.query("SELECT value FROM kv_state WHERE key='active_trip_id'").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("37", it.getString(0))
                }
                db.query("SELECT title FROM journal_entries").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("C207", it.getString(0))
                }
            } finally {
                room.close()
            }
        }
        assertTrue(file.exists())
        ctx.deleteDatabase(name)
        ctx.deleteDatabase(BoardJournalDatabase.DB_NAME)
    }

    companion object {
        // Exact v5 DDL copied from BoardJournalDb.kt (all 12 tables + indexes). Keep in sync with legacy schema.
        private val LEGACY_V5_DDL = listOf(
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
                gas_observed INTEGER NOT NULL DEFAULT 0,
                started_after_boot_delay INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE refuels (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                odometer_km REAL NOT NULL,
                liters_before INTEGER NOT NULL,
                liters_after INTEGER NOT NULL,
                liters_added INTEGER NOT NULL,
                distance_since_prev_km REAL,
                tank_l100 REAL,
                price_per_liter REAL,
                total_cost REAL,
                note TEXT,
                calc_version INTEGER NOT NULL DEFAULT 2
            )""",
            """CREATE TABLE crank_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                rest_voltage_v REAL,
                min_crank_voltage_v REAL,
                crank_duration_ms INTEGER,
                alt_recovery_ms INTEGER,
                idle_load_min_v REAL,
                outside_temp_c REAL,
                coolant_start_c INTEGER
            )""",
            """CREATE TABLE parking_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                parked_at_ms INTEGER NOT NULL,
                woke_at_ms INTEGER,
                voltage_park_v REAL,
                voltage_wake_v REAL,
                duration_hours REAL,
                drain_mv_per_hour REAL,
                outside_temp_c REAL
            )""",
            """CREATE TABLE warmup_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                start_coolant_c INTEGER NOT NULL,
                outside_temp_c REAL,
                sec_to_70c INTEGER,
                sec_to_85c INTEGER,
                km_to_85c REAL,
                steady_coolant_median_c REAL
            )""",
            """CREATE TABLE accel_runs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                run_type TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                manual INTEGER NOT NULL,
                duration_ms INTEGER NOT NULL,
                split_30_ms INTEGER,
                split_60_ms INTEGER,
                split_80_ms INTEGER,
                distance_m REAL,
                peak_g REAL,
                outside_temp_c REAL,
                coolant_c INTEGER,
                fuel_l INTEGER,
                max_rpm INTEGER,
                avg_gas_pct REAL,
                ac_on INTEGER,
                slope_pct REAL,
                wheel_slip INTEGER DEFAULT 0,
                is_valid INTEGER DEFAULT 1,
                trace TEXT
            )""",
            """CREATE TABLE service_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                category TEXT NOT NULL,
                last_date_ms INTEGER,
                last_odo_km REAL,
                last_engine_hours REAL,
                interval_km REAL,
                interval_hours REAL,
                interval_days INTEGER,
                use_assyst INTEGER DEFAULT 0
            )""",
            """CREATE TABLE journal_entries (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                odometer_km REAL,
                category TEXT NOT NULL,
                code TEXT,
                title TEXT NOT NULL,
                details TEXT,
                cost REAL
            )""",
            """CREATE TABLE route_clusters (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                label TEXT,
                start_lat REAL NOT NULL,
                start_lon REAL NOT NULL,
                end_lat REAL NOT NULL,
                end_lon REAL NOT NULL,
                trip_count INTEGER DEFAULT 0,
                avg_duration_sec REAL,
                best_duration_sec INTEGER,
                avg_l100 REAL,
                winter_l100 REAL,
                summer_l100 REAL
            )""",
            """CREATE TABLE wheel_ratio_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                odometer_km REAL NOT NULL,
                is_calibration INTEGER DEFAULT 0,
                ratio_fl REAL NOT NULL,
                ratio_fr REAL NOT NULL,
                ratio_rl REAL NOT NULL,
                ratio_rr REAL NOT NULL,
                front_rear_ratio REAL NOT NULL,
                gps_speed_ratio REAL,
                sample_count INTEGER NOT NULL
            )""",
            """CREATE TABLE contour_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                odometer_km REAL,
                contour TEXT NOT NULL,
                is_open INTEGER NOT NULL
            )""",
            "CREATE TABLE kv_state (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
            "CREATE INDEX idx_trips_started ON trips(started_at_ms)",
            "CREATE INDEX idx_trips_cluster ON trips(route_cluster_id)",
            "CREATE INDEX idx_refuels_ts ON refuels(timestamp_ms)",
            "CREATE INDEX idx_accel_best ON accel_runs(run_type, is_valid, duration_ms)",
            "CREATE INDEX idx_wheel_odo ON wheel_ratio_history(odometer_km)",
            "CREATE INDEX idx_contour_ts ON contour_events(contour, timestamp_ms)",
            "CREATE INDEX idx_entries_ts ON journal_entries(timestamp_ms)"
        )
    }
}

