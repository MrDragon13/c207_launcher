package com.c207.drive.settings

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

object SettingsKeys {
    val SETTINGS_JSON = stringPreferencesKey("settings_json")
    val RECENT_APPS = stringPreferencesKey("recent_apps")
    val PINNED_APPS = stringPreferencesKey("pinned_apps")
    val HOST_IMPORT_ROLLBACK = stringPreferencesKey("host_import_rollback")
    fun useCount(pkg: String) = longPreferencesKey("use_count_$pkg")
}

private const val LEGACY_PREFS_NAME = "c207_drive_settings"
private const val DATASTORE_NAME = "c207_drive_settings_ds"

private val Context.driveSettingsStore by preferencesDataStore(
    name = DATASTORE_NAME,
    produceMigrations = { ctx -> listOf(LegacyPrefsMigration(ctx)) }
)

fun driveSettingsDataStore(context: Context): DataStore<Preferences> = context.driveSettingsStore

internal fun testDataStore(context: Context, name: String): DataStore<Preferences> =
    androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
        migrations = listOf(LegacyPrefsMigration(context)),
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        produceFile = { context.preferencesDataStoreFile(name) }
    )

class LegacyPrefsMigration(private val context: Context) : DataMigration<Preferences> {
    private val legacy by lazy {
        context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
    }

    override suspend fun shouldMigrate(currentData: Preferences): Boolean {
        if (currentData.asMap().isNotEmpty()) return false
        return legacy.all.isNotEmpty()
    }

    override suspend fun migrate(currentData: Preferences): Preferences {
        val all = legacy.all
        if (all.isEmpty()) return currentData
        val mutable = currentData.toMutablePreferences()
        (all["settings_json"] as? String)?.let { mutable[SettingsKeys.SETTINGS_JSON] = it }
        (all["recent_apps"] as? String)?.let { mutable[SettingsKeys.RECENT_APPS] = it }
        (all["pinned_apps"] as? String)?.let { mutable[SettingsKeys.PINNED_APPS] = it }
        (all["host_import_rollback"] as? String)?.let { mutable[SettingsKeys.HOST_IMPORT_ROLLBACK] = it }
        for ((k, v) in all) {
            if (k.startsWith("use_count_") && v is Long) {
                mutable[SettingsKeys.useCount(k.removePrefix("use_count_"))] = v
            } else if (k.startsWith("use_count_") && v is Int) {
                mutable[SettingsKeys.useCount(k.removePrefix("use_count_"))] = v.toLong()
            }
        }
        return mutable
    }

    override suspend fun cleanUp() {
        // No destructive migration: do not delete legacy prefs in-place.
        // DataStore marks migration complete only after a successful write.
    }
}
