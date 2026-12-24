# C207Drive Redesign Master Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Execute the full C207Drive redesign as one ordered program: make the runtime lifecycle-safe, decompose `MainActivity`, split the vehicle domain into explicit decoder/reducer/policy/store components with confirmed signal semantics, migrate storage/DI/hygiene to injectable DataStore/Room boundaries, migrate the UI to Compose+MVI while preserving VD/SurfaceView interop, then split into multi-module Gradle structure and remove remaining legacy.

**Architecture:** The work is phased and behavior-preserving until the designated migration points. Phase 0/1 establishes a lifecycle-bound concurrency/debug foundation; Phase 2 extracts View controllers from `MainActivity`; Phase 3 introduces pure vehicle-domain semantics/reducer/store behind a compatibility facade; Phase 4 replaces mutable singleton/manual storage with Hilt + DataStore + Room while preserving on-device data; Phase 5 migrates UI to Compose + ViewModel/MVI with AndroidView interop for VD surfaces only; Phase 6 finalizes the confirmed multi-module layout and enforces quality gates so no legacy path remains.

**Tech Stack:** Kotlin (Android app plugin / Kotlin JVM for `core-domain` in Part 6), Android 14 / SDK 34 (`minSdk/targetSdk/compileSdk=34`), Gradle Kotlin DSL (AGP 8.2.2, Kotlin 1.9.22), JUnit 4.13.2, Robolectric 4.12.2, kotlinx-coroutines, AndroidX lifecycle, Hilt, DataStore Preferences, Room, Jetpack Compose (BOM pinned when introduced), Media3 client (target stack), `adb` emulator smoke.

**Spec:** `docs/superpowers/specs/2026-12-24-redesign-techdebt-spec.md`

## Merged From

This master plan was merged from the 6 slice plans (kept as phase/part structure; tasks/steps preserved):

- `docs/superpowers/plans/2026-12-24-redesign-plan-01-runtime-foundation.md`
- `docs/superpowers/plans/2026-12-24-redesign-plan-02-mainactivity-decomposition.md`
- `docs/superpowers/plans/2026-12-24-redesign-plan-03-vehicle-domain.md`
- `docs/superpowers/plans/2026-12-24-redesign-plan-04-storage-di-hygiene.md`
- `docs/superpowers/plans/2026-12-24-redesign-plan-05-compose-mvi-ui.md`
- `docs/superpowers/plans/2026-12-24-redesign-plan-06-multimodule-final-cleanup.md`

## Execution Order / Dependencies

- **Order is strict:** Part 1 -> Part 2 -> Part 3 -> Part 4 -> Part 5 -> Part 6. Later parts assume earlier parts are merged/applied.
- **Part 1 (runtime foundation):** no dependencies; establishes `LifecycleBound`/scheduler/scope/dispatchers and safe debug diagnostics ownership. Must keep behavior unchanged.
- **Part 2 (MainActivity decomposition):** depends on Part 1 lifecycle abstractions (`LifecycleBound`/scoped executor/scheduler, no raw Threads). If Part 1 is absent, add only the minimal local lifecycle interface (no parallel runtime framework).
- **Part 3 (vehicle domain):** depends on Part 1 runtime foundation conceptually; keeps domain classes pure/Android-free where possible and does not introduce raw `Thread`/`Handler`. Can run alongside/after Part 2; touches MainActivity only for minimal semantics wiring (fuel toggle persistence/read, 0x355.b1 not shown as gearbox in temp strip). MainActivity changes must follow the "MainActivity End-State Per Part" checklist.
- **Part 4 (storage/DI/hygiene):** depends on Parts 1-3 boundaries (runtime owner, extracted packages, signal semantics). If Plan 01-03 code is missing, implement minimum compatible shims (`LifecycleBound` under `app/src/main/java/com/c207/drive/infra/concurrency/LifecycleBound.kt` and a single app/process-level owner wiring point for journal (plain class, not Android Service)). Preserves on-device data compatibility.
- **Part 5 (Compose MVI UI):** depends on Parts 1-4 (Hilt app/bindings, `LifecycleBound`, `VehicleStateStore`/`SettingsRepository`/controller/facade interfaces or equivalent). If an assumed interface is missing, add the smallest adapter in the same task; do not reintroduce singleton mutable UI state. VD/SurfaceView hosting remains AndroidView interop.
- **Part 6 (multi-module/final cleanup):** depends on Parts 1-5 being complete. Moves code into the confirmed module map, removes remaining legacy, and enforces quality gates.
- **Cross-cutting rule:** no part may introduce CAN writes, OEM partition writes, non-loopback debug, freeform window host, fake CAN data, or full VIN logging/display.

## Cross-Slice API Reconciliation (binding)

**Execution rule (binding):** if any step/snippet/code block in Parts 1-6 conflicts with this section, treat that step/snippet as **DO NOT EXECUTE AS WRITTEN** and follow this section. Prefer rewriting the local step before execution; never copy a conflicting stale snippet. When a local snippet is marked "example shape (adapt to actual names from Part 4)" or similar, the actual Part 4 API wins.


These decisions resolve conflicts across slice plans. If a slice plan text conflicts with this section, this section wins.

- **`C207DriveApp` ownership (single class, one evolution):** Part 1 creates `C207DriveApp` as a non-Hilt process-level diagnostics owner and registers it in manifest. Part 4 converts the same class to `@HiltAndroidApp` and keeps/rewires the debug diagnostics owner (no second app class, no parallel owner object). Part 6 only moves wiring/packages; it must not recreate a second `C207DriveApp`. Manifest contains exactly one application class at every commit.
- **`LifecycleBound` canonicalization (single interface):** Canonical interface is Part 1 `com.c207.drive.infra.concurrency.LifecycleBound` until Part 6 moves it to `com.c207.drive.domain.LifecycleBound`. Part 2/4 must reuse it and must NOT create `core.lifecycle`/`app.lifecycle` duplicates. If a shim is needed before Part 6, create only `app/src/main/java/com/c207/drive/infra/concurrency/LifecycleBound.kt`.
- **Board journal ownership (executable):** `BoardJournalService` is a plain class (not an Android `Service`) owned by an app/process-level injected owner that survives Activity recreate. MainActivity may start it but must NOT shut it down on `onDestroy()` after migration; owner lifecycle is app/process-level. Do not model this as an Android Service unless a dedicated task adds it.
- **Board journal concrete owner (Part 4):** create `BoardJournalOwner` as `@Singleton` (or `C207DriveApp`-owned wrapper) that owns/starts the plain `BoardJournalService` once and releases only on process/app-owner release. MainActivity may read/subscribe/register callbacks but must NOT call `start()/stop()/release()` on journal owner/service after migration. TelemetryController receives service/port via DI, not Activity-owned lifecycle.
- **Debug diagnostics lifecycle contract:** `DebugHttpServer.start()` performs synchronous bind/listen setup and publishes running/port state before returning; only the accept loop runs in background. `DebugDiagnosticsOwner.startHttpIfEnabled()` is idempotent and returns only after the enabled/disabled state is resolved (bound or stopped). `MainActivity.onDestroy()` detaches UI callbacks/listeners only and MUST NOT stop the app-level diagnostics owner. Diagnostics stop only on explicit debug-toggle OFF or process/app-owner release. After Activity recreate, debug HTTP must still respond when enabled.
- **Fuel toggle ownership:** Part 3 owns semantics: `showFuelLiters: Boolean` default `false` in `DriveSettings` model/codec, `%` default, `L` display, 66L model (`55L => 83%`), and UI toggle behavior contract. Part 4 owns storage/DI migration and must preserve the field, default, and backup/restore round-trip; it must not redefine semantics. Part 5 consumes `SettingsRepository`/ViewModel state only and must not edit deleted legacy `DriveSettingsStore.kt` / `SettingsBackup.kt` files.
- **`0x355.b1` semantics (single migration path):** `0x355.b1` is an unknown diagnostics-only candidate. It must never be labeled or rendered as gearbox temperature in HUD/temp strip/UI state. Part 3 owns the domain migration: introduce an explicit diagnostic carrier (preferred name: `temp355B1C` / `diagnostic355B1C` in domain state; UI signal key `0x355.b1_candidate`) and stop writing/reading gearbox-temp UI semantics from 0x355.b1. `SignalsTabModel`/diagnostics may show it only as unknown candidate. Part 5 consumes this contract; it must not reintroduce gearbox mapping.
- **LIM/0x355.b1 UI contract (per layer):** domain keeps `limActive: Boolean` (mode signal) and `temp355B1C` (diagnostic candidate). `SignalsTabModel` rows may display `LIM`/`TEMPO` mode values (no “active/активен”). Cockpit UI labels may be localized (e.g. `Режим LIM`/`mode LIM`) but must assert mode semantics, not activation. Tests should assert semantics (mode, not active; candidate, not gearbox) rather than brittle exact English tokens unless the token is canonical.
- **Storage migration ownership:** Part 4 is the only part that changes persistence mechanism. It must migrate all existing `c207_drive_settings` keys: `settings_json`, `recent_apps`, `pinned_apps`, `host_import_rollback`, and all `use_count_*`. Missing-key defaults remain unchanged (`showFuelLiters=false`). Durability semantics must be preserved where existing code relies on synchronous commit (`commit()`-equivalent) for confirmed settings save and recent-app recording; if DataStore async write is used, provide an explicit synchronous/awaited boundary before returning from those operations.
- **Room migration safety:** Keep DB file name `board_journal.db`. No destructive migration. Part 4 must prove Room can open a real v5 DB fixture built from the legacy v5 DDL/schema (all tables/indices/columns/FKs/defaults/nullability parity) before deleting `BoardJournalDb.kt`. The fixture test must NOT import `BoardJournalDb` (copy DDL into test fixture/resource) so it remains a permanent regression test after deletion. Use explicit identity migrations only where needed; `fallbackToDestructiveMigration` is forbidden. If Room rejects the legacy DB only due to missing Room identity metadata (`room_master_table` / identity hash) because the DB was created by raw `SQLiteOpenHelper`, use a one-time **non-destructive** bootstrap before Room validation (e.g. pre-open create/insert `room_master_table` identity row for the exact Room schema hash, or equivalent open-helper wrapper). No table/data drop, no destructive fallback, no schema rewrite. The fixture test must cover this case.
- **Hilt/annotation processing:** Standardize on KSP for Hilt/Room across modules. Do not mix kapt and KSP unless a dedicated task proves necessity; default is KSP only.
- **Thread policy / quality gate:** No raw `Thread(...)` / `HandlerThread(...)` in main sources. Do not add `Executors.newSingleThreadScheduledExecutor { Thread(...) }` as a migration shim. Use owned coroutine scopes/dispatchers or lifecycle-bound abstractions. If a legacy raw thread survives a phase temporarily, the quality gate must be narrowed only by an explicit allowlist with owner/release proof and a follow-up task in the same plan; default is zero.

## Preflight (before Part 1 / before any new dependency)

- [ ] **Offline dependency cache check (blocking):** run with provided env and `--offline` before adding/changing dependencies:
  - `& $gradle --offline :app:help`
  - `& $gradle --offline :app:testDebugUnitTest` (baseline)
  - For every part that adds dependencies, first run `& $gradle --offline :app:compileDebugKotlin :app:compileDebugUnitTestKotlin` (or module-equivalent compile tasks) and stop if any artifact is missing from local cache. Do not switch versions opportunistically.
- [ ] **Existing-surface inventory (blocking before Part 4 deletions):** `rg -n "SettingsBackup\.|DriveSettingsStore|WifiAdbController\.|SysVarProbe\.|EventCenterBridge\." app/src/main/java` and record call sites in the commit/notes for the migration task.
- [ ] **Real-device data safety:** confirm backup/migration plan preserves `board_journal.db` and all `c207_drive_settings` keys before deleting legacy storage classes.

## MainActivity End-State Per Part (binding checklist)

This prevents Part 1-5 from fighting over `MainActivity.kt` (currently large/fragile).

- **After Part 1:** MainActivity owns/uses `UiScheduler` + app-level `DebugDiagnosticsOwner` access; no raw debug start/stop thread; no debug owner `release()` in `onDestroy()`; existing UI behavior unchanged.
- **After Part 2:** MainActivity is orchestration/wiring only; extracted controllers own subsystems; lifecycle start/stop/release delegated; no business-logic duplication moved back into Activity.
- **After Part 3:** MainActivity reads/wires fuel-toggle and vehicle semantics through facade/store-compatible APIs only; no gearbox-temp rendering from 0x355.b1; no new CAN decode logic in Activity.
- **After Part 4:** MainActivity receives dependencies via Hilt/app graph (or narrow adapters during same part), uses `SettingsRepository`/`SettingsBackupManager`/injected system adapters; no direct singleton `SettingsBackup`/`DriveSettingsStore`/mutable global state access.
- **After Part 5:** MainActivity hosts Compose root (`setContent`) and AndroidView VD interop only; UI state comes from ViewModel/state holders; no legacy View inflation for migrated screens; lifecycle/debug/DI contracts from Parts 1-4 remain intact.
- **Every part:** MainActivity compiles, app starts, debug loopback remains 127.0.0.1-only/off-by-default, and no new raw Thread/Handler leak is introduced.

## Global Constraints

- **System/app contract:** `versionCode = 2` and `versionName` remains the current release line; APK stays platform-signed with `android:sharedUserId="android.uid.system"` in `app/src/main/AndroidManifest.xml` / `app/build.gradle.kts`. Package remains `com.c207.drive`. No OEM/system partition writes/changes.
- **Safety / CAN / privacy:** No CAN writes, no new CAN decoders by guesswork, no fake data. Preserve CAN `0x204` full VIN exclusion rule (never log/show/store full VIN). `0x355.b1` stays diagnostics/unknown only (never gearbox, never HUD/temperature-strip temperature, never labeled as gearbox). UI/diagnostics may show it only as an unknown 0x355.b1 candidate signal.
- **Debug / network:** Debug HTTP/NDJSON remains bind `127.0.0.1` only and OFF by default (`DriveSettings.debugHttpEnabled = false` default). No outbound debug listener, no remote bind, no new exposed port behavior. Imported backup cannot re-enable Wi-Fi ADB (`wifiAdbAutoStart` import invariant stays `false`) and cannot bypass schema/type validation.
- **Windowing:** VD-only window host remains the only host path; no freeform window-host resurrection. VD/zone `SurfaceView`/frame surfaces stay AndroidView interop during/after Compose migration.
- **Device/smoke targets:** Emulator smoke is only `emulator-5554` (never `192.168.1.92:5555`). Real head-unit verification only via tunnel/explicit device, never the forbidden address. Do not claim/pass car behavior without car acceptance.
- **Confirmed vehicle semantics (must preserve):** Fuel `% / L` toggle shows `% / L` (Russian UI label may be `л`); default `%`, persisted in `DriveSettings` as `showFuelLiters: Boolean` (default `false`) and included in backup/restore. Fuel `0x10C` uses explicit 66L model (`55L => 83%`). Coolant primary is `0x355.b0` (`coolantTempC`); `0x231.b1` is secondary/diagnostics fallback only and must not overwrite primary 355. LIM/TEMPO is mode semantics, not activation (display as mode LIM / mode TEMPO; never "active"). `0x355.b1` is diagnostics-only candidate (unknown); it must not populate gearbox temperature in domain/UI.
- **Data preservation:** Preserve real-device data: existing `board_journal.db` (v5 schema/data) and existing `c207_drive_settings` prefs (`settings_json`, `recent_apps`, `pinned_apps`, `host_import_rollback`, and `use_count_*`) must survive upgrade. Keep DB file name `board_journal.db`. Room must not use destructive fallback migrations.
- **Architecture/lifecycle:** No new raw `Thread` / unmanaged `postDelayed` leaks; prefer `LifecycleBound`/scoped executor/scheduler/structured coroutine scope abstractions. Board journal ownership: `BoardJournalService` is currently a plain class (not an Android `Service`); redesign keeps it as an injectable plain class owned by an app/process-level owner that survives Activity recreate (MainActivity must not shut it down on `onDestroy()` once the owner is migrated). Do not rename it to an Android Service unless a dedicated task explicitly does so. Debug HTTP/NDJSON is an app-level diagnostics owner that survives Activity recreate and has explicit start/stop.
- **Stack / migration direction (ideal target):** Hilt DI, Coroutines/Flow/StateFlow, Jetpack Compose UI (AndroidView/SurfaceView only for VD/OEM surface hosting), Room/DataStore, Media3 client, multi-module structure (`:app`, `:core-domain`, `:core-ui`, `:feature-*`, `:infra-*`). No legacy remains at end of Part 6.
- **Toolchain / offline (Windows PowerShell only):** Offline environment: Gradle/JDK/SDK dependencies must already be available locally. Do not add network-only build steps. Use the provided toolchain only:
  - `$env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'`
  - `$env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'`
  - `$gradle='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat'`
  - Run Gradle as `& $gradle --offline ...` (never `./gradle`, never `gradlew.bat` unless explicitly verified present; prefer the provided `$gradle` path).
- **Testing / baseline:** Baseline before redesign edits is 403 unit/replay tests passing (`:app:testDebugUnitTest --offline`). JUnit 4 + Robolectric where needed; Compose UI tests as introduced in Part 5. Every task: failing test/check, verify fail, implement, verify pass, commit. Every task keeps the project buildable; no broken module wiring.

## Review Focus

1. **Lifecycle/leak safety and main-thread discipline:** after `stop()`/`release()`/`shutdown()`/Activity recreate there are no leaked debug accept threads, MCU logcat reader jobs, BoardJournal scheduled work, UI-posted callbacks, duplicate collectors/jobs, or post-release UI updates; debug/file/logcat/socket work is off the UI thread.
2. **Debug/system safety and idempotency:** debug HTTP/NDJSON binds only `127.0.0.1`, defaults OFF, start/stop/toggle is idempotent, and imported backup cannot force `wifiAdbAutoStart` on.
3. **Vehicle signal semantics correctness:** `0x355.b1` is diagnostics-only candidate (never gearbox/HUD temp, never labeled gearbox); coolant `0x355.b0` primary with `0x231.b1` secondary fallback only; fuel `0x10C.b1=55` => 55L and 83% on 66L with `%/L` default `%` persisted+backup-restored; LIM/TEMPO renders as mode not activation.
4. **CAN/privacy invariants:** no CAN writes, no fake data, and `0x204` full VIN is never logged/stored/shown (only masked/match result where applicable).
5. **VD/windowing and interop regression:** VD-only path (no freeform); reflection/OEM task-manager failures return safe/logged results (no `!!` NPE); scene apply/reconcile/restore keeps correct zone visibility/focus; Compose migration does not create SurfaceView ownership races.
6. **Data migration/preservation:** legacy `c207_drive_settings` (`settings_json`, recent/favorite/use_count_*) imports intact with `showFuelLiters=false` default; `board_journal.db` v5 opens without destructive migration; backup/restore round-trips.
7. **UI parity and persisted controls:** panel/back/gesture navigation, quick controls, media autostart guards, fuel toggle, diagnostics labels, and settings keys/behavior remain unchanged except intentional spec-confirmed semantics.
8. **No-legacy/module/quality gates:** no remaining singleton/raw Thread/`!!`/mojibake in critical paths; module dependency direction enforced (`feature -> core`, `infra -> core-domain`, `app` composes); `versionCode=2`, `sharedUserId`, package, and loopback-only debug preserved.


## Part 1 ? Runtime Safety Foundation (Plan 01)

_Source: `2026-12-24-redesign-plan-01-runtime-foundation.md`_

**Binding reconciliation:** `DebugHttpServer.start()` binds synchronously (accept loop async). `DebugDiagnosticsOwner.startHttpIfEnabled()` resolves enabled/disabled state before return. MainActivity must NOT stop/release diagnostics owner on destroy (detach callbacks only). Debug HTTP must survive Activity recreate. Use `& $gradle --offline ...` with provided env.

## File Structure (this slice)

- Create: `app/src/main/java/com/c207/drive/infra/concurrency/LifecycleBound.kt` — tiny lifecycle contract for owned runtime components.
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/UiScheduler.kt` — main-thread post/delayed/cancel contract.
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/HandlerUiScheduler.kt` — Handler-backed `UiScheduler` with tracked tokens and `release()`.
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/AppDispatchers.kt` — centralized coroutine dispatchers/provider for IO/default/main.
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/AppScope.kt` — small owned `CoroutineScope` wrapper (cancel on release) for structured jobs.
- Create: `app/src/main/java/com/c207/drive/app/C207DriveApp.kt` — process-level app owner holding diagnostics owner (explicit, not mutable singleton behavior).
- Create: `app/src/main/java/com/c207/drive/system/DebugDiagnosticsOwner.kt` — app-level owner for debug HTTP/NDJSON state; explicit start/stop, idempotent.
- Create: `app/src/test/java/com/c207/drive/infra/concurrency/HandlerUiSchedulerTest.kt` — scheduler cancellation/dispatch tests.
- Create: `app/src/test/java/com/c207/drive/infra/concurrency/AppScopeTest.kt` — scope cancellation tests.
- Create: `app/src/test/java/com/c207/drive/system/DebugHttpServerLifecycleTest.kt` — start/stop idempotency and loopback binding tests.
- Create: `app/src/test/java/com/c207/drive/windowing/VirtualDisplayZoneHostReflectionSafetyTest.kt` — reflection failure returns safe result (no crash).
- Modify: `app/build.gradle.kts` — add coroutine/lifecycle dependencies.
- Modify: `app/src/main/AndroidManifest.xml` — register `C207DriveApp`.
- Modify: `app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt` — remove `!!` reflection/activeActivity hazards.
- Modify: `app/src/main/java/com/c207/drive/vehicle/TripFuelTracker.kt` — remove `!!` via local vals/early returns.
- Modify: `app/src/main/java/com/c207/drive/system/DebugHttpServer.kt` - structured start/stop, idempotent lifecycle, no raw accept thread leak. `start()` binds synchronously; only accept loop is background.
- Modify: `app/src/main/java/com/c207/drive/vehicle/McuLogObserver.kt` — cancellable reader job/scope, no raw unmanaged thread lifecycle.
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalService.kt` — structured scope/executor ownership and explicit cancellation.
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` — wire `UiScheduler` and `DebugDiagnosticsOwner`, remove raw debug start/stop threads, route debug/postDelayed hotspots through scheduler.
- Modify: `app/src/test/java/com/c207/drive/vehicle/McuLogObserverTest.kt` (only if needed) — keep existing behavior green; add lifecycle-safe seam tests only if implementation requires.
- Test: `app/src/test/java/com/c207/drive/vehicle/TripFuelTrackerTest.kt` — add regression for null-safe calculation path.

Existing docs used as baseline (read-only in this slice): `docs/CAR_TEST_PLAN_2026-12-24.md`, `docs/smoke_checklist_v5_2.md`, `docs/vd_emulator_smoke.md`.

---

### Task 1: Capture Phase 0 baseline and add runtime-safety guardrails

**Files:**
- Create: `app/src/test/java/com/c207/drive/architecture/RuntimeSafetyGuardrailTest.kt`
- Read-only baseline refs: `docs/CAR_TEST_PLAN_2026-12-24.md`, `docs/smoke_checklist_v5_2.md`, `docs/vd_emulator_smoke.md`

**Interfaces:**
- Produces: a fast JVM test that fails if `!!` appears in critical runtime packages:
  ```kotlin
  class RuntimeSafetyGuardrailTest {
      @Test fun `critical packages have no kotlin not-null assertions`() { /* scan source files */ }
  }
  ```
- Critical package roots scanned (source text): `app/src/main/java/com/c207/drive/windowing`, `app/src/main/java/com/c207/drive/vehicle`, `app/src/main/java/com/c207/drive/journal`.

- [ ] **Step 1: Write the failing guardrail test**

```kotlin
class RuntimeSafetyGuardrailTest {
    @Test
    fun `critical packages have no kotlin not-null assertions`() {
        val roots = listOf("windowing", "vehicle", "journal")
            .map { java.io.File("src/main/java/com/c207/drive/$it") }
        val offenders = roots.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }
                .flatMap { file ->
                    file.readLines().mapIndexedNotNull { idx, line ->
                        if ("!!" in line) "${file.path}:${idx + 1}: ${line.trim()}" else null
                    }
                }
        }
        org.junit.Assert.assertTrue("Forbidden !! in critical packages:\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }
}
```

- [ ] **Step 2: Run test to verify it fails (proves gate catches current debt)**

Run: `cd D:\GT7\C207Drive; $env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'; $env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'; & 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat' --offline :app:testDebugUnitTest --tests com.c207.drive.architecture.RuntimeSafetyGuardrailTest`
Expected: FAIL listing `VirtualDisplayZoneHost.kt` and `TripFuelTracker.kt` `!!` lines (and any other current offenders in scanned packages).

- [ ] **Step 3: Record baseline command for existing suite (no code change)**

Run: same env, then `& $gradle --offline :app:testDebugUnitTest`
Expected: PASS with existing suite green (baseline currently 403 tests PASS per 2026-12-24 audit; record actual count in commit message/body if different).

- [ ] **Step 4: Commit guardrail test (red gate intentionally documents debt)**

```bash
git add app/src/test/java/com/c207/drive/architecture/RuntimeSafetyGuardrailTest.kt
git commit -m "test(guardrail): forbid not-null assertions in critical runtime packages"
```

Note: if the team prefers the branch green at every commit, move this test addition to after Task 5 and keep Step 2 as a local red check; do not weaken the assertion.

### Task 2: Add coroutine/lifecycle dependencies

**Files:**
- Modify: `app/build.gradle.kts`
- Test: existing build/test invocation (dependency resolution gate)

**Interfaces:**
- Produces: buildscript dependencies available to app code:
  - `implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")`
  - `implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")`

- [ ] **Step 1: Write the failing compile check**

Create a temporary local compile probe (do not commit) or run test compile after adding a tiny reference in Task 3; alternatively add deps first and verify configuration resolves. Preferred: add deps, then run `:app:compileDebugUnitTestKotlin --offline`.
Expected before dep add when coroutine classes are referenced: unresolved reference `kotlinx`.

- [ ] **Step 2: Add minimal dependencies to `app/build.gradle.kts`**

```kotlin
dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    // existing test deps unchanged
}
```

- [ ] **Step 3: Run dependency/compile verification**

Run: `cd D:\GT7\C207Drive; $env:JAVA_HOME=...; $env:ANDROID_HOME=...; & $gradle --offline :app:compileDebugKotlin :app:compileDebugUnitTestKotlin`
Expected: PASS (or clear offline-cache miss; if cache miss, document exact missing artifact and stop before guessing versions).

- [ ] **Step 4: Commit**

```bash
git add app/build.gradle.kts
git commit -m "build: add coroutines and lifecycle runtime dependencies"
```

### Task 3: Introduce lifecycle-bound concurrency primitives

**Files:**
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/LifecycleBound.kt`
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/UiScheduler.kt`
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/HandlerUiScheduler.kt`
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/AppDispatchers.kt`
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/AppScope.kt`
- Test: `app/src/test/java/com/c207/drive/infra/concurrency/HandlerUiSchedulerTest.kt`
- Test: `app/src/test/java/com/c207/drive/infra/concurrency/AppScopeTest.kt`

**Interfaces:**
- Consumes: Android `Handler`/`Looper` for UI scheduler; kotlinx-coroutines for scope/dispatchers.
- Produces:
  ```kotlin
  package com.c207.drive.infra.concurrency
  interface LifecycleBound { fun start() {} fun stop() {} fun release() {} }

  interface UiScheduler : LifecycleBound {
      fun post(action: Runnable)
      fun postDelayed(action: Runnable, delayMs: Long): Runnable
      fun remove(action: Runnable)
      override fun release() // removes all pending callbacks/messages owned by this scheduler
  }

  class HandlerUiScheduler(
      private val handler: Handler = Handler(Looper.getMainLooper())
  ) : UiScheduler {
      override fun post(action: Runnable) { /* track + handler.post */ }
      override fun postDelayed(action: Runnable, delayMs: Long): Runnable { /* track + postDelayed */ }
      override fun remove(action: Runnable) { /* removeCallbacks + untrack */ }
      override fun release() { /* removeCallbacksAndMessages(null) + clear tracked */ }
  }

  data class AppDispatchers(
      val io: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO,
      val default: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
      val main: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Main.immediate,
  )

  class AppScope(dispatcher: kotlinx.coroutines.CoroutineDispatcher) : LifecycleBound {
      val coroutineScope: kotlinx.coroutines.CoroutineScope // SupervisorJob() + dispatcher
      override fun release() // cancels SupervisorJob
  }
  ```

- [ ] **Step 1: Write failing scheduler tests**

```kotlin
@RunWith(org.robolectric.RobolectricTestRunner::class)
class HandlerUiSchedulerTest {
    @Test fun `postDelayed runs action on looper`() {
        val scheduler = HandlerUiScheduler(Handler(Looper.getMainLooper()))
        var runs = 0
        scheduler.postDelayed(Runnable { runs++ }, 100)
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        org.junit.Assert.assertEquals(1, runs)
    }
    @Test fun `release cancels pending action`() {
        val scheduler = HandlerUiScheduler(Handler(Looper.getMainLooper()))
        var runs = 0
        scheduler.postDelayed(Runnable { runs++ }, 100)
        scheduler.release()
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        org.junit.Assert.assertEquals(0, runs)
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `... --tests com.c207.drive.infra.concurrency.HandlerUiSchedulerTest`
Expected: FAIL with unresolved `HandlerUiScheduler`/`UiScheduler`.

- [ ] **Step 3: Implement minimal primitives**

Implementation notes (no extra behavior):
- `HandlerUiScheduler` keeps a `MutableSet<Runnable>` guarded by lock; wraps every action in a Runnable that removes itself before run; `remove`/`release` remove callbacks and clear set.
- `AppScope` creates `CoroutineScope(SupervisorJob() + dispatcher)` and `release()` calls `coroutineScope.cancel()`.
- No global mutable singleton state; callers own instances.

- [ ] **Step 4: Write failing AppScope test and make it pass**

```kotlin
class AppScopeTest {
    @Test fun `release cancels scope`() {
        val scope = AppScope(kotlinx.coroutines.Dispatchers.Unconfined)
        org.junit.Assert.assertTrue(scope.coroutineScope.isActive)
        scope.release()
        org.junit.Assert.assertFalse(scope.coroutineScope.isActive)
    }
}
```

Run: `... --tests com.c207.drive.infra.concurrency.HandlerUiSchedulerTest --tests com.c207.drive.infra.concurrency.AppScopeTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/infra/concurrency/ app/src/test/java/com/c207/drive/infra/concurrency/
git commit -m "infra: add lifecycle-bound ui scheduler and coroutine scope primitives"
```

### Task 4: Remove CRITICAL `!!` in `VirtualDisplayZoneHost`

**Files:**
- Modify: `app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt:600-620,784-805`
- Test: `app/src/test/java/com/c207/drive/windowing/VirtualDisplayZoneHostReflectionSafetyTest.kt`

**Interfaces:**
- Consumes: existing `zones`/`closeZone`/`holder.activeActivity`/`holder.activePackage` state inside `VirtualDisplayZoneHost`.
- Produces: no-crash reflection guard and no-crash active-activity guard:
  ```kotlin
  // inside VirtualDisplayZoneHost
  private fun resolveTaskApi(): Pair<Any, java.lang.reflect.Method>? // returns null on any reflection failure
  private val taskApi by lazy { resolveTaskApi() }
  ```
  Behavior contract: when task service reflection fails, `tasksOnDisplay()` returns `null` (existing caller already handles null). When `activeActivity` is blank/null at restart time, `restartZoneApp()` returns `false` and sets `holder.lastError` to a stable code (`restart:noActivity`) instead of NPE.

- [ ] **Step 1: Write the failing reflection-safety test**

```kotlin
package com.c207.drive.windowing

import org.junit.Assert.assertNull
import org.junit.Test

class VirtualDisplayZoneHostReflectionSafetyTest {
    @Test
    fun `resolveTaskApi returns null when reflection target is unavailable`() {
        val resolved = VirtualDisplayZoneHostReflection.resolveTaskApi(
            className = "android.app.NoSuchTaskManager",
            methodName = "getService"
        )
        assertNull(resolved)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `... --tests com.c207.drive.windowing.VirtualDisplayZoneHostReflectionSafetyTest`
Expected: FAIL with unresolved `VirtualDisplayZoneHostReflection`.

- [ ] **Step 3: Implement minimal safe adapter**

Add a small testable helper in the same file (or new file `app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHostReflection.kt` if preferred; keep it tiny):

```kotlin
package com.c207.drive.windowing

internal object VirtualDisplayZoneHostReflection {
    fun resolveTaskApi(
        className: String = "android.app.ActivityTaskManager",
        methodName: String = "getService",
        taskMethod: String = "getTasks",
    ): Pair<Any, java.lang.reflect.Method>? = runCatching {
        val svc = Class.forName(className).getMethod(methodName).invoke(null) ?: return null
        svc to svc.javaClass.getMethod(taskMethod, Integer.TYPE, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE, Integer.TYPE)
    }.getOrNull()
}
```

Then in `VirtualDisplayZoneHost.kt`:
- replace `taskApi` lazy body with `VirtualDisplayZoneHostReflection.resolveTaskApi()` (no `!!`).
- replace `restartZoneApp`:
  ```kotlin
  val activity = holder.activeActivity
  val intent = if (!activity.isNullOrBlank()) {
      Intent(Intent.ACTION_MAIN).apply {
          addCategory(Intent.CATEGORY_LAUNCHER)
          setClassName(pkg, activity)
      }
  } else {
      context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
  }
  ```

- [ ] **Step 4: Run tests to verify pass**

Run: `... --tests com.c207.drive.windowing.VirtualDisplayZoneHostReflectionSafetyTest`
Expected: PASS.

- [ ] **Step 5: Run guardrail test (should still fail only for TripFuelTracker now)**

Run: `... --tests com.c207.drive.architecture.RuntimeSafetyGuardrailTest`
Expected: FAIL only listing `TripFuelTracker.kt:113,129` (VirtualDisplayZoneHost `!!` removed).

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHostReflection.kt app/src/test/java/com/c207/drive/windowing/VirtualDisplayZoneHostReflectionSafetyTest.kt
git commit -m "fix(windowing): guard task-manager reflection and restart activity nulls"
```

### Task 5: Remove CRITICAL `!!` in `TripFuelTracker`

**Files:**
- Modify: `app/src/main/java/com/c207/drive/vehicle/TripFuelTracker.kt:108-139`
- Test: `app/src/test/java/com/c207/drive/vehicle/TripFuelTrackerTest.kt`

**Interfaces:**
- Consumes: existing `tripStartOdoKm`, `lastOdoKm`, `currentFuelLiters`, `effective` locals in `currentSnapshot()`.
- Produces: same `Snapshot` values with null-safe locals:
  ```kotlin
  val start = tripStartOdoKm
  val last = lastOdoKm
  val tripKm = if (start != null && last != null) (last - start).coerceAtLeast(0f) else null
  ...
  val fuel = currentFuelLiters
  val hasFuel = fuel != null && fuel in 0..72
  val range = if (hasFuel) ((fuel * 100f) / effective).roundToInt().coerceIn(0, 1500) else null
  ```

- [ ] **Step 1: Write the failing regression test (behavior lock + no-null-assumption path)**

Add to `TripFuelTrackerTest.kt`:

```kotlin
@Test
fun `currentSnapshot returns null range when fuel missing but odometer present`() {
    val tracker = TripFuelTracker(loadRaw = { null }, saveRaw = {})
    tracker.update(odometerKm = 1000.0f, fuelLiters = null)
    tracker.update(odometerKm = 1012.5f, fuelLiters = null)
    val snap = tracker.currentSnapshot(currentFuelLiters = null)
    org.junit.Assert.assertEquals(12.5f, snap.tripDistanceKm!!, 0.01f)
    org.junit.Assert.assertNull(snap.estimatedRangeKm)
}
```

(Use existing test style in file; keep assertion values aligned with actual existing semantics.)

- [ ] **Step 2: Run test to verify it passes/fails as expected**

Run: `... --tests com.c207.drive.vehicle.TripFuelTrackerTest`
Expected: PASS before refactor (behavior lock). This is a characterization test; the guardrail from Task 1 is the red gate for `!!`.

- [ ] **Step 3: Refactor `currentSnapshot()` to remove `!!`**

Replace the two `!!` sites with local vals as in the interface block. Do not alter formulas, thresholds, or return shape.

- [ ] **Step 4: Run tests to verify pass**

Run: `... --tests com.c207.drive.vehicle.TripFuelTrackerTest --tests com.c207.drive.architecture.RuntimeSafetyGuardrailTest`
Expected: PASS (guardrail now fully green for `windowing/vehicle/journal`).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/TripFuelTracker.kt app/src/test/java/com/c207/drive/vehicle/TripFuelTrackerTest.kt
git commit -m "fix(vehicle): remove trip fuel tracker not-null assertions"
```

### Task 6: Make `DebugHttpServer` lifecycle-safe and idempotent

**Files:**
- Modify: `app/src/main/java/com/c207/drive/system/DebugHttpServer.kt`
- Test: `app/src/test/java/com/c207/drive/system/DebugHttpServerLifecycleTest.kt`

**Interfaces:**
- Consumes: existing constructor `DebugHttpServer(port, bindHost = "127.0.0.1", snapshot: () -> String)`.
- Produces: same public API, structured ownership:
  ```kotlin
  class DebugHttpServer(
      private val port: Int = 8765,
      private val bindHost: String = "127.0.0.1",
      private val snapshot: () -> String,
      private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO,
  ) : com.c207.drive.infra.concurrency.LifecycleBound {
      fun start()   // idempotent; SYNCHRONOUSLY binds ServerSocket on 127.0.0.1 and publishes running/port, then launches accept loop in owned CoroutineScope
      fun stop()    // idempotent; closes socket + cancels scope; safe to call repeatedly
      fun isRunning(): Boolean
      fun listeningPort(): Int
  }
  ```
  Implementation rule (binding): `start()` must bind/listen synchronously so `isRunning()==true` and `listeningPort()` are valid immediately after a successful return. Only the accept loop runs in background. Keep `ServerSocket` blocking accept; cancellation is achieved by closing the socket (existing pattern) and cancelling the owned `AppScope`/`SupervisorJob`. No raw `Thread(...)`. Bind failure must not leave a half-running accept thread.

- [ ] **Step 1: Write failing lifecycle tests**

```kotlin
class DebugHttpServerLifecycleTest {
    @Test fun `start stop is idempotent and binds loopback`() {
        val server = DebugHttpServer(port = 0, bindHost = "127.0.0.1", snapshot = { """{"ok":true}""" })
        server.start(); server.start()
        org.junit.Assert.assertTrue(server.isRunning())
        org.junit.Assert.assertTrue(server.listeningPort() > 0)
        server.stop(); server.stop()
        org.junit.Assert.assertFalse(server.isRunning())
        org.junit.Assert.assertEquals(-1, server.listeningPort())
    }

    @Test fun `health endpoint responds while running`() {
        val server = DebugHttpServer(port = 0, bindHost = "127.0.0.1", snapshot = { """{"v":1}""" })
        server.start()
        try {
            val conn = java.net.URL("http://127.0.0.1:${server.listeningPort()}/health").openConnection() as java.net.HttpURLConnection
            org.junit.Assert.assertEquals(200, conn.responseCode)
        } finally {
            server.stop()
        }
    }
}
```

- [ ] **Step 2: Run test to verify it fails / or compile fails before refactor**

Run: `... --tests com.c207.drive.system.DebugHttpServerLifecycleTest`
Expected: compile or behavior mismatch depending on constructor/signature; after adding signature default it should compile and current impl may pass idempotency but still uses raw threads (treat as characterization, then refactor).

- [ ] **Step 3: Refactor server to owned coroutine scope**

Algorithm:
- create `private val scope = AppScope(ioDispatcher)` (or equivalent owned `CoroutineScope(SupervisorJob()+ioDispatcher)`).
- `start()`: synchronized; if running return; open `ServerSocket`; set running/port; launch accept loop in `scope.coroutineScope`.
- accept loop: same behavior as now (`soTimeout=1000`, accept, handle client in `withContext`/limited dispatcher or same IO scope launch), but no `ExecutorService`/`Thread` factories.
- `stop()`: synchronized snapshot+clear state; close socket; cancel scope; no executor shutdown.
- keep `safeSnapshot()`/`handleClient()` behavior unchanged.

- [ ] **Step 4: Run tests to verify pass**

Run: `... --tests com.c207.drive.system.DebugHttpServerLifecycleTest --tests com.c207.drive.system.DebugSnapshotFormatterTest --tests com.c207.drive.system.DebugRecorderTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/system/DebugHttpServer.kt app/src/test/java/com/c207/drive/system/DebugHttpServerLifecycleTest.kt
git commit -m "refactor(debug): run http server on structured coroutine scope"
```

### Task 7: Make `McuLogObserver` cancellable without raw thread lifecycle

**Files:**
- Modify: `app/src/main/java/com/c207/drive/vehicle/McuLogObserver.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/McuLogObserverTest.kt`

**Interfaces:**
- Consumes: existing callbacks (`onFrame`, `onRawCanBatch`, `onRawCanObservation`, `onHighRateWheelSpeeds`) and `rawFrameCache`.
- Produces: same public API, owned scope:
  ```kotlin
  internal class McuLogObserver(
      private val onFrame: (ByteArray) -> Unit,
      private val onRawCanBatch: (Map<Int, RawCanC207Decoder.Reading>) -> Boolean = { true },
      private val onRawCanObservation: (Map<Int, RawCanC207Decoder.Reading>, Long?) -> Unit = { _, _ -> },
      private val onHighRateWheelSpeeds: ((RawCanC207Decoder.Reading.WheelSpeeds, Long) -> Unit)? = null,
      private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO,
      private val mainDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Main.immediate,
  ) : com.c207.drive.infra.concurrency.LifecycleBound {
      @Volatile var highRateWheelEnabled: Boolean = false
      @Volatile var rawFrameCache: LiveFrameCache? = null
      @Synchronized fun start()
      @Synchronized fun stop()
  }
  ```

- [ ] **Step 1: Write failing/locking tests for existing companion behavior (characterization)**

Extend `McuLogObserverTest.kt` only if needed; keep existing test green. Add:

```kotlin
@Test
fun `sourceTimestampMs rejects invalid values`() {
    org.junit.Assert.assertNull(McuLogObserver.sourceTimestampMs("not-a-ts SerialPortData: rx"))
    org.junit.Assert.assertNull(McuLogObserver.sourceTimestampMs("100.0 SerialPortData: rx"))
}
```

- [ ] **Step 2: Run test to verify it passes (characterization)**

Run: `... --tests com.c207.drive.vehicle.McuLogObserverTest`
Expected: PASS.

- [ ] **Step 3: Refactor observer lifecycle**

Algorithm:
- Replace raw `Thread(...).start()` with an owned `CoroutineScope(SupervisorJob() + ioDispatcher)`.
- `start()` creates a `Session` and launches a `while (isActive && session.active)` loop on IO.
- Keep `ProcessBuilder logcat` blocking read; on `stop()` set `active=false`, destroy process, cancel scope/job, reset coalescer, null session.
- Replace `main.post { ... }` / `schedule = { delayMs, task -> main.postDelayed(...) }` with `CoroutineScope(mainDispatcher)`/`Handler(Looper.getMainLooper())` only through a small main scheduler seam: prefer `scope.launch(mainDispatcher) { ... }` for posts and `launch(mainDispatcher) { delay(delayMs); ... }` for delayed coalescer ticks; keep semantics identical.
- Preserve `SUPPORTED_CAN_IDS`, `isIndependentReading`, `isSupportedFrame`, `sourceTimestampMs` behavior.

- [ ] **Step 4: Run tests to verify pass**

Run: `... --tests com.c207.drive.vehicle.McuLogObserverTest --tests com.c207.drive.vehicle.RawCanC207DecoderTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/McuLogObserver.kt app/src/test/java/com/c207/drive/vehicle/McuLogObserverTest.kt
git commit -m "refactor(vehicle): make mcu log observer lifecycle cancellable"
```

### Task 8: Make `BoardJournalService` lifecycle explicit and structured

**Files:**
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalService.kt`
- Test: `app/src/test/java/com/c207/drive/journal/JournalEnginesTest.kt` (existing; no behavior change) and add `app/src/test/java/com/c207/drive/journal/BoardJournalServiceLifecycleTest.kt` if a safe seam exists

**Interfaces:**
- Consumes: existing constructor/context/callback.
- Produces: same public methods (`start`, `shutdown`, `onAccSleeping`, `setCanStreamOwned`, `addListener`, `removeListener`, `currentSnapshot`, `query*` methods) with owned structured execution:
  ```kotlin
  class BoardJournalService(
      private val context: Context,
      private val onHighFreqWheelChanged: (Boolean) -> Unit = {},
      private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default.limitedParallelism(1),
      private val mainDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Main.immediate,
  ) : com.c207.drive.infra.concurrency.LifecycleBound
  ```
  Behavior contract:
  - `start()` is idempotent.
  - `shutdown()` is idempotent, cancels periodic work, stops accepting samples, closes DB once on the owned executor context.
  - no raw `Thread(r, "C207-Journal")` factory; no leaked `postDelayed`/scheduled task after shutdown.

- [ ] **Step 1: Write failing lifecycle characterization test (minimal, no Android DB dependency)**

```kotlin
class BoardJournalServiceLifecycleTest {
    @Test fun `shutdown is idempotent`() {
        // Use Robolectric application context.
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val svc = BoardJournalService(ctx)
        svc.shutdown()
        svc.shutdown() // must not throw
    }
}
```

(If Robolectric setup is heavy, place under Robolectric runner; keep test narrow.)

- [ ] **Step 2: Run test to verify current behavior**

Run: `... --tests com.c207.drive.journal.BoardJournalServiceLifecycleTest`
Expected: PASS with current impl (characterization) or FAIL only on test harness; adjust harness, not production behavior.

- [ ] **Step 3: Refactor to structured scope**

Algorithm:
- Replace `Executors.newSingleThreadScheduledExecutor { Thread(...) }` + `main Handler` with:
  - owned `CoroutineScope(SupervisorJob() + ioDispatcher)` for serial journal work.
  - owned main dispatcher for listener callbacks (`withContext(mainDispatcher)` / `scope.launch(mainDispatcher)`), no raw `Handler`.
- Re-implement `submit`/`submitCanSample` as scope launches guarded by `closing`/`canOwned`/generation/pending counter.
- Re-implement periodic 1s check as a single launched coroutine loop (`while (isActive) { delay(1000); ... }`) started in `start()`.
- `shutdown()`: set closing/accepting flags, cancel periodic work by scope cancel, perform final persist/close in a controlled finalization path. Avoid blocking UI; preserve best-effort persistence semantics already used.
- Keep DB access serialized (single-thread dispatcher / limitedParallelism(1)).

- [ ] **Step 4: Run tests to verify pass**

Run: `... --tests com.c207.drive.journal.BoardJournalServiceLifecycleTest --tests com.c207.drive.journal.JournalEnginesTest --tests com.c207.drive.journal.JournalConsumptionBaselineTest --tests com.c207.drive.journal.JournalCostAccountingTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/journal/BoardJournalService.kt app/src/test/java/com/c207/drive/journal/BoardJournalServiceLifecycleTest.kt
git commit -m "refactor(journal): replace executor lifecycle with structured scope"
```

### Task 9: Add app-level debug diagnostics owner and route MainActivity hotspots through scheduler

**Files:**
- Create: `app/src/main/java/com/c207/drive/app/C207DriveApp.kt`
- Create: `app/src/main/java/com/c207/drive/system/DebugDiagnosticsOwner.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Test: `app/src/test/java/com/c207/drive/system/DebugDiagnosticsOwnerTest.kt`

**Interfaces:**
- Consumes: `DebugHttpServer`, `DebugRecorder`, `AppScope`/dispatchers.
- Produces:
  ```kotlin
  package com.c207.drive.app
  class C207DriveApp : android.app.Application() {
      val debugDiagnosticsOwner: com.c207.drive.system.DebugDiagnosticsOwner by lazy { com.c207.drive.system.DebugDiagnosticsOwner() }
  }
  ```

  ```kotlin
  package com.c207.drive.system
  class DebugDiagnosticsOwner(
      private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO,
  ) : com.c207.drive.infra.concurrency.LifecycleBound {
      fun startHttpIfEnabled(enabled: Boolean, snapshot: () -> String, onStateChanged: () -> Unit = {}) // synchronous bind/disable decision; idempotent
      fun detachCallbacks() // optional: detach Activity callbacks without stopping server
      fun stopHttp(onStateChanged: () -> Unit = {})
      fun startRecorder(dir: java.io.File): DebugRecorder
      fun stopRecorder()
      fun recorder(): DebugRecorder?
      fun httpServer(): DebugHttpServer?
      fun isHttpRunning(): Boolean
      override fun release() // explicit app/process-owner release only
  }
  ```
  Owner rules: loopback only (`127.0.0.1`), idempotent start/stop. `startHttpIfEnabled()` performs the bind/disable decision synchronously (server bind is synchronous; accept loop may be background). No raw `Thread("debug-http-start")` / `Thread("debug-http-stop")`. MainActivity must NOT call `release()`/`stop()` on destroy; it may only detach callbacks. Owner stops on explicit debug toggle OFF or app/process-owner release.

- [ ] **Step 1: Write failing owner test**

```kotlin
class DebugDiagnosticsOwnerTest {
    @Test fun `stopHttp is idempotent when never started`() {
        val owner = DebugDiagnosticsOwner(ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined)
        owner.stopHttp()
        owner.stopHttp()
        org.junit.Assert.assertFalse(owner.isHttpRunning())
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `... --tests com.c207.drive.system.DebugDiagnosticsOwnerTest`
Expected: FAIL unresolved `DebugDiagnosticsOwner`.

- [ ] **Step 3: Implement owner and app class**

Implementation notes:
- `DebugDiagnosticsOwner` holds `@Volatile private var server: DebugHttpServer?` and `@Volatile private var recorder: DebugRecorder?` and an `AppScope(ioDispatcher)`.
- `startHttpIfEnabled`: if disabled -> stop and return; if running -> update snapshot/callback and return. If enabling, construct/start `DebugHttpServer(port=8765, bindHost="127.0.0.1", snapshot=snapshot)` synchronously so bind/port/running state is known before return (the server's accept loop may run in background after bind). On failure ensure stopped. Invoke `onStateChanged` on main dispatcher when state actually changes. Never start duplicate servers.
- `stopHttp`: capture server, null field, cancel/stop in scope; safe when null.
- `startRecorder/stopRecorder`: own recorder lifecycle; stop is idempotent.
- `release()` stops http/recorder and releases scope.

- [ ] **Step 4: Register `C207DriveApp` in manifest**

Modify `app/src/main/AndroidManifest.xml` application tag:

```xml
<application
    android:name=".app.C207DriveApp"
    android:allowBackup="false"
    ...
>
```

Do not alter permissions, sharedUserId, exported components, or service declarations.

- [ ] **Step 5: Wire MainActivity to owner + UiScheduler (minimal, mechanical)**

In `MainActivity.kt`:
- Replace:
  - `private val snapBackHandler = android.os.Handler(android.os.Looper.getMainLooper())` (line ~285)
  - `private val handler = android.os.Handler(android.os.Looper.getMainLooper())` (line ~1404)
  with:
  ```kotlin
  private val uiScheduler = com.c207.drive.infra.concurrency.HandlerUiScheduler(android.os.Handler(android.os.Looper.getMainLooper()))
  ```
- Replace handler usages with scheduler calls:
  - `snapBackHandler.postDelayed(r, ms)` / `handler.postDelayed(r, ms)` -> `uiScheduler.postDelayed(r, ms)`
  - `snapBackHandler.post(r)` / `handler.post(r)` -> `uiScheduler.post(r)`
  - `snapBackHandler.removeCallbacks(r)` / `handler.removeCallbacks(r)` -> `uiScheduler.remove(r)`
  - `snapBackHandler.removeCallbacksAndMessages(null)` -> `uiScheduler.release()`
- Remove raw debug start/stop threads and debug executor:
  - delete `debugRecordExecutor` field.
  - `startDebugRecorder()` / `stopDebugRecorder()` delegate to `debugDiagnosticsOwner()` from app.
  - `startDebugHttpIfEnabled()` / `stopDebugHttp()` delegate to owner; remove `Thread({ ... }, "debug-http-start")` and `Thread({ ... }, "debug-http-stop")`.
  - add helper:
    ```kotlin
    private fun debugDiagnosticsOwner() = (application as com.c207.drive.app.C207DriveApp).debugDiagnosticsOwner
    ```
- Keep snapshot/NDJSON formatting behavior unchanged. Replace direct `debugRecorder?.append` off-thread path with owner-provided recorder access; if keeping async append, run it on `lifecycleScope`/`AppScope` IO dispatcher (no raw executor).
- In `onDestroy()`: `uiScheduler.release()`; detach Activity callbacks from `debugDiagnosticsOwner` only (do **NOT** call `release()`/`stopHttp()` on destroy; diagnostics owner survives recreate). Keep `mcuLogObserver.stop()` as its owner requires. For `BoardJournalService`: before Part 4 migration it may still be Activity-owned (shutdown allowed only if still Activity-owned); after Part 4 migration it becomes app/process-level owner and MainActivity must NOT shut it down on destroy.

Important lifecycle note (from spec): debug HTTP/NDJSON is an app-level diagnostics owner that survives Activity recreate and has explicit start/stop. Therefore:
- `onDestroy()` must **not** stop diagnostics just because Activity is recreating; it should only detach Activity callbacks.
- diagnostics are stopped only by explicit UI/debug toggle actions (`stopDebugHttp()`, `stopDebugRecorder()`) and by `C207DriveApp`/process death.
- implement owner callbacks with weak/activity-bound references or simple `onStateChanged` lambdas replaced by `startDebugHttpIfEnabled()` callers; clear callback on `onDestroy()`.

Adjust `DebugDiagnosticsOwner` API if needed to support callback detachment:
```kotlin
fun attachUi(onStateChanged: () -> Unit)
fun detachUi()
```

- [ ] **Step 6: Run targeted tests**

Run: `... --tests com.c207.drive.system.DebugDiagnosticsOwnerTest --tests com.c207.drive.system.DebugHttpServerLifecycleTest --tests com.c207.drive.system.DebugRecorderTest --tests com.c207.drive.system.DebugSnapshotFormatterTest`
Expected: PASS.

- [ ] **Step 7: Run full unit suite**

Run: `cd D:\GT7\C207Drive; $env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'; $env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'; & 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat' --offline :app:testDebugUnitTest`
Expected: PASS, all existing tests green (>= 403, plus new tests from this plan).

- [ ] **Step 8: Commit**

```bash
git add app/src/main/AndroidManifest.xml app/src/main/java/com/c207/drive/app/C207DriveApp.kt app/src/main/java/com/c207/drive/system/DebugDiagnosticsOwner.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/system/DebugDiagnosticsOwnerTest.kt
git commit -m "refactor(debug): move diagnostics to app-owned lifecycle and centralize ui scheduler"
```

### Task 10: Final verification and evidence capture

**Files:**
- Modify (optional, only if needed): `docs/superpowers/plans/2026-12-24-redesign-plan-01-runtime-foundation.md` (check off executed steps) — do not create new docs unless required.
- No production code changes unless verification finds a real defect.

**Interfaces:**
- Consumes: completed Tasks 1-9.
- Produces: verified command evidence for the slice.

- [ ] **Step 1: Run full JVM test suite**

Run: `cd D:\GT7\C207Drive; $env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'; $env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'; & 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat' --offline :app:testDebugUnitTest`
Expected: `BUILD SUCCESSFUL`; test count >= 403.

- [ ] **Step 2: Run focused lifecycle/reflection tests**

Run: `... --offline :app:testDebugUnitTest --tests com.c207.drive.architecture.RuntimeSafetyGuardrailTest --tests com.c207.drive.infra.concurrency.HandlerUiSchedulerTest --tests com.c207.drive.infra.concurrency.AppScopeTest --tests com.c207.drive.windowing.VirtualDisplayZoneHostReflectionSafetyTest --tests com.c207.drive.system.DebugHttpServerLifecycleTest --tests com.c207.drive.system.DebugDiagnosticsOwnerTest --tests com.c207.drive.vehicle.TripFuelTrackerTest --tests com.c207.drive.vehicle.McuLogObserverTest --tests com.c207.drive.journal.BoardJournalServiceLifecycleTest`
Expected: PASS.

- [ ] **Step 3: Confirm no raw debug thread names remain in touched components**

Run: `cd D:\GT7\C207Drive; Select-String -Path app\src\main\java\com\c207\drive\MainActivity.kt,app\src\main\java\com\c207\drive\system\DebugHttpServer.kt,app\src\main\java\com\c207\drive\vehicle\McuLogObserver.kt,app\src\main\java\com\c207\drive\journal\BoardJournalService.kt -Pattern 'Thread\(|"debug-http-start"|"debug-http-stop"|"C207-MCU-log"|"debug-recorder"'`
Expected: no matches (or only justified, documented exception; none expected in this slice).

- [ ] **Step 4: Confirm critical `!!` gate is clean**

Run: `cd D:\GT7\C207Drive; Select-String -Path app\src\main\java\com\c207\drive\windowing\*.kt,app\src\main\java\com\c207\drive\vehicle\*.kt,app\src\main\java\com\c207\drive\journal\*.kt -Pattern '!!'`
Expected: no matches.

- [ ] **Step 5: Emulator smoke (only when build/install is requested later)**

Do not run on `192.168.1.92:5555`.
If emulator smoke is requested: use `emulator-5554` and follow `docs/vd_emulator_smoke.md` + debug toggle checks (HTTP OFF default, enable/disable idempotent, recorder start/stop).

- [ ] **Step 6: Commit verification note only if files changed**

If no files changed, no commit. If plan checkboxes were updated:

```bash
git add docs/superpowers/plans/2026-12-24-redesign-plan-01-runtime-foundation.md
git commit -m "docs(plan): mark runtime foundation slice verification"
```

## Out of Scope (explicitly deferred)

- MainActivity feature decomposition (`CockpitShellController`, `ZoneWindowController`, etc.) — Plan 02/Phase 2.
- `VehicleStateRepository` split into reducer/policy/store — Phase 3.
- Singleton/state cleanup beyond the debug diagnostics owner introduced here — Phase 4.
- Compose/MVI/Hilt/Room/DataStore/Media3 migration — later plans per target stack roadmap.
- Fuel `%/L` persistence toggle UI/settings redesign, LIM semantics UI, coolant semantics changes — only with dedicated tests/spec.
- Any car-side acceptance claim in this environment.

## Self-Review Notes

- Spec coverage: Phase 0 safety net (Task 1, Task 10) and Phase 1 runtime safety (Tasks 2-9) are covered; CRITICAL `!!` sites named in audit are covered (Tasks 4-5); raw thread/handler leaks in DebugHttpServer/McuLogObserver/BoardJournalService/MainActivity debug start-stop are covered (Tasks 6-9); coroutine deps/scheduler abstraction covered (Tasks 2-3); behavior preserved by existing suite gate (Tasks 1,10).
- Type consistency: `LifecycleBound`/`UiScheduler`/`HandlerUiScheduler`/`AppScope`/`AppDispatchers` defined once in Task 3 and reused by name later; `DebugDiagnosticsOwner` defined in Task 9 and used by MainActivity; `VirtualDisplayZoneHostReflection.resolveTaskApi` defined in Task 4.
- No placeholders/TBD; commands include expected outputs.
- Review focus items mapped to tasks: reflection failure (Task 4), lifecycle leak safety (Tasks 3,6,7,8,9), debug idempotency/loopback (Tasks 6,9), behavior preservation (Tasks 1,5,10), main-thread safety (Tasks 6,7,9).


## Part 2 ? MainActivity Decomposition (Plan 02)

_Source: `2026-12-24-redesign-plan-02-mainactivity-decomposition.md`_

## Assumptions (Plan 01 dependency)

- Plan 01 (`docs/superpowers/plans/2026-12-24-redesign-plan-01-runtime-foundation.md`) is not present in this worktree at plan time. This plan assumes its concepts exist or are introduced before/alongside execution: `LifecycleBound` (or equivalent), scoped executor/scheduler, no raw Threads, and `!!` removed in VD/TripFuel.
- If those abstractions are missing during execution, Task 1 adds a minimal `com.c207.drive.infra.concurrency.LifecycleBound` interface only (no new runtime framework) and uses it for new controllers.

---

### Task 1: Controller package, lifecycle contract, and debug snapshot seam

**Files:**
- Create: `app/src/main/java/com/c207/drive/infra/concurrency/LifecycleBound.kt` (only if missing; reuse if Plan 01 already added it)
- Create: `app/src/main/java/com/c207/drive/ui/controllers/DebugSnapshotBuilder.kt`
- Create: `app/src/main/java/com/c207/drive/ui/controllers/DebugSnapshotPayload.kt` (moved from `MainActivity` nested data class; identical fields)
- Test: `app/src/test/java/com/c207/drive/ui/controllers/DebugSnapshotBuilderTest.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` (remove nested `DebugSnapshotPayload`, delegate `buildDebugSnapshotJson()` to builder)
- Test: existing `app/src/test/java/com/c207/drive/**` (baseline)

**Interfaces:**
- Consumes: `latestVehicleState: VehicleState`, debug status/port/recorder state, existing snapshot field values from MainActivity.
- Produces: reuse canonical `com.c207.drive.infra.concurrency.LifecycleBound` (only if missing; reuse Part 1); `data class DebugSnapshotPayload(ts: Long, speed: Float, rpm: Float, gear: String, coolant: Float, oil: Float, fuel: Float, outside: Float, battery: Float)` in `com.c207.drive.ui.controllers`; `object DebugSnapshotBuilder { fun buildJson(payload: DebugSnapshotPayload, debugStatus: String, debugPort: Int, recordEnabled: Boolean, recordPath: String?, recordLines: Long): String }`.

- [ ] **Step 1: Run baseline tests (preflight)**

Run (PowerShell, from `D:\GT7\C207Drive`):
```powershell
$env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'
$env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'
& $gradle :app:testDebugUnitTest --offline
```
Expected: `BUILD SUCCESSFUL` and 403 tests PASS (baseline from spec).

- [ ] **Step 2: Write the failing test**

```kotlin
package com.c207.drive.ui.controllers

import com.c207.drive.ui.controllers.DebugSnapshotPayload
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugSnapshotBuilderTest {
    @Test
    fun buildJson_containsLoopbackDebugFieldsAndVehicleValues() {
        val payload = DebugSnapshotPayload(
            ts = 1000L,
            speed = 55f,
            rpm = 2100f,
            gear = "D",
            coolant = 87f,
            oil = 92f,
            fuel = 43f,
            outside = 12f,
            battery = 13.8f,
        )
        val json = DebugSnapshotBuilder.buildJson(
            payload = payload,
            debugStatus = "ON 127.0.0.1:8765",
            debugPort = 8765,
            recordEnabled = true,
            recordPath = "/sdcard/diag.ndjson",
            recordLines = 7L,
        )
        assertTrue(json.contains("\"debug_status\":\"ON 127.0.0.1:8765\""))
        assertTrue(json.contains("\"debug_port\":8765"))
        assertTrue(json.contains("\"record_enabled\":true"))
        assertTrue(json.contains("\"record_lines\":7"))
        assertTrue(json.contains("\"speed_kmh\":55.0"))
    }
}
```

- [ ] **Step 3: Run test to verify it fails**

Run: same Gradle command with test filter `--tests com.c207.drive.ui.controllers.DebugSnapshotBuilderTest --offline`
Expected: FAIL with unresolved reference `DebugSnapshotBuilder` (or missing package).

- [ ] **Step 4: Implement minimal seam**

Create `LifecycleBound.kt` only when absent:
```kotlin
package com.c207.drive.infra.concurrency
interface LifecycleBound { fun start(); fun stop(); fun release() }
```
Create `DebugSnapshotBuilder.kt` with `object DebugSnapshotBuilder` and `buildJson(...)` using `org.json.JSONObject` (same keys/shape currently produced by `MainActivity.buildDebugSnapshotJson()`: `ts,speed_kmh,rpm,gear,coolant_c,oil_c,fuel_pct,outside_c,battery_v,debug_status,debug_port,record_enabled,record_path,record_lines`). In `MainActivity`, keep `buildDebugSnapshotJson()` but delegate to `DebugSnapshotBuilder.buildJson(...)`; do not alter key names or value semantics.

- [ ] **Step 5: Run tests to verify pass**

Run: `& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.DebugSnapshotBuilderTest --offline`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/c207/drive/infra/concurrency/LifecycleBound.kt app/src/main/java/com/c207/drive/ui/controllers/DebugSnapshotBuilder.kt app/src/main/java/com/c207/drive/ui/controllers/DebugSnapshotPayload.kt app/src/test/java/com/c207/drive/ui/controllers/DebugSnapshotBuilderTest.kt app/src/main/java/com/c207/drive/MainActivity.kt
git commit -m "refactor: extract debug snapshot builder seam"
```

### Task 2: Extract DebugToolsController (UI facade only; delegates to Part 1 diagnostics owner)

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/controllers/DebugToolsController.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/DebugToolsControllerTest.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

**Binding (overrides old snippet):** Part 1 `DebugDiagnosticsOwner` (`C207DriveApp`) is the only debug HTTP/NDJSON owner. `DebugToolsController` is a UI facade only (button wiring, status formatting, record/export/share triggers, snapshot publishing). It must **NOT** own `DebugHttpServer`, `DebugRecorder`, executor, or start/stop threads. It delegates start/stop to `DebugDiagnosticsOwner`.

**Interfaces:**
- Consumes: `Context`, `SettingsRepository`/settings accessors (post-Part 4) or existing settings accessors in earlier phases, `DebugDiagnosticsOwner` (or adapter), snapshot supplier, debug status supplier, UI views (`btnToggleDebugHttp`, `btnToggleDebugRecord`, `btnExportDiag`, `btnShareDiag`, `tvDiagnosticsInfo`).
- Produces:
```kotlin
class DebugToolsController(
    private val context: Context,
    private val diagnosticsOwner: DebugDiagnosticsOwner,
    private val getSettings: () -> DriveSettings,
    private val setSettings: (DriveSettings) -> Unit,
    private val snapshotSupplier: () -> DebugSnapshotPayload,
    private val debugStatusSupplier: () -> String,
    private val onMessage: (String) -> Unit,
) : LifecycleBound {
    fun bindViews(btnHttp: Button, btnRecord: Button, btnExport: Button, btnShare: Button, info: TextView)
    fun start()   // bind UI / refresh status; does NOT create server
    fun stop()    // detach UI callbacks only
    fun release() // detach UI callbacks only; NEVER stop diagnostics owner
    fun onSettingsChanged(settings: DriveSettings)
    fun publishSnapshot(state: VehicleState, nowMs: Long = android.os.SystemClock.elapsedRealtime())
    fun exportDiagnostics(shareAfter: Boolean)
}
```

- [ ] **Step 1: Write the failing test**

```kotlin
class DebugToolsControllerTest {
    @Test
    fun defaults_keepDebugHttpOffAndLoopbackPort() {
        val owner = DebugDiagnosticsOwner()
        val ctrl = DebugToolsController(/* fake deps; owner injected */)
        assertFalse(ctrl.isHttpEnabledForTest())
        assertEquals(8765, DebugHttpServer.DEFAULT_PORT) // or constant
        assertEquals("127.0.0.1", DebugHttpServer.BIND_HOST)
    }
}
```
Add minimal test-only accessors/constants only; do not expose runtime behavior.

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.DebugToolsControllerTest --offline`
Expected: FAIL (class/accessors missing).

- [ ] **Step 3: Move debug UI logic mechanically (delegate to owner)**

Move only UI-facing debug logic from MainActivity into `DebugToolsController`: button click wiring, status text formatting, diagnostics export/share actions, snapshot publish forwarding. Delegate HTTP/record start/stop to `DebugDiagnosticsOwner`. Preserve:
- bind host constant/assumption `127.0.0.1` only;
- default OFF (`DriveSettings.debugHttpEnabled` default remains);
- record path pattern `/sdcard/Download/c207_debug_<ts>.ndjson`;
- diagnostics export path/name pattern unchanged.

`MainActivity` keeps view fields and delegates: create controller in `setupCoreControllers()`, call `bindViews(...)` in `bindViews()`, `start()` in `onStart()`, `stop()` in `onStop()`, `release()` in `onDestroy()`, and route `publishDebugSnapshot(...)` calls to controller.

- [ ] **Step 4: Run tests**

Run:
```powershell
& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.DebugToolsControllerTest --offline
& $gradle :app:testDebugUnitTest --offline
```
Expected: PASS; total remains 403+ (new test added).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/controllers/DebugToolsController.kt app/src/test/java/com/c207/drive/ui/controllers/DebugToolsControllerTest.kt app/src/main/java/com/c207/drive/MainActivity.kt
git commit -m "refactor: extract debug tools controller"
```

### Task 3: Extract VehicleHudController

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/controllers/VehicleHudController.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/VehicleHudControllerTest.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

**Interfaces:**
- Consumes: vehicle HUD views (`sportCockpitGauge`, `miniCockpitWidget`, `tvZone3*`, `vehicleHeroCar`, `vehicleWidgetCar`, `tvOutsideUnderTitle`, `tvVehicleBadges`, `vehiclePillRow`, turn signal views referenced by `renderBlinker`), `() -> DriveSettings`, `() -> VehicleState` access as needed.
- Produces:
```kotlin
class VehicleHudController(
    private val resources: Resources,
    private val timeProvider: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) : LifecycleBound {
    fun bind(views: VehicleHudViews)
    fun render(state: VehicleState, settings: DriveSettings)
    fun renderBlinker(state: VehicleState, nowMs: Long = timeProvider())
    fun stop()
    fun release()
}
```
`VehicleHudViews` is a small data class in same file containing only required view refs (no Activity reference). Pure helpers (testable): `companion object { fun blinkerVisible(isOn: Boolean, phaseOn: Boolean): Boolean; fun fuelLabel(showLiters: Boolean, liters: Float?, percent: Float?): String }` (exact output must match existing strings/format).

- [ ] **Step 1: Write the failing test**

```kotlin
class VehicleHudControllerTest {
    @Test
    fun fuelLabel_respectsPercentDefaultAndLitersToggle() {
        assertEquals("43%", VehicleHudController.fuelLabel(showLiters = false, liters = 28.0f, percent = 43f))
        assertTrue(VehicleHudController.fuelLabel(showLiters = true, liters = 28.0f, percent = 43f).contains("28"))
    }

    @Test
    fun blinkerVisible_requiresSignalAndPhase() {
        assertTrue(VehicleHudController.blinkerVisible(isOn = true, phaseOn = true))
        assertFalse(VehicleHudController.blinkerVisible(isOn = true, phaseOn = false))
        assertFalse(VehicleHudController.blinkerVisible(isOn = false, phaseOn = true))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.VehicleHudControllerTest --offline`
Expected: FAIL (class missing).

- [ ] **Step 3: Move HUD rendering mechanically**

Move from `MainActivity`: `renderVehicleState`, `renderBlinker`, `stopBlinker`, `updateClimateText`, and gear snapshot fields/methods directly tied to HUD (`gearObservationGeneration`, `lastGearSnapshotAt`, `gearSnapshotPending` only if used solely for HUD; if shared, pass callback). Preserve exact text formats and visibility rules, including:
- fuel toggle based on existing setting (`showFuelLiters` / current field name; default percent);
- LIM label semantics unchanged (`����� LIM` / `����� TEMPO` as currently rendered);
- `0x355.b1` remains diagnostics-only (no new HUD label).
Replace MainActivity calls with `vehicleHudController.render(latestVehicleState, settings)` / `vehicleHudController.renderBlinker(...)`.

- [ ] **Step 4: Run tests**

Run:
```powershell
& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.VehicleHudControllerTest --offline
& $gradle :app:testDebugUnitTest --offline
```
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/controllers/VehicleHudController.kt app/src/test/java/com/c207/drive/ui/controllers/VehicleHudControllerTest.kt app/src/main/java/com/c207/drive/MainActivity.kt
git commit -m "refactor: extract vehicle hud controller"
```

### Task 4: Extract ZoneWindowController

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/controllers/ZoneWindowController.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/ZoneWindowControllerTest.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

**Interfaces:**
- Consumes: `VirtualDisplayZoneHost`, `SceneRepository`/`CockpitStore` state access, `workspaceBoundsProvider: () -> Pair<Rect, Rect>`, `displayMetricsDensityProvider: () -> Float`, `mainExecutor`/scheduler, callbacks (`onWindowFocusRequested`, `onStatusMessage`).
- Produces:
```kotlin
class ZoneWindowController(
    private val host: VirtualDisplayZoneHost,
    private val profileProvider: (String) -> WorkspaceProfile,
    private val isOperationCurrent: (Long) -> Boolean,
) : LifecycleBound {
    fun bind(overlays: ZoneOverlayViews)
    fun applySceneWindows(state: ShellStateV3, restoreZones: Set<String>, generation: Long, focusFirst: Boolean = false)
    fun reconcileSceneGeometry(state: ShellStateV3)
    fun visibleZones(state: ShellStateV3): Set<String>
    fun restoreAfterPriority(state: ShellStateV3)
    fun hideAll()
    fun release()
}
```
`ZoneOverlayViews` holds `zoneFrameOverlay`/`veilOverlay` references. Pure helper:
```kotlin
companion object {
    fun zonesToRefocus(previousMaximized: String?, currentMaximized: String?, previousSceneId: String, currentSceneId: String, zoneIds: Set<String>): Set<String>
}
```

- [ ] **Step 1: Write the failing test**

```kotlin
class ZoneWindowControllerTest {
    @Test
    fun zonesToRefocus_returnsBothZonesWhenMaximizedChanges() {
        val zones = ZoneWindowController.zonesToRefocus(
            previousMaximized = "left",
            currentMaximized = null,
            previousSceneId = "scene_a",
            currentSceneId = "scene_a",
            zoneIds = setOf("left", "right"),
        )
        assertEquals(setOf("left", "right"), zones)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.ZoneWindowControllerTest --offline`
Expected: FAIL.

- [ ] **Step 3: Move VD orchestration**

Move from `MainActivity`: `applySceneWindows`, `awaitSceneWindows`, `zonesToRefocus`, `presentedProfile`, `expectedSceneWindows`, `activeSceneZonesMayBeAwake`, `reconcileSceneGeometry`, `isCurrentSceneOperation` (or keep as callback), `applyZonePresentation` window-host portion, and restore/snapback hooks that only touch `vdHost` (`releaseInactiveZones`, `hideZone/hideAll` calls). Keep command routing/scene status text in `CockpitShellController`/`MainActivity`; controller reports outcomes via callbacks. Preserve VD-only path and no freeform fallback.

- [ ] **Step 4: Run tests**

Run:
```powershell
& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.ZoneWindowControllerTest --offline
& $gradle :app:testDebugUnitTest --offline
```
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/controllers/ZoneWindowController.kt app/src/test/java/com/c207/drive/ui/controllers/ZoneWindowControllerTest.kt app/src/main/java/com/c207/drive/MainActivity.kt
git commit -m "refactor: extract zone window controller"
```

### Task 5: Extract CockpitShellController (shell/panels/dock/navigation)

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/controllers/CockpitShellController.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/CockpitShellControllerTest.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

**Interfaces:**
- Consumes: `CockpitStore`, `ShellOverlayWindowHost`, panel/dock view refs, `motion: MotionChoreographer`, resource/theme access, callbacks for commands (`dispatch(CockpitCommand)`) and zone/media actions.
- Produces:
```kotlin
class CockpitShellController(
    private val store: CockpitStore,
    private val overlayHost: ShellOverlayWindowHost,
    private val dispatch: (CockpitCommand) -> Unit,
) : LifecycleBound {
    fun bind(views: ShellViews)
    fun render(state: ShellStateV3, previous: ShellStateV3?)
    fun handleBack(): Boolean
    fun handlePanelBackKey(): Boolean
    fun onPostResume()
    fun onDisplayLayoutChanged(layout: DisplayLayoutSnapshot)
    fun release()
}
```
`ShellViews` data class groups dock/panel/context views currently held by MainActivity. Pure helper for test seam:
```kotlin
companion object {
    fun shouldRestorePanelAfterBack(panel: ShellPanel, historyNotEmpty: Boolean): Boolean
}
```
(Use actual existing back-panel rule; test name/expectation must match current behavior.)

- [ ] **Step 1: Write the failing test**

```kotlin
class CockpitShellControllerTest {
    @Test
    fun shouldRestorePanelAfterBack_falseForNone() {
        assertFalse(CockpitShellController.shouldRestorePanelAfterBack(ShellPanel.NONE, historyNotEmpty = true))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.CockpitShellControllerTest --offline`
Expected: FAIL.

- [ ] **Step 3: Move shell/panel logic mechanically**

Move from `MainActivity`: `syncOverlayViews`, `panelView`, `setPanelEntryFocus`, `overlayStateChanged`, `updateDockContextSlot`, `renderDockContextSlot`, `positionPanelFloatingClose`, `handleCockpitBack`, `handlePanelBackKey`, panel open helpers (`openPanelFromDock`, `openNestedPanel`), dock focus keyboard helpers (`claimDockKeyboard`, `returnKeyboardToWorkspace`, `focusMainDisplayForShell`) and navigation gesture state handling (`NavigationGestureReturn`, `handleNavigationGesture`, related fields) where they only affect shell/UI. Keep `CommandRouter` creation in Activity but pass `dispatch` callback. Preserve existing panel animation/focus behavior.

- [ ] **Step 4: Run tests**

Run:
```powershell
& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.CockpitShellControllerTest --offline
& $gradle :app:testDebugUnitTest --offline
```
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/controllers/CockpitShellController.kt app/src/test/java/com/c207/drive/ui/controllers/CockpitShellControllerTest.kt app/src/main/java/com/c207/drive/MainActivity.kt
git commit -m "refactor: extract cockpit shell controller"
```

### Task 6: Extract QuickControlsController and SettingsController

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/controllers/QuickControlsController.kt`
- Create: `app/src/main/java/com/c207/drive/ui/controllers/SettingsController.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/QuickControlsControllerTest.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

**Interfaces:**
- Consumes: quick/settings view refs, `DriveSettingsStore`, `CockpitStore`, `WifiAdbController`, `SettingsBackup` entrypoints, callbacks for apply theme/layout/scene.
- Produces:
```kotlin
class QuickControlsController(...) : LifecycleBound {
    fun bind(views: QuickControlsViews)
    fun render(settings: DriveSettings)
    fun refreshBrightnessLabel()
}
class SettingsController(...) : LifecycleBound {
    fun bind(views: SettingsViews)
    fun render(settings: DriveSettings, state: ShellStateV3)
}
```
Pure helper:
```kotlin
object QuickControlsDefaults {
    fun clampBrightnessPercent(value: Int): Int = value.coerceIn(0, 100)
}
```

- [ ] **Step 1: Write the failing test**

```kotlin
class QuickControlsControllerTest {
    @Test
    fun clampBrightnessPercent_boundsValues() {
        assertEquals(0, QuickControlsDefaults.clampBrightnessPercent(-1))
        assertEquals(100, QuickControlsDefaults.clampBrightnessPercent(140))
        assertEquals(35, QuickControlsDefaults.clampBrightnessPercent(35))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.QuickControlsControllerTest --offline`
Expected: FAIL.

- [ ] **Step 3: Move quick controls/settings wiring**

Move from `MainActivity` into `QuickControlsController`: `setupQuickControlsListeners()` logic, brightness seek handling (`refreshQuickBrightness`, `applyBacklightValues`, `applyNightDriveDim`/restore hooks as needed), Wi-Fi/ADB quick toggles, ACC restore toggle wiring. Move into `SettingsController`: `setupSettingsV3Listeners()`, `setupAppearanceControls()`, `setupWorkspaceStudioListeners()`, `setupAppTargetPickerListeners()`, `setupScenePickerListeners()` / related render helpers (`renderScenePicker`, `renderSceneRecoveryActions`, `renderZoneActions`, `renderAppTargetPicker`, `refreshStudioPreview` etc.) as appropriate. Keep behavior and settings keys identical (including `showFuelLiters` default/persistence unchanged).

- [ ] **Step 4: Run tests**

Run:
```powershell
& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.QuickControlsControllerTest --offline
& $gradle :app:testDebugUnitTest --offline
```
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/controllers/QuickControlsController.kt app/src/main/java/com/c207/drive/ui/controllers/SettingsController.kt app/src/test/java/com/c207/drive/ui/controllers/QuickControlsControllerTest.kt app/src/main/java/com/c207/drive/MainActivity.kt
git commit -m "refactor: extract quick controls and settings controllers"
```

### Task 7: MediaAutostartCoordinator wiring and MainActivity wiring-only cleanup

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/controllers/MediaAutostartCoordinator.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/MediaAutostartCoordinatorTest.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

**Interfaces:**
- Consumes: `MusicAutostartController`, `CockpitStore`, `DriveSettingsStore`/settings, `MediaSessionController`, callbacks for zone/app launch state.
- Produces:
```kotlin
class MediaAutostartCoordinator(
    private val controller: MusicAutostartController,
    private val getState: () -> ShellStateV3,
) : LifecycleBound {
    fun start()
    fun stop()
    fun onResume(accSleeping: Boolean)
    fun onSceneApplied(sceneId: String)
    fun onMusicVisibilityChanged(visible: Boolean)
}
```

- [ ] **Step 1: Write the failing test**

```kotlin
class MediaAutostartCoordinatorTest {
    @Test
    fun onResume_doesNotTriggerWhenAccSleeping() {
        val fake = FakeMusicAutostartController()
        val coordinator = MediaAutostartCoordinator(fake.asController(), getState = { sampleState() })
        coordinator.onResume(accSleeping = true)
        assertEquals(0, fake.triggerCount)
    }
}
```
(Implement test with a small fake/seam around existing `MusicAutostartController` API; if constructor is hard, use an interface extraction `MusicAutostartGateway` in same file and adapt existing controller in this task.)

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.MediaAutostartCoordinatorTest --offline`
Expected: FAIL.

- [ ] **Step 3: Move wiring out of MainActivity**

Extract the anonymous `MusicAutostartController.AutostartDependencies` creation and music-autostart trigger wiring from `setupCoreControllers()`/resume/scene-apply paths into `MediaAutostartCoordinator`. `MainActivity` only creates coordinator with dependencies and forwards lifecycle/events. Preserve current guards (ACC sleeping gate, visibility hysteresis integration, no double-trigger).

Also perform final cleanup pass in `MainActivity`: remove dead moved fields/imports, group remaining members into "wiring/lifecycle/binding" sections, and ensure all controllers are started/stopped/released symmetrically (`onCreate/onStart/onResume/onPause/onStop/onDestroy`).

- [ ] **Step 4: Run tests and measure MainActivity size**

Run:
```powershell
& $gradle :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.MediaAutostartCoordinatorTest --offline
& $gradle :app:testDebugUnitTest --offline
(Get-Content app/src/main/java/com/c207/drive/MainActivity.kt).Count
rg -n "Thread\(|postDelayed\(|!!" app/src/main/java/com/c207/drive/MainActivity.kt
```
Expected: tests PASS (403+). MainActivity line count reduced materially from 5800 (target for this slice: <3500, staged toward <800 in follow-up slices; record actual). No new raw Thread/postDelayed/`!!` introduced by this slice.

- [ ] **Step 5: Manual smoke checklist (emulator-5554 only)**

Run/install on emulator:
```powershell
& $gradle :app:installDebug --offline
adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
```
Smoke: open app, switch scenes, open/close panels, quick controls brightness toggle, debug HTTP toggle ON/OFF (loopback only), media controls, vehicle HUD updates, gesture/back behavior, no crash on rotate/recreate.
Expected: no regressions; debug endpoint remains `127.0.0.1`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/controllers/MediaAutostartCoordinator.kt app/src/test/java/com/c207/drive/ui/controllers/MediaAutostartCoordinatorTest.kt app/src/main/java/com/c207/drive/MainActivity.kt
git commit -m "refactor: wire media autostart coordinator and slim MainActivity"
```

## Notes for Executor

- Do not touch `versionCode`, signing, `sharedUserId`, or VD host selection.
- Preserve all existing user-visible strings and settings keys; if moving code changes formatting, treat as regression.
- If a moved method needs a tiny signature change for testability, prefer adding a pure helper/constructor default over changing behavior.
- If Plan 01 abstractions are absent, use `LifecycleBound` from Task 1 and keep existing handler/executor usage unchanged except do not add new leaks.
- Record actual final `MainActivity.kt` line count in the commit/PR notes; this slice is staged and may not reach <800 yet.


## Part 3 ? Vehicle Domain Split (Plan 03)

_Source: `2026-12-24-redesign-plan-03-vehicle-domain.md`_

## File Structure

- Create: `app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalSemantics.kt` — central signal semantics map (source ids, quality, fallback/priority, UI label keys/diagnostic role), fuel tank constant/formula, diagnostics-only markers.
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/SourcePriorityPolicy.kt` — pure decision: whether incoming signal may apply given existing signal quality/source.
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/FreshnessPolicy.kt` — TTL/visual-expiry/staleness decisions (wraps existing constants; GPS-only expiry rule).
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalReducer.kt` — pure reducer: `(VehicleState, CanReading/decoded reading, nowMs) -> VehicleReducerResult(state + side effects data)` for signal merge semantics.
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/VehicleStateStore.kt` — orchestration owner (state, freshness clocks, EMA counters, lock/mode trackers), delegates decode decisions to reducer/policies.
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt` — thin compatibility facade delegating to `VehicleStateStore` (public API preserved for `TelemetryController`/tests).
- Modify: `app/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt` — keep decode-only; make fuel formula explicit via shared constant/helper (no behavior change except explicitness).
- Modify: `app/src/main/java/com/c207/drive/vehicle/CandidateSignals.kt` — add/adjust diagnostics-only candidate rows (0x355.b1 unknown candidate) without fake labels.
- Modify: `app/src/main/java/com/c207/drive/journal/SignalsTabModel.kt` — keep 0x355.b1 diagnostics label non-gearbox; show fuel liters/percent explicitly; LIM mode row label/value remains mode.
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStatus.kt` — preserve fields; ensure diagnostics field naming/comments do not imply confirmed gearbox semantics.
- Modify: `app/src/main/java/com/c207/drive/settings/DriveSettings.kt` — persist `showFuelLiters` (default `false` = %).
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` — minimal wiring: read/write persisted `showFuelLiters`; remove 0x355.b1/gearbox from temp strip input while keeping diagnostics available.
- Test: `app/src/test/java/com/c207/drive/vehicle/domain/SourcePriorityPolicyTest.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/domain/VehicleSignalReducerTest.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/VehicleSignalCorrelationTest.kt` (known real captured correlations)
- Modify/Test: `app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt`
- Modify/Test: `app/src/test/java/com/c207/drive/vehicle/RawCanC207DecoderTest.kt`
- Modify/Test: `app/src/test/java/com/c207/drive/vehicle/CandidateSignalsTest.kt`
- Modify/Test: `app/src/test/java/com/c207/drive/journal/SignalsTabModelTest.kt`
- Modify/Test: `app/src/test/java/com/c207/drive/settings/DriveSettingsCodecTest.kt` (or existing settings test file if present)

---

### Task 1: Signal semantics map and policy primitives

**Files:**
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalSemantics.kt`
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/SourcePriorityPolicy.kt`
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/FreshnessPolicy.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/domain/SourcePriorityPolicyTest.kt`

**Interfaces:**
- Consumes: `com.c207.drive.core.model.SignalQuality`, `VehicleSignal<T>`, existing source tag strings (`c207_can1_0x0355`, `c207_can1_0x0231`, `zxw_...`).
- Produces: `object VehicleSignalSemantics` with constants like `C207_TANK_LITERS = 66f`, `COOLANT_PRIMARY_TAG_SUFFIX = "_0x0355"`, `COOLANT_SECONDARY_TAG_SUFFIX = "_0x0231"`, `LIM_MODE_LABEL_LIM = "LIM"`, `LIM_MODE_LABEL_TEMPO = "TEMPO"`, `GEARBOX_355B1_DIAGNOSTIC_ONLY = true`; `fun fuelPercentFromLiters(liters: Int, tankLiters: Float = C207_TANK_LITERS): Int`; `object SourcePriorityPolicy { fun <T> shouldApplyIncoming(current: VehicleSignal<T>, incomingSource: String, incomingVerified: Boolean): Boolean; fun canRefreshMultiSource(current: VehicleSignal<*>, incomingSource: String, allowedSuffixes: Set<String>): Boolean }`; `object FreshnessPolicy { const val SPEED_TTL_MS = 2500L; const val RPM_TTL_MS = 2500L; const val TELEMETRY_TTL_MS = 15000L; const val DASHBOARD_FRESH_MS = 10000L; const val DISPLAY_DIM_MS = 120000L; const val TURN_SIGNAL_SOURCE_FRESH_MS = 3000L; fun ttlForSource(source: String, baseTtlMs: Long): Long }`.

- [ ] **Step 1: Write the failing policy test**

```kotlin
package com.c207.drive.vehicle.domain

import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcePriorityPolicyTest {
    @Test fun `valid signal blocks different source unless same tag`() {
        val current = VehicleSignal.valid(95, "c207_can1_0x0355", 1L, "v3")
        assertFalse(SourcePriorityPolicy.shouldApplyIncoming(current, "c207_can1_0x0231", incomingVerified = false))
        assertTrue(SourcePriorityPolicy.shouldApplyIncoming(current, "c207_can1_0x0355", incomingVerified = false))
    }

    @Test fun `fuel percent formula is explicit for known xentry correlation`() {
        assertEquals(83, VehicleSignalSemantics.fuelPercentFromLiters(55))
        assertEquals(100, VehicleSignalSemantics.fuelPercentFromLiters(66))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.domain.SourcePriorityPolicyTest" --offline`
Expected: FAIL with unresolved reference `SourcePriorityPolicy` / `VehicleSignalSemantics`.

- [ ] **Step 3: Implement semantics/policy primitives**

Create `VehicleSignalSemantics.kt` with explicit constants and `fuelPercentFromLiters()` using `kotlin.math.roundToInt()` and `coerceIn(0, 100)`. Create `SourcePriorityPolicy.kt` with the exact decision currently embedded in `VehicleStateRepository.applyIfNotValid/applyMultiSource`: valid+different source is blocked; same source may refresh. Create `FreshnessPolicy.kt` by moving TTL constants/`ttlForSource()` rule (dashboard sources get `maxOf(base, DASHBOARD_FRESH_MS)`). Keep no Android imports.

- [ ] **Step 4: Run test to verify it passes**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.domain.SourcePriorityPolicyTest" --offline`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalSemantics.kt app/src/main/java/com/c207/drive/vehicle/domain/SourcePriorityPolicy.kt app/src/main/java/com/c207/drive/vehicle/domain/FreshnessPolicy.kt app/src/test/java/com/c207/drive/vehicle/domain/SourcePriorityPolicyTest.kt
git commit -m "vehicle: add signal semantics and priority policies"
```

### Task 2: Pure reducer for decoded CAN readings

**Files:**
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalReducer.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/domain/VehicleSignalReducerTest.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt` (only to use `VehicleSignalSemantics.fuelPercentFromLiters`)

**Interfaces:**
- Consumes: `RawCanC207Decoder.Reading`, `VehicleState`, `VehicleSignal`, `SourcePriorityPolicy`, `VehicleSignalSemantics`, `CentralLockState`, `DriveMode`.
- Produces: `data class VehicleReducerResult(val state: VehicleState, val effects: List<VehicleReducerEffect> = emptyList())`; `sealed interface VehicleReducerEffect { data class LockPulse(val command: RawCanC207Decoder.CentralLockCommand, val source: String, val canId: Int, val nowMs: Long): VehicleReducerEffect; data class LogUnknownLock(val payloadHex: String): VehicleReducerEffect }`; `object VehicleSignalReducer { fun reduce(state: VehicleState, reading: RawCanC207Decoder.Reading, canId: Int, bus: Int, nowMs: Long, ctx: ReducerContext): VehicleReducerResult }` where `ReducerContext` carries only pure inputs needed (window smart logic flag, existing merged-door source maps snapshot values / callbacks replaced by returned state). The reducer must not touch Android logs, clocks, or mutable singletons.

- [ ] **Step 1: Write the failing reducer test**

```kotlin
package com.c207.drive.vehicle.domain

import com.c207.drive.core.model.VehicleState
import com.c207.drive.vehicle.RawCanC207Decoder
import org.junit.Assert.assertEquals
import org.junit.Test

class VehicleSignalReducerTest {
    @Test fun `coolant primary 355 wins over secondary 231`() {
        val s0 = VehicleState()
        val r1 = VehicleSignalReducer.reduceDecoded(s0, RawCanC207Decoder.Reading.CoolantTemp(92), canId = 0x231, bus = 1, nowMs = 1000L, windowSmartLogic = true)
        val r2 = VehicleSignalReducer.reduceDecoded(r1.state, RawCanC207Decoder.Reading.EngineTemperatures(oilTempC = 89, coolantSecondaryC = 95, gearboxTempC = 55), canId = 0x355, bus = 1, nowMs = 1100L, windowSmartLogic = true)
        assertEquals(95, r2.state.coolantTempC.value)
        assertEquals("c207_can1_0x0355", r2.state.coolantTempC.source)
        assertEquals(92, r2.state.coolantSecondaryC.value)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.domain.VehicleSignalReducerTest" --offline`
Expected: FAIL with unresolved reference `VehicleSignalReducer`.

- [ ] **Step 3: Implement reducer extraction**

Move the `when (reading)` merge logic from `VehicleStateRepository.onDecodedCanFrame` into `VehicleSignalReducer` as pure state transitions. Keep source tag format `c207_can${bus}_0x${canId.toString(16).padStart(4, '0')}`. Preserve existing rules: 0x355.b0 primary coolant, 0x231 secondary/fallback only when primary unavailable, 0x10C fuel liters+percent+gear+brake, LIM mode (`limActive`) remains boolean mode signal. For 0x355.b1: store as explicit diagnostic candidate (not gearbox temperature). Do not expose it through HUD/temp-strip gearbox semantics. Use `SourcePriorityPolicy` for `applyIfNotValid`/multi-source behavior. Return effects for lock pulse and unknown lock frame instead of logging.

- [ ] **Step 4: Run test to verify it passes**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.domain.VehicleSignalReducerTest" --offline`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalReducer.kt app/src/test/java/com/c207/drive/vehicle/domain/VehicleSignalReducerTest.kt app/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt
git commit -m "vehicle: extract pure CAN signal reducer"
```

### Task 3: VehicleStateStore orchestration + repository facade

**Files:**
- Create: `app/src/main/java/com/c207/drive/vehicle/domain/VehicleStateStore.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/SourceFreshness.kt` (only if visibility/package move is needed; prefer leaving in place and reusing)
- Test: `app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt` (existing; must remain green)

**Interfaces:**
- Consumes: `VehicleSignalReducer`, `SourcePriorityPolicy`, `FreshnessPolicy`, `CentralLockLatch`, `VinAccumulator`, `DriveModeTracker`, `SourceFreshness`.
- Produces: `class VehicleStateStore(...)` with the same behavior as current repository (methods `currentState`, `onCanReading`, `onRawCanFrame`, `onDecodedCanFrame`, `restoreSnapshot`, `updateSpeedSource`, `updateWindowSmartLogic`, `resetVehicleReadings`, `noteDriverControlsObserved`, `isTurnSignalSourceFresh`, `nextExpiryElapsedMs`, `refreshStaleness`, etc.). `VehicleStateRepository` keeps current public constructor/signature and delegates to `VehicleStateStore` so `TelemetryController` and tests compile unchanged.

- [ ] **Step 1: Write/adjust a failing compatibility test**

Add to `VehicleStateRepositoryTest.kt` (or new test) only if needed:

```kotlin
@Test fun `repository facade preserves existing coolant and lock behavior`() {
    val repo = VehicleStateRepository(clockMs = { 1_000L })
    repo.onRawCanFrame(0x231, byteArrayOf(0x49, 0x5c, 0xff.toByte(), 0x04, 0x06, 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
    assertEquals(92, repo.currentState().coolantTempC.value)
}
```

- [ ] **Step 2: Run targeted test to verify baseline/red state as appropriate**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.VehicleStateRepositoryTest.coolant 0355 b0 is primary and 0231 is secondary fallback" --offline`
Expected: PASS before refactor (characterization anchor).

- [ ] **Step 3: Implement store + facade**

Create `VehicleStateStore` containing mutable orchestration currently in `VehicleStateRepository` (speed/gps state, freshness clocks, EMA/debounce/door-source maps, lock/mode trackers, VIN accumulator). Delegate decoded-frame merging to `VehicleSignalReducer`; apply `FreshnessPolicy`/`SourcePriorityPolicy`. Keep Android logging only in store/facade boundary (not reducer). Then make `VehicleStateRepository` a thin facade:

```kotlin
class VehicleStateRepository(
    private var speedSource: SpeedSource = SpeedSource.AUTO_CAN_GPS,
    lockLatch: CentralLockLatch = CentralLockLatch(),
    bootCount: Int = -1,
    clockMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }
) {
    private val store = VehicleStateStore(speedSource, lockLatch, bootCount, clockMs)
    // delegate public methods
}
```

Do not remove public methods used by `TelemetryController`/tests.

- [ ] **Step 4: Run repository tests**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.VehicleStateRepositoryTest" --offline`
Expected: PASS (all existing repository tests).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/domain/VehicleStateStore.kt app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt
git commit -m "vehicle: split repository into store facade and domain reducer"
```

### Task 4: Fuel semantics (explicit liters/percent model) + persisted %/L toggle

**Files:**
- Modify: `app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalSemantics.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt`
- Modify: `app/src/main/java/com/c207/drive/settings/DriveSettings.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` (minimal wiring only)
- Modify/Test: `app/src/test/java/com/c207/drive/vehicle/RawCanC207DecoderTest.kt`
- Modify/Test: `app/src/test/java/com/c207/drive/settings/DriveSettingsCodecTest.kt` (create/modify as present)

**Interfaces:**
- Consumes: `RawCanC207Decoder.Reading.Fuel`, `DriveSettingsCodec`.
- Produces: `DriveSettings.showFuelLiters: Boolean = false` (default `%`), JSON key `showFuelLiters`; decoder uses `VehicleSignalSemantics.fuelPercentFromLiters(liters)` for `0x10C`; repository/store keeps both `fuelLiters` and `fuelPercent` from the same decoded reading.

- [ ] **Step 1: Write the failing tests**

Add to `RawCanC207DecoderTest.kt`:

```kotlin
@Test fun `fuel liters from 0x10c use explicit 66L tank percent model`() {
    val reading = RawCanC207Decoder.decode(0x10c, bytes(0x00, 0x37, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f)) as RawCanC207Decoder.Reading.Fuel
    assertEquals(55, reading.liters)
    assertEquals(83, reading.percent) // 55/66*100 = 83.33 -> 83 (Xentry showed 55L)
}
```

Add to settings codec test (or create `DriveSettingsCodecTest.kt`):

```kotlin
@Test fun `showFuelLiters defaults to false and round trips`() {
    val decoded = DriveSettingsCodec.fromJson("{}")
    assertEquals(false, decoded.showFuelLiters)
    val encoded = DriveSettingsCodec.toJson(decoded.copy(showFuelLiters = true))
    assertTrue(encoded.contains("\"showFuelLiters\":true"))
    assertEquals(true, DriveSettingsCodec.fromJson(encoded).showFuelLiters)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.RawCanC207DecoderTest" --tests "com.c207.drive.settings.DriveSettingsCodecTest" --offline`
Expected: FAIL (new fuel assertion and missing `showFuelLiters` property).

- [ ] **Step 3: Implement minimal semantics**

In `VehicleSignalSemantics.kt`, keep `C207_TANK_LITERS = 66f` and `fuelPercentFromLiters()`. In `RawCanC207Decoder.decode(0x10c)` replace inline formula with `VehicleSignalSemantics.fuelPercentFromLiters(liters)`. Add `val showFuelLiters: Boolean = false` to `DriveSettings`, include it in `toJson/fromJson` (key `showFuelLiters`), and keep default `%`. In `MainActivity`, initialize `showFuelLiters` from `DriveSettings` and persist it when toggled (use existing settings save path; do not refactor Activity structure in this slice).

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.RawCanC207DecoderTest" --tests "com.c207.drive.settings.DriveSettingsCodecTest" --offline`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalSemantics.kt app/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt app/src/main/java/com/c207/drive/settings/DriveSettings.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/vehicle/RawCanC207DecoderTest.kt app/src/test/java/com/c207/drive/settings/DriveSettingsCodecTest.kt
git commit -m "vehicle: make fuel model explicit and persist fuel toggle"
```

### Task 5: 0x355.b1 diagnostics-only + LIM/TEMPO mode semantics

**Files:**
- Modify: `app/src/main/java/com/c207/drive/core/model/VehicleSignal.kt` (add/rename diagnostic candidate field; do not keep 0x355.b1 as gearbox temp)
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStatus.kt` (mapping only; no gearbox UI field fed by 0x355.b1)
- Modify: `app/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalSemantics.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/CandidateSignals.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/SignalsTabModel.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` (remove 0x355.b1/gearbox from temp strip wiring only)
- Modify/Test: `app/src/test/java/com/c207/drive/vehicle/CandidateSignalsTest.kt`
- Modify/Test: `app/src/test/java/com/c207/drive/journal/SignalsTabModelTest.kt`
- Modify/Test: `app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt`

**Interfaces:**
- Consumes: decoded 0x355.b1 candidate value (must not be exposed as gearbox temp), `VehicleState.limActive`, `CandidateSignals.build(cache, nowMs)`.
- Semantics contract (binding): `0x355.b1` is stored only as a diagnostic candidate (`temp355B1C` / equivalent explicit name) and is **never written into `gearboxTempC`**. HUD/temp strip/gearbox UI paths read no 0x355.b1-derived gearbox value. `VehicleSignal.kt` is the canonical state-model change point; `VehicleStatus.kt`/reducers/mappers/tests must use the same chosen field name.
- Produces: diagnostics label for `0x355.b1` as unknown candidate (not gearbox/АКПП); `SignalsTabModel` row shows unknown candidate (not gearbox); LIM row shows mode `LIM`/`TEMPO`.

- [ ] **Step 1: Write the failing/characterization tests**

Add to `CandidateSignalsTest.kt`:

```kotlin
@Test fun `unknown 355 b1 is exposed as diagnostics candidate not gearbox`() {
    val cache = LiveFrameCache()
    cache.onCanFrame(0x355, byteArrayOf(0x94.toByte(), 0x5f, 0x8b.toByte()), 1_000)
    val row = CandidateSignals.build(cache, 1_000).first { it.label.contains("0x355.b1") }
    assertEquals("55 (raw)", row.value)
    assertTrue(row.label.contains("0x355.b1"))
    assertFalse(row.label.contains("gearbox", ignoreCase = true))
    assertFalse(row.label.contains("АКПП", ignoreCase = true))
}
```

Add to `SignalsTabModelTest.kt`:

```kotlin
@Test fun `lim row shows mode label not activation`() {
    val off = SignalsTabModel.build(VehicleState(limActive = VehicleSignal.valid(false, "c207_can1_0x0045", 1L, "v3")))
        .flatMap { it.rows }.first { it.label.contains("LIM/TEMPO") }
    val on = SignalsTabModel.build(VehicleState(limActive = VehicleSignal.valid(true, "c207_can1_0x0045", 1L, "v3")))
        .flatMap { it.rows }.first { it.label.contains("LIM/TEMPO") }
    assertEquals("TEMPO", off.value)
    assertEquals("LIM", on.value)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.CandidateSignalsTest" --tests "com.c207.drive.journal.SignalsTabModelTest" --offline`
Expected: FAIL (missing 0x355.b1 candidate row / label mismatch depending on current mojibake-affected strings).

- [ ] **Step 3: Implement minimal semantics**

In `CandidateSignals.kt`, add a row when fresh `0x355` frame has byte1 in `0..0xFE`:

```kotlin
fresh(0x355)?.let { d ->
    val b1 = b(d, 1)
    if (b1 in 0..0xFE) rows += SignalRow("Темп. 0x355.b1 (не КПП)", "$b1 (сыр.)", "0x355.b1 · кандидат, не КПП")
}
```

Keep it diagnostics-only (no HUD/temperature strip). In `SignalsTabModel.kt`, keep LIM row as mode (`LIM`/`TEMPO`) and label 0x355.b1 as unknown candidate (not gearbox). In `MainActivity.kt`, stop passing any 0x355.b1/gearbox-candidate value into temperature-strip rendering inputs. Prefer renaming the carrier to `temp355B1C`/diagnostic naming in this part; if a temporary compatibility field is unavoidable, it must not be rendered as gearbox anywhere and must be removed by Part 6 cleanup.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.CandidateSignalsTest" --tests "com.c207.drive.journal.SignalsTabModelTest" --tests "com.c207.drive.vehicle.VehicleStateRepositoryTest" --offline`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/CandidateSignals.kt app/src/main/java/com/c207/drive/journal/SignalsTabModel.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/vehicle/CandidateSignalsTest.kt app/src/test/java/com/c207/drive/journal/SignalsTabModelTest.kt app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt
git commit -m "vehicle: mark 0x355.b1 diagnostics-only and pin LIM mode semantics"
```

### Task 6: Replay/characterization tests for known correlations

**Files:**
- Create: `app/src/test/java/com/c207/drive/vehicle/VehicleSignalCorrelationTest.kt`
- Modify (optional): `app/src/test/java/com/c207/drive/journal/RealCanReplayCorpusTest.kt` (only if adding replay-fixture-backed case; do not add fake fixtures)
- Reference fixtures: `app/src/test/resources/replay/*.log.gz` (existing, read-only)

**Interfaces:**
- Consumes: `RawCanC207Decoder`, `VehicleStateRepository`/`VehicleStateStore`, real captured byte payloads already documented in source/tests.
- Produces: characterization tests pinning confirmed correlations.

- [ ] **Step 1: Write the failing/coverage test**

```kotlin
package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import org.junit.Assert.assertEquals
import org.junit.Test

class VehicleSignalCorrelationTest {
    private fun b(vararg v: Int) = v.map { it.toByte() }.toByteArray()

    @Test fun `known correlations 355 231 010c 205 019f`() {
        val repo = VehicleStateRepository(clockMs = { 2_000L })

        // 0x019F: outside temp 3.5C and odometer 120699.1 km (real captured bytes from decoder test).
        repo.onRawCanFrame(0x19f, b(0x00, 0x00, 0x57, 0xf0, 0x1e, 0x12, 0x6a, 0xcf))
        assertEquals(3.5f, repo.currentState().outsideTempC.value)
        assertEquals(120699.1f, repo.currentState().odometerKm.value!!, 0.05f)

        // 0x205: 14.8V (real crank-capture correlation).
        repo.onRawCanFrame(0x205, b(0x00, 0x94, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
        assertEquals(14.8f, repo.currentState().batteryVoltage.value!!, 0.01f)

        // 0x10C: 55L (Xentry correlation) => explicit 83% on 66L tank.
        repo.onRawCanFrame(0x10c, b(0x00, 0x37, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f))
        assertEquals(55, repo.currentState().fuelLiters.value)
        assertEquals(83, repo.currentState().fuelPercent.value)

        // 0x231 secondary, 0x355 primary coolant.
        repo.onRawCanFrame(0x231, b(0x49, 0x5c, 0xff, 0x04, 0x06, 0xff, 0xff, 0xff))
        assertEquals(92, repo.currentState().coolantTempC.value)
        assertEquals(92, repo.currentState().coolantSecondaryC.value)
        repo.onRawCanFrame(0x355, b(0x87, 0x4f, 0x81, 0x81, 0x64, 0x64, 0x01, 0x9a))
        assertEquals(95, repo.currentState().coolantTempC.value)
        assertEquals(SignalQuality.VALID, repo.currentState().coolantTempC.quality)
        assertEquals(92, repo.currentState().coolantSecondaryC.value)
    }
}
```

- [ ] **Step 2: Run test to verify it fails/passes as expected**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.VehicleSignalCorrelationTest" --offline`
Expected: PASS after Tasks 1-5 (if it fails, fix semantics, not the test values).

- [ ] **Step 3: Add replay-fixture-backed assertion only if real fixture exists**

If a real replay fixture contains relevant IDs, add a focused case in `RealCanReplayCorpusTest` that counts/validates decoded readings for those IDs. Do not create synthetic fixture data. If no fixture contains those IDs, keep the byte-correlation test as the authoritative characterization.

- [ ] **Step 4: Run replay + vehicle tests**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.VehicleSignalCorrelationTest" --tests "com.c207.drive.journal.RealCanReplayCorpusTest" --offline`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/test/java/com/c207/drive/vehicle/VehicleSignalCorrelationTest.kt app/src/test/java/com/c207/drive/journal/RealCanReplayCorpusTest.kt
git commit -m "test: pin known CAN signal correlations"
```

### Task 7: Full verification and handoff notes

**Files:**
- Modify: none (verification only)
- Reference: `docs/superpowers/specs/2026-12-24-redesign-techdebt-spec.md`

**Interfaces:**
- Consumes: all slice outputs.
- Produces: green unit suite, notes for manual smoke.

- [ ] **Step 1: Run focused vehicle/journal/settings tests**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --tests "com.c207.drive.vehicle.*" --tests "com.c207.drive.journal.SignalsTabModelTest" --tests "com.c207.drive.journal.RealCanReplayCorpusTest" --tests "com.c207.drive.settings.DriveSettingsCodecTest" --offline`
Expected: PASS.

- [ ] **Step 2: Run full unit suite**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline`
Expected: `BUILD SUCCESSFUL`; 403+ tests pass, 0 failures.

- [ ] **Step 3: Sanity-check no CAN write / VIN leak / fake-data regressions**

Run: `cd D:\GT7\C207Drive && rg -n "writeCan|sendCan|0x204" app/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt app/src/main/java/com/c207/drive/vehicle/VinAccumulator.kt app/src/main/java/com/c207/drive/vehicle/domain`
Expected: only decode/accumulate references for `0x204`; no CAN write APIs; no full-VIN logging.

- [ ] **Step 4: Record manual smoke checklist (no emulator execution in this slice unless requested)**

Smoke on `emulator-5554` when runtime integration is available:
- Open Signals tab: 0x355.b1 row is present as `не КПП`/candidate diagnostics, not gearbox.
- Temp strip shows coolant/oil/outside only (no gearbox/АКПП).
- Fuel toggle shows `%` by default; toggling to `L` persists across restart.
- LIM row shows `LIM`/`TEMPO` mode value.

- [ ] **Step 5: Commit verification note (only if docs changed)**

```bash
git status --short
```

Expected: clean working tree after commits, or only intentional doc updates.

## Self-Review Notes

- Spec coverage: Phase 3 areas covered (decoder/reducer/priority/freshness/store split, semantics map, coolant/fuel/LIM/0x355.b1, replay/characterization tests). 0x204 VIN exclusion preserved by existing `VinAccumulator` + explicit sanity check. Plan 01/02 dependency stated.
- Type consistency: preserves existing `VehicleStateRepository` public API; introduces `VehicleStateStore`/`VehicleSignalReducer`/policies with explicit signatures; keeps `VehicleState` field names to avoid wide ripple.
- No CAN writes/fake data: all tests use real captured bytes already present in codebase or existing replay fixtures.
- Scope control: MainActivity touched only for minimal confirmed-semantics wiring (fuel toggle persistence, remove gearbox from temp strip). No UI redesign.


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


## Part 5 ? Compose MVI UI Migration (Plan 05)

_Source: `2026-12-24-redesign-plan-05-compose-mvi-ui.md`_

### Task 1: Compose UI Foundation and MVI Base

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `build.gradle.kts` (only if Compose/Hilt plugin aliases missing)
- Modify: `settings.gradle.kts` (only if module refs needed; prefer no churn)
- Create: `app/src/main/java/com/c207/drive/ui/compose/mvi/Mvi.kt`
- Create: `app/src/main/java/com/c207/drive/ui/compose/theme/CockpitComposeTheme.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/mvi/MviReducerTest.kt`

**Interfaces:**
- Consumes: existing `com.c207.drive.ui.theme.CockpitTheme`/appearance tokens.
- Produces: `interface UiIntent`; `interface UiState`; `interface UiEffect`; `fun <S : UiState, I : UiIntent> reduceState(state: S, reducer: (S) -> S): S` (or equivalent tiny helper); `@Composable fun CockpitComposeTheme(content: @Composable () -> Unit)`.

- [ ] **Step 1: Write the failing test**

```kotlin
class MviReducerTest {
    @Test
    fun reduceState_returnsNewImmutableState() {
        data class S(val count: Int) : UiState
        val next = reduceState(S(0)) { it.copy(count = it.count + 1) }
        assertEquals(1, next.count)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.mvi.MviReducerTest`
Expected: FAIL with unresolved reference / class not found for `UiState` or `reduceState`.

- [ ] **Step 3: Implement minimal Compose/MVI foundation**

Add Compose build features and dependencies in `app/build.gradle.kts` (use versions already present in repo if Plan 01 added catalog; otherwise add explicit offline-available versions):

```kotlin
android {
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "<repo-pinned-version>" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:<repo-pinned>"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:<repo-pinned>")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:<repo-pinned>")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:<repo-pinned>")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("app.cash.turbine:turbine:<repo-pinned>")
}
```

Create `Mvi.kt`:

```kotlin
package com.c207.drive.ui.compose.mvi
interface UiState
interface UiIntent
interface UiEffect
inline fun <S : UiState> reduceState(state: S, reducer: (S) -> S): S = reducer(state)
```

Create `CockpitComposeTheme.kt` mapping existing cockpit accent/appearance to Material3 `darkColorScheme()` (no new visual style, preserve current palette).

- [ ] **Step 4: Run test to verify it passes**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.mvi.MviReducerTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/build.gradle.kts build.gradle.kts app/src/main/java/com/c207/drive/ui/compose/mvi/Mvi.kt app/src/main/java/com/c207/drive/ui/compose/theme/CockpitComposeTheme.kt app/src/test/java/com/c207/drive/ui/compose/mvi/MviReducerTest.kt
git commit -m "feat(ui): add compose foundation and mvi base"
```

### Task 2: Fuel toggle persistence/backup verification (consume Part 4 contract)

**Files:**
- Modify (only if missing): `app/src/main/java/com/c207/drive/settings/DriveSettings.kt`
- Modify (only if missing): Part 4 repository/backup files (`SettingsRepository.kt` / `SettingsBackupCodec.kt` / `SettingsBackupManager.kt`)
- Test: `app/src/test/java/com/c207/drive/settings/DriveSettingsFuelToggleTest.kt` (or existing Part 4 backup test)

**Ownership (binding):** Part 3 defines `showFuelLiters` semantics; Part 4 owns persistence/backup migration and DataStore/backup wiring. Part 5 MUST NOT edit deleted legacy `DriveSettingsStore.kt` or legacy `SettingsBackup.kt` object. If Part 4 is complete, this task is verification-only plus UI wiring.

- [ ] **Step 1: Write/verify characterization tests against the post-Part-4 API**

Use the actual Part 4 API (do not reference deleted `SettingsBackup` object). **Verification-only if equivalent Part 4 coverage already exists.**

```kotlin
@Test
fun fuel_toggle_round_trips_via_part4_backup_codec() {
    val codec = SettingsBackupCodec()
    val exported = codec.export(AppBackupContract(settings = DriveSettings(showFuelLiters = true))) // ADAPT to actual Part 4 type name
    val restored = codec.importStrictFromJson(exported, DriveSettings()) // ADAPT to actual Part 4 signature
    assertTrue(restored.settings.showFuelLiters)
}

@Test
fun fuel_toggle_defaults_to_percent_when_missing() {
    val codec = SettingsBackupCodec()
    val restored = codec.importStrictFromJson("{}", DriveSettings())
    assertFalse(restored.settings.showFuelLiters)
}
```

Binding: do NOT invent a parallel backup API. Use real Part 4 names/signatures (`SettingsBackupCodec`/`SettingsBackupManager` as implemented). If Part 4 already has equivalent tests, mark this step PASS/no-op.

- [ ] **Step 2: Run test to verify it passes (or fails only if Part 4 missed a field)**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.settings.DriveSettingsBackupCodecTest` (or the actual Part 4 backup test class name)
Expected: PASS when Part 4 migration is complete. If FAIL, fix only the missing Part 4-owned field/wiring.

- [ ] **Step 3: Implement only missing post-Part-4 persistence/backup wiring**

If Part 4 left any gap, fix it in `SettingsRepository`/`SettingsBackupCodec`/`SettingsBackupManager` (not legacy deleted files). Ensure:
- `DriveSettings.showFuelLiters: Boolean = false` default.
- JSON key round-trips through export/import.
- Missing key defaults to `false`.
- DataStore migration/prefs import preserves the value.

- [ ] **Step 4: Run test to verify it passes**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.settings.DriveSettingsBackupCodecTest`
Expected: PASS.

- [ ] **Step 5: Commit (only if a real gap was fixed)**

```bash
git add app/src/main/java/com/c207/drive/settings app/src/test/java/com/c207/drive/settings
git commit -m "fix(settings): preserve fuel toggle across post-Part-4 storage backup"
```

### Task 3: Cockpit MVI Contract and Pure Reducer

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitModels.kt`
- Create: `app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitReducer.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/cockpit/CockpitReducerTest.kt`

**Interfaces:**
- Consumes: `VehicleState` (Plan 03 semantics), `DriveSettings`.
- Produces:
  - `data class CockpitUiState(...): UiState` with `speedKmh`, `rpm`, `fuelLabel` (`"%"`/`"л"`), `fuelValueText`, `limLabel` (`"Режим LIM"`/`"Режим TEMPO"`/hidden), `diagnostics: DiagnosticsUiState`, `showFuelLiters`, panel visibility flags.
  - `sealed interface CockpitIntent : UiIntent { data object ToggleFuelUnit : CockpitIntent; data class OpenPanel(val panel: CockpitPanel) : CockpitIntent; data object ClosePanel : CockpitIntent; /* ... */ }`
  - `object CockpitReducer { fun reduce(vehicle: VehicleState, settings: DriveSettings, panel: CockpitPanel?): CockpitUiState }`

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test
fun fuelLabel_usesPercentByDefault_andLitersWhenEnabled() {
    val vehicle = VehicleState(fuelPercent = VehicleSignal.valid(50, "s", 1), fuelLiters = VehicleSignal.valid(33, "s", 1))
    val pct = CockpitReducer.reduce(vehicle, DriveSettings(showFuelLiters = false), null)
    val liters = CockpitReducer.reduce(vehicle, DriveSettings(showFuelLiters = true), null)
    assertEquals("50%", pct.fuelValueText)
    assertEquals("33 л", liters.fuelValueText)
}

@Test
fun diagnostics_shows0355b1AsNotGearbox_andLimAsMode() {
    val vehicle = VehicleState(
        coolantTempC = VehicleSignal.valid(90, "0x355.b0", 1),
        coolantSecondaryC = VehicleSignal.valid(88, "0x231.b1", 1),
        temp355B1C = VehicleSignal.unavailable("0x355.b1_candidate"), // diagnostic-only; never gearbox
        limActive = VehicleSignal.valid(true, "0x0045_lim_mode", 1)
    )
    val ui = CockpitReducer.reduce(vehicle, DriveSettings(), null)
    assertTrue(ui.diagnostics.items.any { it.source.contains("0x355.b1") && !it.label.contains("gearbox", ignoreCase = true) && !it.label.contains("АКПП", ignoreCase = true) })
    assertEquals("mode LIM", ui.limLabel) // UI may localize; semantic contract is mode (not active)
    assertTrue(ui.diagnostics.items.none { it.label.contains("gearbox", ignoreCase = true) && it.source.contains("0x355.b1") })
}}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.cockpit.CockpitReducerTest`
Expected: FAIL with unresolved references.

- [ ] **Step 3: Implement minimal models and reducer**

Implement `CockpitModels.kt` with immutable state/intent/panel enums. Implement `CockpitReducer.reduce`:
- fuel: when `showFuelLiters` show `fuelLiters` + `л`, else `fuelPercent` + `%`; unavailable -> `--`.
- LIM: if `vehicle.limActive.isUsable()` map to mode label (`Режим LIM`/`Режим TEMPO`) based on source/value contract from Plan 03; never "активен".
- diagnostics include `0x355.b1` row labeled `Темп. 0x355.b1 (не КПП)` only in diagnostics model, value from diagnostic candidate field if present, source `0x355.b1`.
- coolant rows: `ОЖ (0x355.b0)` primary, `ОЖ (0x231.b1)` secondary.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.cockpit.CockpitReducerTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitModels.kt app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitReducer.kt app/src/test/java/com/c207/drive/ui/compose/cockpit/CockpitReducerTest.kt
git commit -m "feat(ui): add cockpit mvi models and reducer"
```

### Task 4: Cockpit ViewModel (MVI, Hilt, StateFlow)

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitViewModel.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/cockpit/CockpitViewModelTest.kt`

**Interfaces:**
- Consumes: `VehicleStateStore.state: StateFlow<VehicleState>`, `SettingsRepository.settings: StateFlow<DriveSettings>`, `SettingsRepository.update(...)`.
- Produces:
  - `@HiltViewModel class CockpitViewModel @Inject constructor(...) : ViewModel()`
  - `val uiState: StateFlow<CockpitUiState>`
  - `fun onIntent(intent: CockpitIntent)`

- [ ] **Step 1: Write the failing test**

```kotlin
@Test
fun toggleFuelUnit_updatesSettingsRepository() = runTest {
    val settings = MutableStateFlow(DriveSettings(showFuelLiters = false))
    val repo = FakeSettingsRepository(settings)
    val vm = CockpitViewModel(FakeVehicleStateStore(MutableStateFlow(VehicleState())), repo)
    vm.onIntent(CockpitIntent.ToggleFuelUnit)
    advanceUntilIdle()
    assertTrue(repo.settings.value.showFuelLiters)
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.cockpit.CockpitViewModelTest`
Expected: FAIL (missing ViewModel/class).

- [ ] **Step 3: Implement ViewModel**

Use `combine(vehicleStateStore.state, settingsRepository.settings, selectedPanelState)` -> `CockpitReducer.reduce(...)` and `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initial)`. Handle `ToggleFuelUnit` by `viewModelScope.launch { settingsRepository.update { it.copy(showFuelLiters = !it.showFuelLiters) } }`. No Android View refs, no mutable globals.

- [ ] **Step 4: Run test to verify it passes**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.cockpit.CockpitViewModelTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitViewModel.kt app/src/test/java/com/c207/drive/ui/compose/cockpit/CockpitViewModelTest.kt
git commit -m "feat(ui): add cockpit mvi viewmodel"
```

### Task 5: Compose Cockpit Shell + VD AndroidView Interop

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitApp.kt`
- Create: `app/src/main/java/com/c207/drive/ui/compose/interop/VdZoneHostView.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Modify: `app/src/main/res/layout/activity_main.xml` (remove legacy content after cutover) or stop inflating it
- Test: `app/src/androidTest/java/com/c207/drive/ui/compose/CockpitAppSmokeTest.kt`

**Interfaces:**
- Consumes: `CockpitViewModel.uiState/onIntent`; existing `VirtualDisplayZoneHost` / zone frame views (Plan 01/02 controllers).
- Produces: `@Composable fun CockpitApp(viewModel: CockpitViewModel, vdHostFactory: (Context) -> View, onIntent: (CockpitIntent) -> Unit = viewModel::onIntent)`; `VdZoneHostView(...)` AndroidView wrapper that creates/attaches the existing VD host view once and releases via lifecycle callback.

- [ ] **Step 1: Write the failing smoke/UI test**

```kotlin
@Test
fun cockpit_showsFuelToggle_andDiagnosticsPanel() {
    composeRule.setContent { CockpitApp(state = previewState(), onIntent = {}) }
    composeRule.onNodeWithTag("fuel_toggle").assertExists().performClick()
    composeRule.onNodeWithTag("panel_diagnostics").assertExists()
}
```

- [ ] **Step 2: Run test to verify it fails**

Run (Windows PowerShell, env set, `emulator-5554` only): `& $gradle --offline :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.c207.drive.ui.compose.CockpitAppSmokeTest`
Fallback when emulator/connected test is unavailable offline: run `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.compose.cockpit.CockpitReducerTest` and mark the connected smoke as pending emulator verification.
Expected: FAIL (missing composable/test tag) when run.

- [ ] **Step 3: Implement shell + interop**

`MainActivity.onCreate`: `setContent { CockpitComposeTheme { CockpitApp(...) } }`. Keep `@AndroidEntryPoint` and lifecycle calls to controllers only. `VdZoneHostView` uses `AndroidView(factory = { vdHostFactory(it) }, update = { /* no-op; host owns surface */ }, onRelease = { controller.releaseSurfaceIfNeeded() })`. Do not move `SurfaceView` into Compose recomposition; keep one stable view instance.

- [ ] **Step 4: Run test to verify it passes**

Run (emulator-5554 only): `cd D:\GT7\C207Drive && adb devices && $gradle :app:connectedDebugAndroidTest --offline -Pandroid.testInstrumentationRunnerArguments.class=com.c207.drive.ui.compose.CockpitAppSmokeTest`
Expected: PASS on `emulator-5554`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitApp.kt app/src/main/java/com/c207/drive/ui/compose/interop/VdZoneHostView.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/main/res/layout/activity_main.xml app/src/androidTest/java/com/c207/drive/ui/compose/CockpitAppSmokeTest.kt
git commit -m "feat(ui): host cockpit compose shell with vd interop"
```

### Task 6: E-Coupe / Mini Cockpit Compose Migration

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/compose/cockpit/components/ECoupeWidget.kt`
- Modify: `app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitModels.kt`
- Modify: `app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitApp.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/cockpit/ECoupeWidgetModelTest.kt`
- Delete after parity: `app/src/main/java/com/c207/drive/ui/SportCockpitView.kt` (only when no references remain)
- Delete after parity: `app/src/main/java/com/c207/drive/ui/MiniCockpitWidgetView.kt` (only when no references remain)

**Interfaces:**
- Consumes: `CockpitUiState` metric fields (speed/rpm/fuel/range/coolant/oil/warnings/lim label).
- Produces: `@Composable fun ECoupeWidget(state: ECoupeUiModel, onToggleFuelUnit: () -> Unit, modifier: Modifier = Modifier)`; `data class ECoupeUiModel(...)`.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test
fun ecoupeModel_mapsFuelAndRangeWithoutGearboxTemp() {
    val ui = CockpitReducer.reduce(sampleVehicle(), DriveSettings(showFuelLiters = false), null)
    assertEquals("50%", ui.ecoupe.fuelValueText)
    assertNull(ui.ecoupe.gearboxTempC)
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.cockpit.ECoupeWidgetModelTest`
Expected: FAIL.

- [ ] **Step 3: Implement Compose Canvas widget**

Render with `Canvas`/`drawIntoCanvas` for gauges; use `rememberUpdatedState` for values and avoid allocations inside `DrawScope`. Keep visual semantics of existing `SportCockpitView`/`MiniCockpitWidgetView` (speed/rpm/fuel/range/warnings). Fuel text comes from `state.fuelValueText` and is clickable (`Modifier.testTag("fuel_toggle")`). Do not render `0x355.b1` as gearbox.

- [ ] **Step 4: Run test to verify it passes**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.cockpit.ECoupeWidgetModelTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/compose/cockpit/components/ECoupeWidget.kt app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitModels.kt app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitApp.kt app/src/test/java/com/c207/drive/ui/compose/cockpit/ECoupeWidgetModelTest.kt
git commit -m "feat(ui): migrate ecoupe widget to compose"
```

### Task 7: Signals/Diagnostics, Settings, Quick Controls, Journal Screens

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/compose/diagnostics/DiagnosticsScreen.kt`
- Create: `app/src/main/java/com/c207/drive/ui/compose/settings/SettingsScreen.kt`
- Create: `app/src/main/java/com/c207/drive/ui/compose/quickcontrols/QuickControlsSheet.kt`
- Create: `app/src/main/java/com/c207/drive/ui/compose/journal/JournalOverlay.kt`
- Modify: `app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitApp.kt`
- Modify: `app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitViewModel.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/diagnostics/DiagnosticsMappingTest.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/settings/SettingsScreenStateTest.kt`

**Interfaces:**
- Consumes: `CockpitUiState`, `CockpitIntent`, `DriveSettings`, `JournalFacade`/journal state from Plan 04.
- Produces:
  - `@Composable fun DiagnosticsScreen(state: DiagnosticsUiState, onClose: () -> Unit)`
  - `@Composable fun SettingsScreen(settings: DriveSettings, onIntent: (CockpitIntent) -> Unit, onClose: () -> Unit)`
  - `@Composable fun QuickControlsSheet(state: QuickControlsUiState, onIntent: (CockpitIntent) -> Unit)`
  - `@Composable fun JournalOverlay(state: JournalUiState, onIntent: (CockpitIntent) -> Unit)`

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test
fun diagnostics_marks0355b1AsDiagnosticOnly() {
    val ui = CockpitReducer.reduce(vehicleWith0355b1Candidate(), DriveSettings(), CockpitPanel.DIAGNOSTICS)
    val row = ui.diagnostics.items.first { it.source == "0x355.b1" }
    assertEquals("Темп. 0x355.b1 (не КПП)", row.label)
    assertTrue(row.diagnosticOnly)
}

@Test
fun settingsState_containsFuelToggleDefaultPercent() {
    val ui = CockpitReducer.reduce(VehicleState(), DriveSettings(), CockpitPanel.SETTINGS)
    assertFalse(ui.settings.showFuelLiters)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.diagnostics.DiagnosticsMappingTest --tests com.c207.drive.ui.compose.settings.SettingsScreenStateTest`
Expected: FAIL.

- [ ] **Step 3: Implement screens**

Diagnostics renders `DiagnosticsUiState.items` as a list; the `0x355.b1` row is visible only here (and never in HUD widget/chips). Settings renders existing settings fields and a `Switch` tagged `fuel_unit_toggle` bound to `showFuelLiters` -> `CockpitIntent.ToggleFuelUnit`. Quick controls and journal keep existing actions but dispatch intents; no direct XML inflation.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline --tests com.c207.drive.ui.compose.diagnostics.DiagnosticsMappingTest --tests com.c207.drive.ui.compose.settings.SettingsScreenStateTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/compose/diagnostics/DiagnosticsScreen.kt app/src/main/java/com/c207/drive/ui/compose/settings/SettingsScreen.kt app/src/main/java/com/c207/drive/ui/compose/quickcontrols/QuickControlsSheet.kt app/src/main/java/com/c207/drive/ui/compose/journal/JournalOverlay.kt app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitApp.kt app/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitViewModel.kt app/src/test/java/com/c207/drive/ui/compose/diagnostics/DiagnosticsMappingTest.kt app/src/test/java/com/c207/drive/ui/compose/settings/SettingsScreenStateTest.kt
git commit -m "feat(ui): migrate diagnostics settings quick controls and journal to compose"
```

### Task 8: Remove XML/View Legacy and Finalize Wiring

**Files:**
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Delete: `app/src/main/res/layout/activity_main.xml`
- Delete: `app/src/main/res/layout/overlay_settings.xml`
- Delete: `app/src/main/res/layout/overlay_settings_v3.xml`
- Delete: `app/src/main/res/layout/overlay_quick_controls.xml`
- Delete: `app/src/main/res/layout/overlay_diagnostics.xml`
- Delete: `app/src/main/res/layout/overlay_vehicle_center.xml`
- Delete: `app/src/main/res/layout/view_media_companion.xml`
- Delete: legacy View classes replaced by Compose (`app/src/main/java/com/c207/drive/ui/SportCockpitView.kt`, `app/src/main/java/com/c207/drive/ui/MiniCockpitWidgetView.kt`, `app/src/main/java/com/c207/drive/ui/VehicleStatusChips.kt`, `app/src/main/java/com/c207/drive/ui/panels/SecondaryPanels.kt`, and other only-XML-bound view classes once unreferenced)
- Modify: any remaining references under `app/src/main/java/com/c207/drive/` to removed XML IDs/views
- Test: `app/src/test/java/com/c207/drive/ui/compose/cockpit/CockpitReducerTest.kt` (regression)

**Interfaces:**
- Consumes: Compose screens from Tasks 5-7 and controllers from Plans 01-04.
- Produces: MainActivity with no `setContentView(R.layout.activity_main)` and no `findViewById` for migrated UI; legacy UI resources/classes absent.

- [ ] **Step 1: Write/adjust a failing guard test**

```kotlin
@Test
fun reducer_stillMarksLimAsMode_afterLegacyRemoval() {
    val ui = CockpitReducer.reduce(VehicleState(limActive = VehicleSignal.valid(false, "0x0045_tempo", 1)), DriveSettings(), null)
    assertEquals("Режим TEMPO", ui.limLabel)
}
```

(Use this as a regression guard before deletion; the real legacy-removal check is compile + reference search.)

- [ ] **Step 2: Run checks to verify legacy is still referenced**

Run: `cd D:\GT7\C207Drive && rg -n "R\\.layout\\.activity_main|SportCockpitView|MiniCockpitWidgetView|overlay_settings_v3" app/src/main/java`
Expected: matches exist before deletion.

- [ ] **Step 3: Remove legacy wiring**

Delete/replace references; make `MainActivity` only: inject ViewModel/controllers, `setContent { ... }`, forward lifecycle `start/stop/release`. Keep only AndroidView interop for VD zone host/frame/veil overlays where OEM surface behavior requires Views. Do not leave dead XML.

- [ ] **Step 4: Run tests/compile to verify parity wiring**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline`
Expected: PASS; and `rg` for removed legacy symbols returns no code references.

- [ ] **Step 5: Commit**

```bash
git add -A app/src/main/java/com/c207/drive app/src/main/res/layout app/src/test/java/com/c207/drive/ui/compose
git commit -m "refactor(ui): remove legacy xml views after compose migration"
```

### Task 9: HUD Smoke Verification and Regression Gates

**Files:**
- Modify (if needed): `app/src/androidTest/java/com/c207/drive/ui/compose/CockpitAppSmokeTest.kt`
- Create: `docs/superpowers/plans/2026-12-24-redesign-plan-05-smoke-checklist.md` (only if missing; record actual smoke steps/results)

**Interfaces:**
- Consumes: built debug APK from this slice.
- Produces: verified smoke evidence for key HUD flows.

- [ ] **Step 1: Add/confirm smoke assertions**

Ensure smoke test covers: app launches to cockpit, fuel toggle switches `%`/`л` text, diagnostics panel shows `Темп. 0x355.b1 (не КПП)`, LIM label renders as `Режим ...`.

- [ ] **Step 2: Run unit regression gate**

Run: `cd D:\GT7\C207Drive && $gradle :app:testDebugUnitTest --offline`
Expected: PASS (all unit tests, including new reducer/viewmodel/settings tests).

- [ ] **Step 3: Build and install on emulator-5554 only**

Run: `cd D:\GT7\C207Drive && $gradle :app:assembleDebug --offline && adb devices && adb -s emulator-5554 install -r app\build\outputs\apk\debug\app-debug.apk`
Expected: APK installs on `emulator-5554`; no other device used.

- [ ] **Step 4: Run emulator smoke**

Run: `adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity && adb -s emulator-5554 exec-out screencap -p > screenshots_live/plan05-compose-smoke.png`
Expected: cockpit renders; manual/automated checks confirm fuel toggle, diagnostics `0x355.b1` label, settings/quick controls/journal panels open, no crash in `adb -s emulator-5554 logcat -d | Select-String "FATAL|AndroidRuntime|C207"`.

- [ ] **Step 5: Commit**

```bash
git add app/src/androidTest/java/com/c207/drive/ui/compose/CockpitAppSmokeTest.kt docs/superpowers/plans/2026-12-24-redesign-plan-05-smoke-checklist.md
git commit -m "test(ui): verify compose cockpit smoke flows"
```

## Self-Review

**Spec coverage:** Phase 5 UI migration covered (Tasks 1,5-8). Compose + ViewModel/MVI covered (Tasks 1,3-7). SurfaceView/VD interop only covered (Task 5, Task 8 constraint). Cockpit shell/E-Coupe/signals-diagnostics/settings/quick controls/journal covered (Tasks 5-7). XML/View legacy removal covered (Task 8). UI tests/smoke covered (Tasks 5,7,9). Fuel `%/л` persisted/default/backup covered (Task 2). `0x355.b1` diagnostics-only covered (Tasks 3,7,9). LIM/TEMPO mode label covered (Tasks 3,8). Depends on 01-04 stated in Assumptions.

**Type consistency:** `CockpitUiState`/`CockpitIntent`/`CockpitPanel`/`CockpitReducer`/`CockpitViewModel` names are consistent across Tasks 3-8. `DriveSettings.showFuelLiters` consistent across Tasks 2,3,7. `VehicleStateStore`/`SettingsRepository` are assumptions named once.

**Placeholder scan:** No TBD; commands and expected outputs are concrete. Task 5 notes the emulator-only fallback path for compose tests. Task 8 delete list is bounded by "once unreferenced" compile/reference check.

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-12-24-redesign-plan-05-compose-mvi-ui.md`. Please review the plan. Which execution approach would you prefer?

- **Subagent-driven** - A fresh subagent implements each task and a fresh reviewer checks it before the next one starts, then a whole-branch review at the end. Most thorough; costs a fresh context per task and per review.
- **Native** - I implement every task myself in this session, the way this harness runs work, then one fresh reviewer on the most capable model checks the whole branch. Cheapest and fastest; no independent review until the end. Runs well with a mid-tier session model, since the plan carries the design.

For this plan I recommend **Subagent-driven**, because Tasks 1-8 touch shared UI contracts, ViewModel wiring, and VD interop where a small regression (VD surface ownership, 0x355.b1 leaking into HUD, or lost fuel-toggle persistence) is costly on the real head unit. Does the plan capture what you want, and which approach should we use?


## Part 6 ? Multi-module Split & Final Cleanup (Plan 06)

_Source: `2026-12-24-redesign-plan-06-multimodule-final-cleanup.md`_

**Binding reconciliation:** Fix quality-gate paths to current tree first (`windowing` not `infra/windowing`), then update after move. No raw `Thread`/`HandlerThread` in main sources (no allowlist by default). Standardize on KSP (no kapt). Add resource/manifest/R-class/test-deps checklist per module. Preflight `& $gradle --offline :app:assembleDebug :app:testDebugUnitTest` before first move. Keep one canonical `C207DriveApp`.

**Module placement (binding, prevents Android-in-domain/cycles):** pure reducer/policy/semantics/diagnostic model contracts -> `:core-domain` (no `android.*`); CAN decode/frame/VIN/log observer/can-source adapters -> `:infra-can`; Android-aware state store/facade/freshness/trip/lock/mode/logging wiring (`VehicleStateStore`, `VehicleStateRepository` facade, `SourceFreshness`, `CentralLockLatch`, `DriveModeTracker`, `TripFuelTracker`, `RawCanLogger`, Android clock/log adapters) -> `:feature-vehicle` (or a dedicated `:infra-vehicle` if introduced explicitly; then update module map/deps consistently). UI/presentation/use-cases remain in `:feature-vehicle`/`:feature-*`. No `android.*` imports in `:core-domain`.

### Task 1: Add automated quality gates (fails before cleanup)

**Files:**
- Create: `tools/quality/check-no-raw-thread.ps1`
- Create: `tools/quality/check-no-double-bang.ps1`
- Create: `tools/quality/check-utf8.ps1`
- Create: `app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt`
- Modify: `docs/ARCHITECTURE.md` (only "Verification" command section placeholder replaced in Task 7)

**Interfaces:**
- Produces executable checks:
  - `tools/quality/check-no-raw-thread.ps1` exits non-zero on `Regex '\bThread\s*\('` or `\bHandlerThread\s*\(` under `app/src/main/java`.
  - `tools/quality/check-no-double-bang.ps1` exits non-zero on `!!` under `app/src/main/java/com/c207/drive/windowing`, `app/src/main/java/com/c207/drive/vehicle`, `app/src/main/java/com/c207/drive/journal` (current pre-split paths). After module split, update the same script to the moved module roots.
  - `tools/quality/check-utf8.ps1` exits non-zero on invalid UTF-8 / replacement chars in `app/src/main/res/values/strings.xml` and `app/src/main/java/**/*.kt`.
- Produces test:
  ```kotlin
  package com.c207.drive.quality

  class ArchitectureGuardTest {
      @org.junit.Test fun noRawThreadInMainSources()
      @org.junit.Test fun noDoubleBangInCriticalPackages()
      @org.junit.Test fun uiStringsAreUtf8Clean()
  }
  ```

- [ ] **Step 1: Write the failing test**

```kotlin
@Test
fun noRawThreadInMainSources() {
    val roots = listOf(File("src/main/java"), File("../infra-can/src/main/java"), File("../infra-system/src/main/java"))
        .filter { it.exists() }
    val hits = roots.flatMap { it.walkTopDown().filter { f -> f.extension == "kt" } }
        .filter { f -> f.readText().contains(Regex("""\bThread\s*\(|\bHandlerThread\s*\(""")) }
        .map { it.path }
    assertTrue("raw Thread usage: $hits", hits.isEmpty())
}
```

Add analogous assertions for `!!` in critical packages and for mojibake markers (`Р`, `С`, `�`, replacement char) in `src/main/res/values/strings.xml`.

- [ ] **Step 2: Run test to verify it fails (or captures current debt)**

Run: `powershell -NoProfile -Command "$env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'; $env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'; & 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat' --offline :app:testDebugUnitTest --tests com.c207.drive.quality.ArchitectureGuardTest"`
Expected: FAIL if debt remains (red baseline for this slice).

- [ ] **Step 3: Implement minimal scripts and make test call the same rules**

Scripts use `rg` when present, otherwise PowerShell `Select-String`; exit `1` with offending `path:line`. `ArchitectureGuardTest` uses file-system scans (no `rg` dependency) so it runs under Gradle offline.

Path rule (binding): initial script paths must match the current tree (`windowing`, not `infra/windowing`). Update paths only in the task that performs the module move. Thread gate rule: zero raw `Thread(...)`/`HandlerThread(...)` in main sources after Part 4 cleanup; do not add allowlists except a temporary, explicitly documented one inside an unfinished task (must be removed before Part 6 final acceptance).

- [ ] **Step 4: Run scripts to see current violations**

Run: `powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-raw-thread.ps1; powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-double-bang.ps1; powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-utf8.ps1`
Expected: FAIL listing known legacy debt (this confirms gate is real).

- [ ] **Step 5: Commit**

```bash
git add tools/quality app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt
git commit -m "test(quality): add architecture and encoding guards"
```

### Task 2: Create multi-module Gradle skeleton (no code moves yet)

**Files:**
- Modify: `settings.gradle.kts`
- Modify: `build.gradle.kts`
- Modify: `gradle.properties` (only if needed for module JVM args; keep existing values)
- Create: `core-domain/build.gradle.kts`
- Create: `core-ui/build.gradle.kts`
- Create: `feature-cockpit/build.gradle.kts`
- Create: `feature-vehicle/build.gradle.kts`
- Create: `feature-media/build.gradle.kts`
- Create: `feature-journal/build.gradle.kts`
- Create: `infra-can/build.gradle.kts`
- Create: `infra-windowing/build.gradle.kts`
- Create: `infra-system/build.gradle.kts`
- Create: `infra-storage/build.gradle.kts`
- Create: `core-ui/src/main/AndroidManifest.xml` (and empty manifests for each Android library module)
- Modify: `app/build.gradle.kts`

**Interfaces:**
- `settings.gradle.kts` includes:
  ```kotlin
  include(":app", ":core-domain", ":core-ui", ":feature-cockpit", ":feature-vehicle", ":feature-media", ":feature-journal", ":infra-can", ":infra-windowing", ":infra-system", ":infra-storage")
  ```
- Root `build.gradle.kts` declares plugins:
  ```kotlin
  plugins {
      id("com.android.application") version "8.2.2" apply false
      id("com.android.library") version "8.2.2" apply false
      id("org.jetbrains.kotlin.android") version "1.9.22" apply false
      id("org.jetbrains.kotlin.jvm") version "1.9.22" apply false
      id("com.google.dagger.hilt.android") version "2.51.1" apply false
      id("com.google.devtools.ksp") version "1.9.22-1.0.17" apply false
  }
  ```
- Every Android library module uses:
  ```kotlin
  android {
      namespace = "com.c207.drive.<module>"
      compileSdk = 34
      defaultConfig { minSdk = 34 }
      compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
      kotlinOptions { jvmTarget = "17" }
  }
  ```
- `:app` keeps:
  ```kotlin
  defaultConfig {
      applicationId = "com.c207.drive"
      minSdk = 34
      targetSdk = 34
      versionCode = 2
      versionName = "5.29"
  }
  ```
  and adds `implementation(project(":..."))` for all modules.

- [ ] **Step 1: Write a failing build assertion**

Create `tools/quality/check-modules.ps1` that fails if any required module directory/build file is missing or `settings.gradle.kts` does not include it.

- [ ] **Step 2: Run it to verify it fails**

Run: `powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-modules.ps1`
Expected: FAIL with missing module list.

- [ ] **Step 3: Add module skeletons and includes**

Create each module `build.gradle.kts` with minimal dependencies (no code moves). `core-domain` is `org.jetbrains.kotlin.jvm` with no Android deps. Android libs get `androidx.core:core-ktx` only where needed. Do not enable Compose/Hilt in modules until code moved into them.

KSP/Hilt rule (binding): standardize on KSP for Room/Hilt annotation processing across modules. Do not introduce kapt. If KSP plugin artifacts are unavailable offline, stop and document the missing artifact; do not silently switch processors.

Preflight before first file move: `& $gradle --offline :app:assembleDebug :app:testDebugUnitTest` must pass on the skeleton.

- [ ] **Step 4: Run build to verify skeleton compiles**

Run: `powershell -NoProfile -Command "$env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'; $env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'; & 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat' --offline :app:assembleDebug :app:testDebugUnitTest"`
Expected: PASS (same behavior as before, empty modules compile).

- [ ] **Step 5: Preflight compile gate (offline, blocking)**

Run: `& $gradle --offline :app:assembleDebug :app:testDebugUnitTest`
Expected: PASS before any source moves.

- [ ] **Step 6: Commit**

```bash
git add settings.gradle.kts build.gradle.kts gradle.properties app/build.gradle.kts core-domain core-ui feature-cockpit feature-vehicle feature-media feature-journal infra-can infra-windowing infra-system infra-storage tools/quality/check-modules.ps1
git commit -m "build: add multi-module Gradle skeleton"
```

### Task 3: Extract `core-domain` contracts/models (first real move)

**Files:**
- Move: `app/src/main/java/com/c207/drive/core/model/*` -> `core-domain/src/main/kotlin/com/c207/drive/core/model/*`
- Move/create (if introduced by Plans 01-05): `domain/*` ports/policies/reducers -> `core-domain/src/main/kotlin/com/c207/drive/domain/*`
- Create: `core-domain/src/main/kotlin/com/c207/drive/domain/LifecycleBound.kt`
- Create: `core-domain/src/main/kotlin/com/c207/drive/domain/Clock.kt`
- Modify: moved files to remove Android imports (`android.*`) where present; replace with domain types.
- Test: `core-domain/src/test/kotlin/com/c207/drive/domain/DomainBoundaryTest.kt`
- Modify: `app/build.gradle.kts` and consumer modules to `implementation(project(":core-domain"))`

**Interfaces:**
- Produces:
  ```kotlin
  package com.c207.drive.domain

  interface LifecycleBound {
      fun start()
      fun stop()
      fun release()
  }

  fun interface Clock {
      fun nowMs(): Long
  }
  ```
- Produces domain port examples (names stable, minimal):
  ```kotlin
  package com.c207.drive.domain.vehicle
  interface VehicleStateSource { fun states(): kotlinx.coroutines.flow.Flow<com.c207.drive.core.model.VehicleState> }
  interface CanFrameSink { fun onFrame(frame: CanFrame) }
  ```
  (Use existing names from Plan 03 if present; do not duplicate parallel interfaces.)

- [ ] **Step 1: Write the failing test**

```kotlin
class DomainBoundaryTest {
    @Test
    fun coreDomainHasNoAndroidImports() {
        val root = File("../core-domain/src/main/kotlin")
        val offenders = root.walkTopDown().filter { it.extension == "kt" }
            .filter { it.readText().lineSequence().any { l -> l.trimStart().startsWith("import android.") } }
            .map { it.path }
        assertTrue(offenders.toString(), offenders.isEmpty())
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `... & $gradle --offline :core-domain:test --tests com.c207.drive.domain.DomainBoundaryTest`
Expected: FAIL because `:core-domain` has no test/source yet.

- [ ] **Step 3: Move pure model/domain code**

Move only files with no Android dependency. For files with Android dependency (if any), extract pure interface to `core-domain` and keep Android adapter in infra/app (named `*Adapter`). Keep package names identical.

- [ ] **Step 4: Run tests/build**

Run: `... & $gradle --offline :core-domain:test :app:testDebugUnitTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core-domain app/src/main/java/com/c207/drive/core/model app/build.gradle.kts settings.gradle.kts
git commit -m "refactor(domain): extract core-domain module"
```

### Task 4: Extract infra modules and enforce adapter boundaries

**Files:**
- Move: `app/src/main/java/com/c207/drive/windowing/*` -> `infra-windowing/src/main/java/com/c207/drive/windowing/*`
- Move: `app/src/main/java/com/c207/drive/vdlab/*` -> `infra-windowing/src/main/java/com/c207/drive/vdlab/*` (or keep activity in app if manifest entry requires; then move only host/adapter classes)
- Move: `app/src/main/java/com/c207/drive/system/*` + `boot/*` -> `infra-system/src/main/java/com/c207/drive/system/*` / `boot/*`
- Move: `app/src/main/java/com/c207/drive/settings/*` -> `infra-storage/src/main/java/com/c207/drive/settings/*`
- Move: `app/src/main/java/com/c207/drive/vehicle/McuLogObserver.kt`, `RawCanC207Decoder.kt`, `CanFrameCoalescer.kt`, `FactoryMcuFrame.kt`, `VinAccumulator.kt`, CAN source adapters -> `infra-can/src/main/java/com/c207/drive/vehicle/` (keep package to avoid churn)
- Modify: `infra-can/build.gradle.kts`, `infra-windowing/build.gradle.kts`, `infra-system/build.gradle.kts`, `infra-storage/build.gradle.kts` to depend on `:core-domain`.
- Test: `infra-windowing/src/test/java/com/c207/drive/windowing/NoDoubleBangTest.kt` (or move ArchitectureGuardTest rules to module-local tests)

**Interfaces:**
- Produces adapter contracts in `core-domain` (if not already present):
  ```kotlin
  package com.c207.drive.domain.windowing
  interface ZoneWindowHost : com.c207.drive.domain.LifecycleBound {
      fun showZone(zoneId: String)
      fun hideZone(zoneId: String)
  }
  ```
  ```kotlin
  package com.c207.drive.domain.debug
  interface DebugEndpoint : com.c207.drive.domain.LifecycleBound {
      fun isRunning(): Boolean
  }
  ```
- Infra implementations keep Android specifics but expose only contracts above to features/app.

- [ ] **Step 1: Write failing test**

Add `infra-windowing/src/test/java/com/c207/drive/windowing/ReflectionSafetyTest.kt`:

```kotlin
@Test
fun taskDisplayMover_returnsFailureWhenActivityTaskManagerMissing() {
    val mover = TaskDisplayMover(FakeReflectionGateway(service = null))
    val result = mover.move(taskId = 1, displayId = 2)
    assertTrue(result.isFailure)
}
```

(Use existing fake/gateway name from Plan 01/02; if absent, create `ReflectionGateway` interface in this module.)

- [ ] **Step 2: Run test to verify it fails**

Run: `... & $gradle --offline :infra-windowing:test --tests com.c207.drive.windowing.ReflectionSafetyTest`
Expected: FAIL (module/class not present).

- [ ] **Step 3: Move infra code and wire dependencies**

Move files with `git mv`. Update imports only where package/module boundary requires. Add `implementation(project(":core-domain"))` to each infra module; add infra modules to `app/build.gradle.kts`. Keep `VirtualDisplayLabActivity` manifest entry pointing to same FQCN.

- [ ] **Step 4: Run tests/build**

Run: `... & $gradle --offline :infra-can:testDebugUnitTest :infra-windowing:testDebugUnitTest :infra-system:testDebugUnitTest :infra-storage:testDebugUnitTest :app:assembleDebug`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add infra-can infra-windowing infra-system infra-storage app/build.gradle.kts app/src/main/AndroidManifest.xml
git commit -m "refactor(infra): split can windowing system storage modules"
```

### Task 5: Extract feature modules and slim `app` to composition root

**Files:**
- Move: `app/src/main/java/com/c207/drive/media/*` -> `feature-media/src/main/java/com/c207/drive/media/*`
- Move: `app/src/main/java/com/c207/drive/journal/*` -> `feature-journal/src/main/java/com/c207/drive/journal/*` (storage adapter stays in infra-storage if split by Plan 05; otherwise keep DB in feature-journal and depend on infra-storage port)
- Move: `app/src/main/java/com/c207/drive/shell/*` and cockpit UI/presenters -> `feature-cockpit/src/main/java/com/c207/drive/shell/*`
- Move: vehicle UI/presentation/use-case classes (non-CAN infra) -> `feature-vehicle/src/main/java/com/c207/drive/vehicle/*`
- Move: shared UI/theme/art/widgets -> `core-ui/src/main/java/com/c207/drive/ui/*`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` (only wiring/composition; no feature logic)
- Modify: `app/src/main/java/com/c207/drive/app/C207DriveApp.kt` (canonical app class from Part 1/4; do not create a duplicate). Move/package only if module split requires it, keeping one manifest application class.
- Create: `app/src/main/java/com/c207/drive/di/AppModule.kt`
- Modify: `app/src/main/AndroidManifest.xml` (add `android:name=".C207DriveApp"` only if Hilt app class is used)

**Interfaces:**
- Produces Hilt wiring (modify existing canonical app class; preserve Part 1 debug diagnostics owner):
  ```kotlin
  @HiltAndroidApp
  class C207DriveApp : Application() {
      val debugDiagnosticsOwner: com.c207.drive.system.DebugDiagnosticsOwner by lazy { com.c207.drive.system.DebugDiagnosticsOwner() }
  }

  @Module
  @InstallIn(SingletonComponent::class)
  abstract class AppBindingsModule {
      @Binds abstract fun bindVehicleStateSource(impl: VehicleStateStore): VehicleStateSource
      @Binds abstract fun bindZoneWindowHost(impl: VirtualDisplayZoneHost): ZoneWindowHost
      @Binds abstract fun bindDebugEndpoint(impl: DebugHttpServer): DebugEndpoint
  }
  ```
- Produces feature entry contracts:
  ```kotlin
  package com.c207.drive.feature.cockpit
  interface CockpitController : com.c207.drive.domain.LifecycleBound

  package com.c207.drive.feature.vehicle
  interface VehicleHudController : com.c207.drive.domain.LifecycleBound
  ```
- `MainActivity` owns only: `setContent`/view binding, collect top-level state, delegate to injected controllers, call `start/stop/release`.

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/c207/drive/app/MainActivityWiringTest.kt`:

```kotlin
@Test
fun mainActivityDelegatesLifecycleToControllers() {
    val controller = FakeLifecycleBound()
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    activity.testControllers = listOf(controller) // test hook via ActivityScenario/onActivity
    activity.onStop()
    assertEquals(listOf("stop"), controller.calls)
}
```

(If Plan 02 already created this pattern, extend it to assert no direct thread creation in MainActivity.)

- [ ] **Step 2: Run test to verify it fails**

Run: `... & $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.app.MainActivityWiringTest`
Expected: FAIL until feature modules/wiring are in place.

- [ ] **Step 3: Move feature code and wire modules**

Move code by feature. Update Gradle deps: `feature-*` depends on `core-domain`/`core-ui`; only `app` depends on `infra-*` implementations. Replace direct instantiation in `MainActivity` with injected constructors/providers. Keep package names.

Resource/manifest checklist (binding):
- Keep/merge all manifest entries for `MainActivity`, `BootHomeActivity`, `BootCompletedReceiver`, any FileProvider/VD-lab activities, and permission declarations; only package/class locations may change. `BoardJournalService` is a plain class (not an Android Service) and must NOT be added as a manifest service/component.
- Decide and document `android.nonTransitiveRClass` (default: keep AGP default; if enabled, update all R imports explicitly).
- Move or retain layouts/drawables/strings referenced by moved UI packages; do not leave broken resource IDs behind.
- Verify `VirtualDisplayLabActivity` and any activity referenced from manifest remains resolvable after move.
- For each moved Android module with tests, add the required test deps/runner config (JUnit4/Robolectric/AndroidX test as used by that module).

- [ ] **Step 4: Run tests/build**

Run: `... & $gradle --offline :core-ui:testDebugUnitTest :feature-cockpit:testDebugUnitTest :feature-vehicle:testDebugUnitTest :feature-media:testDebugUnitTest :feature-journal:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app core-ui feature-cockpit feature-vehicle feature-media feature-journal
git commit -m "refactor(features): extract feature modules and slim app wiring"
```

### Task 6: Remove legacy/dead code and satisfy quality gates

**Files:**
- Delete: any remaining legacy adapters/shims replaced by Plans 01-05 (confirm with `rg` before deleting; examples: old singleton bridges, old freeform window host, unused overlay/activity code paths, dead View XML no longer referenced)
- Modify: any file still matching forbidden patterns found by Task 1 gates
- Modify: `app/src/main/res/values/strings.xml` and affected Kotlin sources for UTF-8 text (restore readable Russian strings; no mojibake)
- Modify: `tools/quality/check-no-double-bang.ps1` to scan new module paths (`infra-windowing/src/main/java`, `feature-vehicle/src/main/java`, `feature-journal/src/main/java`, `infra-can/src/main/java`) instead of old app-only paths; keep the rule aligned with the no-raw-Thread policy (no allowlist by default)
- Modify: `app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt` for final module roots
- Test: same `ArchitectureGuardTest`

**Interfaces:**
- Produces no new runtime API. This task only removes dead code and makes gates pass.
- Guard expectations:
  ```text
  no raw Thread/HandlerThread in */src/main/java
  no !! in infra-windowing, feature-vehicle, feature-journal, infra-can
  no UTF-8 replacement/mojibake markers in strings.xml and Kotlin UI strings
  no CAN write calls added (rg "writeCan|sendCan|CanWrite" returns empty)
  ```

- [ ] **Step 1: Write/adjust failing checks for final layout**

Update `ArchitectureGuardTest` module roots to the new module directories. Run it.

Run: `... & $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.quality.ArchitectureGuardTest`
Expected: FAIL on remaining violations.

- [ ] **Step 2: Fix violations one category at a time**

For each raw Thread: move to `CoroutineScope`/`ScopedExecutor` owned by a `LifecycleBound`. For each `!!`: guard with local val/`?: return`/`Result`. For mojibake: replace with UTF-8 literal from spec/docs intent (no behavior change). Delete dead files only after `rg -n "ClassName"` shows no references.

- [ ] **Step 3: Run quality gates**

Run: `powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-raw-thread.ps1; powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-double-bang.ps1; powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-utf8.ps1; powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-modules.ps1`
Expected: PASS with zero violations.

- [ ] **Step 4: Run full tests**

Run: `... & $gradle --offline testDebugUnitTest`
Expected: PASS (all modules).

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "chore(cleanup): remove legacy paths and satisfy quality gates"
```

### Task 7: Docs, architecture map, release checklist, final smoke

**Files:**
- Modify: `docs/ARCHITECTURE.md`
- Create: `docs/RELEASE_CHECKLIST.md`
- Create: `docs/REDESIGN_FINAL_RESULTS.md`
- Modify: `C207Drive_Overview_and_Vision.md` (only if it references old single-module structure; otherwise leave untouched)

**Interfaces:**
- `docs/ARCHITECTURE.md` must document:
  - module dependency graph
  - ownership/lifecycle rule (`UI/feature -> Activity/feature scope`, debug HTTP/NDJSON -> app diagnostics owner, `BoardJournalService` -> plain class owned by app/process-level injected owner, survives Activity recreate; not an Android Service, no manifest service entry)
  - no-CAN-write and loopback-debug safety rules
- `docs/RELEASE_CHECKLIST.md` must include commands:
  ```powershell
  # unit/replay
  $env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'
  $env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'
  & 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat' --offline testDebugUnitTest
  # quality
  powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-raw-thread.ps1
  powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-double-bang.ps1
  powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-utf8.ps1
  # emulator smoke (emulator-5554 only)
  adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
  adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
  adb -s emulator-5554 logcat -d -b crash
  ```

- [ ] **Step 1: Write failing doc/gate check**

Add to `tools/quality/check-modules.ps1` a check that `docs/ARCHITECTURE.md` mentions all module names and `docs/RELEASE_CHECKLIST.md` exists.

Run: `powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-modules.ps1`
Expected: FAIL until docs are updated.

- [ ] **Step 2: Update docs**

Write architecture module graph and release checklist. Record final test count, APK path/hash, and smoke evidence in `docs/REDESIGN_FINAL_RESULTS.md`.

- [ ] **Step 3: Run full verification**

Run: `... & $gradle --offline clean testDebugUnitTest assembleDebug`
Expected: PASS.

- [ ] **Step 4: Run emulator smoke on emulator-5554 only**

Run:
```powershell
$adb='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk\platform-tools\adb.exe'
& $adb devices
& $adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
& $adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
Start-Sleep -Seconds 5
& $adb -s emulator-5554 shell pidof com.c207.drive
& $adb -s emulator-5554 logcat -d -b crash
```
Expected: `emulator-5554` device only; app pid present; no new crash.

- [ ] **Step 5: Commit**

```bash
git add docs/ARCHITECTURE.md docs/RELEASE_CHECKLIST.md docs/REDESIGN_FINAL_RESULTS.md tools/quality/check-modules.ps1
git commit -m "docs: finalize multi-module architecture and release checklist"
```

## Final Acceptance

- All modules exist and compile: `:app :core-domain :core-ui :feature-cockpit :feature-vehicle :feature-media :feature-journal :infra-can :infra-windowing :infra-system :infra-storage`.
- `& $gradle --offline testDebugUnitTest` (Windows PowerShell, provided JDK/ANDROID_HOME env set) passes.
- Quality gates pass: no raw Thread/HandlerThread in main sources, no `!!` in critical modules, UTF-8 check passes, no CAN write path.
- `versionCode=2` and `android:sharedUserId="android.uid.system"` unchanged.
- Debug endpoint remains loopback-only and default OFF.
- Emulator smoke on `emulator-5554` shows app running with no crash.
- No legacy singleton/adapter/dead-code path remains for replaced responsibilities.

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-12-24-redesign-plan-06-multimodule-final-cleanup.md`. Please review the plan. If an execution method was already supplied by the controlling session, use it after review confirmation; otherwise choose:

- **Subagent-driven** - fresh subagent per task + review gates; safest for cross-module moves.
- **Native** - execute in this session task-by-task; faster but review only at end.

Recommendation: **Subagent-driven**, because this slice touches Gradle wiring and moves code across 11 modules with dependency-direction and system-app safety constraints where a small import/wiring mistake can break build or runtime behavior.

