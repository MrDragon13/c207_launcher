# Redesign Plan 04 ? Storage, DI, Hygiene

> Extracted for Task 32 (Part 4 Task 8) verification commit. Source: `docs/superpowers/plans/2026-12-24-redesign-master-plan.md` (Part 4 section).

## Part 4 ? Storage, DI, Hygiene (Plan 04)

_Source: `2026-12-24-redesign-plan-04-storage-di-hygiene.md`_

**Binding reconciliation (overrides slice text on conflict):** follow "Cross-Slice API Reconciliation" and "MainActivity End-State Per Part". Migrate all `c207_drive_settings` keys (`settings_json`, `recent_apps`, `pinned_apps`, `host_import_rollback`, `use_count_*`), preserve durable-confirm semantics, do not use Room destructive fallback, prove real v5 DB fixture (DDL copied, no BoardJournalDb import) opens before deleting `BoardJournalDb.kt`; keep fixture test permanent; convert existing `C207DriveApp` (no second class), standardize on KSP (no kapt), and replace raw Thread/Executor shims with owned coroutine/scheduler abstractions. Before deleting legacy objects, run call-site inventory (`rg`).

## File Structure

- Modify: `app/src/main/java/com/c207/drive/app/C207DriveApp.kt` - convert the existing Part 1 app class to `@HiltAndroidApp` (same class/file; no second app class). Preserve debug diagnostics owner wiring.
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/LifecycleBound.kt` — small lifecycle contract used by runtime-owned components.
- Create: `app/src/main/java/com/c207/drive/di/AppModule.kt` — app-level bindings (clock, coroutine dispatchers/scope, IO executor where still needed).
- Create: `app/src/main/java/com/c207/drive/di/StorageModule.kt` — DataStore, Room DB, DAO, repository bindings.
- Create: `app/src/main/java/com/c207/drive/di/SystemModule.kt` — system adapter bindings (`SysVarProbe`, Wi-Fi ADB, backup manager).
- Create: `app/src/main/java/com/c207/drive/settings/SettingsRepository.kt` — settings read/write/fuel-toggle/usage-counter API.
- Create: `app/src/main/java/com/c207/drive/settings/SettingsDataStore.kt` — DataStore schema, defaults, SharedPreferences migration.
- Create: `app/src/main/java/com/c207/drive/system/SysVarAdapter.kt` — injectable read-only SysVar probe (replaces `SysVarProbe` object).
- Create: `app/src/main/java/com/c207/drive/system/WifiAdbAdapter.kt` — injectable Wi-Fi ADB adapter (replaces `WifiAdbController` object).
- Create: `app/src/main/java/com/c207/drive/system/SettingsBackupManager.kt` — injectable backup/import manager (replaces `SettingsBackup` object).
- Create: `app/src/main/java/com/c207/drive/journal/db/BoardJournalDatabase.kt` — Room database.
- Create: `app/src/main/java/com/c207/drive/journal/db/JournalEntities.kt` — Room entities matching existing `board_journal.db` schema.
- Create: `app/src/main/java/com/c207/drive/journal/db/JournalDao.kt` — DAO queries used by journal service.
- Create: `app/src/main/java/com/c207/drive/journal/JournalRepository.kt` — repository boundary over Room DAO + transactions + backup/export helpers.
- Create: `app/src/test/java/com/c207/drive/settings/SettingsDataStoreMigrationTest.kt` — prefs->DataStore migration and fuel-toggle persistence.
- Create: `app/src/test/java/com/c207/drive/journal/db/BoardJournalRoomMigrationTest.kt` — Room opens/migrates legacy DB.
- Create: `app/src/test/java/com/c207/drive/di/CriticalNoBangTest.kt` — no-`!!`/no-forbidden-singleton guard for critical packages.
- Create: `tools/check-utf8.ps1` — UTF-8/BOM/mojibake guard script.
- Modify: `build.gradle.kts` — Hilt plugin version.
- Modify: `app/build.gradle.kts` - KSP/Hilt/Room/DataStore/coroutines deps, test options (no kapt).
- Modify: `app/src/main/AndroidManifest.xml` — register `C207DriveApp`.
- Modify: `app/src/main/java/com/c207/drive/settings/DriveSettings.kt` — add `showFuelLiters` codec field.
- Modify: `app/src/main/java/com/c207/drive/system/SettingsBackup.kt` - final disposition must be explicit: either remove the file, or retain it only as non-object codec/helper/constants with no singleton/runtime owner. No `object SettingsBackup` remains.
- Modify: `app/src/main/java/com/c207/drive/system/WifiAdbController.kt` / `SysVarProbe.kt` / `vehicle/EventCenterBridge.kt` — remove global mutable singleton usage.
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalService.kt` — inject repository/clock/dispatchers; implement `LifecycleBound`; no direct `BoardJournalDb` construction.
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` — Hilt entrypoint + injected dependencies (`SettingsRepository`, adapters, journal owner) instead of manual singletons.
- Modify: `app/src/main/java/com/c207/drive/telemetry/TelemetryController.kt` and journal UI classes as needed for constructor injection/manual DI handoff.
- Delete (end of slice, gated): `app/src/main/java/com/c207/drive/settings/DriveSettingsStore.kt`, `app/src/main/java/com/c207/drive/journal/BoardJournalDb.kt`, singleton `object` declarations replaced above. Gate: only delete after `rg` shows no call sites and (for DB) legacy-v5 Room parity test passes (fixture-based, permanent).
- Test: existing `app/src/test/java/com/c207/drive/settings/DriveSettingsTest.kt`, `app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt`, `app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt`, `app/src/test/java/com/c207/drive/journal/OwnerHistorySeedRepairTest.kt`.

---
### Task 1: Build baseline and DI skeleton

**Files:**
- Modify: `build.gradle.kts`
- Modify: `app/build.gradle.kts`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/com/c207/drive/app/C207DriveApp.kt` (existing Part 1 class; preserve `debugDiagnosticsOwner`)
- Reuse: `app/src/main/java/com/c207/drive/infra/concurrency/LifecycleBound.kt` (canonical; no duplicate)
- Create: `app/src/main/java/com/c207/drive/di/AppModule.kt`
- Test: `app/src/test/java/com/c207/drive/di/AppGraphSmokeTest.kt`

**Interfaces:**
- Consumes: existing AGP/Kotlin setup (`com.android.application` 8.2.2, Kotlin 1.9.22).
- Produces: modify existing `com.c207.drive.app.C207DriveApp` (created in Part 1) to `@HiltAndroidApp` while preserving `debugDiagnosticsOwner` (app-level diagnostics owner survives Activity recreate); no second app class; canonical `LifecycleBound` remains `com.c207.drive.infra.concurrency.LifecycleBound` (do not create `app.lifecycle` duplicate). Hilt/Room modules compiled by KSP (no kapt).

- [ ] **Step 1: Write the failing graph smoke test**

```kotlin
package com.c207.drive.di

import com.c207.drive.infra.concurrency.LifecycleBound
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGraphSmokeTest {
    @Test
    fun lifecycleBoundContractExists() {
        val methods = LifecycleBound::class.java.methods.map { it.name }.toSet()
        assertTrue(methods.containsAll(listOf("start", "stop", "release")))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.di.AppGraphSmokeTest`
Expected: FAIL with unresolved reference / class not found for `LifecycleBound`.

- [ ] **Step 3: Add Hilt/Room/DataStore deps and minimal app graph**

Add to `build.gradle.kts` (KSP required for Part 4 Hilt/Room; if plugin artifact missing offline, stop and record):

```kotlin
plugins {
    id("com.android.application") version "8.2.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.22" apply false
    id("com.google.dagger.hilt.android") version "2.51.1" apply false
    id("com.google.devtools.ksp") version "1.9.22-1.0.17" apply false
}
```

Add to `app/build.gradle.kts` plugins/deps:

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}


dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("com.google.dagger:hilt-android:2.51.1")
    ksp("com.google.dagger:hilt-compiler:2.51.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation("androidx.test:core:1.5.0")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
```

Create `LifecycleBound.kt`:

```kotlin
package com.c207.drive.infra.concurrency

interface LifecycleBound {
    fun start()
    fun stop()
    fun release()
}
```

Modify existing `C207DriveApp.kt` (created in Part 1; keep same file/class/manifest registration). **Do not recreate it without the diagnostics owner.**

```kotlin
package com.c207.drive.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class C207DriveApp : Application() {
    // Preserve Part 1 app-level diagnostics owner (survives Activity recreate).
    val debugDiagnosticsOwner: com.c207.drive.system.DebugDiagnosticsOwner by lazy {
        com.c207.drive.system.DebugDiagnosticsOwner()
    }
}
```

Create `AppModule.kt`:

```kotlin
package com.c207.drive.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton fun clock(): Clock = Clock.systemDefaultZone()
    @Provides fun ioDispatcher(): CoroutineDispatcher = Dispatchers.IO
}
```

Register application in `AndroidManifest.xml`: `android:name=".app.C207DriveApp"`.

- [ ] **Step 4: Run test to verify it passes**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.di.AppGraphSmokeTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add build.gradle.kts app/build.gradle.kts app/src/main/AndroidManifest.xml app/src/main/java/com/c207/drive/app app/src/main/java/com/c207/drive/di/AppModule.kt app/src/test/java/com/c207/drive/di/AppGraphSmokeTest.kt
git commit -m "build: add hilt room datastore baseline"
```

### Task 2: DataStore settings schema and prefs migration

**Files:**
- Modify: `app/src/main/java/com/c207/drive/settings/DriveSettings.kt`
- Create: `app/src/main/java/com/c207/drive/settings/SettingsDataStore.kt`
- Create: `app/src/main/java/com/c207/drive/settings/SettingsRepository.kt`
- Test: `app/src/test/java/com/c207/drive/settings/DriveSettingsTest.kt`
- Test: `app/src/test/java/com/c207/drive/settings/SettingsDataStoreMigrationTest.kt`

**Interfaces:**
- Consumes: `DriveSettingsCodec.toJson/fromJson`, legacy prefs file `c207_drive_settings` keys `settings_json`, `recent_apps`, `use_count_*`.
- Produces:
  - `data class DriveSettings(..., val showFuelLiters: Boolean = false)`
  - `class SettingsRepository @Inject constructor(private val dataStore: DataStore<Preferences>, @ApplicationContext private val context: Context)`
  - `suspend fun SettingsRepository.load(): DriveSettings`
  - `suspend fun SettingsRepository.save(settings: DriveSettings)`
  - `suspend fun SettingsRepository.recordRecentApp(packageName: String)` (durability-preserving; must not return before data is durably committed when caller relies on synchronous persistence)
- `suspend fun SettingsRepository.saveConfirmed(settings: DriveSettings): Boolean` (or equivalent explicit durable-save API used by existing callers)
- `suspend fun SettingsRepository.pendingHostImport(): PendingHostImportState?` / `suspend fun SettingsRepository.clearHostImportRollback()` / equivalent rollback/import-state APIs required by current `MainActivity`/backup flows
  - `fun SettingsRepository.settingsFlow(): Flow<DriveSettings>`

- [ ] **Step 1: Write the failing tests**

Add to `app/src/test/java/com/c207/drive/settings/DriveSettingsTest.kt`:

```kotlin
@Test
fun fuelToggleDefaultsToPercentAndRoundTrips() {
    val decoded = DriveSettingsCodec.fromJson("""{"schemaVersion":4}""")
    assertFalse(decoded.showFuelLiters)
    val encoded = DriveSettingsCodec.toJson(decoded.copy(showFuelLiters = true))
    assertTrue(encoded.contains("\"showFuelLiters\":true"))
    assertTrue(DriveSettingsCodec.fromJson(encoded).showFuelLiters)
}
```

Create `app/src/test/java/com/c207/drive/settings/SettingsDataStoreMigrationTest.kt`:

```kotlin
package com.c207.drive.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsDataStoreMigrationTest {
    // Note: DataStore singleton is process-static; use an isolated app context/name per test (or clear store file) to avoid Robolectric cross-test leakage.
    @Test
    fun importsLegacyPrefsAndPreservesAllKeys() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("c207_drive_settings_ds.preferences_pb") // isolate from other tests; or use a per-test store name helper
        val legacy = ctx.getSharedPreferences("c207_drive_settings", Context.MODE_PRIVATE)
        legacy.edit().clear()
            .putString("settings_json", """{"schemaVersion":4,"clockShowsSpeed":true}""")
            .putString("recent_apps", "ru.yandex.music|com.android.settings")
            .putString("pinned_apps", "com.android.settings|ru.yandex.music")
            .putString("host_import_rollback", """{"schemaVersion":4,"clockShowsSpeed":false}""")
            .putLong("use_count_ru.yandex.music", 7L)
            .commit()

        val repo = SettingsRepository.createForTest(ctx) // createForTest must use isolated DataStore name/file in test setup
        val loaded = repo.load()

        assertEquals(true, loaded.clockShowsSpeed)
        assertFalse(loaded.showFuelLiters) // default preserved when missing
        assertEquals(7L, repo.appUseCount("ru.yandex.music"))
        assertEquals(listOf("ru.yandex.music", "com.android.settings"), repo.recentApps())
        assertEquals(listOf("com.android.settings", "ru.yandex.music"), repo.pinnedApps()) // adapt name to actual API
        assertTrue(!repo.hostImportRollbackJson().isNullOrBlank()) // adapt name to actual API
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.settings.DriveSettingsTest --tests com.c207.drive.settings.SettingsDataStoreMigrationTest`
Expected: FAIL because `showFuelLiters` / `SettingsRepository` do not exist.

- [ ] **Step 3: Implement settings schema + DataStore migration**

In `DriveSettings.kt` add property and codec support:

```kotlin
data class DriveSettings(
    // ...existing fields...
    val debugHttpEnabled: Boolean = false,
    val showFuelLiters: Boolean = false
)
```

In `DriveSettingsCodec.toJson` append: `append(",\"showFuelLiters\":").append(s.showFuelLiters)`.
In `DriveSettingsCodec.fromJson` read: `showFuelLiters = map["showFuelLiters"]?.toBooleanStrictOrNull() ?: fallback.showFuelLiters`.

Create `SettingsDataStore.kt` with explicit keys and migration:

```kotlin
object SettingsKeys {
    val SETTINGS_JSON = stringPreferencesKey("settings_json")
    val RECENT_APPS = stringPreferencesKey("recent_apps")
    val PINNED_APPS = stringPreferencesKey("pinned_apps")
    val HOST_IMPORT_ROLLBACK = stringPreferencesKey("host_import_rollback")
    fun useCount(pkg: String) = longPreferencesKey("use_count_$pkg")
}

fun driveSettingsDataStore(context: Context): DataStore<Preferences> = context.driveSettingsStore

private val Context.driveSettingsStore by preferencesDataStore(
    name = "c207_drive_settings_ds",
    produceMigrations = { ctx -> listOf(LegacyPrefsMigration(ctx)) }
)
```

`LegacyPrefsMigration` reads legacy `SharedPreferences("c207_drive_settings")` once and copies **all** persisted keys: `settings_json`, `recent_apps`, `pinned_apps`, `host_import_rollback`, and every `use_count_*` key into DataStore, then returns migrated preferences. It must not delete legacy prefs in-place until DataStore write succeeds. If a new legacy key is discovered, add it explicitly (no silent drop).

Create `SettingsRepository`:

```kotlin
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: DataStore<Preferences>
) {
    fun settingsFlow(): Flow<DriveSettings> =
        dataStore.data.map { prefs -> DriveSettingsCodec.fromJson(prefs[SettingsKeys.SETTINGS_JSON] ?: "{}", defaultSettings()) }

    suspend fun load(): DriveSettings = settingsFlow().first()
    suspend fun save(settings: DriveSettings) { dataStore.edit { it[SettingsKeys.SETTINGS_JSON] = DriveSettingsCodec.toJson(settings) } }
    suspend fun saveConfirmed(settings: DriveSettings): Boolean = runCatching { save(settings); true }.getOrDefault(false) // BINDING: durable/awaited commit-equivalent; no fire-and-forget
    suspend fun recordRecentApp(packageName: String) {
        // Migrate logic from DriveSettingsStore.recordRecentApp.
        // BINDING: preserve synchronous durability (current code uses SharedPreferences commit()).
        // Do NOT return before the write is durably committed. Acceptable: awaited DataStore write with
        // a synchronous boundary used by caller, or a temporary synchronous SharedPreferences write for this
        // field until callers are migrated. Document the chosen option; no fire-and-forget.
        dataStore.edit { prefs ->
            val key = SettingsKeys.useCount(packageName)
            prefs[key] = (prefs[key] ?: 0L) + 1L
            val current = (prefs[SettingsKeys.RECENT_APPS].orEmpty()).split('|').filter(String::isNotBlank)
            val next = (listOf(packageName) + current.filterNot { it == packageName }).take(12)
            prefs[SettingsKeys.RECENT_APPS] = next.joinToString("|")
        }
        // If DataStore edit is not durably synchronous in the chosen implementation, add explicit flush/commit boundary here.
    }
    suspend fun appUseCount(packageName: String): Long = dataStore.data.first()[SettingsKeys.useCount(packageName)] ?: 0L
    suspend fun recentApps(): List<String> = (dataStore.data.first()[SettingsKeys.RECENT_APPS].orEmpty()).split('|').filter(String::isNotBlank)
    suspend fun pinnedApps(): List<String> = (dataStore.data.first()[SettingsKeys.PINNED_APPS].orEmpty()).split('|').filter(String::isNotBlank)
    suspend fun hostImportRollbackJson(): String? = dataStore.data.first()[SettingsKeys.HOST_IMPORT_ROLLBACK]
    suspend fun clearHostImportRollback() { dataStore.edit { it.remove(SettingsKeys.HOST_IMPORT_ROLLBACK) } }
    // Compatibility aliases for existing call sites (adapt names/signatures to actual MainActivity/Telemetry usage; no behavior change):
    suspend fun pendingHostImport(): String? = hostImportRollbackJson()
    suspend fun finishHostImport() { clearHostImportRollback() }
    companion object { fun createForTest(context: Context): SettingsRepository = SettingsRepository(context, driveSettingsDataStore(context)) }
}
```

Note (binding): no `TODO()`/suspend-placeholder methods. Map all real `DriveSettingsStore` call sites (`load`, `save`, `saveConfirmed`, `recordRecentApp`, `recentApps`, `pinnedApps`/favorites, `appUseCount`, `pendingHostImport`/rollback, `finishHostImport`) with durable semantics preserved. Adapt call sites to the chosen sync/async boundary without changing behavior.
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.settings.DriveSettingsTest --tests com.c207.drive.settings.SettingsDataStoreMigrationTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/settings/DriveSettings.kt app/src/main/java/com/c207/drive/settings/SettingsDataStore.kt app/src/main/java/com/c207/drive/settings/SettingsRepository.kt app/src/test/java/com/c207/drive/settings/DriveSettingsTest.kt app/src/test/java/com/c207/drive/settings/SettingsDataStoreMigrationTest.kt
git commit -m "settings: migrate drive settings to datastore"
```
### Task 3: Backup/restore compatibility and settings wiring

**Files:**
- Modify: `app/src/main/java/com/c207/drive/system/SettingsBackup.kt`
- Create: `app/src/main/java/com/c207/drive/system/SettingsBackupManager.kt`
- Modify: `app/src/main/java/com/c207/drive/system/DiagnosticsExporter.kt` (only if signature requires; keep behavior)
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Modify: `app/src/main/java/com/c207/drive/telemetry/TelemetryController.kt`
- Delete: `app/src/main/java/com/c207/drive/settings/DriveSettingsStore.kt` (ONLY after `rg` shows no call sites and all Part 4 wiring/tests pass)
- Test: `app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt`

**Interfaces:**
- Consumes: `DriveSettingsCodec` including `showFuelLiters`; `SettingsRepository`.
- Produces:
  - `class SettingsBackupManager @Inject constructor(@ApplicationContext private val context: Context)` with `exportToFile`, `importFromFile`, `verifyCandidateApk`, `findLatestDownloadedApk`, `backupFile`.
  - `MainActivity` receives `@Inject lateinit var settingsRepository: SettingsRepository` and `@Inject lateinit var settingsBackupManager: SettingsBackupManager`.
  - No `object SettingsBackup` and no `DriveSettingsStore` remain.

- [ ] **Step 1: Write the failing backup compatibility test**

Add to `app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt`:

```kotlin
@Test
fun importPreservesFuelToggleAndKeepsWifiAdbForcedOff() {
    val json = """{"schemaVersion":4,"clockShowsSpeed":true,"showFuelLiters":true,"wifiAdbAutoStart":true}"""
    val imported = SettingsBackupCodec.importStrictFromJson(json, DriveSettings()).getOrThrow()
    assertTrue(imported.showFuelLiters)
    assertFalse(imported.wifiAdbAutoStart)
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.system.SettingsBackupTest`
Expected: FAIL because `SettingsBackupCodec`/`showFuelLiters` handling is missing.

- [ ] **Step 3: Implement backup manager and remove DriveSettingsStore**

Refactor backup into:
- `object SettingsBackupCodec` (pure JSON parse/validate/format helpers, keeps strict validation, keeps `wifiAdbAutoStart = false` invariant).
- `class SettingsBackupManager @Inject constructor(@ApplicationContext private val context: Context)` (file IO, APK verify, latest-download lookup).

Add `showFuelLiters` handling to strict import/export:

```kotlin
val showFuelLiters = reqBool("showFuelLiters") ?: fallback.showFuelLiters
// ...
showFuelLiters = showFuelLiters,
```

Wire `MainActivity`:
- annotate class with `@AndroidEntryPoint`.
- replace `lateinit var settingsStore: DriveSettingsStore` with injected `SettingsRepository`.
- load/save through repository (`lifecycleScope` / IO dispatcher) while preserving existing UI behavior.
- replace `SettingsBackup.exportToFile/importFromFile/verifyCandidateApk/findLatestDownloadedApk` calls with `settingsBackupManager`.
- persist fuel toggle changes through `settingsRepository.save(settings.copy(showFuelLiters = !settings.showFuelLiters))` (UI wiring may land in Plan 02/03; this slice owns persistence contract).

Only after `rg` shows no `DriveSettingsStore` call sites and Part 4 tests pass: delete `DriveSettingsStore.kt` and update all imports/usages.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.system.SettingsBackupTest --tests com.c207.drive.settings.SettingsDataStoreMigrationTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
# SettingsBackup.kt disposition: if retained as non-object codec/helper/constants, git add it; if removed (preferred once unused), git rm it. No `object SettingsBackup` remains.
git add app/src/main/java/com/c207/drive/system/SettingsBackup.kt app/src/main/java/com/c207/drive/system/SettingsBackupManager.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/main/java/com/c207/drive/telemetry/TelemetryController.kt app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt
# Only if rg shows no DriveSettingsStore call sites and Part 4 tests pass:
git rm app/src/main/java/com/c207/drive/settings/DriveSettingsStore.kt
git commit -m "settings: wire datastore repository and backup manager"
```

### Task 4: Room journal schema and legacy SQLite migration

**Files:**
- Create: `app/src/main/java/com/c207/drive/journal/db/JournalEntities.kt`
- Create: `app/src/main/java/com/c207/drive/journal/db/JournalDao.kt`
- Create: `app/src/main/java/com/c207/drive/journal/db/BoardJournalDatabase.kt`
- Create: `app/src/main/java/com/c207/drive/journal/JournalRepository.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/JournalModels.kt` (only if Room annotations/adapters need small mapping helpers; keep domain model names stable)
- Test: `app/src/test/java/com/c207/drive/journal/db/BoardJournalRoomMigrationTest.kt`
- Test: `app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt`

**Interfaces:**
- Consumes: legacy `board_journal.db` version 5 schema (`trips`, `refuels`, `crank_events`, `parking_sessions`, `warmup_events`, `accel_runs`, `service_items`, `journal_entries`, `route_clusters`, `wheel_ratio_history`, `contour_events`, `kv_state`).
- Produces:
  - `@Database(entities=[...], version = 5, exportSchema = false) abstract class BoardJournalDatabase : RoomDatabase() { abstract fun journalDao(): JournalDao }`
  - `class JournalRepository @Inject constructor(private val db: BoardJournalDatabase, private val dao: JournalDao)` exposing the methods currently used by `BoardJournalService` (`getKv/putKv/transaction/upsertTrip/query.../exportBackup/restoreBackup/...`).

- [ ] **Step 1: Write the failing migration/open test**

Create `app/src/test/java/com/c207/drive/journal/db/BoardJournalRoomMigrationTest.kt`:

```kotlin
package com.c207.drive.journal.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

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

        val room = BoardJournalDatabase.open(ctx) // adapt to actual Room DB class name if different; no destructive fallback inside open()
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
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.journal.db.BoardJournalRoomMigrationTest`
Expected: FAIL because Room DB/DAO classes do not exist.

- [ ] **Step 3: Implement Room entities/DAO/database and repository**

Map each legacy table to a Room entity with exact table/column names. Example:

```kotlin
@Entity(tableName = "kv_state")
data class KvStateEntity(
    @PrimaryKey @ColumnInfo(name = "key") val key: String,
    @ColumnInfo(name = "value") val value: String,
)

@Entity(tableName = "trips")
data class TripEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "started_at_ms") val startedAtMs: Long,
    // ... all existing columns with matching names/types/defaults ...
)
```

DAO provides typed queries used by service (`getKv`, `putKv`, trip/refuel/crank/parking/warmup/accel/service/entry/cluster/wheel/contour queries, inserts/updates). Use `@Transaction` for backup restore and owner-history seed.

`BoardJournalDatabase`:

```kotlin
@Database(
    entities = [TripEntity::class, RefuelEntity::class, CrankEventEntity::class, ParkingSessionEntity::class,
        WarmupEventEntity::class, AccelRunEntity::class, ServiceItemEntity::class, JournalEntryEntity::class,
        RouteClusterEntity::class, WheelRatioEntity::class, ContourEventEntity::class, KvStateEntity::class],
    version = 5,
    exportSchema = false
)
abstract class BoardJournalDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao
}
```

Register DB in `StorageModule` (with concrete non-destructive bootstrap for pre-Room legacy DBs):

```kotlin
object BoardJournalMigrations {
    // No schema migrations needed for v5->v5. Keep explicit object so API is defined.
    val ALL: Array<Migration> = emptyArray()
}

object BoardJournalRoomBootstrap {
    fun ensureRoomIdentityIfNeeded(context: Context, dbName: String = "board_journal.db") {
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

@Provides @Singleton
fun journalDb(@ApplicationContext context: Context): BoardJournalDatabase = BoardJournalDatabase.open(context)
```

Add named open API used by tests:

```kotlin
abstract class BoardJournalDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao
    companion object {
        const val ROOM_IDENTITY_HASH: String = "<EXACT_ROOM_SCHEMA_HASH_FOR_THIS_SCHEMA>"
        fun open(context: Context, dbName: String = "board_journal.db"): BoardJournalDatabase {
            BoardJournalRoomBootstrap.ensureRoomIdentityIfNeeded(context, dbName)
            return Room.databaseBuilder(context, BoardJournalDatabase::class.java, dbName)
                .addMigrations(*BoardJournalMigrations.ALL)
                .build() // NO fallbackToDestructiveMigration*
        }
    }
}
```

Binding notes: bootstrap runs only for existing v5 legacy DB missing `room_master_table`; it verifies version and writes only the identity row. No table/data drop, no schema rewrite. The fixture test must cover this case (legacy v5 DDL without `room_master_table` opens through `BoardJournalDatabase.open(...)`).

`JournalRepository` keeps the existing high-level operations and JSON backup format (`c207-journal-backup`, version 5) compatible with `BoardJournalDb.exportBackup/restoreBackup`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.journal.db.BoardJournalRoomMigrationTest --tests com.c207.drive.journal.BoardJournalDbRobolectricTest`
Expected: PASS (update Robolectric DB test to target `JournalRepository`/Room while preserving assertions).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/journal/db app/src/main/java/com/c207/drive/journal/JournalRepository.kt app/src/main/java/com/c207/drive/journal/JournalModels.kt app/src/test/java/com/c207/drive/journal/db/BoardJournalRoomMigrationTest.kt app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt app/src/main/java/com/c207/drive/di/StorageModule.kt
git commit -m "journal: add room database and legacy migration"
```
### Task 5: Journal service lifecycle wiring and DB removal

**Files:**
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalService.kt`
- Create: `app/src/main/java/com/c207/drive/journal/BoardJournalOwner.kt` (app/process-level owner; `@Singleton`)
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalOverlay.kt`
- Modify: `app/src/main/java/com/c207/drive/telemetry/TelemetryController.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Delete: `app/src/main/java/com/c207/drive/journal/BoardJournalDb.kt` (ONLY after legacy-v5 Room parity test passes and `rg` shows no call sites)
- Test: `app/src/test/java/com/c207/drive/journal/OwnerHistorySeedRepairTest.kt`
- Test: `app/src/test/java/com/c207/drive/journal/JournalEnginesTest.kt`

**Interfaces:**
- Consumes: `JournalRepository` (Task 4), canonical `LifecycleBound` (Part 1).
- Produces:
  - `class BoardJournalService @Inject constructor(@ApplicationContext private val context: Context, private val repo: JournalRepository, private val clock: Clock = Clock.systemDefaultZone(), private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO, private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default) : LifecycleBound`
  - No direct `BoardJournalDb(context)` construction.
  - No Activity callback in constructor. Expose `setOnHighFreqWheelChanged(listener: ((Boolean) -> Unit)?)` (or equivalent attach/detach) so MainActivity can register/unregister without owning start/release.
  - `release()` closes scope/executor/callbacks and marks service unusable.
  - `@Singleton class BoardJournalOwner @Inject constructor(val service: BoardJournalService) : LifecycleBound { override fun start() = service.start(); override fun stop() = service.stop(); override fun release() = service.release() }` (or equivalent app/process-level wrapper). Owner is started once at app/process level (e.g. app startup/DI owner), released only on process/app-owner release.

- [ ] **Step 1: Write the failing lifecycle test**

Add to `app/src/test/java/com/c207/drive/journal/BoardJournalServiceLifecycleTest.kt` (Robolectric):

```kotlin
@Test
fun serviceImplementsLifecycleBoundAndStopsAfterRelease() {
    val service = BoardJournalService(context, repo, clock = Clock.systemDefaultZone(), ioDispatcher = Dispatchers.Unconfined, defaultDispatcher = Dispatchers.Unconfined)
    assertTrue(service is LifecycleBound)
    service.start()
    service.release()
    assertFalse(service.isRunningForTest())
}
```

(Adapt constructor args to actual signature; keep dispatchers injectable/testable and callback attach/detach API.)

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.journal.BoardJournalServiceLifecycleTest`
Expected: FAIL because constructor/lifecycle contract does not match.

- [ ] **Step 3: Implement DI/lifecycle wiring**

Refactor `BoardJournalService`:

```kotlin
class BoardJournalService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repo: JournalRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : LifecycleBound {
    // Use an owned coroutine scope / lifecycle-bound scheduler instead of raw Thread/Executor/HandlerThread.
    // No Executors.newSingleThreadScheduledExecutor { Thread(...) }.
    private val scope = CoroutineScope(SupervisorJob() + defaultDispatcher)
    @Volatile private var onHighFreqWheelChanged: ((Boolean) -> Unit)? = null
    @Volatile private var started = false

    fun setOnHighFreqWheelChanged(listener: ((Boolean) -> Unit)?) { onHighFreqWheelChanged = listener }
    override fun start() { /* existing start() body, idempotent; launch in scope */ }
    override fun stop() { /* pause listeners; do not destroy DB */ }
    override fun release() { /* cancel scope/jobs, clear listeners, mark unusable */ }
    internal fun isRunningForTest(): Boolean = started
}
```

Replace `db.*` calls with `repo.*`. Keep `BoardJournalDb.exportBackup()` JSON format by moving it into `JournalRepository.exportBackup()` unchanged.
Update `MainActivity`/`TelemetryController` to receive injected `BoardJournalService`/`BoardJournalOwner` via DI. `BoardJournalOwner` (app/process-level singleton) owns `start()`/`release()`; MainActivity may register/unregister callbacks (e.g. `setOnHighFreqWheelChanged`) but must NOT call `start()/stop()/release()` on journal service/owner after migration. TelemetryController gets service/port from DI, not Activity-owned lifecycle.
Only after the legacy-v5 Room parity test passes (fixture uses copied DDL, no BoardJournalDb import) and `rg` shows no `BoardJournalDb` call sites: delete `BoardJournalDb.kt`. Keep the parity test.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.journal.OwnerHistorySeedRepairTest --tests com.c207.drive.journal.JournalEnginesTest --tests com.c207.drive.journal.BoardJournalServiceLifecycleTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/journal/BoardJournalService.kt app/src/main/java/com/c207/drive/journal/BoardJournalOverlay.kt app/src/main/java/com/c207/drive/telemetry/TelemetryController.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/journal/BoardJournalServiceLifecycleTest.kt
# Only after legacy-v5 Room parity test passes (fixture-based, permanent) and rg shows no BoardJournalDb call sites:
git rm app/src/main/java/com/c207/drive/journal/BoardJournalDb.kt
git commit -m "journal: bind service lifecycle to repository"
```

### Task 6: Remove mutable singleton adapters

**Files:**
- Create: `app/src/main/java/com/c207/drive/system/SysVarAdapter.kt`
- Create: `app/src/main/java/com/c207/drive/system/WifiAdbAdapter.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/EventCenterBridge.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/IEventServiceBridge.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Modify: `app/src/main/java/com/c207/drive/di/SystemModule.kt`
- Delete: `app/src/main/java/com/c207/drive/vehicle/SysVarProbe.kt`
- Delete: `app/src/main/java/com/c207/drive/system/WifiAdbController.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/IEventServiceBridgeTest.kt`
- Test: `app/src/test/java/com/c207/drive/system/WifiAdbAdapterTest.kt`

**Interfaces:**
- Consumes: existing behavior from `SysVarProbe`, `WifiAdbController`, `EventCenterBridge`.
- Produces:
  - `class SysVarAdapter @Inject constructor()` with `readKey/readInt/canCaptureIndex/dumpSnapshot(context)` (or `@ApplicationContext` injected; pick one and use consistently).
  - `class WifiAdbAdapter @Inject constructor()` with `currentPort/isTcpEnabled/probeStatus/enableTcp5555/disableTcp/statusLine`.
  - `EventCenterBridge` remains instance-owned; remove static mutable global state (none today except stateless helpers) and expose `notifyThirdPartyMediaActive` as instance API; move companion broadcast helpers to `EventCenterActions` object with only pure constants/functions if still needed, but no mutable state.
  - Hilt `SystemModule` provides/binds adapters.

- [ ] **Step 1: Write the failing adapter/singleton guard tests**

Create `app/src/test/java/com/c207/drive/system/WifiAdbAdapterTest.kt`:

```kotlin
package com.c207.drive.system

import org.junit.Assert.assertTrue
import org.junit.Test

class WifiAdbAdapterTest {
    @Test
    fun statusLineFormatsRequestedPort() {
        val status = AdbProbeStatus("5555", daemonRunning = true, localPortReachable = true, externalVerified = false)
        assertTrue(status.formatLine().contains("5555"))
    }
}
```

(Use this as compile-time/API guard after rename; real command execution stays behind injectable adapter and is not exercised on device-less unit tests.)

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.system.WifiAdbAdapterTest`
Expected: FAIL because `WifiAdbAdapter` class does not exist.

- [ ] **Step 3: Implement adapter conversions and DI wiring**

Convert objects to classes:

```kotlin
class SysVarAdapter @Inject constructor() { /* move SysVarProbe methods */ }
class WifiAdbAdapter @Inject constructor() { /* move WifiAdbController methods */ }
```

For `EventCenterBridge`, keep class but make dependencies explicit and remove hidden global ownership:

```kotlin
class EventCenterBridge(
    private val context: Context,
    // existing callbacks...
) : LifecycleBound {
    override fun start() { startReceiver() }
    override fun stop() { stopReceiver() }
    override fun release() { stopReceiver() }
}
```

(Keep method names `start()/stop()` as aliases if call sites require; `LifecycleBound` is the new contract.)

Update `MainActivity` to inject `WifiAdbAdapter`, `SysVarAdapter`, `SettingsBackupManager`, `SettingsRepository`, `BoardJournalService` and to construct/own `EventCenterBridge` through an injected factory/provider if needed.
Update `IEventServiceBridge` to accept `SysVarAdapter` instead of calling `SysVarProbe` object.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.system.WifiAdbAdapterTest --tests com.c207.drive.vehicle.IEventServiceBridgeTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/system/SysVarAdapter.kt app/src/main/java/com/c207/drive/system/WifiAdbAdapter.kt app/src/main/java/com/c207/drive/vehicle/EventCenterBridge.kt app/src/main/java/com/c207/drive/vehicle/IEventServiceBridge.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/main/java/com/c207/drive/di/SystemModule.kt app/src/test/java/com/c207/drive/system/WifiAdbAdapterTest.kt
# Only if rg shows no SysVarProbe/WifiAdbController/EventCenterBridge object call sites and wiring compiles:
git rm app/src/main/java/com/c207/drive/vehicle/SysVarProbe.kt app/src/main/java/com/c207/drive/system/WifiAdbController.kt
git commit -m "di: replace singleton adapters with injected services"
```
### Task 7: UTF-8 normalization, dead code, and no-`!!` gate

**Files:**
- Create: `tools/check-utf8.ps1`
- Create: `app/src/test/java/com/c207/drive/di/CriticalNoBangTest.kt`
- Modify: `app/src/main/res/values/strings.xml` (only if normalization required)
- Modify: `app/src/main/java/com/c207/drive/ui/TemperatureStripFormatter.kt` (remove unused `_gearboxC` warning source if still present)
- Modify: any file flagged by UTF-8/`!!` gate in critical packages (`vehicle`, `journal`, `windowing`, `system`)
- Test: `app/src/test/java/com/c207/drive/di/CriticalNoBangTest.kt`

**Interfaces:**
- Consumes: source tree under `app/src/main/java`, `app/src/test/java`, `app/src/main/res/values`.
- Produces:
  - `tools/check-utf8.ps1` exits non-zero on BOM, invalid UTF-8, or U+FFFD in `.kt`/`.xml`/`.md` plan/spec files.
  - `CriticalNoBangTest` fails if `!!` appears in `app/src/main/java/com/c207/drive/vehicle/`, `journal/`, or `windowing/` (excluding test source).

- [ ] **Step 1: Write the failing no-`!!` guard test**

Create `app/src/test/java/com/c207/drive/di/CriticalNoBangTest.kt`:

```kotlin
package com.c207.drive.di

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class CriticalNoBangTest {
    @Test
    fun criticalPackagesDoNotUseDoubleBang() {
        val root = File("src/main/java/com/c207/drive")
        val critical = listOf("vehicle", "journal", "windowing")
        val offenders = critical.flatMap { pkg ->
            File(root, pkg).walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter { file -> file.readText().contains("!!") }
                .map { "${pkg}/${it.name}" }
                .toList()
        }
        assertTrue("Remove !! from: $offenders", offenders.isEmpty())
    }

    @Test
    fun noLegacySingletonObjectsRemain() {
        val root = File("src/main/java/com/c207/drive")
        val forbidden = listOf(
            "object WifiAdbController",
            "object SettingsBackup",
            "object SysVarProbe",
            "class DriveSettingsStore",
            "class BoardJournalDb",
        )
        val offenders = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { file ->
            val text = file.readText()
            forbidden.filter { text.contains(it) }.map { "${file.name}: $it" }
        }.toList()
        assertTrue("Legacy singletons remain: $offenders", offenders.isEmpty())
    }
}
```

- [ ] **Step 2: Run test to verify it fails before cleanup**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.di.CriticalNoBangTest`
Expected: FAIL until legacy singletons/`!!` are removed.

- [ ] **Step 3: Normalize UTF-8 and remove dead code**

Create `tools/check-utf8.ps1`:

```powershell
$ErrorActionPreference = 'Stop'
$paths = @('app/src/main/java','app/src/main/res/values','app/src/test/java','docs/superpowers/specs','docs/superpowers/plans')
$bad = @()
foreach ($p in $paths) {
  if (!(Test-Path $p)) { continue }
  Get-ChildItem -Recurse -File $p -Include *.kt,*.xml,*.md | ForEach-Object {
    $bytes = [IO.File]::ReadAllBytes($_.FullName)
    if ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF) { $bad += "BOM: $($_.FullName)"; return }
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    try { $text = $utf8.GetString($bytes) } catch { $bad += "INVALID_UTF8: $($_.FullName)"; return }
    if ($text.Contains([char]0xFFFD)) { $bad += "REPLACEMENT_CHAR: $($_.FullName)" }
  }
}
if ($bad.Count -gt 0) { $bad | ForEach-Object { Write-Error $_ }; exit 1 }
Write-Host "UTF-8 OK"
```

Run the guard and normalize any flagged file by re-saving as UTF-8 without BOM (preserve content). For PowerShell writes use `Set-Content -Encoding UTF8` / `Out-File -Encoding utf8` only.
Remove dead code/warnings touched by this slice (unused params/imports, obsolete store/DB references). Keep behavior unchanged.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.di.CriticalNoBangTest`
Run: `powershell -ExecutionPolicy Bypass -File tools/check-utf8.ps1`
Expected: PASS / `UTF-8 OK`.

- [ ] **Step 5: Commit**

```bash
git add tools/check-utf8.ps1 app/src/test/java/com/c207/drive/di/CriticalNoBangTest.kt app/src/main/java app/src/main/res/values
git commit -m "chore: add utf8 and singleton hygiene guards"
```

### Task 8: Full verification and smoke evidence

**Files:**
- Modify: `docs/CAR_SESSION_FIXES_RESULTS.md` (only when recording actual smoke evidence; do not fake results)
- Create: `docs/superpowers/plans/2026-12-24-redesign-plan-04-storage-di-hygiene.md` (this plan)

**Interfaces:**
- Consumes: all previous tasks.
- Produces: green unit suite, installable debug APK, emulator smoke notes for `emulator-5554`.

- [ ] **Step 1: Run focused regression tests**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.settings.DriveSettingsTest --tests com.c207.drive.settings.SettingsDataStoreMigrationTest --tests com.c207.drive.system.SettingsBackupTest --tests com.c207.drive.journal.db.BoardJournalRoomMigrationTest --tests com.c207.drive.journal.OwnerHistorySeedRepairTest --tests com.c207.drive.di.CriticalNoBangTest`
Expected: PASS.

- [ ] **Step 2: Run full unit suite**

Run: `cd D:\GT7\C207Drive; & $gradle :app:testDebugUnitTest --offline`
Expected: PASS (>= existing 403 tests, plus new tests).

- [ ] **Step 3: Build debug APK**

Run: `cd D:\GT7\C207Drive; & $gradle :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL; APK at `app/build/outputs/apk/debug/`.

- [ ] **Step 4: Emulator smoke (emulator-5554 only)**

Run:

```bash
adb devices
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
```

Expected: app launches; settings screen opens; toggling fuel %/л persists after relaunch; journal screen opens without DB crash; debug toggle remains OFF by default.

- [ ] **Step 5: Commit verification note**

```bash
git add docs/superpowers/plans/2026-12-24-redesign-plan-04-storage-di-hygiene.md
git commit -m "docs: add redesign plan 04 storage di hygiene"
```

## Notes for Implementer

- Do not rename the DB file: keep `board_journal.db`.
- Do not delete legacy SharedPreferences file eagerly; migrate idempotently and keep a readable fallback until DataStore load is proven.
- Keep `SettingsBackupCodec` strict about schema/types/packages; only extend it for `showFuelLiters`.
- If Plan 01-03 already introduced Hilt/Application/LifecycleBound, reuse them instead of creating duplicates; keep the same package names/signatures.
- If offline dependency resolution fails, stop and report the missing artifact; do not silently switch architecture.


