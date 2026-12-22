# Foundation Burn-Down Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close every v5.23 code-review finding that can be verified without the head unit, pay down the test/build/structure debt, and ship a signed v5.24 foundation build checked on the emulator.

**Architecture:** Pure-Kotlin decision logic moves out of `MainActivity` into small classes (CAN coalescer, blinker animator, media-wake planner, engine phases / boot detector, consumption baseline, climate composer, status chips); existing Android classes keep only glue. SQLite changes are covered with Robolectric; platform signing is scripted; dead code and root-package clutter are removed at the end, then a signed build and emulator smoke.

**Tech Stack:** Kotlin 1.9.22, AGP 8.2.2, Gradle 8.5, JDK 17, Android SDK 34, JUnit 4.13.2, Robolectric 4.12.2 (conditional spike), `apksigner`/`zipalign`.

**Spec:** `docs/superpowers/specs/2026-12-22-foundation-burndown-design.md`

## Toolchain (this machine)

- `gradle` below means `C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat` with `JAVA_HOME=...\scratch\tools\jdk`, `ANDROID_HOME=...\scratch\tools\android-sdk`, workdir `D:\GT7\C207Drive`.
- Platform keys (never commit): `...\scratch\tools\aosp_key\platform.pk8` + `platform.x509.pem`. `apksigner.bat`/`zipalign.exe` live in `...\scratch\tools\bt` (and in `android-sdk\build-tools`).
- Baseline before Task 1: `gradle --offline testDebugUnitTest` → 37 suites / 173 tests / 0 failures (docs/PROJECT_LOG_MERGED_20261222.md).

## Global Constraints

- Branch `v3-living-cockpit`, repo `D:\GT7\C207Drive`; one commit per task (Task 14 has separate commits for logs/docs/build).
- TDD: write the failing test, run it and see it fail, implement, run green, commit.
- Existing tests stay green except where the spec changes a contract (`ClimateAirflow` field names, removed dead-code tests, `OwnerHistorySeed` exact service names).
- New pure classes must not import `android.*`. Android adapters (`MainActivity`, `McuLogObserver`, `MediaSessionController`, `TelemetryController`, `VehicleTripCache`) stay thin.
- CAN held-values axiom: no TTL on held CAN state. Freshness clocks only: `TURN_SIGNAL_SOURCE_FRESH_MS = 3000L`, `FUEL_FRESH_MS = 30_000L`.
- Privacy: the full VIN never appears in state, logs, diagnostics, source or tests; tests use synthetic VINs (mask `WDD…237426` only).
- No system partitions / SystemUI / boot / super / vbmeta changes; app code and docs only.
- `versionCode = 2` forever; `versionName` becomes `"5.24"` only in Task 14. `minSdk/targetSdk/compileSdk = 34`.
- `gradle --offline` must pass from Task 1 onward once new dependencies are cached.
- Files are UTF-8; verify Cyrillic resources with `Select-String -Encoding utf8` or tests (PowerShell console may mangle output).

## Review Focus

1. **Steady CAN frames (identical payloads)** — `0x045`/`0x10c` decode byte-identically for seconds; a steady blinker must keep blinking and a steady fuel frame must keep the estimated range alive. Pinned by Task 2 (`identical repeated value is observed…`), Task 3 (`SourceFreshnessTest`, repo + animator `fresh frames resume…`), Task 7 (`TelemetryControllerFreshnessTest`, `SourceFreshnessTest`).
2. **Ownership/ACC churn** — a rejected delivery or >3 s CAN dropout must not swallow a blinker edge nor leave blinkers blinking after source loss; after ownership returns, the first same-value frame must deliver. Pinned by Task 2 (`rejected urgent delivery…`, `rejected batch…`), Task 3 (`stale source…`, `fresh frames resume…`).
3. **ECO Start/Stop restart** — engine stops at a light in D with ignition ON and restarts without CRANK; trip and smart journey stay one, with no fuel/engine-hour/driving-time accrual while stopped. Pinned by Task 5.
4. **Range honesty across process restart** — a calc-estimated range cached before restart must come back marked as estimate (`~`), never as an exact OEM number. Pinned by Task 7 (`VehicleTripCacheTest`).
5. **VIN fragments out-of-order and stale** — a valid group arriving 2→0→1 within one burst must assemble; a partial group older than 500 ms must not mix with the next one; no full VIN leaks. Pinned by Task 11.

---

### Task 1: Robolectric test infrastructure spike (conditional)

**Files:**
- Modify: `app/build.gradle.kts`
- Create: `app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt`

**Interfaces:**
- Consumes: `BoardJournalDb(context)`, `TripRecord`. Robolectric 4.12.2 with `RuntimeEnvironment.getApplication()`.
- Produces: either a working Robolectric test setup (used by Tasks 6, 7, 11) or a documented "unavailable" outcome for `docs/ARCHITECTURE.md`.

- [ ] **Step 1: Add dependency and test options**

In `app/build.gradle.kts` add inside `android { ... }`:
```kotlin
testOptions { unitTests { isIncludeAndroidResources = true } }
```
and under `dependencies`:
```kotlin
testImplementation("org.robolectric:robolectric:4.12.2")
```

- [ ] **Step 2: Write the smoke test**

```kotlin
package com.c207.drive.journal

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardJournalDbRobolectricTest {
    @Test fun `fresh database round-trips a trip`() {
        val context = RuntimeEnvironment.getApplication()
        val db = BoardJournalDb(context)
        val id = db.upsertTrip(TripRecord(startedAtMs = 1_000L, endedAtMs = 2_000L, distanceKm = 12f))
        assertTrue(id > 0L)
        assertEquals(12f, db.queryTrip(id)!!.distanceKm, 0.001f)
        db.close()
        context.deleteDatabase("c207_journal.db")
    }
}
```

- [ ] **Step 3: Run online once, then offline**

Run: `gradle testDebugUnitTest --tests "com.c207.drive.journal.BoardJournalDbRobolectricTest"` (first run downloads Robolectric + android-all).
Expected: `BUILD SUCCESSFUL`.
Then run: `gradle --offline testDebugUnitTest --tests "com.c207.drive.journal.BoardJournalDbRobolectricTest"`.
Expected: `BUILD SUCCESSFUL` offline too.

- [ ] **Step 4: Conditional fallback**

If dependency resolution or test runtime fails after one retry: revert `app/build.gradle.kts` edits, delete the test file, run `gradle --offline testDebugUnitTest` (green), and record the exact error for Task 14 `ARCHITECTURE.md`. Do not commit a broken build. Later tasks marked "(Robolectric, conditional)" are skipped in that case; Task 14 manual emulator smoke covers DB upgrade instead.

- [ ] **Step 5: Commit (only if green)**

```bash
git add app/build.gradle.kts app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt
git commit -m "test: add Robolectric for SQLite-backed journal tests"
```

---

### Task 2: CAN frame coalescer with ack-based delivery (P1 #5)

**Files:**
- Create: `app/src/main/java/com/c207/drive/vehicle/CanFrameCoalescer.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/McuLogObserver.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/CanFrameCoalescerTest.kt`

**Interfaces:**
- Consumes: `RawCanC207Decoder.Reading` (`DriverControls`, `VinFragment`, etc.).
- Produces:
```kotlin
internal class CanFrameCoalescer(
    private val deliver: (Map<Int, RawCanC207Decoder.Reading>) -> Boolean,
    private val observe: (Map<Int, RawCanC207Decoder.Reading>, Long?) -> Unit,
    private val schedule: (delayMs: Long, task: () -> Unit) -> Unit,
    private val windowMs: Long = 100L
) {
    fun enqueue(id: Int, reading: RawCanC207Decoder.Reading, timestampMs: Long? = null)
    fun reset()
}
```
`McuLogObserver(onFrame, onRawCanBatch, onRawCanObservation, onHighRateWheelSpeeds)` constructor signature is unchanged.

- [ ] **Step 1: Write failing tests**

`CanFrameCoalescerTest.kt` — use a fake scheduler (`val tasks = mutableListOf<() -> Unit>(); schedule = { _, task -> tasks += task }`) and builders `engine(rpm)`, `controls(left = false, right = false)`, `fuel(liters = 33)`. Tests:

```kotlin
@Test fun `coalesces normal frames within the 100 ms window and delivers only changed values`()
// enqueue 0x105 rpm 800 then 900 → no deliver call yet, one task at delay 100;
// run task → deliver once with rpm 900; observe once with same map.

@Test fun `identical repeated value is observed on flush but not re-delivered`()
// enqueue fuel(33), flush (deliver=true); enqueue fuel(33) again, flush →
// observe fired twice, deliver fired once.

@Test fun `urgent blinker edge delivers immediately and still reaches observations on flush`()
// enqueue 0x045 controls(left=true): deliver called synchronously before flush;
// after flush observe saw DriverControls(left=true), deliver not called a second time.

@Test fun `rejected urgent delivery is retried by the next identical frame`()
// deliver returns false first → enqueue controls(left=true) rejected;
// enqueue same controls(left=true) with deliver=true → deliver called again and accepted.

@Test fun `rejected batch is not marked delivered and retries on next flush`()
// deliver=false for first flush; enqueue same engine(800) again, flush with deliver=true → delivered.

@Test fun `blinker off-on-off sequence delivers every edge`()
// three frames left=false/true/false, each urgent when changed; all three delivered in order.

@Test fun `vin fragments with the same id bypass per-id coalescing`()
// enqueue 0x204 VinFragment(0,"WDB1234"), VinFragment(1,"5678901") back-to-back →
// deliver called twice immediately, both readings preserved (not overwritten by id).

@Test fun `reset drops pending state and ignores stale scheduled flush`()
// enqueue engine(800); reset(); run the stale task → no deliver, no observe.

@Test fun `wheel timestamp is observed with the batch`()
// enqueue 0x203 WheelSpeeds(...), timestampMs = 4242, flush → observe(..., 4242L).
```

- [ ] **Step 2: Run and see it fail**

Run: `gradle --offline testDebugUnitTest --tests "com.c207.drive.vehicle.CanFrameCoalescerTest"`.
Expected: FAIL — `Unresolved reference: CanFrameCoalescer`.

- [ ] **Step 3: Implement `CanFrameCoalescer` and rewire `McuLogObserver`**

Algorithm:
- State: `pending = LinkedHashMap<Int, Reading>()`, `delivered = HashMap<Int, Reading>()`, `wheelTimestampMs: Long?`, `scheduled = false`, `generation = 0L`.
- `enqueue`: `pending[id] = reading`; if `id == 0x203 && timestampMs != null` set `wheelTimestampMs`; if `!scheduled` then `scheduled = true` and call `schedule(windowMs) { val gen = generation; if (gen == generation) flush(gen) }`; then if urgent (`reading is VinFragment` or `id == 0x045 && reading is DriverControls` and `delivered[0x045]` is not a `DriverControls` with the same `leftBlinker`/`rightBlinker`) call `if (deliver(mapOf(id to reading))) delivered[id] = reading` immediately.
- `flush(gen)`: if gen stale return; `scheduled = false`; `val observed = pending.toMap(); pending.clear(); val ts = wheelTimestampMs; wheelTimestampMs = null`; if observed non-empty `observe(observed, ts)`; `val changed = observed.filter { (id, r) -> delivered[id] != r }`; if changed non-empty and `deliver(changed)` then `delivered.putAll(changed)`.
- `reset()`: `generation++`; `pending.clear()`; `delivered.clear()`; `wheelTimestampMs = null`; `scheduled = false`.

`McuLogObserver` changes:
- `Session` gets `val coalescer = CanFrameCoalescer(deliver = { batch -> current.active && onRawCanBatch(batch) }, observe = { obs, ts -> if (current.active) onRawCanObservation(obs, ts) }, schedule = { delay, task -> main.postDelayed({ if (current.active) task() }, delay) })`; delete `pending`, `delivered`, `wheelTimestampMs`, `flushScheduled` and the old `enqueue` method.
- In the logcat loop replace `enqueue(current, id, reading, timestamp)` with `main.post { if (current.active) current.coalescer.enqueue(id, reading, timestamp) }`. Keep high-rate `0x203` branch, `isSupportedCanId`, `isIndependentReading`, `parseReceived` as they are.
- In `stop()` call `session?.coalescer?.reset()` before nulling session.

- [ ] **Step 4: Run the new test and the full unit suite**

Run: `gradle --offline testDebugUnitTest`.
Expected: BUILD SUCCESSFUL; `McuLogObserverTest` still green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/CanFrameCoalescer.kt app/src/main/java/com/c207/drive/vehicle/McuLogObserver.kt app/src/test/java/com/c207/drive/vehicle/CanFrameCoalescerTest.kt
git commit -m "fix: acknowledge coalesced CAN batches before marking them delivered"
```

---

### Task 3: BlinkerAnimator + observation-stream freshness (P1 #6)

**Files:**
- Create: `app/src/main/java/com/c207/drive/vehicle/SourceFreshness.kt`
- Create: `app/src/main/java/com/c207/drive/ui/BlinkerAnimator.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt`
- Modify: `app/src/main/java/com/c207/drive/TelemetryController.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/SourceFreshnessTest.kt`
- Test: `app/src/test/java/com/c207/drive/ui/BlinkerAnimatorTest.kt`
- Test: extend `app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt`

**Interfaces:**
- Consumes: `VehicleStateRepository.resetVehicleReadings()`, `TelemetryController.onRawCanObserved`, `McuLogObserver`'s `onRawCanObservation(frames, wheelTimestamp)` (Task 2 delivers all pending frames every 100 ms).
- Produces:
```kotlin
// vehicle/SourceFreshness.kt
internal class SourceFreshness(val ttlMs: Long) {
    var lastObservedAtMs: Long = Long.MIN_VALUE
        private set
    fun mark(nowMs: Long)
    fun isFresh(nowMs: Long): Boolean          // lastObservedAtMs != MIN && nowMs - last in 0..ttlMs
    fun reset()
}

// ui/BlinkerAnimator.kt
internal data class BlinkFrame(val visualLeft: Boolean, val visualRight: Boolean, val nextToggleInMs: Long?)
internal class BlinkerAnimator {
    fun update(left: Boolean, right: Boolean, sourceFresh: Boolean, eligible: Boolean, nowMs: Long, halfPeriodMs: Long): BlinkFrame
    fun stop(): BlinkFrame
}

// VehicleStateRepository additions
const val TURN_SIGNAL_SOURCE_FRESH_MS = 3000L
fun noteDriverControlsObserved(nowMs: Long)
fun isTurnSignalSourceFresh(nowMs: Long): Boolean
// VehicleStateRepository.resetVehicleReadings() resets the freshness clock

// TelemetryController additions
fun onRawCanObserved(frames: Map<Int, RawCanC207Decoder.Reading>, nowMs: Long)
fun isTurnSignalSourceFresh(nowMs: Long): Boolean
```

- [ ] **Step 1: Write failing tests**

`SourceFreshnessTest.kt`:
```kotlin
@Test fun `mark then fresh within inclusive ttl and stale after`() {
    val f = SourceFreshness(3000L)
    assertTrue(!f.isFresh(1000L))
    f.mark(1000L)
    assertTrue(f.isFresh(1000L)); assertTrue(f.isFresh(4000L)); assertTrue(!f.isFresh(4001L)); assertTrue(!f.isFresh(999L))
    f.reset(); assertTrue(!f.isFresh(1000L))
}
```

`BlinkerAnimatorTest.kt` (fresh = true, eligible = true, half = 500):
```kotlin
@Test fun `first half period is lit immediately and schedules toggle`()
// update(left=true, right=false, fresh=true, eligible=true, now=1000, half=500)
// → visualLeft=true, visualRight=false, nextToggleInMs=500

@Test fun `toggles every half period by time`()
// now=1500 → visualLeft=false; nextToggleInMs=500; now=2000 → true

@Test fun `side change restarts the lit phase`()
// right blinking since 1000; at now=1300 switch left=false,right=false → off;
// then left=true at 1300 → visualLeft=true, nextToggleInMs=500

@Test fun `stale source turns lights off and stops scheduling`()
// blinking at 1000; update(..., sourceFresh=false, now=1100) → false/false, nextToggleInMs=null

@Test fun `ineligible surface stops lights`() // eligible=false → off, no schedule

@Test fun `hazard blinks both sides together`() // left=true,right=true → both true at 1000, both false at 1500

@Test fun `fresh frames resume blinking from lit phase`()
// sourceFresh=false at 1100 → off/null; sourceFresh=true at 1200 → lit again, nextToggleInMs=500

@Test fun `stop clears visuals`() // update(... on) then stop() → false/false/null

@Test fun `half period clamps to one millisecond`() // halfPeriodMs=0 → nextToggleInMs=1
```

`VehicleStateRepositoryTest.kt` additions:
```kotlin
@Test fun `driver controls observations drive turn signal freshness and reset on acc`() {
    val repo = VehicleStateRepository { 5_000L }
    assertFalse(repo.isTurnSignalSourceFresh(5_000L))
    repo.noteDriverControlsObserved(4_000L)
    assertTrue(repo.isTurnSignalSourceFresh(5_000L))
    assertFalse(repo.isTurnSignalSourceFresh(7_001L))
    repo.resetVehicleReadings()
    assertFalse(repo.isTurnSignalSourceFresh(4_000L))
}
```

- [ ] **Step 2: Run tests → FAIL** (`Unresolved reference: SourceFreshness / BlinkerAnimator`).

- [ ] **Step 3: Implement**

- `SourceFreshness` as specified.
- `BlinkerAnimator`: state `activeSides: Int` (bit 0 left, bit 1 right) and `startedAtMs`; `want = if (sourceFresh && eligible) (left?1:0) or (right?2:0) else 0`; if `want == 0` → clear, return off/off/null; if `want != activeSides` → `startedAtMs = nowMs; activeSides = want`; `half = halfPeriodMs.coerceAtLeast(1L)`; `elapsed = (nowMs - startedAtMs).coerceAtLeast(0L)`; `lit = (elapsed / half) % 2L == 0L`; `next = half - elapsed % half`; visuals = lit && bit set. `stop()` resets state and returns off/off/null.
- `VehicleStateRepository`: `private val turnSignalFreshness = SourceFreshness(TURN_SIGNAL_SOURCE_FRESH_MS)`; the two new methods; reset it in `resetVehicleReadings()`.
- `TelemetryController.onRawCanObserved(frames, nowMs)`: if `suspended` return; if any value is `Reading.DriverControls` call `vehicleRepo.noteDriverControlsObserved(nowMs)`; `isTurnSignalSourceFresh(nowMs) = vehicleRepo.isTurnSignalSourceFresh(nowMs)`.
- `MainActivity`:
  - In `mcuLogObserver`'s `onRawCanObservation` lambda, right after `boardJournalService.setCanStreamOwned(owned)` (line ~139): `if (owned) telemetryController.onRawCanObserved(frames, android.os.SystemClock.elapsedRealtime())` (guard `::telemetryController.isInitialized`).
  - Replace fields `blinkerActive`, `blinkerPhaseOn`, `blinkerTick` (lines ~392–406) with:
    ```kotlin
    private val blinkerAnimator = BlinkerAnimator()
    private val blinkerTickRunnable = Runnable { renderBlinker() }
    ```
  - Add helpers:
    ```kotlin
    private fun renderBlinker(nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        if (isDestroyed || !::vehicleArtworkRenderer.isInitialized) return
        val st = lastRenderedStatus
        val eligible = cockpitResumed && !cockpitStore.state.windowChangesSuspended && !cockpitStore.state.accSleeping
        val fresh = ::telemetryController.isInitialized && ::cockpitStore.isInitialized &&
            telemetryController.isTurnSignalSourceFresh(nowMs)
        val frame = blinkerAnimator.update(st.leftTurn == true, st.rightTurn == true, fresh, eligible, nowMs, settings.blinkerHalfPeriodMs.toLong())
        snapBackHandler.removeCallbacks(blinkerTickRunnable)
        frame.nextToggleInMs?.let { snapBackHandler.postDelayed(blinkerTickRunnable, it) }
        vehicleArtworkRenderer.update(st.copy(leftTurn = frame.visualLeft, rightTurn = frame.visualRight),
            settings.showSteeringArtwork, settings.steeringThresholdDeg)
    }

    private fun stopBlinker() {
        snapBackHandler.removeCallbacks(blinkerTickRunnable)
        val frame = blinkerAnimator.stop()
        if (!isDestroyed && ::vehicleArtworkRenderer.isInitialized) {
            val st = lastRenderedStatus
            vehicleArtworkRenderer.update(st.copy(leftTurn = frame.visualLeft, rightTurn = frame.visualRight),
                settings.showSteeringArtwork, settings.steeringThresholdDeg)
        }
    }
    ```
  - In `renderVehicleState`: replace the block from `val wantsBlink = ...` through the `vehicleArtworkRenderer.update(visualStatus, ...)` call (lines ~4600–4614) with `lastRenderedStatus = status; renderBlinker(android.os.SystemClock.elapsedRealtime()); carTelemetryOverlay.update(status)`. Keep the existing `lastRenderedStatus = status` single assignment.
  - In `applyThemeAndLabels`: replace `if (::vehicleArtworkRenderer.isInitialized) vehicleArtworkRenderer.update(VehicleStatus.from(latestVehicleState), ...)` (~line 4082) with `renderBlinker()`.
  - Lifecycle hooks: `onPause()` add `stopBlinker()`; `onResume()` add `renderBlinker()` after `applyThemeAndLabels()`; `onStop()` add `stopBlinker()`; in `applySystemPriority`: when `state.windowChangesSuspended` and `!wasSuspended` call `stopBlinker()` inside that `if (!wasSuspended)` block; at the end of `applySystemPriority` add `if (wasSuspended && !state.windowChangesSuspended) renderBlinker()`.
  - Leave `btnBlinkerSpeed` / `settings.blinkerHalfPeriodMs` untouched.

- [ ] **Step 4: Run tests and build**

Run: `gradle --offline testDebugUnitTest --tests "com.c207.drive.vehicle.*" --tests "com.c207.drive.ui.BlinkerAnimatorTest"` then `gradle --offline testDebugUnitTest`.
Expected: BUILD SUCCESSFUL, all tests pass.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/SourceFreshness.kt app/src/main/java/com/c207/drive/ui/BlinkerAnimator.kt app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt app/src/main/java/com/c207/drive/TelemetryController.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/vehicle/SourceFreshnessTest.kt app/src/test/java/com/c207/drive/ui/BlinkerAnimatorTest.kt app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt
git commit -m "fix: blink turn signals only from fresh CAN observations with a testable animator"
```

---

### Task 4: Single confirmed background-music wake path (P1 #7)

**Files:**
- Create: `app/src/main/java/com/c207/drive/media/MediaWakePlanner.kt`
- Modify: `app/src/main/java/com/c207/drive/MediaSessionMapper.kt`
- Modify: `app/src/main/java/com/c207/drive/MediaSessionController.kt`
- Test: `app/src/test/java/com/c207/drive/media/MediaWakePlannerTest.kt`

**Interfaces:**
- Consumes: `MediaSessionMapper` (root package until Task 13).
- Produces:
```kotlin
internal class MediaWakePlanner(
    private val targetPackage: String = "ru.yandex.music",
    private val isSuccessPackage: (String) -> Boolean = MediaSessionMapper::isMusicPackage
) {
    enum class Action { SEND_TARGETED_PLAY, SEND_GLOBAL_PLAY }
    enum class Phase { IDLE, WAIT_TARGET_SESSION, WAIT_GLOBAL_SESSION }
    val phase: Phase
    val isPending: Boolean
    fun start(targetInstalled: Boolean): List<Action>
    fun onSessionsChanged(packages: List<String>): List<Action>
    fun onTimeout(): List<Action>
    fun cancel()
}
// MediaSessionMapper
fun isMusicPackage(packageName: String): Boolean
```

- [ ] **Step 1: Write failing tests** `MediaWakePlannerTest.kt`:
```kotlin
@Test fun `targeted play success completes without global fallback`()
// start(true) == [SEND_TARGETED_PLAY]; onSessionsChanged(listOf("ru.yandex.music")) ends pending;
// onTimeout() == [] afterwards.

@Test fun `timeout sends one global play then a later timeout finishes`()
// start(true) → WAIT_TARGET; onTimeout() == [SEND_GLOBAL_PLAY]; phase WAIT_GLOBAL;
// onTimeout() == []; isPending == false; start(true) returns [SEND_TARGETED_PLAY] again.

@Test fun `any music session during global wait finishes but foreign packages do not`()
// during WAIT_TARGET: onSessionsChanged(listOf("com.other")) keeps pending;
// during WAIT_GLOBAL: onSessionsChanged(listOf("com.szchoiceway.musicplayer")) ends.

@Test fun `repeated start while pending is ignored`()
// start(true) twice → second returns empty and phase unchanged.

@Test fun `missing target package goes straight to global play`()
// start(false) == [SEND_GLOBAL_PLAY], phase WAIT_GLOBAL_SESSION.

@Test fun `cancel clears pending state`()
```

- [ ] **Step 2: Run → FAIL** (`Unresolved reference: MediaWakePlanner`).

- [ ] **Step 3: Implement**

- `MediaSessionMapper.isMusicPackage(pkg) = pkg in PRIORITY_PACKAGES` (ignored package stays excluded because not in priority list).
- `MediaWakePlanner` state machine exactly as in spec 5.3: `start` ignores while pending; installed → `WAIT_TARGET_SESSION` + `[SEND_TARGETED_PLAY]`; not installed → `WAIT_GLOBAL_SESSION` + `[SEND_GLOBAL_PLAY]`; `onSessionsChanged`: target seen in WAIT_TARGET → IDLE; any `isSuccessPackage` in WAIT_GLOBAL → IDLE; always returns `emptyList()`; `onTimeout`: WAIT_TARGET → `[SEND_GLOBAL_PLAY]` + WAIT_GLOBAL; WAIT_GLOBAL → IDLE + empty; `cancel` → IDLE.
- `MediaSessionController`:
  - add `private val wakePlanner = MediaWakePlanner()`, `private val wakeTimeout = Runnable { executeWakeActions(wakePlanner.onTimeout()) }`, `companion object { private const val WAKE_TIMEOUT_MS = 1500L; private const val DEFAULT_WAKE_PACKAGE = "ru.yandex.music" }`.
  - `sessionsListener`: `{ list -> executeWakeActions(wakePlanner.onSessionsChanged(list.orEmpty().map { it.packageName })); bindBestController(list) }`.
  - `play()` and `togglePlayPause()` (no active controller branch) call `startWake()` instead of `wakeMusicInBackground()`.
  - Delete `wakeMusicInBackground`; add `startWake()`, `executeWakeActions(actions)`, `sendTargetedPlay(pkg)` (old per-package broadcast code), `sendGlobalPlay()` (old AudioManager code). `startWake` checks installed via `context.packageManager.getPackageInfo(DEFAULT_WAKE_PACKAGE, PackageManager.PackageInfoFlags.of(0))` inside `runCatching`.
  - `executeWakeActions`: execute actions in order; then `mainHandler.removeCallbacks(wakeTimeout)`; `if (wakePlanner.isPending) mainHandler.postDelayed(wakeTimeout, WAKE_TIMEOUT_MS)`.
  - `stop()`: add `wakePlanner.cancel(); mainHandler.removeCallbacks(wakeTimeout)`.

- [ ] **Step 4: Run `gradle --offline testDebugUnitTest`** — green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/media/MediaWakePlanner.kt app/src/main/java/com/c207/drive/MediaSessionMapper.kt app/src/main/java/com/c207/drive/MediaSessionController.kt app/src/test/java/com/c207/drive/media/MediaWakePlannerTest.kt
git commit -m "fix: wake background music through one acknowledged, timed-out path"
```

---

### Task 5: Engine phases, ECO idle stop, boot-delay detector (P1 #8, #12 — pure logic)

**Files:**
- Create: `app/src/main/java/com/c207/drive/journal/EnginePhaseResolver.kt`
- Create: `app/src/main/java/com/c207/drive/journal/BootStartDetector.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/TripAggregator.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/SmartJourneyTracker.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/JournalModels.kt` (`TripRecord`)
- Test: `app/src/test/java/com/c207/drive/journal/EnginePhaseResolverTest.kt`
- Test: `app/src/test/java/com/c207/drive/journal/BootStartDetectorTest.kt`
- Test: extend `app/src/test/java/com/c207/drive/journal/JournalEnginesTest.kt`

**Interfaces:**
- Consumes: nothing new.
- Produces:
```kotlin
enum class EnginePhase { OFF, ACC, CRANK, RUNNING, IDLE_STOP, STOPPED, UNKNOWN }
internal object EnginePhaseResolver {
    fun resolve(ignition: String?, rpm: Int?, speedKmh: Float?): EnginePhase
}
internal class BootStartDetector(private val confirmMs: Long = 3000L) {
    enum class Observation { UNDECIDED, NORMAL_START, STARTED_AFTER_BOOT }
    val observation: Observation
    fun onSample(nowMs: Long, ignition: String?, rpm: Int?, speedKmh: Float?): Observation
    fun reset()
}
// TripRecord: val startedAfterBootDelay: Boolean = false  (appended as last constructor param)
// TripAggregator: onSample(..., gpsAccuracyM: Float? = null, ignition: String? = null)
//                fun markBootDelayedStart()
// SmartJourneyTracker: onSample(nowMs: Long, odometerKm: Float?, speedKmh: Float?, rpm: Int?, fuelLiters: Int?, idleStop: Boolean = false)
```

- [ ] **Step 1: Write failing tests**

`EnginePhaseResolverTest.kt`:
```kotlin
@Test fun `maps ignition and rpm to phases`() {
    assertEquals(EnginePhase.OFF, EnginePhaseResolver.resolve("OFF", 0, 0f))
    assertEquals(EnginePhase.ACC, EnginePhaseResolver.resolve("ACC", 0, 0f))
    assertEquals(EnginePhase.CRANK, EnginePhaseResolver.resolve("CRANK", 300, 0f))
    assertEquals(EnginePhase.RUNNING, EnginePhaseResolver.resolve("ON", 800, 0f))
    assertEquals(EnginePhase.RUNNING, EnginePhaseResolver.resolve(null, 800, 0f))
    assertEquals(EnginePhase.IDLE_STOP, EnginePhaseResolver.resolve("ON", 0, 0f))
    assertEquals(EnginePhase.IDLE_STOP, EnginePhaseResolver.resolve("ON", 37, null))
    assertEquals(EnginePhase.STOPPED, EnginePhaseResolver.resolve("ON", 0, 12f))
    assertEquals(EnginePhase.STOPPED, EnginePhaseResolver.resolve(null, 0, 0f))
    assertEquals(EnginePhase.UNKNOWN, EnginePhaseResolver.resolve("ON", null, 0f))
}
```

`JournalEnginesTest.kt` additions:
```kotlin
@Test fun `idle stop freezes and resumes the same trip`() {
    val agg = TripAggregator()
    agg.onSample(0L, 100f, 20f, 900, 80, 14f, 50, 10f, 0, false, 0f, ignition = "ON")
    agg.onSample(1000L, 100.1f, 20f, 900, 80, 14f, 50, 10f, 0, false, 0f, ignition = "ON")
    assertNull(agg.onSample(2000L, 100.1f, 0f, 0, 80, 14f, 50, 10f, 0, false, 0f, ignition = "ON"))
    assertEquals(100.1f, agg.snapshot()!!.distanceKm, 0.01f)
    agg.onSample(40_000L, 100.3f, 20f, 900, 80, 14f, 50, 10f, 0, false, 0f, ignition = "ON")
    val trip = agg.finish(41_000L)!!
    assertEquals(100.3f, trip.distanceKm, 0.01f)
}

@Test fun `unknown phase freezes active trip while ignition off acc crank or stopped finishes it`()
// rpm=null on active trip → snapshot() still non-null, no finish;
// ignition="OFF" → finished TripRecord returned; separate cases for ACC/CRANK/STOPPED (rpm 0 speed 12).

@Test fun `speed alone without rpm does not start a trip`() {
    assertNull(TripAggregator().onSample(0L, 100f, 20f, 0, 80, 14f, 50, 10f, 0, false, 0f, ignition = "ON"))
}

@Test fun `boot delayed mark travels into snapshot restore and finish`() {
    val agg = TripAggregator()
    agg.onSample(0L, 100f, 20f, 900, 80, 14f, 50, 10f, 0, false, 0f, ignition = "ON")
    agg.markBootDelayedStart()
    assertTrue(agg.snapshot()!!.startedAfterBootDelay)
    val saved = agg.finish(1000L)!!
    assertTrue(saved.startedAfterBootDelay)
    val restored = TripAggregator().also { it.restore(saved) }
    assertTrue(restored.snapshot()!!.startedAfterBootDelay)
}

@Test fun `idle stop keeps smart journey alive without driving time or new stops`() {
    val j = SmartJourneyTracker()
    j.onSample(0L, 100f, 40f, 1500, 50)
    j.onSample(2000L, 100.05f, 40f, 1500, 49)
    j.onSample(3000L, 100.05f, 0f, 0, 49, idleStop = true)
    j.onSample(63_000L, 100.1f, 40f, 1500, 49)
    val s = j.snapshot()
    assertTrue(s.active); assertEquals(0, s.stopCount); assertEquals(1, s.segmentCount)
    assertTrue("driving time must exclude the idle stop", s.drivingSec <= 2)
}
```

`BootStartDetectorTest.kt`:
```kotlin
@Test fun `running from the first sample confirmed after three seconds is started after boot`()
// onSample(0, "ON", 800, 0) UNDECIDED; (2999,...) UNDECIDED; (3000,...) STARTED_AFTER_BOOT; stays decided.

@Test fun `crank inside the confirmation window makes it a normal start`()
// running at 0; CRANK at 1000 → UNDECIDED; running at 2000 → NORMAL_START.

@Test fun `pre-start ignition states make the next start normal`()
// ACC at 0, ON rpm 800 at 500 → NORMAL_START immediately.

@Test fun `first batch without rpm still detects started after boot`()
// onSample(0, "ON", null, 0) UNDECIDED; onSample(200, "ON", 800, 0) starts timer; at 3200 STARTED_AFTER_BOOT.

@Test fun `interrupted running resets the confirmation timer`()
// running 0..2000 then rpm 0 speed 0 at 2500 (IDLE_STOP); running at 3000 → UNDECIDED; at 5999 UNDECIDED; at 6000 STARTED_AFTER_BOOT.

@Test fun `reset clears the decision for the next acc session`()
```

- [ ] **Step 2: Run tests → FAIL** (`Unresolved reference: EnginePhaseResolver / BootStartDetector`, missing `ignition` param, etc.).

- [ ] **Step 3: Implement**

- `EnginePhaseResolver`: uppercase-safe matching: `OFF`→OFF, `ACC`→ACC, `CRANK`→CRANK; then `rpm > 150` → RUNNING; `rpm != null` → `if (ignition == "ON" && (speedKmh == null || speedKmh < 1f)) IDLE_STOP else STOPPED`; `rpm == null` → UNKNOWN.
- `BootStartDetector`: fields `observation`, `sawPreStart`, `runningSinceMs`; `onSample`: if decided return it; resolve phase; OFF/ACC/CRANK → `sawPreStart = true; runningSinceMs = null`; RUNNING → if `sawPreStart` set NORMAL_START; else `if (runningSinceMs == null) runningSinceMs = nowMs`; if `nowMs - runningSinceMs >= confirmMs` set STARTED_AFTER_BOOT; other phases → `runningSinceMs = null`; return observation. `reset` clears all three.
- `TripRecord`: append `val startedAfterBootDelay: Boolean = false` as last constructor param.
- `TripAggregator`: add `private var bootDelayed = false`, `private var lastIgnition: String? = null`? (no, phase computed per sample). In `onSample`: `val phase = EnginePhaseResolver.resolve(ignition, rpm, speedKmh)`; `if (!active) { if (phase != EnginePhase.RUNNING) return null; reset(...); bootDelayed = false }`; `if (phase == EnginePhase.IDLE_STOP || phase == EnginePhase.UNKNOWN) { lastTickMs = 0L; prevSpeedKmh = null; prevSpeedMs = 0L; return null }`; `if (phase != EnginePhase.RUNNING) { val finished = snapshot(endedAtMs = lastActiveSampleMs); active = false; return finished }`; then existing accumulation (its own `engineRunning` guard becomes redundant but leave harmless). `markBootDelayedStart() { if (active) bootDelayed = true }`; `snapshot` copies `startedAfterBootDelay = bootDelayed`; `reset` sets `bootDelayed = false`; `restore` sets `bootDelayed = record.startedAfterBootDelay`.
- `SmartJourneyTracker`: add `idleStop` param; compute `runningNow = (rpm ?: 0) > 150 || (speedKmh ?: 0f) > 1f`; `if (!active) { if (!runningNow) { lastOdoKm = odometerKm ?: lastOdoKm; lastFuelL = fuelLiters ?: lastFuelL; return }; startNew(...) }`; rename existing `engineRunning` uses to `runningNow` for the resume block; after that block: `if (idleStop && !runningNow) { lastActiveAtMs = nowMs; lastTickMs = nowMs; lastOdoKm = odometerKm ?: lastOdoKm; lastFuelL = fuelLiters ?: lastFuelL; engineWasOff = false; return }`; then existing `if (runningNow) { ... }`; `engineWasOff = !runningNow && !idleStop`.
- Keep old call sites compiling via defaults.

- [ ] **Step 4: Run tests and full suite** (`RealCanLogReplayTest` included) — green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/journal/EnginePhaseResolver.kt app/src/main/java/com/c207/drive/journal/BootStartDetector.kt app/src/main/java/com/c207/drive/journal/TripAggregator.kt app/src/main/java/com/c207/drive/journal/SmartJourneyTracker.kt app/src/main/java/com/c207/drive/journal/JournalModels.kt app/src/test/java/com/c207/drive/journal/EnginePhaseResolverTest.kt app/src/test/java/com/c207/drive/journal/BootStartDetectorTest.kt app/src/test/java/com/c207/drive/journal/JournalEnginesTest.kt
git commit -m "feat: engine phase model with ECO idle stop and boot-delayed start detector"
```

---

### Task 6: Wire journal service, persist boot flag (DB v5), pin brake semantics (P1 #8, #12)

**Files:**
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalService.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalDb.kt`
- Test: extend `app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt` (only if Task 1 passed)
- Test: extend `app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt`

**Interfaces:**
- Consumes: Task 5 classes; `BoardJournalDb` helper `toValues()`/`toTrip()` for `TripRecord`.
- Produces: DB version 5 (`trips.started_after_boot_delay INTEGER NOT NULL DEFAULT 0`), backup version 5 with backward-compatible restore.

- [ ] **Step 1: Write failing tests**

`VehicleStateRepositoryTest.kt` additions:
```kotlin
@Test fun `fuel frame in drive does not fake a pressed brake pedal`() {
    val repo = VehicleStateRepository { 1_000L }
    repo.onRawCanFrame(0x10c, byteArrayOf(0x21, 0x42)) // D, 66 L, b0&1 set while in D
    assertEquals(SignalQuality.UNAVAILABLE, repo.currentState().brakePedalCan1.quality)
}

@Test fun `brake pedal merges across 0001 0388 041f sources`() {
    val repo = VehicleStateRepository { 1_000L }
    repo.onDecodedCanFrame(0x041f, RawCanC207Decoder.Reading.BrakePedalCan1(true))
    assertEquals(true, repo.currentState().brakePedalCan1.value)
    repo.onDecodedCanFrame(0x0001, RawCanC207Decoder.Reading.Ignition(RawCanC207Decoder.IgnitionState.ON, brakePedalPressed = false))
    assertEquals(false, repo.currentState().brakePedalCan1.value)
}
```

Robolectric tests (conditional on Task 1) in `BoardJournalDbRobolectricTest.kt`:
```kotlin
@Test fun `v4 database upgrades to v5 and stores boot delay flag`() {
    // Build a v4 database file: copy the trips CREATE TABLE from BoardJournalDb.onCreate minus
    // started_after_boot_delay into SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("c207_journal.db"), null),
    // set old.version = 4, close; then open BoardJournalDb(context), upsert a trip with startedAfterBootDelay = true,
    // query it back (true), assert readableDatabase.version == 5.
}

@Test fun `v4 backup without boot delay restores with false default`() {
    // Seed a trip, exportBackup(), set version=4, remove "started_after_boot_delay" from trips rows,
    // restoreBackup(json) succeeds, queryTrips() returns the trip with startedAfterBootDelay == false.
}
```
If Task 1 failed, skip these two tests; note manual check in Task 14.

- [ ] **Step 2: Run → FAIL** (missing column/flag mapping; migration tests fail).

- [ ] **Step 3: Implement**

`BoardJournalService.kt`:
- add `private val bootStartDetector = BootStartDetector()`; remove `sawPreStartState` and `private var startedAfterBootDelay`; add:
  ```kotlin
  private val startedAfterBootDelay: Boolean
      get() = bootStartDetector.observation == BootStartDetector.Observation.STARTED_AFTER_BOOT ||
          tripAggregator.snapshot()?.startedAfterBootDelay == true
  ```
- in `processSampleLocked` (replace lines ~365–374 block that set `firstLiveSampleMs`/`startedAfterBootDelay`/`sawPreStartState`): keep `firstLiveSampleMs` init, then:
  ```kotlin
  val phase = EnginePhaseResolver.resolve(ignition, rpm, speedKmh)
  if (bootStartDetector.onSample(now, ignition, rpm, speedKmh) == BootStartDetector.Observation.STARTED_AFTER_BOOT) {
      tripAggregator.markBootDelayedStart()
  }
  ```
  (keep `sawPreStartState` deletion clean; no other uses remain).
- engine hours block: `if (phase == EnginePhase.RUNNING) { engineHours += dtSec / 3600.0; if (lowBeamOn) ...; if (highBeamOn) ...; if (fogOn) ... }`.
- `smartJourney.onSample(now, odometerKm, speedKmh, rpm, fuelLiters, idleStop = phase == EnginePhase.IDLE_STOP)`.
- `tripAggregator.onSample(..., altM = gpsAltM, gpsAccuracyM = gpsAccM, ignition = ignition)`.
- `onAccSleeping`: replace `sawPreStartState = false; startedAfterBootDelay = false` with `bootStartDetector.reset()`.
- `refreshSnapshotLocked`: `startedAfterBootDelay = startedAfterBootDelay` (getter) in `JournalSummarySnapshot(...)`.

`BoardJournalDb.kt`:
- `const val DB_VERSION = 5`; add column to `trips` CREATE TABLE (`started_after_boot_delay INTEGER NOT NULL DEFAULT 0`); `onUpgrade`: `if (oldVersion < 5) db.execSQL("ALTER TABLE trips ADD COLUMN started_after_boot_delay INTEGER NOT NULL DEFAULT 0")`.
- Trip mapping: `private fun TripRecord.toValues()` (~line 702) and `private fun Cursor.toTrip()` (~line 876): write/read the new column (`if (startedAfterBootDelay) 1 else 0`; read `!= 0`).
- `restoreBackup`: before the column-set equality check add `if (version < 5 && table == "trips") { if (!row.has("started_after_boot_delay")) row.put("started_after_boot_delay", 0) }`.

- [ ] **Step 4: Run tests + full suite; if Task 1 passed, `gradle --offline testDebugUnitTest --tests "*Robolectric*"`** — green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/journal/BoardJournalService.kt app/src/main/java/com/c207/drive/journal/BoardJournalDb.kt app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt
git commit -m "fix: journal trips survive ECO Start/Stop and persist boot-delayed starts (DB v5)"
```

---

### Task 7: Range provenance, fuel freshness, learned baseline (P1 #9)

**Files:**
- Create: `app/src/main/java/com/c207/drive/journal/JournalConsumptionBaseline.kt`
- Create: `app/src/main/java/com/c207/drive/ui/RangeFormatter.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/JournalModels.kt` (`JournalSummarySnapshot.learnedL100`)
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalService.kt` (snapshot)
- Modify: `app/src/main/java/com/c207/drive/vehicle/TripFuelTracker.kt`
- Modify: `app/src/main/java/com/c207/drive/core/model/VehicleSignal.kt` (`VehicleState` fields)
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStatus.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleTripCache.kt`
- Modify: `app/src/main/java/com/c207/drive/TelemetryController.kt`
- Modify: `app/src/main/java/com/c207/drive/ui/MiniCockpitWidgetView.kt`
- Modify: `app/src/main/java/com/c207/drive/ui/SportCockpitView.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Test: `app/src/test/java/com/c207/drive/journal/JournalConsumptionBaselineTest.kt`
- Test: extend `app/src/test/java/com/c207/drive/vehicle/TripFuelTrackerTest.kt`, `VehicleTripCacheTest.kt`, `VehicleStateRepositoryTest.kt`
- Test: create `app/src/test/java/com/c207/drive/ui/RangeFormatterTest.kt`
- Test: create `app/src/test/java/com/c207/drive/TelemetryControllerFreshnessTest.kt` (Robolectric, conditional)

**Interfaces:**
- Consumes: Task 3 `SourceFreshness`, Task 5–6 journal.
- Produces:
```kotlin
// vehicle/TripFuelTracker.kt (top-level enum in same file)
enum class RangeSource { LIVE_TRIP_AVG, LEARNED_HISTORY, DEFAULT_ESTIMATE }
// Snapshot gains: val rangeBasisL100: Float? = null, val rangeSource: RangeSource? = null
fun update(odometerKm: Float?, fuelLiters: Int?, learnedL100: Float? = null): Snapshot

// journal/JournalConsumptionBaseline.kt
internal object JournalConsumptionBaseline {
    fun estimate(trips: List<TripRecord>, nowMs: Long): Float?
}

// JournalSummarySnapshot: val learnedL100: Float? = null

// core/model/VehicleSignal.kt VehicleState: append
val rangeBasisL100: VehicleSignal<Float> = VehicleSignal.unavailable("c207_trip_calc")

// VehicleStateRepository
fun onTripFuelMetrics(tripDistanceKm: Float?, avgL100: Float?, estimatedRangeKm: Int?, rangeBasisL100: Float? = null)

// VehicleStatus: append at end of data class
val rangeKmIsEstimate: Boolean = false,
val rangeBasisL100: Float? = null

// ui/RangeFormatter.kt
internal object RangeFormatter {
    fun label(km: Int, estimated: Boolean): String      // "~528 км" / "528 км"
    fun basisNote(basisL100: Float?): String?           // "оценка 12,5 л/100" or null
}

// TelemetryController
const val FUEL_FRESH_MS = 30_000L   // in companion
// uses SourceFreshness(FUEL_FRESH_MS); constructor gains optional clockMs: () -> Long = { SystemClock.elapsedRealtime() }
```

- [ ] **Step 1: Write failing tests**

`JournalConsumptionBaselineTest.kt`:
```kotlin
private fun trip(startedDaysAgo: Float, km: Float, l100: Float) = TripRecord(
    startedAtMs = 100L * 86_400_000L - (startedDaysAgo * 86_400_000L).toLong(),
    endedAtMs = 100L * 86_400_000L - (startedDaysAgo * 86_400_000L).toLong() + 3_600_000L,
    distanceKm = km, avgL100 = l100)
private val now = 100L * 86_400_000L

@Test fun `recent trips weigh double against 31-90 day trips and older ones are ignored`()
// 20 days ago 100 km @ 10.0; 60 days ago 100 km @ 12.0; 120 days ago 500 km @ 20.0
// → (10*100*2 + 12*100*1) / (100*2 + 100*1) = 10.6667f (±0.01)

@Test fun `needs at least 200 weighted km`() // 50 km recent + 50 km older → null
@Test fun `ignores invalid averages small trips and open trips`()
// avg 2 or 40, distance 5 km, endedAtMs = null → null
```

`TripFuelTrackerTest.kt` additions:
```kotlin
@Test fun `default basis is marked as default estimate`() {
    val s = TripFuelTracker().update(120_700f, 66, learnedL100 = null)
    assertEquals(528, s.estimatedRangeKm); assertEquals(12.5f, s.rangeBasisL100!!, 0.001f)
    assertEquals(RangeSource.DEFAULT_ESTIMATE, s.rangeSource)
}

@Test fun `learned history beats default and live average beats learned`() {
    val t = TripFuelTracker()
    val learned = t.update(120_700f, 66, learnedL100 = 11.0f)
    assertEquals(RangeSource.LEARNED_HISTORY, learned.rangeSource)
    assertEquals(600, learned.estimatedRangeKm) // 66 / 11 * 100
    // drive 100 km using 10 L → live avg 10.0 wins
    val live = t.update(120_800f, 56, learnedL100 = 11.0f)
    assertEquals(RangeSource.LIVE_TRIP_AVG, live.rangeSource)
    assertEquals(560, live.estimatedRangeKm)
}

@Test fun `no fuel source yields no range estimate`() {
    val s = TripFuelTracker().update(120_700f, null, learnedL100 = 11f)
    assertNull(s.estimatedRangeKm); assertNull(s.rangeSource); assertNull(s.rangeBasisL100)
}
```

`VehicleTripCacheTest.kt` additions:
```kotlin
@Test fun `estimated range and basis survive the cache as an estimate`() {
    val original = VehicleStatus(speed = null, speedFromGps = false, rpm = 640, rangeKm = 528,
        rangeKmIsEstimate = true, rangeBasisL100 = 12.5f)
    val raw = VehicleTripCache.encode(original, bootCount = 42)
    val repo = VehicleStateRepository(clockMs = { 5000L })
    VehicleTripCache.applyTo(VehicleTripCache.parse(raw), repo)
    val restored = VehicleStatus.from(repo.currentState(), 5000L)
    assertEquals(528, restored.rangeKm)
    assertTrue(restored.rangeKmIsEstimate)
    assertEquals(12.5f, restored.rangeBasisL100!!, 0.01f)
}

@Test fun `non-estimated range stays non-estimated after restore`() {
    // rangeKm = 520, rangeKmIsEstimate = false → restored.rangeKmIsEstimate == false
}
```

`VehicleStateRepositoryTest.kt` additions:
```kotlin
@Test fun `trip fuel metrics mark calc range as estimate and clear both calc and cached estimate on null`() {
    val repo = VehicleStateRepository { 1_000L }
    repo.onTripFuelMetrics(tripDistanceKm = 0f, avgL100 = null, estimatedRangeKm = 528, rangeBasisL100 = 12.5f)
    val status = VehicleStatus.from(repo.currentState(), 1_000L)
    assertEquals(528, status.rangeKm); assertTrue(status.rangeKmIsEstimate); assertEquals(12.5f, status.rangeBasisL100!!, 0.001f)
    repo.onTripFuelMetrics(null, null, null, null)
    assertNull(VehicleStatus.from(repo.currentState(), 1_000L).rangeKm)
}

@Test fun `valid oem range is never marked or overwritten as estimate`() {
    val repo = VehicleStateRepository { 1_000L }
    repo.onCanReading(CanReading.Dashboard(speedKmh = null, rpm = null, outsideTempC = null, rangeKm = 610, rangeProvided = true))
    repo.onTripFuelMetrics(0f, null, 528, 12.5f)
    val status = VehicleStatus.from(repo.currentState(), 1_000L)
    assertEquals(610, status.rangeKm); assertFalse(status.rangeKmIsEstimate)
}
```

`RangeFormatterTest.kt`:
```kotlin
assertEquals("~528 км", RangeFormatter.label(528, true))
assertEquals("528 км", RangeFormatter.label(528, false))
assertEquals("оценка 12.5 л/100", RangeFormatter.basisNote(12.5f)) // Locale.US decimal point
```

`TelemetryControllerFreshnessTest.kt` (Robolectric, conditional on Task 1):
```kotlin
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class TelemetryControllerFreshnessTest {
    @Test fun `steady identical fuel observation keeps range alive and expiry clears it`() {
        val context = RuntimeEnvironment.getApplication()
        var now = 10_000L
        val tc = TelemetryController(context, SpeedSource.AUTO_CAN_GPS, {}) { now }
        tc.start()
        val batch = mapOf(
            0x19f to RawCanC207Decoder.Reading.OutsideTemp(tempC = 5f, odometerKm = 120_700f),
            0x10c to RawCanC207Decoder.Reading.Fuel(percent = 100, rawByte0 = 0x33, liters = 66, gear = "P", brakePressed = false)
        )
        tc.onRawCanBatch(batch)
        assertNotNull(tc.currentVehicleState().rangeKm.value)
        val fuel = RawCanC207Decoder.Reading.Fuel(percent = 100, rawByte0 = 0x33, liters = 66, gear = "P", brakePressed = false)
        now += 20_000L
        tc.onRawCanObserved(mapOf(0x10c to fuel), now) // identical reading, still an observation
        now += 5_000L
        org.robolectric.shadows.ShadowLooper.idleMainLooper(30_250L, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertNotNull(tc.currentVehicleState().rangeKm.value) // expiry fired yet still within 30 s of last observation
        now += 40_000L
        org.robolectric.shadows.ShadowLooper.idleMainLooper(1_500L, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertNull(tc.currentVehicleState().rangeKm.value)
        tc.stop()
    }
}
```
(If timing is fiddly in Robolectric, let the main looper idle in smaller steps while advancing `now`; the assertion is identical-reading observation keeps the estimate, then expiry clears it.)

- [ ] **Step 2: Run tests → FAIL** (missing symbols/fields).

- [ ] **Step 3: Implement**

- `JournalConsumptionBaseline.estimate`: filter `endedAtMs != null`, `distanceKm >= 10`, `avgL100 in 3f..35f`; `age = nowMs - startedAtMs`; if `age > 90d` or `age < 0` skip; `weight = if (age <= 30d) 2.0 else 1.0`; accumulate `num += avgL100 * distanceKm * weight`, `den += distanceKm * weight`; if `den < 200.0` return null; `(num/den).toFloat().coerceIn(3f, 35f)`.
- `JournalSummarySnapshot`: add `val learnedL100: Float? = null` next to `avgL100`.
- `BoardJournalService.refreshSnapshotLocked`: before constructing snapshot:
  `val learnedL100 = JournalConsumptionBaseline.estimate(db.queryTripsForRegression(200).filter { it.id != activeTripId }, now)`
  and pass `learnedL100 = learnedL100` to `JournalSummarySnapshot(...)`.
- `TripFuelTracker`: add `RangeSource` enum; `update(odometerKm, fuelLiters, learnedL100 = null)`; `currentSnapshot(currentFuelLiters, learnedL100)`:
  - `avg` as now (`trackedDistanceKm >= 10 && trackedFuelUsedL >= 1` → 3..35 else null).
  - `effective`: `avg` → `(avg, LIVE_TRIP_AVG)`; else `learnedL100?.takeIf { it.isFinite() && it in 3f..35f }` → `(it, LEARNED_HISTORY)`; else `(DEFAULT_L100, DEFAULT_ESTIMATE)`.
  - if `currentFuelLiters == null || currentFuelLiters !in 0..72` → range/basis/source null; else `range = round(currentFuelLiters * 100 / effective).coerceIn(0, 1500)`, basis = effective, source.
- `VehicleState` (VehicleSignal.kt): append `rangeBasisL100: VehicleSignal<Float> = VehicleSignal.unavailable("c207_trip_calc")`.
- `VehicleStateRepository`:
  - `onTripFuelMetrics(tripDistanceKm, avgL100, estimatedRangeKm, rangeBasisL100: Float? = null)`:
    - keep tripDistanceKm/avg signals as now;
    - rangeKm: if `estimatedRangeKm != null && state.rangeKm.quality != SignalQuality.VALID` → `VehicleSignal.provisional(estimatedRangeKm, "c207_trip_calc", now, DECODER_VERSION)`; if `estimatedRangeKm == null && state.rangeKm.source in setOf("c207_trip_calc", "trip_cache_estimate")` → `VehicleSignal.unavailable("c207_trip_calc")`; else keep old;
    - `rangeBasisL100 = if (estimatedRangeKm != null && rangeBasisL100 != null) VehicleSignal.provisional(rangeBasisL100, "c207_trip_calc", now, DECODER_VERSION) else VehicleSignal.unavailable("c207_trip_calc")`.
  - `restoreSnapshot`: replace `rangeKm = cached(snapshot.rangeKm?.takeIf { it in 1..2000 }, state.rangeKm)` with logic using `snapshot.rangeKmIsEstimate` and `snapshot.rangeBasisL100`:
    - if `state.rangeKm.isUsable()` keep it; else if snapshot range null keep; else `VehicleSignal.provisional(range, if (snapshot.rangeKmIsEstimate) "trip_cache_estimate" else "trip_cache", now, "cached_v2")`;
    - `rangeBasisL100 = cached(snapshot.rangeBasisL100?.takeIf { it.isFinite() && it in 3f..35f }, state.rangeBasisL100)`.
- `VehicleStatus`: append `rangeKmIsEstimate: Boolean = false` and `rangeBasisL100: Float? = null` at the end of the data class; in `from`: `rangeKmIsEstimate = state.rangeKm.isUsable() && state.rangeKm.source in setOf("c207_trip_calc", "trip_cache_estimate")`, `rangeBasisL100 = state.rangeBasisL100.value.takeIf { state.rangeBasisL100.isUsable() }`. (`climatePassengerDirCode` is added in Task 8.)
- `VehicleTripCache`: `encode`: `add("rangeEst", if (status.rangeKmIsEstimate) 1 else null)`, `add("rangeBasis", status.rangeBasisL100)`; `applyTo`: pass `rangeKmIsEstimate = bool("rangeEst") == true`, `rangeBasisL100 = float("rangeBasis")` into `VehicleStatus(...)`.
- `TelemetryController`: add constructor param `private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }` (after `onVehicleStateChanged`, default value), `companion object { const val FUEL_FRESH_MS = 30_000L }`, `private val fuelFreshness = SourceFreshness(FUEL_FRESH_MS)`, `private val fuelExpiryRunnable = Runnable { val now = clockMs(); syncTripFuelStats(now); if (fuelFreshness.isFresh(now)) mainHandler.postDelayed(fuelExpiryRunnable, 1_000L) }`. In `onRawCanObserved`: handle `Reading.Fuel` values: `fuelFreshness.mark(nowMs)`, `liters?.let { lastObservedFuelLiters = it }`, `mainHandler.removeCallbacks(fuelExpiryRunnable); mainHandler.postDelayed(fuelExpiryRunnable, FUEL_FRESH_MS + 250L)`, `syncTripFuelStats(nowMs)`. `syncTripFuelStats(nowMs: Long = clockMs())`: `freshFuel = lastObservedFuelLiters?.takeIf { fuelFreshness.isFresh(nowMs) }`; `learned = boardJournalService?.currentSnapshot()?.learnedL100`; call tracker with `(odo, freshFuel, learned)`; pass `snap.rangeBasisL100` to `onTripFuelMetrics`. In `setAccSleeping(true)`: `fuelFreshness.reset()`, remove fuel expiry callback. In `stop()`: remove callback. In the existing `onRawCanFrame`/`onRawCanBatch` Fuel branches also call `fuelFreshness.mark(clockMs())` so non-observation callers stay fresh; those paths keep calling `syncTripFuelStats()` on Fuel/OutsideTemp changes (now freshness-guarded).
- `MiniCockpitWidgetView`: `State` adds `rangeEstimated: Boolean = false` at end; metric `"ЗАПАС"` value `state.rangeKm?.let { (if (state.rangeEstimated) "~" else "") + "$it км" }`.
- `SportCockpitView`: `Readings` gains `rangeEstimated: Boolean = false`; `updateMetrics(..., range: Int?, rangeEstimated: Boolean = false)`; label `"~$it км"` when estimated; contentDescription `"Запас хода ~$it км"`.
- `RangeFormatter` as above (`Locale.US` for the decimal point of `basisNote`).
- `MainActivity`: in `renderVehicleState`:
  - zone3 power line: `status.rangeKm?.let { RangeFormatter.label(it, status.rangeKmIsEstimate) }`;
  - mini widget call: `rangeEstimated = status.rangeKmIsEstimate`;
  - `sportCockpitGauge.updateMetrics(..., range = status.rangeKm, rangeEstimated = status.rangeKmIsEstimate)`;
  - diagnostics line ~5208: append `| est=${status.rangeKmIsEstimate} | basis=${RangeFormatter.basisNote(status.rangeBasisL100) ?: "—"}` (use latest status or `VehicleStatus.from(latestVehicleState, elapsedRealtime)`).
- `MainActivity` constructor call of `TelemetryController` keeps 3 named args (default clock).

- [ ] **Step 4: Run tests + full suite** — green. If Robolectric available, `TelemetryControllerFreshnessTest` passes; otherwise skip it.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/journal/JournalConsumptionBaseline.kt app/src/main/java/com/c207/drive/ui/RangeFormatter.kt app/src/main/java/com/c207/drive/journal/JournalModels.kt app/src/main/java/com/c207/drive/journal/BoardJournalService.kt app/src/main/java/com/c207/drive/vehicle/TripFuelTracker.kt app/src/main/java/com/c207/drive/core/model/VehicleSignal.kt app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt app/src/main/java/com/c207/drive/vehicle/VehicleStatus.kt app/src/main/java/com/c207/drive/vehicle/VehicleTripCache.kt app/src/main/java/com/c207/drive/TelemetryController.kt app/src/main/java/com/c207/drive/ui/MiniCockpitWidgetView.kt app/src/main/java/com/c207/drive/ui/SportCockpitView.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/journal/JournalConsumptionBaselineTest.kt app/src/test/java/com/c207/drive/vehicle/TripFuelTrackerTest.kt app/src/test/java/com/c207/drive/vehicle/VehicleTripCacheTest.kt app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt app/src/test/java/com/c207/drive/ui/RangeFormatterTest.kt app/src/test/java/com/c207/drive/TelemetryControllerFreshnessTest.kt
git commit -m "fix: mark estimated range, learn consumption baseline from journal, expire stale fuel"
```
(Omit skipped Robolectric test from `git add` if Task 1 failed.)

---

### Task 8: Combined climate model with two sides and truthful flags (P1 #14)

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/climate/ClimateComposer.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt` (`ClimateAirflow`)
- Modify: `app/src/main/java/com/c207/drive/core/model/VehicleSignal.kt` (`VehicleState.climatePassengerDirCode`)
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStatus.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Modify: `app/src/main/res/layout/overlay_vehicle_center.xml` (`pbClimateFan` `android:max="12"`)
- Test: extend `app/src/test/java/com/c207/drive/vehicle/RawCanC207DecoderTest.kt`, `VehicleStateRepositoryTest.kt`
- Test: create `app/src/test/java/com/c207/drive/ui/climate/ClimateComposerTest.kt`

**Interfaces:**
- Consumes: `ClimateState`, `VehicleStatus` (`climateDirCode`, `frontDefrost`, `climateZoneSplit`, `climateTempDriverC`, `climateTempPassengerC`, `climateAutoCan1`).
- Produces:
```kotlin
// RawCanC207Decoder.Reading
data class ClimateAirflow(val driverDirCode: Int, val passengerDirCode: Int, val autoOn: Boolean, val maxDefrost: Boolean)

// VehicleState: append val climatePassengerDirCode: VehicleSignal<Int> = VehicleSignal.unavailable("c207_0x00bb_dir")
// VehicleStatus: append val climatePassengerDirCode: Int? = null

// ui/climate/ClimateComposer.kt
enum class ZoneMode { NONE, ZONE, SYNC, DUAL, UNKNOWN }
data class ClimateCanInput(
    val driverDirCode: Int? = null, val passengerDirCode: Int? = null,
    val autoOn: Boolean? = null, val maxDefrost: Boolean? = null, val zoneSplit: Boolean? = null,
    val driverSetpointC: Float? = null, val passengerSetpointC: Float? = null
)
data class TempDisplay(val valueC: Float? = null, val limit: String? = null)
data class CombinedClimate(
    val available: Boolean = false, val powerOn: Boolean? = null, val acOn: Boolean? = null,
    val ecoOn: Boolean? = null, val recircOn: Boolean? = null, val rearDefrost: Boolean? = null,
    val autoOn: Boolean? = null, val maxDefrost: Boolean = false, val zoneMode: ZoneMode = ZoneMode.UNKNOWN,
    val driverTemp: TempDisplay = TempDisplay(), val passengerTemp: TempDisplay = TempDisplay(),
    val driverAirflow: String? = null, val passengerAirflow: String? = null,
    val fanLevel: Int? = null, val fanSidesDiffer: Boolean = false
)
object ClimateComposer {
    const val FAN_LEVEL_MAX = 12
    fun compose(can: ClimateCanInput, factory: ClimateState?): CombinedClimate
    fun tempLabel(temp: TempDisplay): String
    fun dirLabel(code: Int?): String?
    fun modeFlags(c: CombinedClimate): List<String>
}
```

- [ ] **Step 1: Write failing tests**

`RawCanC207DecoderTest.kt`: update lines ~110–116 to `driverDirCode`/`passengerDirCode`; add asymmetric frame:
```kotlin
val asym = RawCanC207Decoder.decode(0x0bb, bytes(0x36, 0x80, 0x6d, 0x27, 0x00)) as RawCanC207Decoder.Reading.ClimateAirflow
assertEquals(0x3, asym.driverDirCode); assertEquals(0x6, asym.passengerDirCode)
```

`VehicleStateRepositoryTest.kt`:
```kotlin
@Test fun `climate airflow stores both direction nibbles and max defrost merges from 020b`() {
    val repo = VehicleStateRepository { 1_000L }
    repo.onRawCanFrame(0x0bb, byteArrayOf(0x36, 0x80, 0x6f)) // driver 3, passenger 6, MAX defrost
    var st = repo.currentState()
    assertEquals(3, st.climateDirCode.value); assertEquals(6, st.climatePassengerDirCode.value)
    assertTrue(st.frontDefrost.value == true)
    repo.onRawCanFrame(0x020b, byteArrayOf(0x5A, 0x6E, 0x00, 0x00, 0x07)) // 20.0 / 22.0, AUTO+MAX
    st = repo.currentState()
    assertEquals(20.0f, st.climateTempDriverC.value!!, 0.01f)
    assertEquals(22.0f, st.climateTempPassengerC.value!!, 0.01f)
    assertTrue(st.climateAutoCan1.value == true)
    assertTrue(st.frontDefrost.value == true)
}
```

`ClimateComposerTest.kt`:
```kotlin
@Test fun `empty inputs are unavailable`()
@Test fun `driver and passenger directions are independent`()
// can input driver 0x3, passenger 0x6 → driverAirflow "Стекло · Лицо · Ноги", passengerAirflow "Ноги"
@Test fun `auto or max defrost from either source turns flag on`()
// factory autoOn=false, fanAuto=true → autoOn true; maxDefrost = CAN true or factory frontDefrost true
@Test fun `zone mode never shows ZONE together with SYNC or DUAL`()
// CAN zoneSplit=true with factory dualOn=true/sync=true → ZoneMode.ZONE
// CAN zoneSplit=false with factory dualOn=true → DUAL; sync=true → SYNC; neither → NONE
// CAN zoneSplit=null uses factory fallback; modeFlags contains at most one zone label
@Test fun `setpoints used only when factory temperature is missing`()
// factory leftTempC=21f, rightTempC=null, CAN setpoints 20/22 → driver 21, passenger 22
@Test fun `airflow falls back to factory bitmask`()
// no CAN dir codes, factory airflowMode=5 (Стекло+Ноги), rightAirflowMode=2 (Лицо)
@Test fun `fan level keeps raw range up to twelve and detects side difference`()
// factory fanLevel=12, rightFanLevel=7 → fanLevel 12, fanSidesDiffer true; FAN_LEVEL_MAX == 12
@Test fun `factory-only reading still available and powerOn false passes through`()
```

- [ ] **Step 2: Run → FAIL** (`Unresolved reference: driverDirCode / ClimateComposer`).

- [ ] **Step 3: Implement**

- Decoder `0x0bb`: `driverDirCode = (b(0) shr 4) and 0x0F`, `passengerDirCode = b(0) and 0x0F`.
- `VehicleState`: add `climatePassengerDirCode`; `VehicleStatus`: add `climatePassengerDirCode` at end + in `from`.
- Repository:
  - `ClimateAirflow` branch: `climateDirCode = applyIfNotValid(state.climateDirCode, reading.driverDirCode, verified = true)`, `climatePassengerDirCode = applyIfNotValid(state.climatePassengerDirCode, reading.passengerDirCode, verified = true)`, `frontDefrost = applyMultiSource(state.frontDefrost, reading.maxDefrost, "_0x00bb", "_0x020b")`, `climateAutoCan1 = applyMultiSource(state.climateAutoCan1, reading.autoOn, "_0x00bb", "_0x020b")`.
  - `ClimateTempSetpoints` branch: add `frontDefrost = applyMultiSource(state.frontDefrost, reading.maxDefrost, "_0x00bb", "_0x020b")`; keep setpoints + auto mapping.
  - `applyMultiSource` VALID guard: existing rule only skips overwrite when old VALID source doesn't end with any suffix; correct.
- `ClimateComposer`:
  - `val f = factory?.takeIf { it.hasVerifiedReading() }` and use `f` everywhere below (unverified factory captures behave as absent);
  - `available = f != null || listOf(driverDirCode, passengerDirCode, autoOn, maxDefrost, zoneSplit, driverSetpointC, passengerSetpointC).any { it != null }`;
  - fields from factory: powerOn/acOn/ecoOn/recircOn/rearDefrost/fanLevel; autoOn = `(can.autoOn == true) || factory.autoOn == true || factory.fanAuto == true || factory.rightFanAuto == true` → Boolean? = if any true → true else if any explicit false/CAN non-null → false else null. Simpler: `val auto = when { can.autoOn == true || f?.autoOn == true || f?.fanAuto == true || f?.rightFanAuto == true -> true; can.autoOn == false || f?.autoOn == false -> false; else -> null }`.
  - `maxDefrost = can.maxDefrost == true || f?.frontDefrost == true`.
  - `zoneMode`: `when { can.zoneSplit == true -> ZONE; f?.dualOn == true -> DUAL; f?.sync == true -> SYNC; can.zoneSplit == false -> NONE; else -> UNKNOWN }`.
  - temps: driver = if `f?.leftTempC != null || f?.leftLimit != null` → TempDisplay(f.leftTempC, f.leftLimit) else if `can.driverSetpointC != null` → TempDisplay(can.driverSetpointC, null) else TempDisplay(); same for passenger.
  - airflow: `dirLabel(can.driverDirCode)` else `factoryMaskLabel(f?.airflowMode)`; passenger: `dirLabel(can.passengerDirCode)` else `factoryMaskLabel(f?.rightAirflowMode ?: f?.airflowMode)`. `dirLabel`: 0x1 "Стекло · Лицо", 0x3 "Стекло · Лицо · Ноги", 0x5 "Стекло · Ноги", 0x6 "Ноги", 0x8 "Лицо · Ноги", 0x9 "Лицо", 0xC "Стекло". `factoryMaskLabel(mask)`: listOfNotNull("Стекло" if mask and 4 != 0, "Лицо" if and 2 != 0, "Ноги" if and 1 != 0).joinToString(" · ").takeIf { non-empty }.
  - `fanSidesDiffer = f?.rightFanLevel != null && f.fanLevel != null && f.rightFanLevel != f.fanLevel`; `fanLevel = f?.fanLevel?.coerceIn(0, FAN_LEVEL_MAX)`? Keep raw sanitized 0..12; use `coerceIn(0, FAN_LEVEL_MAX)`.
  - `tempLabel`: `temp.limit ?: temp.valueC?.let { if (it % 1f == 0f) "${it.toInt()}°" else "%.1f°".format(Locale.US, it) } ?: "—°"`.
  - `modeFlags(c)`: `listOfNotNull("AC".takeIf { c.acOn == true }, "AUTO".takeIf { c.autoOn == true }, "ECO".takeIf { c.ecoOn == true }, when (c.zoneMode) { ZONE -> "ZONE"; DUAL -> "DUAL"; SYNC -> "SYNC"; else -> null })`.
- `MainActivity.renderVehicleState`:
  - `val factoryClimate = status.climate?.takeIf { it.hasVerifiedReading() }`;
  - `val climate = ClimateComposer.compose(ClimateCanInput(status.climateDirCode, status.climatePassengerDirCode, status.climateAutoCan1, status.frontDefrost, status.climateZoneSplit, status.climateTempDriverC, status.climateTempPassengerC), factoryClimate)`;
  - zone3 strip: `motion.animateVisibility(zone3ClimateContainer, climate.available, motionMode)`; temp texts `updateClimateText(tvZone3ClimL, ClimateComposer.tempLabel(climate.driverTemp))`, same right; `tvZone3ClimStatus.text = ClimateComposer.modeFlags(climate).joinToString(" · ").ifEmpty { climate.fanLevel?.let { "ВЕНТ. $it" } ?: "" }`; `pbZone3ClimFan.progress = (climate.fanLevel ?: 0).coerceIn(0, ClimateComposer.FAN_LEVEL_MAX)` (XML already max 12).
  - center: `motion.toggleNative(vehicleCenterPanel.findViewById(R.id.vehicleClimate), climate.available, metricMode, 180L)`; inside `if (climate.available)`:
    - temps via tempLabel;
    - `tvClimateModes.text = if (climate.powerOn == false) "Климат выключен" else listOfNotNull("AUTO".takeIf { climate.autoOn == true }, "A/C".takeIf { climate.acOn == true }, "ECO".takeIf { climate.ecoOn == true }, when (climate.zoneMode) { ZoneMode.ZONE -> "ZONE"; ZoneMode.DUAL -> "DUAL"; ZoneMode.SYNC -> "SYNC"; else -> null }, "Рециркуляция".takeIf { climate.recircOn == true }).joinToString("  ·  ")`;
    - `tvClimateStatus.text`: airflow part: when { driver==passenger -> driver; driver!=null&&passenger!=null -> "Вод.: $driver · Пасс.: $passenger"; else -> driver ?: passenger }, plus `"MAX".takeIf { climate.maxDefrost }`, `"Обогрев".takeIf { climate.rearDefrost == true }`, fan diff label `"Вент. ${factoryClimate?.fanLevel} / ${factoryClimate?.rightFanLevel}"` when `climate.fanSidesDiffer`; join " · ";
    - `pbClimateFan.visibility = if (climate.fanLevel != null && climate.powerOn != false) View.VISIBLE else View.GONE`; `progress = (climate.fanLevel ?: 0).coerceIn(0, ClimateComposer.FAN_LEVEL_MAX)`.
  - Remove now-unused private `climateLabel` (replaced by `ClimateComposer.tempLabel`).
- `overlay_vehicle_center.xml`: change `pbClimateFan` `android:max="5"` → `android:max="12"`.

- [ ] **Step 4: Run full `gradle --offline testDebugUnitTest`** — green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/climate/ClimateComposer.kt app/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt app/src/main/java/com/c207/drive/core/model/VehicleSignal.kt app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt app/src/main/java/com/c207/drive/vehicle/VehicleStatus.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/main/res/layout/overlay_vehicle_center.xml app/src/test/java/com/c207/drive/vehicle/RawCanC207DecoderTest.kt app/src/test/java/com/c207/drive/vehicle/VehicleStateRepositoryTest.kt app/src/test/java/com/c207/drive/ui/climate/ClimateComposerTest.kt
git commit -m "feat: combined climate model for both sides, AUTO/MAX/ZONE precedence and fan range"
```

---

### Task 9: Truthful HUD status chips (P1 #15)

**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/VehicleStatusChips.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Test: `app/src/test/java/com/c207/drive/ui/VehicleStatusChipsTest.kt`

**Interfaces:**
- Consumes: `VehicleStatus` (Task 7/8 fields included).
- Produces:
```kotlin
data class StatusChip(val label: String, val level: Int)
object VehicleStatusChips { fun build(status: VehicleStatus): List<StatusChip> }
```

- [ ] **Step 1: Write failing tests** `VehicleStatusChipsTest.kt` (use `VehicleStatus(speed = null, speedFromGps = false, rpm = null, ...)` named args):
```kotlin
@Test fun `economy off never shows SM and economy on shows E`()
// economyMode = false → labels contain no "S/M"; economyMode = true → "E" present

@Test fun `eco start stop label reflects the function being enabled`()
// ecoStartStop = true → "ECO Start/Stop" in labels, no "ECO Stop"

@Test fun `wiper stages are labelled as AUTO positions`()
// wiperStage = 2 → "Дворники AUTO 2"; wiperStage = null → no wiper chip

@Test fun `brake pedal stop lamps and hold are distinct`()
// holdActive=true, brakePedalCan1=true, brakeActive=true → "HOLD" present, "Тормоз" absent, "Стоп-сигналы" absent
// holdActive=false, brakePedalCan1=true, brakeActive=true → "Тормоз" present, no "Стоп-сигналы"
// holdActive=null, brakePedalCan1=false, brakeActive=true → "Стоп-сигналы" present, no "Тормоз"
// no "Тормоз CAN1" chip in any case

@Test fun `debug climate and gear pills are not part of HUD chips`()
// climateTempDriverC=21f, climateTempPassengerC=22f, climateAutoCan1=true, gearFromCan1="D"
// → labels contain none of "Клим.", "Передача"

@Test fun `ordinary chips keep their labels and levels`()
// parkGear=true → StatusChip("Ручник", 1); driverDoorOpen=true → StatusChip("Вод. дверь", 3);
// leftTurn=true → StatusChip("←", 2); passengerSeatbeltAlert=true → StatusChip("Ремень пасс.", 2)
```

- [ ] **Step 2: Run → FAIL** (unresolved).

- [ ] **Step 3: Implement**

- `VehicleStatusChips.build(status)`: port the `listOfNotNull(...)` currently in `MainActivity.renderVehicleState` lines ~4477–4523 into ordered `StatusChip`s with these edits:
  - remove `("S/M" to 1).takeIf { status.economyMode == false }`;
  - replace `("ECO Stop" to 1)` with `("ECO Start/Stop" to 1)`;
  - wipers: `status.wiperStage?.takeIf { it > 0 }?.let { "Дворники AUTO $it" to 1 }`;
  - brake trio: `("HOLD" to 2).takeIf { status.holdActive == true }`, `("Тормоз" to 1).takeIf { status.brakePedalCan1 == true && status.holdActive != true }`, `("Стоп-сигналы" to 1).takeIf { status.brakeActive == true && status.brakePedalCan1 != true }`; delete `("Тормоз" ... brakeActive ...)` and `("Тормоз CAN1" ...)` lines;
  - delete `climateTempDriverC`, `climateTempPassengerC`, `climateAutoCan1`, `gearFromCan1` chips;
  - keep everything else identical (engine pill logic, gear, lights, doors, PDC max, steering/gas, etc.).
- `MainActivity.renderVehicleState`: replace the `val statusSlots = listOfNotNull(...)` block with `val statusSlots = VehicleStatusChips.build(status).map { it.label to it.level }`; keep downstream `badges`, `tvZone3CanStatus`, `tvVehicleBadges`, `heroStatusSlots`, `pillKey`, `vehiclePillRow` code unchanged.

- [ ] **Step 4: Run full tests** — green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/VehicleStatusChips.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/ui/VehicleStatusChipsTest.kt
git commit -m "fix: truthful HUD status chips (no false S/M, ECO Start/Stop, wipers AUTO, brake meanings)"
```

---

### Task 10: Artwork mirrors/brake layers + steering threshold setting (P1 #13)

**Files:**
- Modify: `app/src/main/java/com/c207/drive/VehicleArtwork.kt`
- Modify: `app/src/main/java/com/c207/drive/DriveSettings.kt` (add `SteeringThresholdSteps`)
- Modify: `app/src/main/res/layout/overlay_settings_v3.xml` (add `btnSteeringThreshold`)
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Test: extend `app/src/test/java/com/c207/drive/VehicleArtworkTest.kt`, `app/src/test/java/com/c207/drive/DriveSettingsTest.kt`

**Interfaces:**
- Consumes: `VehicleStatus.mirrorsFolded`, `VehicleStatus.brakeActive`.
- Produces:
```kotlin
// DriveSettings.kt
object SteeringThresholdSteps {
    val STEPS: List<Int> = listOf(10, 15, 20, 25, 30, 45)
    fun next(currentDeg: Int): Int
}
```

- [ ] **Step 1: Write failing tests**

`VehicleArtworkTest.kt` additions:
```kotlin
@Test fun `from fills folded mirrors and brake lights into appearance layers`() {
    val status = VehicleStatus(speed = null, speedFromGps = false, rpm = null, mirrorsFolded = true, brakeActive = true)
    val appearance = VehicleAppearance.from(status)
    assertTrue(appearance.mirrorsFolded); assertTrue(appearance.brake)
    val side = appearance.layers(false)
    assertTrue("mirrors_folded" in side); assertTrue("brake" in side)
    assertTrue("mirrors_folded" in VehicleAppearance(mirrorsFolded = true).layers(true))
    assertFalse("mirrors_folded" in VehicleAppearance(mirrorsFolded = true, driver = true).layers(true))
}
```

`DriveSettingsTest.kt` addition:
```kotlin
@Test fun `steering threshold steps cycle and wrap`() {
    assertEquals(15, SteeringThresholdSteps.next(10))
    assertEquals(45, SteeringThresholdSteps.next(30))
    assertEquals(10, SteeringThresholdSteps.next(45))
    assertEquals(10, SteeringThresholdSteps.next(99))
}
```

- [ ] **Step 2: Run → FAIL** (missing fields/helper).

- [ ] **Step 3: Implement**

- `VehicleAppearance.from`: add `mirrorsFolded = status.mirrorsFolded == true`, `brake = status.brakeActive == true`.
- `SteeringThresholdSteps` at the top level of `DriveSettings.kt` (`next` returns `STEPS[(STEPS.indexOf(currentDeg) + 1) % STEPS.size]`; `indexOf` `-1` → `STEPS[0]`).
- `overlay_settings_v3.xml`: add a `Button` with `android:id="@+id/btnSteeringThreshold"` right after `btnToggleWheelArtwork`, copying the sibling button's layout/style attributes and a placeholder text `"Порог поворота руля"` (UTF-8).
- `MainActivity`:
  - add `private lateinit var btnSteeringThreshold: Button`, bind in `bindViews()`/`setupSettingsV3Listeners()` near `btnBlinkerSpeed` (`findViewById(R.id.btnSteeringThreshold)`);
  - in `setupSettingsV3Listeners` (near `btnToggleWheelArtwork`, ~line 2309): add
    ```kotlin
    btnSteeringThreshold.setOnClickListener {
        val next = SteeringThresholdSteps.next(settings.steeringThresholdDeg)
        settings = settings.copy(steeringThresholdDeg = next)
        settingsStore.save(settings)
        applyThemeAndLabels()
    }
    ```
    and delete the `btnToggleWheelArtwork.setOnLongClickListener { ... }` block (~lines 2313–2322); leave `btnToggleWheelArtwork.setOnClickListener` intact.
  - in `applyThemeAndLabels` near the `btnToggleWheelArtwork` label (~line 4077): `btnBlinkerSpeed`-style update `if (::btnSteeringThreshold.isInitialized) btnSteeringThreshold.text = "Порог поворота руля: ${settings.steeringThresholdDeg}°"`; `renderBlinker()` already refreshes artwork with the new threshold.

- [ ] **Step 4: Run full tests** — green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/VehicleArtwork.kt app/src/main/java/com/c207/drive/DriveSettings.kt app/src/main/res/layout/overlay_settings_v3.xml app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/VehicleArtworkTest.kt app/src/test/java/com/c207/drive/DriveSettingsTest.kt
git commit -m "feat: render folded mirrors and brake layers; expose steering threshold setting"
```

---

### Task 11: Minor review items — VIN stale fragments + exact oil service matching (P1 #1, #4)

**Files:**
- Modify: `app/src/main/java/com/c207/drive/vehicle/VinAccumulator.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/OwnerHistorySeed.kt`
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalDb.kt` (seed lookup)
- Test: extend `app/src/test/java/com/c207/drive/vehicle/VinAccumulatorTest.kt`
- Test: extend `app/src/test/java/com/c207/drive/journal/OwnerHistorySeedTest.kt`, `OwnerHistorySeedRepairTest.kt` (compile refs)
- Test: extend `app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt` (conditional)

**Interfaces:**
- Consumes: nothing new.
- Produces:
```kotlin
// VinAccumulator
class VinAccumulator(
    private val expectedSha256: String,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    companion object { const val STALE_FRAGMENT_MS = 500L }
}
// OwnerHistorySeed
data class SeedServiceUpdate(val serviceItemName: String, val dateIso: String, val odometerKm: Float)
const val OIL_SERVICE_ITEM_NAME = "Моторное масло и фильтр"
```

- [ ] **Step 1: Write failing tests**

`VinAccumulatorTest.kt` additions (synthetic VIN only):
```kotlin
@Test fun `stale partial fragments are discarded before a new group`() {
    var now = 1_000L
    val acc = VinAccumulator(VinAccumulator.sha256Hex("WDB12345678901234")) { now }
    assertNull(acc.onFragment(0, "WDB1234"))
    assertNull(acc.onFragment(1, "5678901"))
    now += VinAccumulator.STALE_FRAGMENT_MS + 1
    assertNull(acc.onFragment(2, "234"))          // old 0/1 discarded: incomplete
    assertNull(acc.onFragment(0, "WDB1234"))      // fresh same-time group
    assertEquals("WDB…901234", acc.onFragment(1, "5678901")!!.masked)
}
```
(Existing out-of-order 2→0→1 test stays unchanged and must pass via the default clock.)

`OwnerHistorySeedTest.kt`: replace `it.matchNameContains.contains("масло")` with `it.serviceItemName.contains("масло")`; add:
```kotlin
@Test fun `service update targets are exact default service item names`() {
    assertEquals("Моторное масло и фильтр", OwnerHistorySeed.serviceUpdates.first { it.serviceItemName.contains("масло") }.serviceItemName)
    val defaultNames = setOf("Моторное масло и фильтр", "Воздушный и салонный фильтры", "Тормозная жидкость",
        "Свечи зажигания (M276)", "Сезонный шиномонтаж", "Страховка (ОСАГО / КАСКО)")
    assertTrue(OwnerHistorySeed.serviceUpdates.all { it.serviceItemName in defaultNames })
}
```

Robolectric test (conditional) in `BoardJournalDbRobolectricTest.kt`:
```kotlin
@Test fun `seed updates only exact default service items and ignores decoy substring`() {
    // fresh DB: insert decoy ServiceItem(name = "Моторное масло премиум-дубль", category = "oil") via db.upsertServiceItem,
    // call db.seedOwnerHistoryIfEmpty(), then query service items:
    // - exact "Моторное масло и фильтр" lastDateMs/odometerKm set to 2025-08-21 / 113319
    // - decoy lastDateMs stays null
}
```

- [ ] **Step 2: Run → FAIL** (constructor arg / missing property).

- [ ] **Step 3: Implement**

- `VinAccumulator`: add `clockMs` param + `private var lastFragmentAtMs = Long.MIN_VALUE`; in `onFragment` after validation: `val now = clockMs(); if (lastFragmentAtMs != Long.MIN_VALUE && now - lastFragmentAtMs > STALE_FRAGMENT_MS) parts.fill(null); lastFragmentAtMs = now; parts[index] = text` then existing assembly/dedup.
- `OwnerHistorySeed`: rename `SeedServiceUpdate.matchNameContains` → `serviceItemName`; update the six values to the exact default names above; add `OIL_SERVICE_ITEM_NAME = "Моторное масло и фильтр"`; `legacyOilServiceItemDateMs`: `if (item.name != OIL_SERVICE_ITEM_NAME) return null`, `val upd = serviceUpdates.firstOrNull { it.serviceItemName == OIL_SERVICE_ITEM_NAME } ?: return null`.
- `BoardJournalDb.seedOwnerHistoryIfEmpty`: `val match = currentItems.firstOrNull { it.name == upd.serviceItemName } ?: return@forEach`.
- Fix compile references in `OwnerHistorySeedRepairTest.kt` if it names the old field (grep `matchNameContains`). Add test updates.

- [ ] **Step 4: Run full tests + Robolectric tests (if present)** — green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/vehicle/VinAccumulator.kt app/src/main/java/com/c207/drive/journal/OwnerHistorySeed.kt app/src/main/java/com/c207/drive/journal/BoardJournalDb.kt app/src/test/java/com/c207/drive/vehicle/VinAccumulatorTest.kt app/src/test/java/com/c207/drive/journal/OwnerHistorySeedTest.kt app/src/test/java/com/c207/drive/journal/OwnerHistorySeedRepairTest.kt app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt
git commit -m "fix: drop stale VIN fragments and match seeded service items by exact name"
```

---

### Task 12: Remove dead legacy code

**Files:**
- Delete: `app/src/main/java/com/c207/drive/NavigationHost.kt`
- Delete: `app/src/main/java/com/c207/drive/TelemetryResolver.kt`
- Delete: `app/src/test/java/com/c207/drive/TelemetryResolverTest.kt`
- Delete: `app/src/main/java/com/c207/drive/DisplayMetricsCalculator.kt`
- Delete: `app/src/test/java/com/c207/drive/DisplayMetricsCalculatorTest.kt`

**Interfaces:**
- Consumes: nothing. `TaskGeometryResolver.kt` stays (used by `FreeformTaskController`).

- [ ] **Step 1: Verify zero references**

Run: `Select-String -Path app/src -Include *.kt,*.xml -Recurse -Pattern 'NavigationHost|FreeformNavigationHost|TelemetryResolver|CanCarState|TelemetryState|DisplayMetricsCalculator'`.
Expected: matches only inside the five files to delete (and no `app/src/main` references).

- [ ] **Step 2: Delete and run tests**

Run: `git rm app/src/main/java/com/c207/drive/NavigationHost.kt app/src/main/java/com/c207/drive/TelemetryResolver.kt app/src/test/java/com/c207/drive/TelemetryResolverTest.kt app/src/main/java/com/c207/drive/DisplayMetricsCalculator.kt app/src/test/java/com/c207/drive/DisplayMetricsCalculatorTest.kt` then `gradle --offline testDebugUnitTest assembleDebug`.
Expected: BUILD SUCCESSFUL (test count drops only by the deleted tests).

- [ ] **Step 3: Commit**

```bash
git commit -m "chore: remove unused legacy navigation/telemetry helpers"
```

---

### Task 13: Move root-package files into feature packages

**Files (use `git mv`; update `package` lines and imports until compile is green):**
- `settings`: `DriveSettings.kt`, `DriveSettingsStore.kt`
- `catalog`: `AppDrawerCatalog.kt`, `CatalogPresentation.kt`
- `media`: `MediaSessionController.kt`, `MediaSessionMapper.kt`, `MusicNotificationListener.kt` (`MediaWakePlanner.kt` is already there)
- `telemetry`: `TelemetryController.kt`
- `ui/theme`: `CockpitThemeEngine.kt`, `CockpitMaterial.kt`, `CockpitBackdrop.kt`, `CommandBarGlass.kt`, `ControlGlass.kt`, `MediaGlassTrim.kt`
- `ui/panels`: `AdaptivePaneLayout.kt`, `DockSelectionIndicator.kt`, `GrandTouringMedia.kt`, `NavigationStandbyLayout.kt`, `ScenePickerLayout.kt`, `SecondaryPanels.kt`
- `ui/art`: `AlbumBackdrop.kt`, `CarRenderView.kt`, `VehicleArtwork.kt`
- `windowing`: `TaskGeometryResolver.kt`
- `vehicle`: `EventCenterBridge.kt`
- `system`: `DiagnosticsExporter.kt`
- Tests: `DriveSettingsTest.kt` → `settings/`; `AppDrawerCatalogTest.kt`, `AppCatalogSortTest.kt` → `catalog/`; `MediaSessionMapperTest.kt` → `media/`; `VehicleArtworkTest.kt` → `ui/art/`; `TaskGeometryResolverTest.kt` → `windowing/`.
- `com.c207.drive` root keeps only `MainActivity.kt` (plus subpackages).

**Interfaces:**
- All public class names unchanged; only packages change. `AndroidManifest.xml`: `<service android:name=".media.MusicNotificationListener" ...>`.

- [ ] **Step 1: Move with `git mv`**

Move each file to `app/src/main/java/com/c207/drive/<target>/<File>.kt` (tests to `app/src/test/java/com/c207/drive/<target>/`), then update the `package` declaration in each moved file and fix imports (compiler-driven; typical: `MainActivity`, `DriveSettingsStore`, `VehicleStateRepository`/tests need `com.c207.drive.settings.SpeedSource`, `DriveSettings`, `CockpitTheme`, `CockpitAppearance` imports; `MediaSessionController` imports `MusicNotificationListener`/`MediaSessionMapper` same package or none; `MainActivity` imports `MediaSessionController`, `MediaUiState`, `TelemetryController`, `DiagnosticsExporter`, `EventCenterBridge`, `VehicleAppearance`, `VehicleArtworkRenderer`, `CockpitThemeEngine`, `CommandBarGlass`, etc.).

- [ ] **Step 2: Build and run all tests**

Run: `gradle --offline testDebugUnitTest assembleDebug`.
Expected: BUILD SUCCESSFUL; same test count as end of Task 12. Also check `rg`/`Select-String` that no file still declares an old package for a moved file.

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "refactor: group root-package files into feature packages"
```

---

### Task 14: Platform build script, version 5.24, docs, final emulator smoke

**Files:**
- Create: `tools/build-platform-apk.ps1`
- Modify: `app/build.gradle.kts` (`versionName = "5.24"`)
- Create: `docs/ARCHITECTURE.md`
- Create: `docs/FOUNDATION_PHASE_RESULTS.md`
- Commit existing canonical logs: `docs/PROJECT_LOG_20261222.md`, `docs/PROJECT_LOG_ANTIGRAVITY_20261222.md`, `docs/PROJECT_LOG_CODEX_20261222.md`, `docs/PROJECT_LOG_MERGED_20261222.md`

**Interfaces:**
- Consumes: gradle, `local.properties` `sdk.dir`, `-PlatformKeyDir` (or env `C207_PLATFORM_KEY_DIR`) with `platform.pk8`/`platform.x509.pem`, `zipalign`/`apksigner` from `sdk\build-tools\<latest>` (fallback `$env:C207_BUILD_TOOLS`).
- Produces: signed APK at `-OutFile`, verified certificate SHA-256 `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`.

- [ ] **Step 1: Write `tools/build-platform-apk.ps1`**

```powershell
param(
    [Parameter(Mandatory = $true)][string]$OutFile,
    [string]$PlatformKeyDir = $env:C207_PLATFORM_KEY_DIR,
    [switch]$SkipTests
)
```
Behavior:
- Resolve repo root `Split-Path -Parent $PSScriptRoot`; SDK from `local.properties` `sdk.dir` (unescape `\\`) or `$env:ANDROID_HOME`; build-tools dir = highest version under `$sdk\build-tools` (or `$env:C207_BUILD_TOOLS`); verify `zipalign.exe`, `apksigner.bat` exist.
- Gradle from `$env:C207_GRADLE` or `Get-Command gradle.bat/gradle`; throw clear error if missing. `JAVA_HOME` must be set by caller if not inherited.
- Validate `$PlatformKeyDir` has `platform.pk8` and `platform.x509.pem`; throw a clear message otherwise.
- Run `& $gradle --offline clean testDebugUnitTest assembleDebug` (if `-SkipTests`, run `& $gradle --offline assembleDebug`), check `$LASTEXITCODE -eq 0`.
- Copy `app\build\outputs\apk\debug\app-debug.apk` to temp aligned file; `zipalign -p -f 4`; `apksigner sign --key ... --cert ... --out $out`.
- `apksigner verify --print-certs $out`, parse the `SHA-256 digest` line, require exact platform cert hash above, else throw; print out path, length and SHA-256.
- Resolve relative `$OutFile` against current location.

- [ ] **Step 2: Set versionName and write docs**

- `app/build.gradle.kts`: `versionName = "5.24"` (keep `versionCode = 2`).
- `docs/ARCHITECTURE.md`: layers and data flow (McuLogObserver coalescer → observations/deliver → `VehicleStateRepository`/`TelemetryController`/`BoardJournalService` → `VehicleStatus` → presenters/composers/chips → `MainActivity`; shell v3 → `CommandRouter` → window hosts; settings codec/store); list of new pure classes + test files; freshness rules; DB version 5 + backup compatibility; test instructions (JVM, Robolectric status from Task 1, emulator smoke); build/sign instructions (script + key location outside repo); "requires the car" checklist.
- `docs/FOUNDATION_PHASE_RESULTS.md`: commit list, P1 table (#5,#6,#7,#8,#9,#12,#13,#14,#15,#1,#4 → fix/test), test totals, Robolectric outcome, APK facts, emulator findings, deferred-to-car list, any deviations from plan.

- [ ] **Step 3: Commit docs and logs**

```bash
git add docs/ARCHITECTURE.md docs/PROJECT_LOG_20261222.md docs/PROJECT_LOG_ANTIGRAVITY_20261222.md docs/PROJECT_LOG_CODEX_20261222.md docs/PROJECT_LOG_MERGED_20261222.md
git commit -m "docs: commit canonical project logs and architecture overview"
```

- [ ] **Step 4: Run the build script**

Run:
```
powershell -ExecutionPolicy Bypass -File tools\build-platform-apk.ps1 -PlatformKeyDir "C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\aosp_key" -OutFile "E-Coupe-v5.24-foundation-platform.apk"
```
(with `JAVA_HOME`/gradle env as in Toolchain). Expected: BUILD SUCCESSFUL, printed certificate hash matches `c8a2e9bc…92ab8`, APK exists.

- [ ] **Step 5: Emulator smoke (`C207_GT7HPro`)**

- Start emulator: `emulator -avd C207_GT7HPro -no-snapshot-save` (background using SDK `emulator\emulator.exe`), wait `adb -s emulator-5554 wait-for-device` and `adb -s emulator-5554 shell getprop sys.boot_completed` == `1`.
- `adb -s emulator-5554 logcat -c`; `adb -s emulator-5554 install -r E-Coupe-v5.24-foundation-platform.apk`; `adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity`; `am force-stop` then start again (cold/warm).
- Check `adb -s emulator-5554 logcat -d -b crash` → empty; `adb -s emulator-5554 shell pidof com.c207.drive` non-empty.
- Capture screenshots to `screenshots_foundation/`: home cockpit, scene picker (tap "Сцена"), vehicle center (tap "Авто"), settings → "Оформление" (new steering threshold button), board journal. Use `adb exec-out screencap -p > file.png` and `uiautomator dump` to locate taps. If the emulator cannot boot after 2 attempts, record the exact error in `FOUNDATION_PHASE_RESULTS.md` as an open blocker; do not claim emulator verification.
- Also verify Task 1 fallback path if Robolectric failed: install over a v4 database state on emulator (previous APK absent — skip if not available) or at least open "Бортжурнал" once.

- [ ] **Step 6: Final commit**

```bash
git add app/build.gradle.kts tools/build-platform-apk.ps1 docs/FOUNDATION_PHASE_RESULTS.md
git commit -m "chore: v5.24 foundation build script and verification results"
```

Expected at end: `git status --short` clean, `gradle --offline testDebugUnitTest` green, signed APK `E-Coupe-v5.24-foundation-platform.apk` verified, emulator screenshots present, docs committed.
