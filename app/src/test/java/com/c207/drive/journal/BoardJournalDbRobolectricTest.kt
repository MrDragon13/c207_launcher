package com.c207.drive.journal

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardJournalDbRobolectricTest {
    @Test fun `fresh database round-trips a trip`() {
        val context = RuntimeEnvironment.getApplication()
        val db = BoardJournalDb(context)
        val id = db.upsertTrip(TripRecord(startedAtMs = 1_000L, endedAtMs = 2_000L, distanceKm = 12f))
        assertTrue(id > 0L)
        assertEquals(12f, db.queryTrip(id)!!.distanceKm, 0.001f)
        db.close()
        context.deleteDatabase("c207_journal.db")
    }

    @Test fun `v4 database upgrades to v5 and stores boot delay flag`() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("c207_journal.db")
        val path = context.getDatabasePath("c207_journal.db")
        path.parentFile?.mkdirs()
        val old = SQLiteDatabase.openOrCreateDatabase(path, null)
        old.execSQL(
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
        old.version = 4
        old.close()

        val db = BoardJournalDb(context)
        val id = db.upsertTrip(
            TripRecord(startedAtMs = 1_000L, endedAtMs = 2_000L, startedAfterBootDelay = true)
        )
        assertTrue(id > 0L)
        assertTrue(db.queryTrip(id)!!.startedAfterBootDelay)
        assertEquals(5, db.readableDatabase.version)
        db.close()
        context.deleteDatabase("c207_journal.db")
    }

    @Test fun `v4 backup without boot delay restores with false default`() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("c207_journal.db")
        val db = BoardJournalDb(context)
        val id = db.upsertTrip(
            TripRecord(startedAtMs = 1_000L, endedAtMs = 2_000L, startedAfterBootDelay = true)
        )
        val backup = db.exportBackup()
        backup.put("version", 4)
        val trips = backup.getJSONObject("tables").getJSONArray("trips")
        for (i in 0 until trips.length()) {
            trips.getJSONObject(i).remove("started_after_boot_delay")
        }
        db.restoreBackup(backup)
        val restored = db.queryTrip(id)!!
        assertFalse(restored.startedAfterBootDelay)
        db.close()
        context.deleteDatabase("c207_journal.db")
    }

    @Test fun `seed updates only exact default service items and ignores decoy substring`() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("c207_journal.db")
        val db = BoardJournalDb(context)
        val decoyId = db.upsertServiceItem(
            ServiceItem(name = "Моторное масло премиум-дубль", category = "oil")
        )
        db.seedOwnerHistoryIfEmpty()
        val items = db.queryServiceItems()
        val oil = items.first { it.name == "Моторное масло и фильтр" }
        assertEquals(OwnerHistorySeed.parseDateMs("2025-08-21"), oil.lastDateMs)
        assertEquals(113319f, oil.lastOdoKm!!, 0.001f)
        val decoy = items.first { it.id == decoyId }
        assertNull(decoy.lastDateMs)
        assertNull(decoy.lastOdoKm)
        val brake = items.first { it.name == "Тормозная жидкость" }
        assertEquals(OwnerHistorySeed.parseDateMs("2020-10-11"), brake.lastDateMs)
        assertEquals(71400f, brake.lastOdoKm!!, 0.001f)
        db.close()
        context.deleteDatabase("c207_journal.db")
    }

    @Test fun `seed skips an earlier decoy substring item when the exact item comes later`() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("c207_journal.db")
        val db = BoardJournalDb(context)
        db.writableDatabase.delete("service_items", "name = ?", arrayOf("Моторное масло и фильтр"))
        val decoyId = db.upsertServiceItem(
            ServiceItem(name = "Моторное масло премиум-дубль", category = "oil")
        )
        val exactId = db.upsertServiceItem(
            ServiceItem(name = "Моторное масло и фильтр", category = "oil")
        )
        db.seedOwnerHistoryIfEmpty()
        val items = db.queryServiceItems()
        val exact = items.first { it.id == exactId }
        assertEquals(OwnerHistorySeed.parseDateMs("2025-08-21"), exact.lastDateMs)
        assertEquals(113319f, exact.lastOdoKm!!, 0.001f)
        val decoy = items.first { it.id == decoyId }
        assertNull(decoy.lastDateMs)
        assertNull(decoy.lastOdoKm)
        db.close()
        context.deleteDatabase("c207_journal.db")
    }
}
