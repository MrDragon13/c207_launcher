package com.c207.drive.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val order = Mutex()

    // Enqueue on the caller thread so UI edits and ACC barriers cannot overtake one another.
    fun enqueue(transform: (DriveSettings) -> DriveSettings): Deferred<Boolean> =
        writes.async(start = CoroutineStart.UNDISPATCHED) {
            runSuspendBool { update(transform) }
        }

    suspend fun flush() = order.withLock { load() }

    suspend fun recoverHostImport(): Boolean = order.withLock {
        val previous = pendingHostImport() ?: return@withLock true
        finishHostImport(previous)
    }

    suspend fun importWithPlacement(candidate: DriveSettings, place: suspend () -> Boolean): Boolean =
        order.withLock {
            val previous = load()
            val staged = runSuspendBool {
                dataStore.edit { it[SettingsKeys.HOST_IMPORT_ROLLBACK] = DriveSettingsCodec.toJson(previous) }
            }
            if (!staged) return@withLock false
            var committed = false
            try {
                committed = place() && finishHostImport(candidate)
                committed
            } finally {
                if (!committed) withContext(NonCancellable) { finishHostImport(previous) }
            }
        }

    val settings: Flow<DriveSettings>
        get() = settingsFlow()

    fun settingsFlow(): Flow<DriveSettings> =
        dataStore.data.map { prefs -> decodeSettings(prefs) }

    suspend fun update(transform: (DriveSettings) -> DriveSettings) = order.withLock {
        dataStore.edit { prefs ->
            val current = decodeSettings(prefs)
            prefs[SettingsKeys.SETTINGS_JSON] = DriveSettingsCodec.toJson(transform(current))
        }
        Unit
    }

    suspend fun load(): DriveSettings = settingsFlow().first()

    suspend fun save(settings: DriveSettings) {
        dataStore.edit { it[SettingsKeys.SETTINGS_JSON] = DriveSettingsCodec.toJson(settings) }
    }

    // Durable/awaited commit-equivalent; no fire-and-forget.
    suspend fun saveConfirmed(settings: DriveSettings): Boolean = runSuspendBool {
        dataStore.edit { it[SettingsKeys.SETTINGS_JSON] = DriveSettingsCodec.toJson(settings) }
    }

    suspend fun recordRecentApp(packageName: String) {
        // Migrate logic from DriveSettingsStore.recordRecentApp.
        // DataStore.edit() is an awaited, durable write (returns after disk persistence),
        // so this preserves the synchronous durability contract of the old SharedPreferences.commit().
        dataStore.edit { prefs ->
            val key = SettingsKeys.useCount(packageName)
            prefs[key] = ((prefs[key] ?: 0L) + 1L).coerceAtMost(1_000_000L)
            val current = (prefs[SettingsKeys.RECENT_APPS].orEmpty()).split('|').filter(String::isNotBlank)
            val next = (listOf(packageName) + current).distinct().take(4)
            prefs[SettingsKeys.RECENT_APPS] = next.joinToString("|")
        }
    }

    suspend fun appUseCount(packageName: String): Long =
        dataStore.data.first()[SettingsKeys.useCount(packageName)] ?: 0L

    suspend fun appUseCounts(): Map<String, Long> =
        dataStore.data.first().asMap().entries.mapNotNull { (k, v) ->
            val name = k.name
            val count = v as? Long ?: return@mapNotNull null
            if (name.startsWith("use_count_")) name.removePrefix("use_count_") to count else null
        }.toMap()

    suspend fun recentApps(): List<String> =
        (dataStore.data.first()[SettingsKeys.RECENT_APPS].orEmpty())
            .split('|').filter(String::isNotBlank)

    suspend fun pinnedApps(): List<String> =
        (dataStore.data.first()[SettingsKeys.PINNED_APPS].orEmpty())
            .split('|').filter(String::isNotBlank).distinct()

    suspend fun hostImportRollbackJson(): String? =
        dataStore.data.first()[SettingsKeys.HOST_IMPORT_ROLLBACK]

    suspend fun clearHostImportRollback() {
        dataStore.edit { it.remove(SettingsKeys.HOST_IMPORT_ROLLBACK) }
    }

    // Compatibility aliases / call-site parity with existing DriveSettingsStore semantics.
    suspend fun pendingHostImport(): DriveSettings? =
        hostImportRollbackJson()?.let { DriveSettingsCodec.fromJson(it) }

    suspend fun pendingHostImportJson(): String? = hostImportRollbackJson()

    suspend fun finishHostImport(): Boolean = runSuspendBool {
        clearHostImportRollback()
    }

    suspend fun finishHostImport(rollback: DriveSettings?): Boolean = runSuspendBool {
        dataStore.edit { prefs ->
            prefs.remove(SettingsKeys.HOST_IMPORT_ROLLBACK)
            if (rollback != null) {
                prefs[SettingsKeys.SETTINGS_JSON] = DriveSettingsCodec.toJson(rollback)
            }
        }
    }

    private inline fun runSuspendBool(block: () -> Unit): Boolean =
        try {
            block()
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }

    companion object {
        private val testSeq = java.util.concurrent.atomic.AtomicInteger(0)

        fun createForTest(context: Context): SettingsRepository =
            SettingsRepository(
                testDataStore(context, "c207_drive_settings_ds_test_${testSeq.incrementAndGet()}")
            )
    }

    private fun decodeSettings(prefs: Preferences): DriveSettings {
        val raw = prefs[SettingsKeys.SETTINGS_JSON]
            ?: return freshInstallDefault().withLegacyPinnedApps(prefs)
        val loaded = DriveSettingsCodec.fromJson(raw, DriveSettings())
        return if (loaded.favoritePackages == null) loaded.withLegacyPinnedApps(prefs) else loaded
    }

    private fun DriveSettings.withLegacyPinnedApps(prefs: Preferences): DriveSettings {
        val legacy = (prefs[SettingsKeys.PINNED_APPS].orEmpty())
            .split('|').filter(String::isNotBlank).distinct()
        return if (favoritePackages == null && legacy.isNotEmpty()) copy(favoritePackages = legacy) else this
    }

    // Matches DriveSettingsStore.load() no-json default exactly.
    private fun freshInstallDefault(): DriveSettings = DriveSettings(
        cockpitTheme = com.c207.drive.ui.theme.CockpitTheme.MODERN,
        cockpitAppearance = com.c207.drive.ui.theme.CockpitAppearance.NIGHT,
        musicArtworkBackground = true,
        musicArtworkBlur = true,
        musicBackgroundTexture = true
    )
}

