# C207Drive - Redesign Technical Debt Spec (post-audit 2026-12-24)

**Date:** 2026-12-24  
**Status:** Draft (agreed direction; executable details in master plan)  
**Baseline:** post-audit `main` (125 Kotlin files, 403 unit/replay tests PASS at baseline).

> Encoding note: sections 1-12 were reconstructed into clean English after an encoding-corruption incident. Sections 13-16 and `docs/superpowers/plans/2026-12-24-redesign-master-plan.md` are the authoritative decision/execution source.

## 1. Intent

The project works, but accumulated technical debt makes changes risky and expensive. This redesign makes C207Drive predictable to maintain: remove crash-risk hotspots, enforce lifecycle ownership, separate responsibilities, and make vehicle-signal semantics explicit and testable.

## 2. Goals

- Eliminate `[CRITICAL]/[HIGH]` risks: god-object Activity, unsafe reflection/`!!`, uncontrolled threads/timers, hidden singleton mutable state.
- Separate UI / orchestration / domain / infra responsibilities.
- Make CAN signal semantics explicit (priority, freshness, fallback, UI labeling).
- Preserve current HUD/product behavior (VD-only, panels, windows, media, diagnostics) and system-app compatibility (`sharedUserId=android.uid.system`, `versionCode=2`).
- Keep verification repeatable (unit + replay + smoke on `emulator-5554`, then car acceptance).

## 3. Non-goals

- No new product/UX features unrelated to the redesign.
- No new CAN decoding by guesswork.
- No OEM/system partition writes, no CAN writes, no public debug endpoint.
- No visual redesign except where text is currently incorrect/misleading (coolant/gear/LIM/fuel).

## 4. Anti-goals

- "Fix" by adding sleeps/retries that hide real races on the head unit.
- Keep hidden regressions for the sake of small diffs.
- Add abstractions without removing ownership hotspots.
- Store full VIN or other unnecessary personal data in logs/backups.

## 5. Constraints

- Android 14, APK platform-signed, `versionCode=2`.
- VD-only window host (no freeform host resurrection).
- Debug HTTP/NDJSON bind only `127.0.0.1`, OFF by default.
- Emulator smoke target only: `emulator-5554` (never `192.168.1.92:5555`).
- Real-car verification only on explicit tunnel/device; no unverified claims.

## 6. Approaches

### A. Staged slices (selected, executed as one program)
Runtime safety -> MainActivity decomposition -> vehicle domain -> storage/DI/hygiene -> Compose MVI UI -> multi-module/cleanup. Selected because it reduces risk while still reaching the ideal target.

### B. One-shot rewrite (rejected)
Too risky for a system-signed head-unit app with OEM integrations.

### C. Critical fixes only (rejected)
Would leave god-object and hidden state risks.

## 7. Current state (why redesign)

### CRITICAL
- `MainActivity.kt` is a god object (UI + VD + media + CAN + journal + debug + settings + overlays).
- `VirtualDisplayZoneHost.kt` has reflection/`!!` crash risk on OEM API differences.
- Raw `Thread`/`Handler.postDelayed` usage across MainActivity/DebugHttpServer/McuLogObserver/BoardJournalService/media/overlay/VD creates lifecycle leaks/races.

### HIGH
- `VehicleStateRepository.kt` mixes decode + merge + freshness + EMA + fallback + UI semantics.
- Mutable singleton objects (`EventCenterBridge`, `WifiAdbController`, `SettingsBackup`, etc.) hide ownership.
- Lifecycle/cleanup gaps (overlay/window/media/debug work can outlive Activity).

### MEDIUM
- Unused parameters/presets and warnings.
- Mojibake/encoding issues in UI/tests/docs.
- Ambiguous signal semantics: coolant primary/secondary, fuel %/L, LIM mode, ambiguous `0x355.b1`.

## 8. Target architecture

```
UI (Activity/Compose/Views/Overlays)
  -> Presentation (ViewModels/State reducers, pure mapping)
    -> Application (UseCases/Controllers: scene, media, debug, journal, vehicle)
      -> Domain (models, signal semantics, policies, reducers)
        -> Infra (CAN/log readers, ADB/HTTP/file/system adapters)
```

Rules:
- UI does not touch raw CAN/Thread/Socket/File details.
- Domain has no Android View/Intent dependencies.
- Infra implements domain interfaces/ports, not UI.
- Side effects only in Application/Infra through explicit interfaces.

## 9. Design by problem area

### 9.1 MainActivity decomposition
Target: Activity < ~800 LOC, lifecycle + wiring + top-level binding only.
Extract controllers: `CockpitShellController`, `ZoneWindowController`, `VehicleHudController`, `MediaAutostartCoordinator`, `DebugToolsController`, `QuickControlsController`/`SettingsController`.

### 9.2 Lifecycle & concurrency
No uncontrolled Thread/Handler callbacks. Use `LifecycleBound`/scoped executors/coroutine scopes. UI callbacks on main dispatcher. `postDelayed` replaced by owned scheduler/scope delay.

### 9.3 Null-safety / reflection / OEM adapters
No `!!` in critical runtime paths. Reflection isolated in adapters returning safe `Result`/nullable values; failures logged, not crashed.

### 9.4 Vehicle signal domain
Split `VehicleStateRepository` into decoder/reducer/freshness/priority/store. Confirmed semantics:
- Coolant primary: `0x355.b0`.
- Coolant secondary/fallback: `0x231.b1` (must not overwrite valid primary).
- Fuel: explicit 66L model (`55L => 83%`), `%/L` toggle, default `%`.
- `0x355.b1`: diagnostics/unknown candidate only (never gearbox/HUD temp).
- LIM: mode LIM/TEMPO semantics.

### 9.5 UI semantics
Diagnostics labels must be truthful; no guessed gearbox label for 0x355.b1. LIM is mode, not activation.

### 9.6 Singleton/state cleanup
Replace mutable globals with injectable/stable owners; keep process-lifecycle owners explicit.

### 9.7 Code quality / hygiene
Fix mojibake/encoding, remove dead code, enforce no-raw-thread/no-`!!`/UTF-8 quality gates.

## 10. Migration plan

- **Phase 0:** safety net (baseline tests/smoke/gates).
- **Phase 1:** runtime/lifecycle safety.
- **Phase 2:** MainActivity decomposition.
- **Phase 3:** vehicle domain split/semantics.
- **Phase 4:** storage/DI/hygiene.
- **Phase 5:** Compose MVI UI.
- **Phase 6:** multi-module split and final cleanup.

## 11. Test & acceptance gates

### Automated
- `:app:testDebugUnitTest --offline` PASS (baseline 403+; do not regress).
- Coverage includes coolant priority, fuel 66L+toggle, LIM mode semantics, VD reflection safety, scheduler cancellation.

### Smoke (emulator-5554 only)
- App starts, panels/windows/media/settings/diagnostics work, no new crash.
- Debug HTTP/NDJSON toggles work; loopback only; survives Activity recreate when enabled.

### In-car acceptance
- Follow `docs/CAR_TEST_PLAN_2026-12-24.md`.
- Confirm coolant/fuel/LIM semantics on real signals (Xentry/driver confirmation where required).

## 12. Risks and mitigations

- **Risk:** MainActivity refactor breaks VD/gesture/focus. **Mitigation:** extract one controller at a time, keep wiring tests/smoke.
- **Risk:** thread/concurrency changes alter timing. **Mitigation:** structured concurrency, explicit owners, idempotent start/stop.
- **Risk:** signal semantics become wrong but plausible. **Mitigation:** replay fixtures + Xentry correlation + no-guess rule.
- **Risk:** migration breaks data. **Mitigation:** key-complete prefs migration, real v5 DB fixture test, no destructive Room fallback.

## 13. Decisions (confirmed)

- **Approach:** B - big redesign spec (single redesign program).
- **Target stack (ideal, confirmed):** Kotlin + Jetpack Compose UI (AndroidView/SurfaceView only for VD/OEM surface hosting) + Coroutines/Flow/StateFlow + MVI + Hilt + Room/DataStore + Media3 + multi-module Gradle. No legacy remains at the end of the redesign.
- **Lifecycle ownership:** UI components follow Activity/feature lifecycle; debug HTTP/NDJSON is an app-level diagnostics owner (survives Activity recreate, explicit start/stop); BoardJournalService is a plain class (not an Android Service) owned by an app/process-level injectable owner that survives Activity recreate (MainActivity must not shut it down on onDestroy() after migration; not an Android Service unless a dedicated task adds one).
- **Baseline verification (Phase 0):** existing unit/replay tests + `docs/CAR_TEST_PLAN_2026-12-24.md` + existing smoke/checklist docs (VD smoke, emulator, journal, debug toggles).
- **`0x355.b1`:** diagnostics/unknown candidate only; never in HUD and never labeled as gearbox temperature.
- **Fuel toggle `%/L`:** persisted in `DriveSettings` as `showFuelLiters: Boolean` (default `%` / `false`), included in backup/restore.
- **Coolant:** `0x355.b0` primary, `0x231.b1` secondary/diagnostics fallback only.
- **Outside temp:** keep current source as-is.
- **LIM:** mode LIM/TEMPO semantics (not activation).

## 14. Target stack (ideal, confirmed)

Selected stack for planning/implementation:

- **Platform:** Kotlin, Android 14 system app, platform-signed, `min/target` per ROM.
- **UI:** Jetpack Compose + narrow `AndroidView/SurfaceView` interop only for VirtualDisplay/Surface hosting and OEM-specific view integration.
- **Concurrency:** Kotlin Coroutines + Flow/StateFlow, structured concurrency (no raw Thread/Handler).
- **Architecture:** Clean-ish + MVI (`UI -> Intent -> Reducer/ViewModel -> State`), pure use-cases isolated from Android.
- **DI:** Hilt (explicit graph, no mutable singleton service-locator objects).
- **Storage:** Room (journal/trips/sessions/logs) + DataStore (settings), schema-aware migration.
- **CAN/vehicle:** `CanSource -> Decoder -> SignalReducer -> VehicleStateFlow`; explicit priority, explicit freshness, replay tests.
- **System integrations:** AIDL/hidden API isolated in `infra-system`/`infra-windowing` adapters with interfaces and fakes.
- **Media:** Media3/MediaSession client + use-case controllers.
- **Window/VD:** isolated `infra-windowing` module (VirtualDisplay/TaskDisplay API), contracts + fakes.
- **Logs/diagnostics:** structured NDJSON, loopback-only debug endpoint, app-level owner.
- **Tests:** JUnit + Turbine + Robolectric/Compose UI tests + CAN replay fixtures + emulator smoke.
- **Build:** Gradle Kotlin DSL, multi-module (`app`, `core-domain`, `core-ui`, `feature-cockpit`, `feature-vehicle`, `feature-media`, `feature-journal`, `infra-can`, `infra-windowing`, `infra-system`, `infra-storage`).

## 15. Open decisions (resolved by master plan)

- `showFuelLiters` is stored in `DriveSettings` as `showFuelLiters: Boolean` (default `false`) and included in backup/restore. (Resolved in master plan.)
- Migration is staged inside the existing app and finalized as a Gradle multi-module split in Part 6. (Resolved in master plan.)

## 16. Next step

After this spec is accepted: use `writing-plans` to produce/maintain the redesign execution plan in small, testable tasks with smoke gates.
