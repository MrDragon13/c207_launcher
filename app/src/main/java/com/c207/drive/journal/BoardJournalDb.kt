package com.c207.drive.journal

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

class BoardJournalDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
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
                gas_observed INTEGER NOT NULL DEFAULT 0,
                started_after_boot_delay INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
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
            )"""
        )
        db.execSQL(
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
            )"""
        )
        db.execSQL(
            """CREATE TABLE parking_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                parked_at_ms INTEGER NOT NULL,
                woke_at_ms INTEGER,
                voltage_park_v REAL,
                voltage_wake_v REAL,
                duration_hours REAL,
                drain_mv_per_hour REAL,
                outside_temp_c REAL
            )"""
        )
        db.execSQL(
            """CREATE TABLE warmup_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                start_coolant_c INTEGER,
                outside_temp_c REAL,
                sec_to_70c INTEGER,
                sec_to_85c INTEGER,
                km_to_85c REAL,
                steady_coolant_median_c REAL
            )"""
        )
        db.execSQL(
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
            )"""
        )
        db.execSQL(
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
            )"""
        )
        db.execSQL(
            """CREATE TABLE journal_entries (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                odometer_km REAL,
                category TEXT NOT NULL,
                code TEXT,
                title TEXT NOT NULL,
                details TEXT,
                cost REAL
            )"""
        )
        db.execSQL(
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
            )"""
        )
        db.execSQL(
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
            )"""
        )
        db.execSQL(
            """CREATE TABLE contour_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                odometer_km REAL,
                contour TEXT NOT NULL,
                is_open INTEGER NOT NULL
            )"""
        )
        db.execSQL("CREATE TABLE kv_state (key TEXT PRIMARY KEY, value TEXT NOT NULL)")

        db.execSQL("CREATE INDEX idx_trips_started ON trips(started_at_ms)")
        db.execSQL("CREATE INDEX idx_trips_cluster ON trips(route_cluster_id)")
        db.execSQL("CREATE INDEX idx_refuels_ts ON refuels(timestamp_ms)")
        db.execSQL("CREATE INDEX idx_accel_best ON accel_runs(run_type, is_valid, duration_ms)")
        db.execSQL("CREATE INDEX idx_wheel_odo ON wheel_ratio_history(odometer_km)")
        db.execSQL("CREATE INDEX idx_contour_ts ON contour_events(contour, timestamp_ms)")
        db.execSQL("CREATE INDEX idx_entries_ts ON journal_entries(timestamp_ms)")

        seedDefaultServiceItems(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE accel_runs ADD COLUMN trace TEXT")
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE trips ADD COLUMN calc_version INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE refuels ADD COLUMN calc_version INTEGER NOT NULL DEFAULT 1")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE trips ADD COLUMN ac_observed INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN gas_observed INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE trips ADD COLUMN started_after_boot_delay INTEGER NOT NULL DEFAULT 0")
        }
    }

    private fun seedDefaultServiceItems(db: SQLiteDatabase) {
        val defaults = listOf(
            ServiceItem(name = "Моторное масло и фильтр", category = "oil", intervalKm = 10000f, intervalHours = 250f, intervalDays = 365, useAssyst = true),
            ServiceItem(name = "Воздушный и салонный фильтры", category = "filter", intervalKm = 15000f, intervalDays = 365),
            ServiceItem(name = "Тормозная жидкость", category = "brake", intervalDays = 730),
            ServiceItem(name = "Свечи зажигания (M276)", category = "other", intervalKm = 60000f, intervalDays = 1460),
            ServiceItem(name = "Сезонный шиномонтаж", category = "tires", intervalDays = 180),
            ServiceItem(name = "Страховка (ОСАГО / КАСКО)", category = "insurance", intervalDays = 365)
        )
        defaults.forEach { db.insert("service_items", null, it.toValues()) }
    }

    fun getKv(key: String): String? =
        readableDatabase.rawQuery("SELECT value FROM kv_state WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    /**
     * One-time idempotent seed of the owner's constant historical service log
     * (`OwnerHistorySeed`). Never overwrites existing user data or updates.
     *
     * Also runs the one-time [repairOwnerHistoryOilDatesIfNeeded] so devices seeded by
     * older builds get the real oil dates without re-inserting or overwriting anything else.
     */
    fun seedOwnerHistoryIfEmpty() {
        if (getKv(OwnerHistorySeed.SEED_KV_KEY) != "1") {
            val existingCount = readableDatabase.rawQuery("SELECT COUNT(*) FROM journal_entries", null).use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            }
            if (existingCount > 0L) {
                putKv(OwnerHistorySeed.SEED_KV_KEY, "1")
            } else {
                transaction {
                    OwnerHistorySeed.toJournalEntries().forEach { entry ->
                        writableDatabase.insert("journal_entries", null, entry.toValues())
                    }
                    val currentItems = queryServiceItems()
                    OwnerHistorySeed.serviceUpdates.forEach { upd ->
                        val match = currentItems.firstOrNull { it.name.contains(upd.matchNameContains) } ?: return@forEach
                        val updated = match.copy(
                            lastDateMs = OwnerHistorySeed.parseDateMs(upd.dateIso),
                            lastOdoKm = upd.odometerKm
                        )
                        writableDatabase.update("service_items", updated.toValues(), "id = ?", arrayOf(updated.id.toString()))
                    }
                    val existingNames = currentItems.map { it.name }.toSet()
                    OwnerHistorySeed.extraServices.forEach { extra ->
                        if (extra.name !in existingNames) {
                            writableDatabase.insert("service_items", null, extra.toValues())
                        }
                    }
                    writableDatabase.insertWithOnConflict(
                        "kv_state", null,
                        ContentValues().apply {
                            put("key", OwnerHistorySeed.SEED_KV_KEY)
                            put("value", "1")
                        },
                        SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
            }
        }
        repairOwnerHistoryOilDatesIfNeeded()
    }

    /**
     * Targeted, idempotent repair for devices seeded by builds before the real oil dates were
     * known (`<= 73589c6`). Updates only rows/items that still match the legacy seed exactly
     * (synthetic timestamps + note, oil item with null date), so owner edits are never touched.
     */
    private fun repairOwnerHistoryOilDatesIfNeeded() {
        if (getKv(OwnerHistorySeed.OIL_DATES_REPAIR_KV_KEY) == "1") return
        transaction {
            val legacyEntries = readableDatabase.rawQuery(
                "SELECT * FROM journal_entries WHERE code = ?",
                arrayOf("HISTORY_IMPORT")
            ).use { c -> buildList { while (c.moveToNext()) add(c.toEntry()) } }
            legacyEntries.forEach { entry ->
                val fix = OwnerHistorySeed.legacyOilRepairFor(entry) ?: return@forEach
                writableDatabase.update(
                    "journal_entries",
                    ContentValues().apply {
                        put("timestamp_ms", fix.actualTimestampMs)
                        putNull("details")
                    },
                    "id = ?",
                    arrayOf(entry.id.toString())
                )
            }
            queryServiceItems().forEach { item ->
                val actualDateMs = OwnerHistorySeed.legacyOilServiceItemDateMs(item) ?: return@forEach
                writableDatabase.update(
                    "service_items",
                    ContentValues().apply { put("last_date_ms", actualDateMs) },
                    "id = ?",
                    arrayOf(item.id.toString())
                )
            }
            putKv(OwnerHistorySeed.OIL_DATES_REPAIR_KV_KEY, "1")
        }
    }

    fun putKv(key: String, value: String) {
        val cv = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        writableDatabase.insertWithOnConflict("kv_state", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun <T> transaction(block: () -> T): T {
        val database = writableDatabase
        database.beginTransaction()
        try {
            val result = block()
            database.setTransactionSuccessful()
            return result
        } finally {
            database.endTransaction()
        }
    }

    private val backupTables = listOf("trips", "refuels", "crank_events", "parking_sessions", "warmup_events",
        "accel_runs", "service_items", "journal_entries", "route_clusters", "wheel_ratio_history", "contour_events", "kv_state")

    fun exportBackup(): JSONObject = transaction {
        val tables = JSONObject()
        for (table in backupTables) {
            val rows = JSONArray()
            readableDatabase.query(table, null, null, null, null, null, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val row = JSONObject()
                    cursor.columnNames.forEachIndexed { index, name ->
                        val value: Any = when (cursor.getType(index)) {
                            Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                            Cursor.FIELD_TYPE_STRING -> cursor.getString(index)
                            else -> error("Unsupported backup column $name")
                        }
                        row.put(name, value)
                    }
                    rows.put(row)
                }
            }
            tables.put(table, rows)
        }
        JSONObject().put("format", "c207-journal-backup").put("version", DB_VERSION).put("tables", tables)
    }

    fun restoreBackup(backup: JSONObject) {
        val version = backup.optInt("version")
        require(backup.optString("format") == "c207-journal-backup" && version in 1..DB_VERSION) {
            "Несовместимый формат резервной копии"
        }
        val tables = backup.getJSONObject("tables")
        transaction {
            // Validate every incoming column against the actual schema before writing.
            for (table in backupTables) {
                val rows = tables.getJSONArray(table)
                val columns = readableDatabase.query(table, null, "0", null, null, null, null).use { it.columnNames.toSet() }
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    if (version < 2 && table == "accel_runs" && !row.has("trace")) row.put("trace", JSONObject.NULL)
                    if (version < 3 && table in listOf("trips", "refuels") && !row.has("calc_version")) row.put("calc_version", 1)
                    if (version < 4 && table == "trips") {
                        if (!row.has("ac_observed")) row.put("ac_observed", 0)
                        if (!row.has("gas_observed")) row.put("gas_observed", 0)
                    }
                    if (version < 5 && table == "trips") {
                        if (!row.has("started_after_boot_delay")) row.put("started_after_boot_delay", 0)
                    }
                    require(row.keys().asSequence().toSet() == columns) { "Неверная структура таблицы $table" }
                }
            }
            for (table in backupTables.asReversed()) writableDatabase.delete(table, null, null)
            for (table in backupTables) {
                val rows = tables.getJSONArray(table)
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val values = ContentValues()
                    for (key in row.keys()) {
                        when (val value = row.get(key)) {
                            JSONObject.NULL -> values.putNull(key)
                            is Number -> if (value is Int || value is Long) values.put(key, value.toLong()) else values.put(key, value.toDouble())
                            is String -> values.put(key, value)
                            else -> error("Unsupported backup value")
                        }
                    }
                    writableDatabase.insertOrThrow(table, null, values)
                }
            }
        }
        // A backup made by an older build still carries the legacy synthetic oil dates;
        // repair only those exact leftovers (new backups already carry the repair flag).
        repairOwnerHistoryOilDatesIfNeeded()
    }

    fun upsertTrip(trip: TripRecord): Long {
        val cv = trip.toValues()
        return if (trip.id > 0L) {
            writableDatabase.update("trips", cv, "id = ?", arrayOf(trip.id.toString()))
            trip.id
        } else {
            writableDatabase.insertOrThrow("trips", null, cv)
        }
    }

    fun queryTrips(limit: Int = 50): List<TripRecord> =
        readableDatabase.rawQuery(
            "SELECT * FROM trips ORDER BY started_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.toTrip()) } }

    fun queryTrip(id: Long): TripRecord? = readableDatabase.query("trips", null, "id = ?", arrayOf(id.toString()), null, null, null).use { c ->
        if (c.moveToFirst()) c.toTrip() else null
    }

    fun queryTripsSince(sinceMs: Long): List<TripRecord> = readableDatabase.query("trips", null, "started_at_ms >= ?", arrayOf(sinceMs.toString()), null, null, null).use { c ->
        buildList { while (c.moveToNext()) add(c.toTrip()) }
    }

    fun queryRouteTrips(clusterId: Long): List<TripRecord> = readableDatabase.query("trips", null, "route_cluster_id = ?", arrayOf(clusterId.toString()), null, null, "started_at_ms DESC", "200").use { c ->
        buildList { while (c.moveToNext()) add(c.toTrip()) }
    }

    fun queryTripsForRegression(limit: Int = 200): List<TripRecord> =
        readableDatabase.rawQuery(
            "SELECT * FROM trips WHERE calc_version >= 2 AND avg_l100 IS NOT NULL AND distance_km >= 10 ORDER BY started_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.toTrip()) } }

    fun periodStats(sinceMs: Long, excludedTripId: Long): JournalPeriodStats {
        val args = arrayOf(sinceMs.toString(), excludedTripId.toString())
        val base = readableDatabase.rawQuery("""
            SELECT COUNT(*), COALESCE(SUM(distance_km),0), COALESCE(SUM(duration_sec),0),
              SUM(CASE WHEN calc_version >= 2 AND avg_l100 IS NOT NULL AND distance_km > 0 THEN avg_l100 * distance_km END) /
                NULLIF(SUM(CASE WHEN calc_version >= 2 AND avg_l100 IS NOT NULL THEN distance_km END),0), MIN(started_at_ms)
            FROM trips WHERE started_at_ms >= ? AND id != ?
        """.trimIndent(), args).use { c ->
            c.moveToFirst()
            JournalPeriodStats(
                count = c.getInt(0),
                distanceKm = c.getFloat(1),
                durationSec = c.getLong(2),
                avgL100 = if (c.isNull(3)) null else c.getFloat(3),
                firstTripMs = if (c.isNull(4)) null else c.getLong(4)
            )
        }
        val sinceArg = arrayOf(sinceMs.toString())
        val costEntries = readableDatabase.rawQuery(
            "SELECT timestamp_ms, odometer_km, category, cost FROM journal_entries WHERE timestamp_ms >= ?",
            sinceArg
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(JournalCostAccounting.EntryRow(
                        timestampMs = c.getLong(0),
                        odometerKm = c.optFloat("odometer_km"),
                        category = c.getString(2),
                        cost = c.optFloat("cost")
                    ))
                }
            }
        }
        val costRefuels = readableDatabase.rawQuery(
            "SELECT timestamp_ms, odometer_km, total_cost FROM refuels WHERE timestamp_ms >= ?",
            sinceArg
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(JournalCostAccounting.RefuelRow(
                        timestampMs = c.getLong(0),
                        odometerKm = c.optFloat("odometer_km"),
                        totalCost = c.optFloat("total_cost")
                    ))
                }
            }
        }
        val costTrips = readableDatabase.rawQuery(
            "SELECT started_at_ms, ended_at_ms, start_odo_km, end_odo_km FROM trips " +
                "WHERE id != ? AND (started_at_ms >= ? OR ended_at_ms >= ?)",
            arrayOf(excludedTripId.toString(), sinceMs.toString(), sinceMs.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(JournalCostAccounting.TripRow(
                        startedAtMs = c.getLong(0),
                        endedAtMs = c.optLong("ended_at_ms"),
                        startOdoKm = c.optFloat("start_odo_km"),
                        endOdoKm = c.optFloat("end_odo_km")
                    ))
                }
            }
        }
        val cost = JournalCostAccounting.summarize(sinceMs, costEntries, costRefuels, costTrips)
        return base.copy(
            fuelCost = cost.fuelCost,
            serviceCost = cost.serviceCost,
            otherCost = cost.otherCost,
            purchaseCost = cost.purchaseCost,
            mileageKm = cost.mileageKm
        )
    }

    fun updateClusterStatistics(clusterId: Long) {
        val cv = readableDatabase.rawQuery("""
            SELECT COUNT(*), AVG(duration_sec), MIN(duration_sec),
                SUM(CASE WHEN calc_version >= 2 THEN avg_l100 * distance_km END) /
                    NULLIF(SUM(CASE WHEN calc_version >= 2 AND avg_l100 IS NOT NULL THEN distance_km END),0),
                SUM(CASE WHEN calc_version >= 2 AND outside_temp_avg_c <= 5 THEN avg_l100 * distance_km END) /
                    NULLIF(SUM(CASE WHEN calc_version >= 2 AND outside_temp_avg_c <= 5 AND avg_l100 IS NOT NULL THEN distance_km END),0),
                SUM(CASE WHEN calc_version >= 2 AND outside_temp_avg_c >= 15 THEN avg_l100 * distance_km END) /
                    NULLIF(SUM(CASE WHEN calc_version >= 2 AND outside_temp_avg_c >= 15 AND avg_l100 IS NOT NULL THEN distance_km END),0)
            FROM trips WHERE route_cluster_id = ?
        """.trimIndent(), arrayOf(clusterId.toString())).use { c ->
            c.moveToFirst()
            ContentValues().apply {
                put("trip_count", c.getInt(0))
                listOf("avg_duration_sec", "best_duration_sec", "avg_l100", "winter_l100", "summer_l100").forEachIndexed { index, name ->
                    if (c.isNull(index + 1)) putNull(name) else put(name, c.getDouble(index + 1))
                }
            }
        }
        writableDatabase.update("route_clusters", cv, "id = ?", arrayOf(clusterId.toString()))
    }

    fun insertRefuel(r: RefuelRecord): Long = writableDatabase.insert("refuels", null, r.toValues())

    fun updateRefuelPrice(id: Long, pricePerLiter: Float?, totalCost: Float?) {
        val cv = ContentValues().apply {
            if (pricePerLiter != null) put("price_per_liter", pricePerLiter) else putNull("price_per_liter")
            if (totalCost != null) put("total_cost", totalCost) else putNull("total_cost")
        }
        writableDatabase.update("refuels", cv, "id = ?", arrayOf(id.toString()))
    }

    fun correctRefuel(id: Long, liters: Int) {
        require(liters in 0..72)
        transaction {
            val record = readableDatabase.query("refuels", null, "id = ?", arrayOf(id.toString()), null, null, null).use { c ->
                if (c.moveToFirst()) c.toRefuel() else error("Заправка не найдена")
            }
            writableDatabase.update("refuels", ContentValues().apply {
                put("liters_added", liters)
                putNull("tank_l100")
                putOpt("total_cost", record.pricePerLiter?.times(liters))
                put("note", listOfNotNull(record.note, "Ручная корректировка: ${record.litersAdded} → $liters л").joinToString("; "))
            }, "id = ?", arrayOf(id.toString()))
            insertEntry(JournalEntry(timestampMs = System.currentTimeMillis(), odometerKm = record.odometerKm,
                category = "note", code = "REFUEL_CORRECTION", title = "Уточнение заправки ${record.litersAdded} → $liters л"))
        }
    }

    fun queryRefuels(limit: Int = 50): List<RefuelRecord> =
        readableDatabase.rawQuery(
            "SELECT * FROM refuels ORDER BY timestamp_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.toRefuel()) } }

    fun insertCrank(e: CrankEvent): Long = writableDatabase.insert("crank_events", null, e.toValues())

    fun queryCranks(limit: Int = 50): List<CrankEvent> =
        readableDatabase.rawQuery(
            "SELECT * FROM crank_events ORDER BY timestamp_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.toCrank()) } }

    fun insertParking(p: ParkingSession): Long = writableDatabase.insert("parking_sessions", null, p.toValues())

    fun queryParking(limit: Int = 30): List<ParkingSession> =
        readableDatabase.rawQuery(
            "SELECT * FROM parking_sessions ORDER BY parked_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.toParking()) } }

    fun insertWarmup(w: WarmupEvent): Long = writableDatabase.insert("warmup_events", null, w.toValues())

    fun queryWarmups(limit: Int = 40): List<WarmupEvent> =
        readableDatabase.rawQuery(
            "SELECT * FROM warmup_events ORDER BY timestamp_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.toWarmup()) } }

    fun insertAccelRun(r: AccelRun): Long = writableDatabase.insert("accel_runs", null, r.toValues())

    fun queryAccelRuns(limit: Int = 40): List<AccelRun> =
        readableDatabase.rawQuery(
            "SELECT * FROM accel_runs ORDER BY timestamp_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.toAccelRun()) } }

    fun bestAccelRunMs(runType: String): Int? =
        readableDatabase.rawQuery(
            "SELECT MIN(duration_ms) FROM accel_runs WHERE run_type = ? AND is_valid = 1 AND trace IS NOT NULL AND trace != ''",
            arrayOf(runType)
        ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getInt(0) else null }

    fun upsertServiceItem(item: ServiceItem): Long {
        val cv = item.toValues()
        return if (item.id > 0L) {
            writableDatabase.update("service_items", cv, "id = ?", arrayOf(item.id.toString()))
            item.id
        } else {
            writableDatabase.insert("service_items", null, cv)
        }
    }

    fun queryServiceItems(): List<ServiceItem> =
        readableDatabase.rawQuery("SELECT * FROM service_items ORDER BY id ASC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toServiceItem()) }
        }

    fun insertEntry(entry: JournalEntry): Long =
        writableDatabase.insert("journal_entries", null, entry.toValues())

    fun queryEntries(limit: Int = 60): List<JournalEntry> =
        readableDatabase.rawQuery(
            "SELECT * FROM journal_entries ORDER BY timestamp_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.toEntry()) } }

    fun upsertCluster(cluster: RouteCluster): Long {
        val cv = cluster.toValues()
        return if (cluster.id > 0L) {
            writableDatabase.update("route_clusters", cv, "id = ?", arrayOf(cluster.id.toString()))
            cluster.id
        } else {
            writableDatabase.insertOrThrow("route_clusters", null, cv)
        }
    }

    fun queryClusters(): List<RouteCluster> =
        readableDatabase.rawQuery("SELECT * FROM route_clusters ORDER BY trip_count DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toCluster()) }
        }

    fun insertWheelRatio(s: WheelRatioSample): Long =
        writableDatabase.insert("wheel_ratio_history", null, s.toValues())

    fun queryLatestWheelCalibration(): WheelRatioSample? =
        readableDatabase.rawQuery(
            "SELECT * FROM wheel_ratio_history WHERE is_calibration = 1 ORDER BY timestamp_ms DESC LIMIT 1",
            null
        ).use { c -> if (c.moveToFirst()) c.toWheelRatio() else null }

    fun queryLatestWheelHistory(): WheelRatioSample? = readableDatabase.rawQuery(
        "SELECT * FROM wheel_ratio_history WHERE is_calibration = 0 ORDER BY timestamp_ms DESC LIMIT 1", null
    ).use { c -> if (c.moveToFirst()) c.toWheelRatio() else null }

    fun queryWheelHistory(limit: Int = 30): List<WheelRatioSample> = readableDatabase.rawQuery(
        "SELECT * FROM wheel_ratio_history WHERE is_calibration = 0 ORDER BY timestamp_ms DESC LIMIT ?", arrayOf(limit.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(c.toWheelRatio()) } }

    fun insertContourEvent(e: ContourEvent): Long =
        writableDatabase.insert("contour_events", null, e.toValues())

    fun queryLatestContours(): Map<String, ContourEvent> {
        val map = LinkedHashMap<String, ContourEvent>()
        readableDatabase.rawQuery(
            "SELECT * FROM contour_events WHERE id IN (SELECT MAX(id) FROM contour_events GROUP BY contour) ORDER BY timestamp_ms DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val ev = c.toContour()
                if (!map.containsKey(ev.contour)) map[ev.contour] = ev
            }
        }
        return map
    }

    private fun ContentValues.putOpt(key: String, v: Float?) { if (v != null && v.isFinite()) put(key, v) else putNull(key) }
    private fun ContentValues.putOpt(key: String, v: Double?) { if (v != null && v.isFinite()) put(key, v) else putNull(key) }
    private fun ContentValues.putOpt(key: String, v: Int?) { if (v != null) put(key, v) else putNull(key) }
    private fun ContentValues.putOpt(key: String, v: Long?) { if (v != null) put(key, v) else putNull(key) }
    private fun ContentValues.putOptBool(key: String, v: Boolean?) { if (v != null) put(key, if (v) 1 else 0) else putNull(key) }

    private fun TripRecord.toValues() = ContentValues().apply {
        put("started_at_ms", startedAtMs)
        putOpt("ended_at_ms", endedAtMs)
        putOpt("start_odo_km", startOdoKm)
        putOpt("end_odo_km", endOdoKm)
        put("distance_km", distanceKm)
        put("duration_sec", durationSec)
        put("moving_sec", movingSec)
        put("idle_sec", idleSec)
        putOpt("avg_speed_kmh", avgSpeedKmh)
        putOpt("max_speed_kmh", maxSpeedKmh)
        putOpt("avg_rpm", avgRpm)
        putOpt("max_rpm", maxRpm)
        putOpt("max_coolant_c", maxCoolantC)
        putOpt("min_battery_v", minBatteryV)
        putOpt("fuel_start_l", fuelStartL)
        putOpt("fuel_end_l", fuelEndL)
        put("fuel_used_l", fuelUsedL)
        putOpt("avg_l100", avgL100)
        putOpt("outside_temp_avg_c", outsideTempAvgC)
        put("ac_share", acShare)
        put("mean_gas_pct", meanGasPct)
        put("heavy_gas_share", heavyGasShare)
        put("high_rpm_share", highRpmShare)
        put("coast_share", coastShare)
        put("cold_drive_km", coldDriveKm)
        put("is_short_cold", if (isShortCold) 1 else 0)
        put("is_weekend", if (isWeekend) 1 else 0)
        put("hard_accel_count", hardAccelCount)
        put("hard_brake_count", hardBrakeCount)
        put("wheel_slip_count", wheelSlipCount)
        putOpt("lat_g_max", latGMax)
        put("speed_bins_json", speedBins.toJson())
        putOpt("elev_gain_m", elevGainM)
        putOpt("elev_loss_m", elevLossM)
        putOpt("start_lat", startLat)
        putOpt("start_lon", startLon)
        putOpt("end_lat", endLat)
        putOpt("end_lon", endLon)
        putOpt("route_cluster_id", routeClusterId)
        put("calc_version", calculationVersion)
        put("ac_observed", if (acObserved) 1 else 0)
        put("gas_observed", if (gasObserved) 1 else 0)
        put("started_after_boot_delay", if (startedAfterBootDelay) 1 else 0)
    }

    private fun RefuelRecord.toValues() = ContentValues().apply {
        put("timestamp_ms", timestampMs)
        put("odometer_km", odometerKm)
        put("liters_before", litersBefore)
        put("liters_after", litersAfter)
        put("liters_added", litersAdded)
        putOpt("distance_since_prev_km", distanceSincePrevKm)
        putOpt("tank_l100", tankL100)
        putOpt("price_per_liter", pricePerLiter)
        putOpt("total_cost", totalCost)
        put("note", note)
        put("calc_version", calculationVersion)
    }

    private fun CrankEvent.toValues() = ContentValues().apply {
        put("timestamp_ms", timestampMs)
        putOpt("rest_voltage_v", restVoltageV)
        putOpt("min_crank_voltage_v", minCrankVoltageV)
        putOpt("crank_duration_ms", crankDurationMs)
        putOpt("alt_recovery_ms", altRecoveryMs)
        putOpt("idle_load_min_v", idleLoadMinV)
        putOpt("outside_temp_c", outsideTempC)
        putOpt("coolant_start_c", coolantStartC)
    }

    private fun ParkingSession.toValues() = ContentValues().apply {
        put("parked_at_ms", parkedAtMs)
        putOpt("woke_at_ms", wokeAtMs)
        putOpt("voltage_park_v", voltageParkV)
        putOpt("voltage_wake_v", voltageWakeV)
        putOpt("duration_hours", durationHours)
        putOpt("drain_mv_per_hour", drainMvPerHour)
        putOpt("outside_temp_c", outsideTempC)
    }

    private fun WarmupEvent.toValues() = ContentValues().apply {
        put("timestamp_ms", timestampMs)
        put("start_coolant_c", startCoolantC)
        putOpt("outside_temp_c", outsideTempC)
        putOpt("sec_to_70c", secTo70c)
        putOpt("sec_to_85c", secTo85c)
        putOpt("km_to_85c", kmTo85c)
        putOpt("steady_coolant_median_c", steadyCoolantMedianC)
    }

    private fun AccelRun.toValues() = ContentValues().apply {
        put("run_type", runType)
        put("timestamp_ms", timestampMs)
        put("manual", if (manual) 1 else 0)
        put("duration_ms", durationMs)
        putOpt("split_30_ms", split30Ms)
        putOpt("split_60_ms", split60Ms)
        putOpt("split_80_ms", split80Ms)
        putOpt("distance_m", distanceM)
        putOpt("peak_g", peakG)
        putOpt("outside_temp_c", outsideTempC)
        putOpt("coolant_c", coolantC)
        putOpt("fuel_l", fuelL)
        putOpt("max_rpm", maxRpm)
        putOpt("avg_gas_pct", avgGasPct)
        putOptBool("ac_on", acOn)
        putOpt("slope_pct", slopePct)
        put("wheel_slip", if (wheelSlip) 1 else 0)
        put("is_valid", if (isValid) 1 else 0)
        put("trace", trace.joinToString(";") { "${it.elapsedMs},${it.speedKmh},${it.accelerationG}" })
    }

    private fun ServiceItem.toValues() = ContentValues().apply {
        put("name", name)
        put("category", category)
        putOpt("last_date_ms", lastDateMs)
        putOpt("last_odo_km", lastOdoKm)
        putOpt("last_engine_hours", lastEngineHours)
        putOpt("interval_km", intervalKm)
        putOpt("interval_hours", intervalHours)
        putOpt("interval_days", intervalDays)
        put("use_assyst", if (useAssyst) 1 else 0)
    }

    private fun JournalEntry.toValues() = ContentValues().apply {
        put("timestamp_ms", timestampMs)
        putOpt("odometer_km", odometerKm)
        put("category", category)
        put("code", code)
        put("title", title)
        put("details", details)
        putOpt("cost", cost)
    }

    private fun RouteCluster.toValues() = ContentValues().apply {
        put("label", label)
        put("start_lat", startLat)
        put("start_lon", startLon)
        put("end_lat", endLat)
        put("end_lon", endLon)
        put("trip_count", tripCount)
        putOpt("avg_duration_sec", avgDurationSec)
        putOpt("best_duration_sec", bestDurationSec)
        putOpt("avg_l100", avgL100)
        putOpt("winter_l100", winterL100)
        putOpt("summer_l100", summerL100)
    }

    private fun WheelRatioSample.toValues() = ContentValues().apply {
        put("timestamp_ms", timestampMs)
        put("odometer_km", odometerKm)
        put("is_calibration", if (isCalibration) 1 else 0)
        put("ratio_fl", ratioFl)
        put("ratio_fr", ratioFr)
        put("ratio_rl", ratioRl)
        put("ratio_rr", ratioRr)
        put("front_rear_ratio", frontRearRatio)
        putOpt("gps_speed_ratio", gpsSpeedRatio)
        put("sample_count", sampleCount)
    }

    private fun ContourEvent.toValues() = ContentValues().apply {
        put("timestamp_ms", timestampMs)
        putOpt("odometer_km", odometerKm)
        put("contour", contour)
        put("is_open", if (isOpen) 1 else 0)
    }

    private fun Cursor.optFloat(col: String): Float? = getColumnIndex(col).let { if (it >= 0 && !isNull(it)) getFloat(it) else null }
    private fun Cursor.optDouble(col: String): Double? = getColumnIndex(col).let { if (it >= 0 && !isNull(it)) getDouble(it) else null }
    private fun Cursor.optInt(col: String): Int? = getColumnIndex(col).let { if (it >= 0 && !isNull(it)) getInt(it) else null }
    private fun Cursor.optLong(col: String): Long? = getColumnIndex(col).let { if (it >= 0 && !isNull(it)) getLong(it) else null }
    private fun Cursor.optStr(col: String): String? = getColumnIndex(col).let { if (it >= 0 && !isNull(it)) getString(it) else null }

    private fun Cursor.toTrip() = TripRecord(
        id = getLong(getColumnIndexOrThrow("id")),
        startedAtMs = getLong(getColumnIndexOrThrow("started_at_ms")),
        endedAtMs = optLong("ended_at_ms"),
        startOdoKm = optFloat("start_odo_km"),
        endOdoKm = optFloat("end_odo_km"),
        distanceKm = optFloat("distance_km") ?: 0f,
        durationSec = optInt("duration_sec") ?: 0,
        movingSec = optInt("moving_sec") ?: 0,
        idleSec = optInt("idle_sec") ?: 0,
        avgSpeedKmh = optFloat("avg_speed_kmh"),
        maxSpeedKmh = optFloat("max_speed_kmh"),
        avgRpm = optFloat("avg_rpm"),
        maxRpm = optInt("max_rpm"),
        maxCoolantC = optInt("max_coolant_c"),
        minBatteryV = optFloat("min_battery_v"),
        fuelStartL = optInt("fuel_start_l"),
        fuelEndL = optInt("fuel_end_l"),
        fuelUsedL = optFloat("fuel_used_l") ?: 0f,
        avgL100 = optFloat("avg_l100"),
        outsideTempAvgC = optFloat("outside_temp_avg_c"),
        acShare = optFloat("ac_share") ?: 0f,
        meanGasPct = optFloat("mean_gas_pct") ?: 0f,
        heavyGasShare = optFloat("heavy_gas_share") ?: 0f,
        highRpmShare = optFloat("high_rpm_share") ?: 0f,
        coastShare = optFloat("coast_share") ?: 0f,
        coldDriveKm = optFloat("cold_drive_km") ?: 0f,
        isShortCold = (optInt("is_short_cold") ?: 0) != 0,
        isWeekend = (optInt("is_weekend") ?: 0) != 0,
        hardAccelCount = optInt("hard_accel_count") ?: 0,
        hardBrakeCount = optInt("hard_brake_count") ?: 0,
        wheelSlipCount = optInt("wheel_slip_count") ?: 0,
        latGMax = optFloat("lat_g_max"),
        speedBins = SpeedBins.fromJson(optStr("speed_bins_json")),
        elevGainM = optFloat("elev_gain_m"),
        elevLossM = optFloat("elev_loss_m"),
        startLat = optDouble("start_lat"),
        startLon = optDouble("start_lon"),
        endLat = optDouble("end_lat"),
        endLon = optDouble("end_lon"),
        routeClusterId = optLong("route_cluster_id"),
        calculationVersion = optInt("calc_version") ?: 1,
        acObserved = (optInt("ac_observed") ?: 0) != 0,
        gasObserved = (optInt("gas_observed") ?: 0) != 0,
        startedAfterBootDelay = (optInt("started_after_boot_delay") ?: 0) != 0
    )

    private fun Cursor.toRefuel() = RefuelRecord(
        id = getLong(getColumnIndexOrThrow("id")),
        timestampMs = getLong(getColumnIndexOrThrow("timestamp_ms")),
        odometerKm = getFloat(getColumnIndexOrThrow("odometer_km")),
        litersBefore = getInt(getColumnIndexOrThrow("liters_before")),
        litersAfter = getInt(getColumnIndexOrThrow("liters_after")),
        litersAdded = getInt(getColumnIndexOrThrow("liters_added")),
        distanceSincePrevKm = optFloat("distance_since_prev_km"),
        tankL100 = optFloat("tank_l100"),
        pricePerLiter = optFloat("price_per_liter"),
        totalCost = optFloat("total_cost"),
        note = optStr("note"),
        calculationVersion = optInt("calc_version") ?: 1
    )

    private fun Cursor.toCrank() = CrankEvent(
        id = getLong(getColumnIndexOrThrow("id")),
        timestampMs = getLong(getColumnIndexOrThrow("timestamp_ms")),
        restVoltageV = optFloat("rest_voltage_v"),
        minCrankVoltageV = optFloat("min_crank_voltage_v"),
        crankDurationMs = optInt("crank_duration_ms"),
        altRecoveryMs = optInt("alt_recovery_ms"),
        idleLoadMinV = optFloat("idle_load_min_v"),
        outsideTempC = optFloat("outside_temp_c"),
        coolantStartC = optInt("coolant_start_c")
    )

    private fun Cursor.toParking() = ParkingSession(
        id = getLong(getColumnIndexOrThrow("id")),
        parkedAtMs = getLong(getColumnIndexOrThrow("parked_at_ms")),
        wokeAtMs = optLong("woke_at_ms"),
        voltageParkV = optFloat("voltage_park_v"),
        voltageWakeV = optFloat("voltage_wake_v"),
        durationHours = optFloat("duration_hours"),
        drainMvPerHour = optFloat("drain_mv_per_hour"),
        outsideTempC = optFloat("outside_temp_c")
    )

    private fun Cursor.toWarmup() = WarmupEvent(
        id = getLong(getColumnIndexOrThrow("id")),
        timestampMs = getLong(getColumnIndexOrThrow("timestamp_ms")),
        startCoolantC = getInt(getColumnIndexOrThrow("start_coolant_c")),
        outsideTempC = optFloat("outside_temp_c"),
        secTo70c = optInt("sec_to_70c"),
        secTo85c = optInt("sec_to_85c"),
        kmTo85c = optFloat("km_to_85c"),
        steadyCoolantMedianC = optFloat("steady_coolant_median_c")
    )

    private fun Cursor.toAccelRun() = AccelRun(
        id = getLong(getColumnIndexOrThrow("id")),
        runType = getString(getColumnIndexOrThrow("run_type")),
        timestampMs = getLong(getColumnIndexOrThrow("timestamp_ms")),
        manual = getInt(getColumnIndexOrThrow("manual")) != 0,
        durationMs = getInt(getColumnIndexOrThrow("duration_ms")),
        split30Ms = optInt("split_30_ms"),
        split60Ms = optInt("split_60_ms"),
        split80Ms = optInt("split_80_ms"),
        distanceM = optFloat("distance_m"),
        peakG = optFloat("peak_g"),
        outsideTempC = optFloat("outside_temp_c"),
        coolantC = optInt("coolant_c"),
        fuelL = optInt("fuel_l"),
        maxRpm = optInt("max_rpm"),
        avgGasPct = optFloat("avg_gas_pct"),
        acOn = optInt("ac_on")?.let { it != 0 },
        slopePct = optFloat("slope_pct"),
        wheelSlip = (optInt("wheel_slip") ?: 0) != 0,
        isValid = (optInt("is_valid") ?: 1) != 0,
        trace = optStr("trace")?.split(';')?.mapNotNull { item ->
            val fields = item.split(',')
            if (fields.size != 3) null else {
                val t = fields[0].toIntOrNull(); val speed = fields[1].toFloatOrNull(); val g = fields[2].toFloatOrNull()
                if (t != null && t >= 0 && speed != null && speed.isFinite() && g != null && g.isFinite()) AccelPoint(t, speed, g) else null
            }
        }.orEmpty()
    )

    private fun Cursor.toServiceItem() = ServiceItem(
        id = getLong(getColumnIndexOrThrow("id")),
        name = getString(getColumnIndexOrThrow("name")),
        category = getString(getColumnIndexOrThrow("category")),
        lastDateMs = optLong("last_date_ms"),
        lastOdoKm = optFloat("last_odo_km"),
        lastEngineHours = optFloat("last_engine_hours"),
        intervalKm = optFloat("interval_km"),
        intervalHours = optFloat("interval_hours"),
        intervalDays = optInt("interval_days"),
        useAssyst = (optInt("use_assyst") ?: 0) != 0
    )

    private fun Cursor.toEntry() = JournalEntry(
        id = getLong(getColumnIndexOrThrow("id")),
        timestampMs = getLong(getColumnIndexOrThrow("timestamp_ms")),
        odometerKm = optFloat("odometer_km"),
        category = getString(getColumnIndexOrThrow("category")),
        code = optStr("code"),
        title = getString(getColumnIndexOrThrow("title")),
        details = optStr("details"),
        cost = optFloat("cost")
    )

    private fun Cursor.toCluster() = RouteCluster(
        id = getLong(getColumnIndexOrThrow("id")),
        label = optStr("label") ?: "Маршрут",
        startLat = getDouble(getColumnIndexOrThrow("start_lat")),
        startLon = getDouble(getColumnIndexOrThrow("start_lon")),
        endLat = getDouble(getColumnIndexOrThrow("end_lat")),
        endLon = getDouble(getColumnIndexOrThrow("end_lon")),
        tripCount = optInt("trip_count") ?: 0,
        avgDurationSec = optFloat("avg_duration_sec"),
        bestDurationSec = optInt("best_duration_sec"),
        avgL100 = optFloat("avg_l100"),
        winterL100 = optFloat("winter_l100"),
        summerL100 = optFloat("summer_l100")
    )

    private fun Cursor.toWheelRatio() = WheelRatioSample(
        id = getLong(getColumnIndexOrThrow("id")),
        timestampMs = getLong(getColumnIndexOrThrow("timestamp_ms")),
        odometerKm = getFloat(getColumnIndexOrThrow("odometer_km")),
        isCalibration = (optInt("is_calibration") ?: 0) != 0,
        ratioFl = getFloat(getColumnIndexOrThrow("ratio_fl")),
        ratioFr = getFloat(getColumnIndexOrThrow("ratio_fr")),
        ratioRl = getFloat(getColumnIndexOrThrow("ratio_rl")),
        ratioRr = getFloat(getColumnIndexOrThrow("ratio_rr")),
        frontRearRatio = getFloat(getColumnIndexOrThrow("front_rear_ratio")),
        gpsSpeedRatio = optFloat("gps_speed_ratio"),
        sampleCount = getInt(getColumnIndexOrThrow("sample_count"))
    )

    private fun Cursor.toContour() = ContourEvent(
        id = getLong(getColumnIndexOrThrow("id")),
        timestampMs = getLong(getColumnIndexOrThrow("timestamp_ms")),
        odometerKm = optFloat("odometer_km"),
        contour = getString(getColumnIndexOrThrow("contour")),
        isOpen = (optInt("is_open") ?: 0) != 0
    )

    companion object {
        const val DB_NAME = "c207_journal.db"
        const val DB_VERSION = 5
    }
}
