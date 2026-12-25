package com.c207.drive.journal.db

import android.content.Context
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
        fun open(
            context: Context,
            dbName: String = DB_NAME,
            allowMainThreadQueries: Boolean = false
        ): BoardJournalDatabase {
            val builder = Room.databaseBuilder(context, BoardJournalDatabase::class.java, dbName)
                .openHelperFactory(JournalOpenHelperFactory(context, dbName))
                .addMigrations(*BoardJournalMigrations.ALL)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        if (dbName != DB_NAME || !LegacyJournal.importIfPresent(context, db)) {
                            seedDefaultServiceItems(db)
                        }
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
