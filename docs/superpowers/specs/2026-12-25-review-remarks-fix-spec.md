# Review Remarks Fix Spec (Still-Existing Problems Only)

**Date:** 2026-12-25  
**Source reviewed:** `D:\GT7\C207Drive\.superpowers\sdd\2026-12-24-redesign-master-plan\ALL_REVIEW_REMARKS.md` (183 remarks)  
**Verification method:** Code inspection against current working tree on branch `redesign-techdebt` (`0629caf`) in `D:\GT7\C207Drive`. No code changes made. No Gradle/Java test execution in this audit (Gradle wrapper and `gradle/java` not available on PATH in this environment), so runtime/test status is based on source inspection plus existing report evidence where noted.

## Scope / Goal

Produce an actionable fix spec containing only remarks that are still present/relevant now. Each item below includes evidence, why it matters, required fix, and an acceptance check.

## Constraints (must preserve)

- `versionCode = 2` (do not bump for debug iterations unless explicitly requested)
- `sharedUserId=android.uid.system` preserved
- No CAN writes; read-only / diagnostic behavior only
- No fake vehicle data; no invented values
- No full VIN exposure
- Debug endpoints bind loopback only (`127.0.0.1`) and debug is OFF by default
- Emulator target for smoke is `emulator-5554` only
- No OEM/system partition writes
- DB filename must remain `board_journal.db` (no destructive migration / no on-device data loss)

## Verification Summary

| Status | Count | Notes |
|---|---:|---|
| Total remarks reviewed | 183 | All remarks in `ALL_REVIEW_REMARKS.md` considered |
| Still existing / still relevant | 8 | Actionable code/process items with current evidence (includes 1 runtime-unverified risk and 1 operational constraint) |
| Already fixed / no longer applicable / historical-process | 175 | Includes fixed guardrail items, stale DB-name mismatch remark, MainActivity Compose cutover/size reduction, scene/quick-controls/journal wiring commits after plan, non-reproducible-by-name test-failure report, and plan/process notes |

> Classification note: items were marked still-existing only when current source evidence showed the problem remains, or when runtime confirmation is required but cannot be performed in this audit. Historical plan inconsistencies that do not affect current code behavior were classified as historical.

## Still-Existing Problems (grouped)

### A. Runtime / UI-thread safety

#### S1 - MainActivity blocks UI thread with `runBlocking` for settings load/save
- **Severity/Area:** High / app lifecycle & settings wiring
- **Evidence:**
  - `app/src/main/java/com/c207/drive/MainActivity.kt:107` loads settings with `settings = runBlocking { settingsRepository.load() }` in `onCreate`.
  - `app/src/main/java/com/c207/drive/MainActivity.kt:132` saves settings with `runBlocking { settingsRepository.save(updated) }` inside debug-tools `setSettings` callback.
  - Other settings mutations use async IO (`MainActivity.kt:185,205` use `lifecycleScope.launch(Dispatchers.IO) { settingsRepository.save(updated) }`), creating mixed sync/async persistence patterns.
  - `SettingsRepository` methods are suspend (`app/src/main/java/com/c207/drive/settings/SettingsRepository.kt:25-87`).
- **Why it matters:** `runBlocking` on the main thread can cause jank/ANR during DataStore IO. The mixed mutation pattern (`local settings` field + async saves + blocking saves) also risks stale overwrites and makes lifecycle behavior harder to reason about.
- **Required fix:** Move initial settings load off the blocking main-thread path (e.g., async load with safe initial state / splash/loading gate that does not block UI thread) and make debug/settings save callbacks non-blocking. Consolidate settings mutation through one path (repository update/save API) so MainActivity does not maintain a divergent local copy.
- **Acceptance check:**
  - `rg -n "runBlocking" app/src/main/java/com/c207/drive/MainActivity.kt` returns no UI-thread blocking calls (or only a justified non-UI test-only usage outside production main path).
  - Settings load/save behavior remains correct (fuel toggle, scene switch, debug settings changes persist after relaunch).
  - No new ANR/jank regression observed during app startup on `emulator-5554`.

### B. VD / scene wiring correctness

#### S2 - `VdHostController` creates unused `ZoneWindowController`; scene apply bypasses controller pipeline
- **Severity/Area:** Medium / VD windowing wiring
- **Evidence:**
  - `app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt:18` declares `zoneWindowController`.
  - `app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt:38-45` constructs `ZoneWindowController(...)`.
  - `app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt:95` nulls it on release.
  - No other references to `zoneWindowController` exist in that file (`rg -n "zoneWindowController" app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt` shows only those lines).
  - `applyProfile(...)` applies zones directly via `hst.applyZones(expected)` (`VdHostController.kt:76`) and does not use `ZoneWindowController.applyWindows()/applySceneWindows()` or its verify/restore helpers.
- **Why it matters:** Dead/incomplete wiring obscures the real scene-apply path and drops the ZoneWindowController's intended orchestration/verification responsibilities. This increases regression risk for VD scene restore/switch behavior and leaves maintenance debt.
- **Required fix:** Either wire `VdHostController` through `ZoneWindowController` as the single VD apply/verify path, or remove the unused controller field/construction and explicitly document the chosen simpler path. If ZoneWindowController remains, ensure apply/restore/verify behavior is actually used and lifecycle-cancelled.
- **Acceptance check:**
  - No unused `ZoneWindowController` instance remains.
  - Scene switch/restore path has one clear owner; unit tests cover apply/restore decision path where feasible.
  - On `emulator-5554`, switching scenes and restoring current scene after lifecycle transitions shows expected zone layout (manual smoke evidence recorded).

### C. Debug/server lifecycle

#### S3 - DebugHttpServer in-flight client handling is blocking and only timeout-bounded on stop
- **Severity/Area:** Low-Medium / debug infrastructure
- **Evidence:**
  - `infra-system/src/main/java/com/c207/drive/system/DebugHttpServer.kt:46` sets server socket timeout to 1000ms for accept loop polling.
  - `infra-system/src/main/java/com/c207/drive/system/DebugHttpServer.kt:90-113` accepts clients and handles them in coroutine jobs using blocking socket IO.
  - `infra-system/src/main/java/com/c207/drive/system/DebugHttpServer.kt:116-145` client read path uses blocking `readLine()` with `soTimeout = 2000`.
  - `infra-system/src/main/java/com/c207/drive/system/DebugHttpServer.kt:70-84` `stop()` closes server socket and cancels scope, but blocking reads are not cooperatively cancellable.
- **Why it matters:** Stop/shutdown responsiveness depends on socket timeouts; in-flight handlers may linger up to timeout. Risk is bounded and debug-only, but it is still a lifecycle correctness smell.
- **Required fix:** Make client handling explicitly cancellation-aware/bounded (e.g., enforce total read deadline, close active client sockets on stop, or move to interruptible/non-blocking channel) while preserving loopback-only bind and existing endpoint behavior.
- **Acceptance check:**
  - `stop()` closes listening and active client sockets; no handler outlives stop beyond a short bounded interval.
  - Existing DebugHttpServer tests pass; add/adjust test for stop during active client connection.
  - Debug endpoint remains bound to `127.0.0.1` and disabled by default.

### D. Quality gates / regression protection

#### S4 - UTF-8/encoding guard scope misses non-app modules
- **Severity/Area:** Medium / build quality guardrails
- **Evidence:**
  - `app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt:47-74` (`uiStringsAreUtf8Clean`) checks only `src/main/res/values/strings.xml` and Kotlin files under `src/main/java`.
  - `tools/quality/check-utf8.ps1:2-6` scans only `app/src/main/res/values/strings.xml` and `app/src/main/java` `.kt` files.
  - Repository contains additional main-source modules (`feature-*`, `infra-*`, `core-*`) not covered by this UTF-8 guard.
- **Why it matters:** BOM/invalid UTF-8/FFFD regressions in non-app modules will not be caught by the existing guard, despite prior incidents in this codebase.
- **Required fix:** Expand UTF-8 guard scope to all production Kotlin/XML source roots (at least all module `src/main/java/**/*.kt` and relevant resource XML files) with the same BOM/invalid UTF-8/FFFD rules. Keep the check fast and deterministic.
- **Acceptance check:**
  - `ArchitectureGuardTest` and `tools/quality/check-utf8.ps1` cover the same module scope.
  - Introducing a BOM/FFFD in a feature/infra module source fails the guard.
  - Guard passes on current clean tree.

#### S5 - Duplicate `!!` architecture guard tests
- **Severity/Area:** Low / test maintenance
- **Evidence:**
  - `app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt:29-45` enforces no `!!` in `infra-windowing`, `feature-vehicle`, `feature-journal`, `infra-can` (as resolved from `app/`).
  - `app/src/test/java/com/c207/drive/architecture/RuntimeSafetyGuardrailTest.kt` also enforces no `!!` for critical packages (same intent; historical source of this rule).
- **Why it matters:** Duplicate guards can drift in scope/messages and create confusing failures/maintenance overhead.
- **Required fix:** Keep one canonical guard (or make one delegate to shared implementation) and align package/module scope explicitly.
- **Acceptance check:**
  - Single authoritative `!!` guard remains with documented scope.
  - Test suite contains no duplicate conflicting rule implementations.

### E. Architecture / extraction debt

#### S6 - Multi-module extraction remains partial; app still owns core journal/vehicle runtime pieces
- **Severity/Area:** Medium / architecture maintainability
- **Evidence (representative):**
  - Journal runtime still in app: `app/src/main/java/com/c207/drive/journal/BoardJournalService.kt`, `JournalRepository.kt`, `BoardJournalOverlay.kt`, `BoardJournalChartView.kt`, `BoardJournalOwner.kt`, `app/src/main/java/com/c207/drive/journal/db/BoardJournalDatabase.kt`.
  - Feature/infra modules exist (`feature-journal`, `feature-vehicle`, `infra-storage`, `infra-can`, etc.), but app still contains major implementations/controllers (`app/src/main/java/com/c207/drive/ui/controllers/*`, `app/src/main/java/com/c207/drive/MainActivity.kt` as composition root plus direct wiring).
  - Prior tasks (44/45) explicitly recorded partial moves due to cycles/offline constraints; current tree still reflects that state.
- **Why it matters:** Partial extraction leaves boundary ambiguity, split ownership, and higher regression risk when changing journal/vehicle/storage flows. It also makes future module-level enforcement harder.
- **Required fix:** Define a target ownership map (which module owns journal DB/service/repo, vehicle store/repo, UI controllers) and move remaining non-composition-root classes in small slices with compile/test gates per slice. Avoid package splits where possible; where unavoidable, document and schedule consolidation.
- **Acceptance check:**
  - For each moved slice: module compiles, existing tests pass, no new cycle introduced.
  - `app` contains composition root/wiring only for the migrated area.
  - A short architecture ownership note documents remaining intentional exceptions.

### F. Verification / operational constraints

#### S7 - Emulator debug install constraint remains (shared UID) and must be handled operationally
- **Severity/Area:** Low / release-smoke operations (constraint)
- **Evidence:**
  - `app/src/main/AndroidManifest.xml:3` declares `android:sharedUserId="android.uid.system"`.
  - Prior smoke reports recorded debug-signed APK install failure on stock `emulator-5554` due shared UID signature mismatch (Tasks 32/47 in source remarks).
- **Why it matters:** This is not a code defect to "fix" by removing shared UID (constraint forbids that), but it can block smoke verification and cause false-negative deployment attempts.
- **Required fix:** Keep shared UID. Document and script the emulator smoke path to use a platform-signed APK for `emulator-5554` when validating runtime behavior; keep debug APK for build/test artifacts as appropriate.
- **Acceptance check:**
  - Release/smoke checklist explicitly states shared-UID install limitation and platform-signed APK requirement for stock emulator.
  - Smoke evidence includes package/version/pid and notes which APK signing path was used.

#### S8 - Historical BoardJournalDbRobolectricTest busy/locked failures are not re-verified in this audit
- **Severity/Area:** Medium (unknown runtime) / journal DB tests
- **Evidence:**
  - Task 32 reported 3 failing tests in `com.c207.drive.journal.BoardJournalDbRobolectricTest` (SQLite busy/locked) during full suite run.
  - Current test file exists: `app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt` (5 tests: `fresh database round-trips a trip`, `v5 database opens via repository and stores boot delay flag`, `v4 backup without boot delay restores with false default`, `seed updates only exact default service items and ignores decoy substring`, `seed skips an earlier decoy substring item when the exact item comes later`).
  - The specific failing test names from Task 32 are not present in the current file, indicating test/content drift since that report.
  - This audit could not execute Gradle tests (no `gradlew`/`gradle`/`java` on PATH).
- **Why it matters:** The original report was a critical blocker. Current code/tests changed, so status is uncertain; without a fresh run there is no proof the DB lock issue is gone.
- **Required fix:** Run the journal DB Robolectric tests and full `:app:testDebugUnitTest` on a provisioned machine/environment with the project's required Android/Gradle deps. If failures reproduce, fix Room/bootstrap/connection lifecycle under Robolectric and keep migration/non-destructive constraints intact.
- **Acceptance check:**
  - `:app:testDebugUnitTest --tests com.c207.drive.journal.BoardJournalDbRobolectricTest` passes.
  - Full `:app:testDebugUnitTest` passes (or remaining failures are documented with unrelated evidence).
  - No destructive Room migration fallback introduced; DB filename remains `board_journal.db`.

## Out of Scope / Already-Fixed or Not Actionable Now (brief)

- **Fixed/no longer observed in current source:** no `!!` in `windowing/vehicle/journal` main sources; no raw `Thread/HandlerThread` usages detected by the same guard pattern in scanned main sources; no BOM/FFFD detected in scanned main Kotlin sources or `strings.xml`.
- **Fixed/stale remark:** DB filename is currently `board_journal.db` (`app/src/main/java/com/c207/drive/journal/db/BoardJournalDatabase.kt:52,56`); `c207_journal_*` is export filename only (`feature-journal/src/main/java/com/c207/drive/journal/JournalExporter.kt:27`).
- **Addressed by post-plan commits/current wiring:** MainActivity is now slim (212 lines) and Compose-hosted; scene switch intent handling, VD scene restore pipeline, quick-controls state refresh on start, and journal snapshot runtime holder wiring are present (`MainActivity.kt`, `VdHostController.kt`, `QuickControlsStateHolder.kt`, `JournalStateHolder.kt`, `PlatformActionsController.kt`).
- **Historical/process-only remarks not requiring code changes now:** progress ledger drift, plan text inconsistencies already resolved in code, intentional RED/TDD sequencing notes, transient env cache notes, and one-time process mistakes that left no current code defect.
- **Not a fix (constraint):** keep `sharedUserId`, loopback-only debug, debug OFF default, no CAN writes, no fake data, no full VIN.

## Recommended Fix Order

1. Re-run/confirm S8 (journal DB tests) on a provisioned build environment to rule out the old blocker.
2. Fix S1 (main-thread `runBlocking`) and S2 (VD scene apply/unused controller) - highest user-visible/runtime impact.
3. Tighten S4/S5 quality guards.
4. Address S3 lifecycle cleanup.
5. Plan S6 extraction slices; keep S7 documented in smoke/release instructions.
