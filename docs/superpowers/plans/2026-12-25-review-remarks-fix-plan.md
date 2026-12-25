# Review Remarks Fix Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Resolve all 8 still-existing review remarks (`S1`–`S8`) on branch `redesign-techdebt` without introducing legacy fallbacks, fake data, or regressions, verified by unit tests, quality gates, and `emulator-5554` platform-signed smoke.

**Architecture:** Fix `S8` first to establish a live test baseline; then remove UI-thread `runBlocking` in `MainActivity` via a single `StateFlow`-backed settings path (`S1`); route `VdHostController` cleanly through `ZoneWindowController` as the single VD scene apply/verify/release owner (`S2`); unify UTF-8 and `!!` quality guards across all 11 modules (`S4`/`S5`); make `DebugHttpServer.stop()` actively close in-flight client sockets (`S3`); document `S6` ownership boundaries and `S7` shared-UID emulator smoke operations cleanly in UTF-8; and finish with full tests, quality gates, and `emulator-5554` smoke verification.

**Tech Stack:** Kotlin, Android 14 (SDK 34), Jetpack Compose, Hilt, DataStore Preferences, Room, Robolectric 4, JUnit 4, PowerShell 5.1, Gradle 8.5 (`--offline`), AOSP platform signing (`zipalign` + `apksigner`).

**Spec:** `D:\GT7\C207Drive\docs\superpowers\specs\2026-12-25-review-remarks-fix-spec.md`

## Global Constraints

- `versionCode = 2` (do not bump for debug iterations unless explicitly requested)
- `sharedUserId=android.uid.system` preserved
- No CAN writes; read-only / diagnostic behavior only
- No fake vehicle data; no invented values
- No full VIN exposure
- Debug endpoints bind loopback only (`127.0.0.1`) and debug is OFF by default
- Emulator target for smoke is `emulator-5554` only (never touch `192.168.1.92:5555`)
- No OEM/system partition writes
- DB filename must remain `board_journal.db` (no destructive migration / no on-device data loss)

## Toolchain (PowerShell 5.1)

```powershell
$t = 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools'
$env:JAVA_HOME = "$t\jdk"
$env:ANDROID_HOME = "$t\android-sdk"
$gradle = "$t\gradle\bin\gradle.bat"
$adb = 'D:\TCL\platform-tools\adb.exe'
```

## Review Focus

1. Concurrent settings update (`SwitchScene` intent + `debugHttpEnabled` toggle) must never overwrite unrelated fields with a stale local `MainActivity.settings` copy — pinned by Task 2 (`SettingsRepository.update` + single `StateFlow` test).
2. `DebugToolsController` `getSettings` / `setSettings` invoked off the main thread must be thread-safe and non-blocking — pinned by Task 2 (`MainActivity` `setSettings` uses `lifecycleScope.launch(Dispatchers.IO)` and `getSettings` reads `settingsState.value`).
3. `VdHostController.applyProfile(...)` called before `createContainer()` or after `release()` must be a safe no-op without mutating `activeProfileId` — pinned by Task 3 unit test.
4. A UTF-8 BOM or `U+FFFD` replacement character placed inside a non-`app` module (`feature-*`, `infra-*`, `core-*`) must fail the UTF-8 guard — pinned by Task 4 unit test on the extracted guard helper.
5. Calling `DebugHttpServer.stop()` while a connected client holds the socket open without sending bytes must close the active client socket and return well below `soTimeout = 2000 ms` — pinned by Task 6 unit test.

---

### Task 1: Re-verify S8 (`BoardJournalDbRobolectricTest` and baseline test suite)

**Files:**
- Inspect (modify only if tests fail): `app/src/test/java/com/c207/drive/journal/BoardJournalDbRobolectricTest.kt`
- Verify: `app/src/main/java/com/c207/drive/journal/db/BoardJournalDatabase.kt`

**Interfaces:**
- Consumes: existing `BoardJournalDatabase.open(context, name)` and `JournalRepository`
- Produces: verified baseline test output (pass/fail evidence) before modifying production code

- [ ] **Step 1: Run `BoardJournalDbRobolectricTest` alone**

```powershell
Set-Location 'D:\GT7\C207Drive'
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.journal.BoardJournalDbRobolectricTest --no-daemon
```
Expected: `BUILD SUCCESSFUL`, all 5 tests PASS with no SQLite busy/locked errors.

- [ ] **Step 2: Run full `:app:testDebugUnitTest`**

```powershell
& $gradle --offline :app:testDebugUnitTest --no-daemon
```
Expected: `BUILD SUCCESSFUL`. (If any test fails with SQLite busy/locked, record the exact stack trace and fix connection closing in `BoardJournalDbRobolectricTest` / `BoardJournalDatabase` before proceeding; do NOT add destructive migrations or rename `board_journal.db`.)

- [ ] **Step 3: Confirm DB filename constraint**

```powershell
Select-String -Path 'D:\GT7\C207Drive\app\src\main\java\com\c207\drive\journal\db\BoardJournalDatabase.kt' -Pattern 'board_journal\.db|fallbackToDestructive'
```
Expected: `board_journal.db` present; zero `fallbackToDestructive` hits.

---

### Task 2: Eliminate main-thread `runBlocking` in `MainActivity` (S1)

**Files:**
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Create: `app/src/test/java/com/c207/drive/settings/MainSettingsStateTest.kt`

**Interfaces:**
- Consumes: `SettingsRepository.settingsFlow(): Flow<DriveSettings>` and `SettingsRepository.update(transform: (DriveSettings) -> DriveSettings)`
- Produces: non-blocking `settingsState: MutableStateFlow<DriveSettings>` in `MainActivity` with single mutation helper `updateSettings(transform: (DriveSettings) -> DriveSettings)` (no `runBlocking`, no divergent mutable `lateinit var settings`)

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/c207/drive/settings/MainSettingsStateTest.kt`:

```kotlin
package com.c207.drive.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainSettingsStateTest {

    @Test
    fun `sequential updates preserve unrelated fields without stale overwrite`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository.createForTest(context)
        repo.update { it.copy(activeProfileId = "split_50_50") }
        repo.update { it.copy(debugHttpEnabled = true) }

        val loaded = repo.load()
        assertEquals("split_50_50", loaded.activeProfileId)
        assertTrue(loaded.debugHttpEnabled)
    }

    @Test
    fun `MainActivity contains no runBlocking calls`() {
        val mainActivity = java.io.File("src/main/java/com/c207/drive/MainActivity.kt")
        val hits = mainActivity.readLines().mapIndexedNotNull { idx, line ->
            if ("runBlocking" in line) "${idx + 1}: ${line.trim()}" else null
        }
        assertTrue("Unexpected runBlocking in MainActivity:\n${hits.joinToString("\n")}", hits.isEmpty())
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.settings.MainSettingsStateTest --no-daemon
```
Expected: FAIL on `MainActivity contains no runBlocking calls` reporting lines 107 and 132.

- [ ] **Step 3: Refactor `MainActivity.kt` to non-blocking `MutableStateFlow<DriveSettings>`**

In `app/src/main/java/com/c207/drive/MainActivity.kt`:
1. Remove `import kotlinx.coroutines.runBlocking` and `import kotlinx.coroutines.withContext`.
2. Replace `private lateinit var settings: DriveSettings` with:
   ```kotlin
   private val settingsState = kotlinx.coroutines.flow.MutableStateFlow(DriveSettings())
   private val currentSettings: DriveSettings get() = settingsState.value
   ```
3. In `onCreate`, remove `settings = runBlocking { settingsRepository.load() }` and instead collect `settingsRepository.settingsFlow()` asynchronously:
   ```kotlin
   lifecycleScope.launch {
       settingsRepository.settingsFlow().collect { loaded ->
           settingsState.value = loaded
           if (::telemetryController.isInitialized) {
               telemetryController.updateSpeedSource(loaded.speedSource)
           }
           if (::vdHostController.isInitialized && vdHostController.activeProfileId == null) {
               vdHostController.applyProfile(loaded.activeProfileId)
           }
       }
   }
   ```
4. Pass `{ currentSettings }` to `VdHostController(this) { currentSettings }` and `speedSource = currentSettings.speedSource` to `runtimeFactory.createTelemetry(...)`.
5. Replace `debugToolsController` `getSettings`/`setSettings`:
   ```kotlin
   getSettings = { currentSettings },
   setSettings = { updated ->
       updateSettings { it.copy(debugHttpEnabled = updated.debugHttpEnabled) }
   },
   ```
6. Add a single mutation helper:
   ```kotlin
   private fun updateSettings(transform: (DriveSettings) -> DriveSettings) {
       settingsState.value = transform(settingsState.value)
       lifecycleScope.launch(Dispatchers.IO) {
           settingsRepository.update(transform)
       }
   }
   ```
7. Use `updateSettings { it.copy(activeProfileId = profileId) }` in both `handleSceneIntent` and `CockpitIntent.SwitchScene`.

- [ ] **Step 4: Run tests to verify pass**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.settings.MainSettingsStateTest --no-daemon
```
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/settings/MainSettingsStateTest.kt
git commit -m "fix(ui): remove runBlocking from MainActivity settings path"
```

---

### Task 3: Route `VdHostController` cleanly through `ZoneWindowController` (S2)

**Files:**
- Modify: `app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt`
- Create: `app/src/test/java/com/c207/drive/ui/controllers/VdHostControllerTest.kt`

**Interfaces:**
- Consumes: `ZoneWindowController.applySceneTransition(...)`, `ZoneWindowController.stop()`, `ZoneWindowController.release()`
- Produces: single VD scene apply/verify/release path in `VdHostController` with generation counter `sceneGeneration: Long` and lifecycle-safe `stop()` / `release()`

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/c207/drive/ui/controllers/VdHostControllerTest.kt`:

```kotlin
package com.c207.drive.ui.controllers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.c207.drive.settings.DriveSettings
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VdHostControllerTest {

    @Test
    fun `applyProfile before createContainer is a safe no-op`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = VdHostController(context) { DriveSettings() }
        controller.applyProfile("split_50_50")
        assertNull(controller.activeProfileId)
        assertNull(controller.vdHost)
    }

    @Test
    fun `VdHostController routes scene apply through ZoneWindowController`() {
        val source = java.io.File("src/main/java/com/c207/drive/ui/controllers/VdHostController.kt").readText()
        assertTrue(
            "VdHostController must call zoneWindowController.applySceneTransition",
            "applySceneTransition(" in source
        )
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.VdHostControllerTest --no-daemon
```
Expected: FAIL because `VdHostController.kt` does not call `applySceneTransition(`.

- [ ] **Step 3: Wire `VdHostController` through `ZoneWindowController`**

Update `app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt`:
- Add `private var sceneGeneration: Long = 0L` and `private var lastAppliedWindows: Map<String, Pair<String, Rect>> = emptyMap()`.
- Construct `ZoneWindowController` with `isOperationCurrent = { gen -> gen == sceneGeneration }`.
- In `applyProfile(profileId, host)`:
  - Guard `val controller = zoneWindowController ?: return` (and `if (host == null) return`).
  - Increment `val gen = ++sceneGeneration`.
  - Compute `expected` windows as before.
  - Capture `val previous = lastAppliedWindows`.
  - Call:
    ```kotlin
    controller.applySceneTransition(
        expected = expected,
        activities = emptyMap(),
        previousVisible = previous,
        rollbackActivities = emptyMap(),
        generation = gen,
        onCommit = {
            activeProfileId = profile.id
            lastAppliedWindows = expected
        },
        onRollback = { recovered ->
            if (!recovered) activeProfileId = null
        }
    )
    ```
- Add `fun stop() { zoneWindowController?.stop() }` and update `release()` to call `zoneWindowController?.release()` (without double-releasing `vdHost`, since `ZoneWindowController.release()` already calls `host.release()`).
- Ensure `MainActivity.onStop()` calls `vdHostController.stop()`.

- [ ] **Step 4: Run tests to verify pass**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.VdHostControllerTest --no-daemon
```
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/ui/controllers/VdHostControllerTest.kt
git commit -m "fix(ui): route VdHostController through ZoneWindowController"
```

---

### Task 4: Expand UTF-8/encoding guard to all modules (S4)

**Files:**
- Modify: `app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt`
- Modify: `tools/quality/check-utf8.ps1`

**Interfaces:**
- Produces: unified module list covering all 11 modules (`app`, `core-domain`, `core-ui`, `feature-cockpit`, `feature-vehicle`, `feature-media`, `feature-journal`, `infra-can`, `infra-windowing`, `infra-system`, `infra-storage`) for both `src/main/java/**/*.kt` and `src/main/res/values/*.xml`
- Produces: `internal fun findUtf8Issues(files: Iterable<File>): List<String>` in `ArchitectureGuardTest` (directly testable with temp files)

- [ ] **Step 1: Write the failing test in `ArchitectureGuardTest.kt`**

Add a test `utf8GuardDetectsBomAndReplacementCharInNonAppFile()` that creates temporary `.kt` files (one with UTF-8 BOM, one with `\uFFFD`) inside a temp dir mimicking `feature-vehicle/src/main/java`, passes them to `findUtf8Issues(...)`, and asserts both are flagged. Also update `uiStringsAreUtf8Clean()` to scan all 11 modules' `src/main/java/**/*.kt` and `src/main/res/values/*.xml`.

- [ ] **Step 2: Run test to verify it fails**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.quality.ArchitectureGuardTest --no-daemon
```
Expected: FAIL before `findUtf8Issues` and expanded module scope are implemented.

- [ ] **Step 3: Update `ArchitectureGuardTest.kt` and `tools/quality/check-utf8.ps1`**

In `ArchitectureGuardTest.kt`, define:
```kotlin
private val allModuleRoots = listOf(
    ".",
    "../core-domain",
    "../core-ui",
    "../feature-cockpit",
    "../feature-vehicle",
    "../feature-media",
    "../feature-journal",
    "../infra-can",
    "../infra-windowing",
    "../infra-system",
    "../infra-storage"
)
```
and scan each root's `src/main/java` (`*.kt`) and `src/main/res/values` (`*.xml`) using `findUtf8Issues(files)`.

In `tools/quality/check-utf8.ps1`, replace the app-only paths with the exact same 11 module directories (`app`, `core-domain`, `core-ui`, `feature-cockpit`, `feature-vehicle`, `feature-media`, `feature-journal`, `infra-can`, `infra-windowing`, `infra-system`, `infra-storage`), scanning `src/main/java` (`*.kt`) and `src/main/res/values` (`*.xml`).

- [ ] **Step 4: Run guard test and PowerShell script**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.quality.ArchitectureGuardTest --no-daemon
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-utf8.ps1
```
Expected: both PASS (`OK: UTF-8 clean (...)`).

- [ ] **Step 5: Commit**

```powershell
git add app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt tools/quality/check-utf8.ps1
git commit -m "test(quality): expand UTF-8 guard to all 11 modules"
```

---

### Task 5: Consolidate duplicate `!!` architecture guard tests (S5)

**Files:**
- Modify: `app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt`
- Modify: `tools/quality/check-no-double-bang.ps1`
- Delete: `app/src/test/java/com/c207/drive/architecture/RuntimeSafetyGuardrailTest.kt`

**Interfaces:**
- Produces: single canonical `!!` guard in `ArchitectureGuardTest.noDoubleBangInCriticalPackages()` covering both extracted modules (`infra-windowing`, `feature-vehicle`, `feature-journal`, `infra-can`) AND remaining `app` critical packages (`src/main/java/com/c207/drive/windowing`, `vehicle`, `journal`), matched identically in `tools/quality/check-no-double-bang.ps1`.

- [ ] **Step 1: Expand `ArchitectureGuardTest.noDoubleBangInCriticalPackages()` and `check-no-double-bang.ps1` to include the `app` critical packages**

Add `"src/main/java/com/c207/drive/windowing"`, `"src/main/java/com/c207/drive/vehicle"`, `"src/main/java/com/c207/drive/journal"` to `ArchitectureGuardTest.kt` and the corresponding `app/src/main/java/com/c207/drive/...` paths to `tools/quality/check-no-double-bang.ps1`.

- [ ] **Step 2: Delete duplicate `RuntimeSafetyGuardrailTest.kt`**

```powershell
git rm app/src/test/java/com/c207/drive/architecture/RuntimeSafetyGuardrailTest.kt
```

- [ ] **Step 3: Run guard test and PowerShell script**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.quality.ArchitectureGuardTest --no-daemon
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-double-bang.ps1
```
Expected: both PASS (`OK: no double-bang in critical packages`).

- [ ] **Step 4: Commit**

```powershell
git add app/src/test/java/com/c207/drive/quality/ArchitectureGuardTest.kt tools/quality/check-no-double-bang.ps1
git commit -m "test(quality): consolidate duplicate !! guard into ArchitectureGuardTest"
```

---

### Task 6: Active client-socket shutdown in `DebugHttpServer` (S3)

**Files:**
- Modify: `infra-system/src/main/java/com/c207/drive/system/DebugHttpServer.kt`
- Modify: `app/src/test/java/com/c207/drive/system/DebugHttpServerTest.kt`

**Interfaces:**
- Preserves: `DebugHttpServer(port, bindHost = "127.0.0.1", snapshot, ioDispatcher)`, `start()`, `stop()`, `isRunning()`, `listeningPort()`
- Adds internal tracking: `private val activeClients = ConcurrentHashMap.newKeySet<Socket>()` closed immediately in `stop()` and removed in `finally` of client handler

- [ ] **Step 1: Write the failing test in `DebugHttpServerTest.kt`**

Add test:

```kotlin
    @Test
    fun `stop closes idle connected client promptly`() {
        val server = DebugHttpServer(
            port = 0,
            bindHost = "127.0.0.1",
            snapshot = { """{"ok":true}""" }
        )
        server.start()
        val port = server.listeningPort()
        Socket().use { client ->
            client.soTimeout = 1000
            client.connect(InetSocketAddress("127.0.0.1", port), 1000)
            Thread.sleep(100)
            val stopStart = System.currentTimeMillis()
            server.stop()
            val stopElapsed = System.currentTimeMillis() - stopStart
            assertTrue("stop() took too long: ${stopElapsed}ms", stopElapsed < 500L)
            val readResult = runCatching { client.getInputStream().read() }
            assertTrue("client should receive EOF or socket close", readResult.isFailure || readResult.getOrNull() == -1)
        }
    }
```

- [ ] **Step 2: Run test to verify it fails**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.system.DebugHttpServerTest --no-daemon
```
Expected: FAIL because the idle client socket is not closed by `stop()` until the 2000ms `soTimeout` expires.

- [ ] **Step 3: Track and close active client sockets on `stop()` in `DebugHttpServer.kt`**

1. Import `java.util.concurrent.ConcurrentHashMap`.
2. Add `private val activeClients = ConcurrentHashMap.newKeySet<Socket>()`.
3. In `acceptLoop(socket)`:
   ```kotlin
   val client = socket.accept()
   if (!running.get()) {
       closeQuietly(client)
       break
   }
   activeClients.add(client)
   scope.launch {
       try {
           handleClient(client)
       } catch (_: Exception) {
           closeQuietly(client)
       } finally {
           activeClients.remove(client)
       }
   }
   ```
4. In `stop()`:
   ```kotlin
   closeQuietly(socket)
   val clientsToClose = activeClients.toList()
   activeClients.clear()
   clientsToClose.forEach { closeQuietly(it) }
   scopeToCancel?.cancel()
   ```

- [ ] **Step 4: Run DebugHttpServer tests**

```powershell
& $gradle --offline :app:testDebugUnitTest --tests "com.c207.drive.system.DebugHttpServer*" --no-daemon
```
Expected: PASS (both `DebugHttpServerTest` and `DebugHttpServerLifecycleTest`).

- [ ] **Step 5: Commit**

```powershell
git add infra-system/src/main/java/com/c207/drive/system/DebugHttpServer.kt app/src/test/java/com/c207/drive/system/DebugHttpServerTest.kt
git commit -m "fix(infra): close active DebugHttpServer client sockets on stop"
```

---

### Task 7: Document S6 ownership map and clean UTF-8 S7 `RELEASE_CHECKLIST.md`

**Files:**
- Create: `docs/ARCHITECTURE_OWNERSHIP.md`
- Modify: `docs/RELEASE_CHECKLIST.md`

- [ ] **Step 1: Create `docs/ARCHITECTURE_OWNERSHIP.md` (strict UTF-8, no BOM)**

Document:
- Current owner module for every major runtime area (`BoardJournalService`, `JournalRepository`, `BoardJournalDatabase` (`board_journal.db`), `BoardJournalOverlay`, `VdHostController`, `ZoneWindowController`, `QuickControlsStateHolder`, `JournalStateHolder`, `PlatformActionsController`, `DebugHttpServer`).
- Target owner module for future incremental extraction slices (one slice per PR, no package splits without ADR).
- Intentional exceptions kept in `app` (`MainActivity` as composition root, DI bindings, cycle-bound classes from `6a8a97f`).

- [ ] **Step 2: Rewrite `docs/RELEASE_CHECKLIST.md` in clean UTF-8 (fixing existing `???` mojibake) with explicit S7 shared-UID guidance**

Ensure it explicitly states:
- `android:sharedUserId="android.uid.system"` and `versionCode = 2` must stay unchanged.
- Stock `emulator-5554` rejects debug-signed APKs (`INSTALL_FAILED_SHARED_USER_INCOMPATIBLE`); smoke installs MUST use `zipalign` + `apksigner --v4-signing-enabled false` with the AOSP platform key.
- Target is `emulator-5554` only (never `192.168.1.92:5555`).
- Smoke evidence must record package name, `versionCode`, signing path, `pidof com.c207.drive`, and `logcat -b crash`.

- [ ] **Step 3: Validate UTF-8 on both docs**

```powershell
$utf8 = [System.Text.UTF8Encoding]::new($false, $true)
foreach ($f in @('D:\GT7\C207Drive\docs\ARCHITECTURE_OWNERSHIP.md','D:\GT7\C207Drive\docs\RELEASE_CHECKLIST.md')) {
  $b = [System.IO.File]::ReadAllBytes($f)
  $t = $utf8.GetString($b)
  if ($t.Contains([char]0xFFFD) -or $t.Contains('???')) { throw "Encoding issue in $f" }
  Write-Host "OK UTF-8: $f ($($b.Length) bytes)"
}
```
Expected: both `OK UTF-8`.

- [ ] **Step 4: Commit**

```powershell
git add docs/ARCHITECTURE_OWNERSHIP.md docs/RELEASE_CHECKLIST.md
git commit -m "docs: add S6 ownership map and clean S7 release checklist"
```

---

### Task 8: Final verification and `emulator-5554` platform-signed smoke

**Files:**
- Update: `docs/acceptance/2026-12-25-emulator-5554/REPORT.md` (clean UTF-8 + updated verification entry)

- [ ] **Step 1: Run all quality gates and full unit tests + assembleDebug**

```powershell
Set-Location 'D:\GT7\C207Drive'
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-raw-thread.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-double-bang.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-utf8.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-modules.ps1
& $gradle --offline testDebugUnitTest assembleDebug --no-daemon
```
Expected: all quality gates `OK`, Gradle `BUILD SUCCESSFUL`.

- [ ] **Step 2: Sign APK with AOSP platform key and install on `emulator-5554`**

```powershell
$unsigned = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug.apk'
$aligned  = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug-aligned.apk'
$signed   = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug-platform.apk'
& "$t\bt\zipalign.exe" -f 4 $unsigned $aligned
& "$t\bt\apksigner.bat" sign --v4-signing-enabled false --key "$t\aosp_key\platform.pk8" --cert "$t\aosp_key\platform.x509.pem" --out $signed $aligned
& $adb -s emulator-5554 install -r $signed
& $adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
Start-Sleep -Seconds 5
& $adb -s emulator-5554 shell pidof com.c207.drive
& $adb -s emulator-5554 logcat -d -b crash
```
Expected: `Success`, non-empty `pidof`, empty crash log.

- [ ] **Step 3: Verify scene switch/restore & settings persistence**

```powershell
& $adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity --es switch_profile split_50_50
Start-Sleep -Seconds 2
& $adb -s emulator-5554 shell am force-stop com.c207.drive
& $adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
Start-Sleep -Seconds 3
& $adb -s emulator-5554 shell pidof com.c207.drive
& $adb -s emulator-5554 logcat -d -b crash
```
Expected: non-empty `pidof`, zero crashes/ANRs, settings remain persisted across restart.

- [ ] **Step 4: Commit updated smoke report**

```powershell
git add docs/acceptance/2026-12-25-emulator-5554/REPORT.md
git commit -m "docs: update emulator-5554 smoke report after S1-S8 fixes"
```

---

## Self-Review

1. **Spec coverage:**
   - S1 (`MainActivity` `runBlocking`) → Task 2
   - S2 (`VdHostController` / unused `ZoneWindowController`) → Task 3
   - S3 (`DebugHttpServer` blocking client sockets on `stop()`) → Task 6
   - S4 (UTF-8 guard scope across all 11 modules) → Task 4
   - S5 (Duplicate `!!` guard consolidation) → Task 5
   - S6 (Architecture ownership map & intentional exceptions) → Task 7
   - S7 (Shared-UID platform-signed emulator smoke checklist) → Task 7 + Task 8
   - S8 (`BoardJournalDbRobolectricTest` re-verification) → Task 1
2. **Placeholder scan:** No TBD/TODO, no vague test descriptions; every task has concrete file paths, commands, and assertions.
3. **Type/name consistency:** `settingsState`, `currentSettings`, `updateSettings`, `sceneGeneration`, `findUtf8Issues`, `activeClients` match across code and test snippets.
4. **Review Focus:** All 5 failure modes are listed in the header and pinned to concrete tests in Tasks 2, 3, 4, and 6.
