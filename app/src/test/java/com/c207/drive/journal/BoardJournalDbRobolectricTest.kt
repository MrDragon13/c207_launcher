package com.c207.drive.journal

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.c207.drive.journal.db.BoardJournalDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardJournalDbRobolectricTest {

    private fun openRepo(context: Context, name: String = BoardJournalDatabase.DB_NAME): JournalRepository {
        val db = BoardJournalDatabase.open(context, name)
        return JournalRepository(db, db.journalDao())
    }

    @Test fun `fresh database round-trips a trip`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
        val repo = openRepo(context)
        val id = repo.upsertTrip(TripRecord(startedAtMs = 1_000L, endedAtMs = 2_000L, distanceKm = 12f))
        assertTrue(id > 0L)
        assertEquals(12f, repo.queryTrip(id)!!.distanceKm, 0.001f)
        repo.close()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
    }

    @Test fun `v5 database opens via repository and stores boot delay flag`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
        val path = context.getDatabasePath(BoardJournalDatabase.DB_NAME)
        path.parentFile?.mkdirs()
        val old = SQLiteDatabase.openOrCreateDatabase(path, null)
        old.execSQL("PRAGMA user_version=5")
        LEGACY_V5_DDL.forEach { old.execSQL(it) }
        old.close()

        val repo = openRepo(context)
        val id = repo.upsertTrip(
            TripRecord(startedAtMs = 1_000L, endedAtMs = 2_000L, startedAfterBootDelay = true)
        )
        assertTrue(id > 0L)
        assertTrue(repo.queryTrip(id)!!.startedAfterBootDelay)
        assertEquals(5, repo.exportBackup().getInt("version"))
        repo.close()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
    }

    @Test fun `v4 backup without boot delay restores with false default`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
        val repo = openRepo(context)
        val id = repo.upsertTrip(
            TripRecord(startedAtMs = 1_000L, endedAtMs = 2_000L, startedAfterBootDelay = true)
        )
        val backup = repo.exportBackup()
        backup.put("version", 4)
        val trips = backup.getJSONObject("tables").getJSONArray("trips")
        for (i in 0 until trips.length()) {
            trips.getJSONObject(i).remove("started_after_boot_delay")
        }
        repo.restoreBackup(backup)
        val restored = repo.queryTrip(id)!!
        assertFalse(restored.startedAfterBootDelay)
        repo.close()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
    }

    @Test fun `seed updates only exact default service items and ignores decoy substring`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
        val repo = openRepo(context)
        val decoyId = repo.upsertServiceItem(
            ServiceItem(name = "Замена масла турбо-дизель", category = "oil")
        )
        repo.seedOwnerHistoryIfEmpty()
        val items = repo.queryServiceItems()
        val oil = items.first { it.name == "Моторное масло и фильтр" }
        assertEquals(OwnerHistorySeed.parseDateMs("2025-08-21"), oil.lastDateMs)
        assertEquals(113319f, oil.lastOdoKm!!, 0.001f)
        val decoy = items.first { it.id == decoyId }
        assertNull(decoy.lastDateMs)
        assertNull(decoy.lastOdoKm)
        val brake = items.first { it.name == "Тормозная жидкость" }
        assertEquals(OwnerHistorySeed.parseDateMs("2020-10-11"), brake.lastDateMs)
        assertEquals(71400f, brake.lastOdoKm!!, 0.001f)
        repo.close()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
    }

    @Test fun `seed skips an earlier decoy substring item when the exact item comes later`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
        val repo = openRepo(context)
        // Fresh DB has no default seeded rows from legacy SQLiteOpenHelper; seedOwnerHistoryIfEmpty()
        // handles its own logic. Recreate the specific ordering case by inserting decoy then exact.
        // Remove any exact item that might exist by using a direct SQL on the opened Room DB.
        // (No pre-existing default rows in fresh Room DB.)
        repo.close()
        val db = BoardJournalDatabase.open(context, BoardJournalDatabase.DB_NAME)
        db.openHelper.writableDatabase.execSQL("DELETE FROM service_items WHERE name = ?", arrayOf<Any?>("Моторное масло и фильтр"))
        db.close()

        val repo2 = openRepo(context)
        val decoyId = repo2.upsertServiceItem(
            ServiceItem(name = "Замена масла турбо-дизель", category = "oil")
        )
        val exactId = repo2.upsertServiceItem(
            ServiceItem(name = "Моторное масло и фильтр", category = "oil")
        )
        repo2.seedOwnerHistoryIfEmpty()
        val items = repo2.queryServiceItems()
        val exact = items.first { it.id == exactId }
        assertEquals(OwnerHistorySeed.parseDateMs("2025-08-21"), exact.lastDateMs)
        assertEquals(113319f, exact.lastOdoKm!!, 0.001f)
        val decoy = items.first { it.id == decoyId }
        assertNull(decoy.lastDateMs)
        assertNull(decoy.lastOdoKm)
        repo2.close()
        context.deleteDatabase(BoardJournalDatabase.DB_NAME)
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
