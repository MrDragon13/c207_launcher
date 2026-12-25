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
            // Non-destructive bootstrap ONLY for missing Room identity metadata.
            // Use the exact Room schema identity hash for this Room schema (from generated Room implementation / schema export).
            // Do not drop/rewrite app tables; do not add fallbackToDestructiveMigration.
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
    exportSchema = false
)
abstract class BoardJournalDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao

    companion object {
        const val DB_NAME: String = "board_journal.db"
        // Must match the identity hash of THIS Room schema. Updated when schema changes.
        const val ROOM_IDENTITY_HASH: String = "7c5cbd9b573466f9e60509007b439c85"

        fun open(context: Context, dbName: String = DB_NAME): BoardJournalDatabase {
            BoardJournalRoomBootstrap.ensureRoomIdentityIfNeeded(context, dbName)
            return Room.databaseBuilder(context, BoardJournalDatabase::class.java, dbName)
                .addMigrations(*BoardJournalMigrations.ALL)
                .allowMainThreadQueries()
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        seedDefaultServiceItems(db)
                    }
                })
                .build() // NO fallbackToDestructiveMigration*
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
