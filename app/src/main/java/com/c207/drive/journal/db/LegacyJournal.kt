package com.c207.drive.journal.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/** Keep disk access on the journal worker, even when Hilt creates the DAO on the UI thread. */
internal class JournalOpenHelperFactory(
    private val context: Context,
    private val name: String
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val delegate = FrameworkSQLiteOpenHelperFactory().create(configuration)
        return object : SupportSQLiteOpenHelper by delegate {
            private val prepared by lazy { LegacyJournal.prepareExisting(context, name) }

            override val writableDatabase: SupportSQLiteDatabase
                get() {
                    prepared
                    return delegate.writableDatabase
                }

            override val readableDatabase: SupportSQLiteDatabase
                get() {
                    prepared
                    return delegate.readableDatabase
                }
        }
    }
}

internal object LegacyJournal {
    const val NAME = "c207_journal.db"
    val tables = listOf(
        "trips", "refuels", "crank_events", "parking_sessions", "warmup_events",
        "accel_runs", "service_items", "journal_entries", "route_clusters",
        "wheel_ratio_history", "contour_events", "kv_state"
    )

    // Room calls onCreate inside SQLiteOpenHelper's creation transaction. A failure (including
    // incompatible NULLs) rolls back the schema, all rows and marker. The source stays intact.
    fun importIfPresent(context: Context, target: SupportSQLiteDatabase): Boolean {
        val source = context.getDatabasePath(NAME)
        if (!source.exists()) return false
        check(target.inTransaction())
        SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READONLY, { }).use { legacy ->
            check(legacy.version == 5 && legacy.isDatabaseIntegrityOk) { "Invalid legacy journal" }
            for (table in tables) {
                val expected = target.query("SELECT * FROM $table LIMIT 0").use { it.columnNames.toSet() }
                legacy.rawQuery("SELECT * FROM $table", null).use { rows ->
                    check(rows.columnNames.toSet() == expected) { "Unexpected columns in $table" }
                    var copied = 0L
                    while (rows.moveToNext()) {
                        val values = ContentValues()
                        rows.columnNames.forEachIndexed { index, column ->
                            when (rows.getType(index)) {
                                Cursor.FIELD_TYPE_NULL -> values.putNull(column)
                                Cursor.FIELD_TYPE_INTEGER -> values.put(column, rows.getLong(index))
                                Cursor.FIELD_TYPE_FLOAT -> values.put(column, rows.getDouble(index))
                                Cursor.FIELD_TYPE_BLOB -> values.put(column, rows.getBlob(index))
                                else -> values.put(column, rows.getString(index))
                            }
                        }
                        target.insert(table, SQLiteDatabase.CONFLICT_ABORT, values)
                        copied++
                    }
                    target.query("SELECT COUNT(*) FROM $table").use {
                        check(it.moveToFirst() && it.getLong(0) == copied)
                    }
                }
            }
        }
        target.execSQL("CREATE TABLE c207_legacy_import (version INTEGER PRIMARY KEY)")
        target.execSQL("INSERT INTO c207_legacy_import VALUES (5)")
        target.query("PRAGMA integrity_check").use { check(it.moveToFirst() && it.getString(0) == "ok") }
        return true
    }

    /** Early builds also accepted hand-renamed v5 files. Rebuild them using the actual Room
     * DDL in a single transaction. Never assert a Room identity based only on column names. */
    fun prepareExisting(context: Context, name: String) {
        val file = context.getDatabasePath(name)
        if (!file.exists() || file.length() == 0L) return
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE, { }).use { db ->
            if (db.version != 5) return
            fun exists(table: String) = DatabaseUtils.longForQuery(
                db, "SELECT count(*) FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)
            ) == 1L
            if (exists("room_master_table") && db.rawQuery("PRAGMA table_info(trips)", null).use { c ->
                var legacy = false
                while (c.moveToNext()) if (c.getString(1) == "distance_km") legacy = c.getInt(3) == 0
                !legacy
            }) return
            if (!tables.all(::exists)) return
            val template = Room.inMemoryDatabaseBuilder(context, BoardJournalDatabase::class.java).build()
            try {
                val schema = template.openHelper.writableDatabase
                val columns = tables.associateWith { table ->
                    schema.query("SELECT * FROM $table LIMIT 0").use { it.columnNames.toList() }
                }
                for ((table, names) in columns) {
                    db.rawQuery("SELECT * FROM $table LIMIT 0", null).use {
                        if (it.columnNames.toSet() != names.toSet()) return
                    }
                }
                db.beginTransaction()
                try {
                    for ((table, names) in columns) {
                        val fields = names.joinToString(",") { "`$it`" }
                        db.execSQL("ALTER TABLE $table RENAME TO old_$table")
                        schema.query("SELECT sql FROM sqlite_master WHERE name='$table'").use {
                            check(it.moveToFirst())
                            db.execSQL(it.getString(0))
                        }
                        db.execSQL("INSERT INTO $table ($fields) SELECT $fields FROM old_$table")
                        db.execSQL("DROP TABLE old_$table")
                    }
                    schema.query("SELECT sql FROM sqlite_master WHERE type='index' AND sql IS NOT NULL").use {
                        while (it.moveToNext()) db.execSQL(it.getString(0))
                    }
                    db.execSQL("DROP TABLE IF EXISTS room_master_table")
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } finally {
                template.close()
            }
        }
    }
}
