# C207Drive Compose UI Parity & Upgrade Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Restore 100% visual and functional parity with the working `main` release (`8b17617` / `hu_v522_live.png`) — and upgrade it — entirely on top of the clean 11-module `redesign-techdebt` (`75e4aeb`) architecture using native Jetpack Compose MVI, zero stubs, zero lost features, and zero orphaned dead code.

**Architecture:** Keep the proven `redesign-techdebt` foundation (`:core-domain`, `:infra-can`, `:infra-storage`, `:infra-system`, `:infra-windowing`, Hilt DI, Room `board_journal.db`, DataStore `DriveSettings`, `VehicleSignalReducer` / `VehicleStateStore`, `DebugDiagnosticsOwner`). Build a complete luxury NTG/E-Coupe Compose design system in `:core-ui`, expand `CockpitUiState`/`CockpitReducer` to expose full `VehicleStatus`, `MediaUiState`, `AppDrawer`, `Scene`, `Journal`, and `Diagnostics` state, wire every orphaned engine (`MediaSessionController`, `MusicAutostartController`, `SettingsBackupManager`, `ZoneFrameOverlay`, `ZoneTransitionVeilOverlay`, `BoardJournalService`, `AppDrawerCatalog`), add confirmed Dec 22 C207 `CAN1` signals, and verify every single screen visually on `emulator-5554` with valid binary PNG screenshots.

**Tech Stack:** Kotlin 1.9.x, Android 14 (`compileSdk = 34`, `minSdk = 34`, `targetSdk = 34`), Jetpack Compose (unified BOM `2024.06.00`), Material 3, Coroutines/Flow/StateFlow, Hilt `2.51.1` (KSP), Room `2.6.1`, DataStore Preferences `1.1.1`, JUnit 4, Robolectric `4.12.2`, Turbine `1.0.0`, Compose UI Test.

**Spec:**
- [2026-12-24-redesign-techdebt-spec.md](file:///D:/GT7/C207Drive/docs/superpowers/specs/2026-12-24-redesign-techdebt-spec.md)
- Visual & functional baseline: `main` (`8b17617`) layouts/views and `hu_v522_live.png`
- Audit source: `code_review_redesign_techdebt.md`

---

## Global Constraints

- Work on a new branch `parity-compose-ui` created from `redesign-techdebt` (`75e4aeb`). Do **not** modify `main` (`8b17617`) or `redesign-techdebt` (`75e4aeb`) until full acceptance passes.
- Preserve `versionCode = 2`, `versionName = "5.29"`, `android:sharedUserId="android.uid.system"`, `DB_NAME = "board_journal.db"`. No destructive Room migrations.
- Strictly read-only CAN: zero `writeCan` / `sendCan` / `CanWrite` calls. Never invent or guess CAN signal semantics.
- `0x355.b1` is diagnostics-only (`Темп. 0x355.b1 (не КПП)`) — never displayed in the E-Coupe HUD or labeled as gearbox temperature.
- `0x355.b0` is primary coolant; `0x231.b1` is secondary/fallback coolant only.
- Fuel model is explicit 66 L (`showFuelLiters: Boolean = false` default `%`), persisted in DataStore and backup/restore.
- `LIM` semantics are mode labels (`Режим LIM` / `Режим TEMPO`), never activation labels.
- Debug HTTP/NDJSON binds only to `127.0.0.1`, OFF by default, app-level lifecycle owner.
- All `src/main/java/**/*.kt`, `src/main/kotlin/**/*.kt`, and `src/main/res/values/*.xml` stay clean UTF-8 **without BOM**, no `U+FFFD`.
- Zero raw `Thread` / `HandlerThread` in scanned main sources; zero `!!` in critical modules (`infra-windowing`, `feature-vehicle`, `feature-journal`, `infra-can`).
- Emulator verification targets **`emulator-5554` only** (never `192.168.1.92:5555`). Real HU is `172.16.6.2:5555` only when explicitly online.
- Screenshots must be saved as valid binary PNGs (PNG magic `89 50 4E 47 0D 0A 1A 0A`) via `adb exec-out screencap -p` into a binary stream (never PowerShell 5.1 `>` text redirect).
- Do not echo street names, full VINs, WireGuard keys, or callback URLs into logs, UI, or docs.

## Review Focus

1. **DAY appearance & accent contrast:** When `DriveSettings.cockpitAppearance == CockpitAppearance.DAY` (or `AUTO` resolves to day), Compose must render `lightColorScheme` with dark readable ink (`#27303A`) on light glass (`#E4E8E8`/`#F0F2F1`), never white-on-light or dark-locked `darkColorScheme`. -> Pinned in **Task 2**.
2. **VD geometry mismatch inside adaptive layout:** When `VdZoneHostView` sits inside the left/split zone beside `Media` and `E-Coupe` below the top `CommandBar`, `VdHostController` must size VirtualDisplays from the measured container width/height (not full physical `displayMetrics`), and must ignore zero-sized pre-layout callbacks without crashing. -> Pinned in **Task 4**.
3. **Media notification permission denied / no active session:** On fresh install or when `NotificationListenerService` permission is absent, `MediaCompanion` must render a clean Russian empty/permission prompt (with a one-tap button to open listener settings) and must never throw `SecurityException` or show stale cover art. -> Pinned in **Task 7**.
4. **Settings backup import with corrupt/partial JSON:** Importing malformed JSON, empty string, or old `schemaVersion` via `SettingsBackupManager` must preserve current `DriveSettings` without crashing, and report an explicit Russian success/error banner. -> Pinned in **Task 11**.
5. **Journal tab switch & empty DB state:** Switching across all Journal tabs (`Обзор`, `Текущая`, `Поездки`, `Графики`, `Расходы`, `Шины`, `Сигналы`) must render distinct, meaningful content for each tab and graceful empty states (`Нет поездок`, `Нет данных`) without `NoSuchElementException` / divide-by-zero on empty lists. -> Pinned in **Task 12**.

## Toolchain & Verification Commands (Windows PowerShell 5.1)

```powershell
$t = 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools'
$env:JAVA_HOME = "$t\jdk"
$env:ANDROID_HOME = "$t\android-sdk"
$gradle = "$t\gradle\bin\gradle.bat"
$adb = 'D:\TCL\platform-tools\adb.exe'

# Quality gates
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-raw-thread.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-double-bang.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-utf8.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-modules.ps1

# Unit tests (specific or full)
& $gradle --offline :app:testDebugUnitTest --tests <FQCN> --no-daemon
& $gradle --offline testDebugUnitTest --no-daemon

# Build + Platform Sign + Install on emulator-5554
& $gradle --offline :app:assembleDebug -x lint -x lintVitalAnalyzeRelease -x extractDebugAnnotations --no-daemon
$unsigned = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug.apk'
$aligned  = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug-aligned.apk'
$signed   = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug-platform.apk'
& "$t\bt\zipalign.exe" -p -f 4 $unsigned $aligned
& "$t\bt\apksigner.bat" sign --v4-signing-enabled false --key "$t\aosp_key\platform.pk8" --cert "$t\aosp_key\platform.x509.pem" --out $signed $aligned
& $adb -s emulator-5554 install -r $signed

# Binary PNG screenshot helper (PowerShell 5.1 safe)
function Save-EmulatorPng([string]$OutPath) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $adb
    $psi.Arguments = "-s emulator-5554 exec-out screencap -p"
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $p = [System.Diagnostics.Process]::Start($psi)
    $fs = [System.IO.File]::Create($OutPath)
    $p.StandardOutput.BaseStream.CopyTo($fs)
    $fs.Close()
    $p.WaitForExit()
}
```

## File Structure Map

| Module | File(s) | Responsibility |
|---|---|---|
| `core-ui` | `ui/compose/theme/CockpitDesignTokens.kt` | Exact NTG Amber / AMG Ice / Polar White / Day / Night color, spacing, corner, border tokens |
| `core-ui` | `ui/compose/components/CockpitPrimitives.kt` | `CockpitGlassCard`, `GoldWaveDivider`, `LuxuryPillButton`, `CockpitIconButton`, `MetricTile` |
| `feature-cockpit` | `ui/compose/theme/CockpitComposeTheme.kt` | Fixed `lightColorScheme`/`darkColorScheme` theme consuming `DriveSettings` |
| `feature-cockpit` | `ui/compose/cockpit/CockpitModels.kt` | Full `CockpitPanel`, `ECoupeUiModel`, `ClimateUiModel`, `MediaCardUiState`, `DiagnosticsUiState`, `JournalTab`, `WorkspaceStudioUiState`, `AppDrawerUiState` |
| `feature-cockpit` | `ui/compose/cockpit/CockpitReducer.kt` | Pure reducer mapping `VehicleState` + `VehicleStatus` + `DriveSettings` + `MediaUiState` + `JournalSummarySnapshot` + overlays → Russian UI state |
| `feature-cockpit` | `ui/compose/cockpit/CockpitViewModel.kt` | Full MVI state holder combining vehicle, settings, media, quick controls, journal, drawer, scene |
| `feature-cockpit` | `ui/compose/cockpit/components/CommandBar.kt` | Top bar (`←`, `Приложения`, `Сцена`, clock/speed, `COMAND`, `Управление`, `E COUPÉ`) with golden wave bezel |
| `feature-cockpit` | `ui/compose/cockpit/components/ECoupeWidget.kt` | Full luxury E-Coupe card (RPM arc with ticks/redline, speed, gear, outside temp, warnings, 4 tiles, climate strip, C207 artwork interop, odometer/trip) |
| `feature-cockpit` | `ui/compose/cockpit/components/ClimateStrip.kt` | Dual-zone climate UI consuming `ClimateState` / `ClimateComposer` |
| `feature-cockpit` | `ui/compose/cockpit/components/MediaCompanionCard.kt` | Full media card (album art + blurred backdrop, title/artist, progress, gold Play/Pause, Prev/Next, Like/Dislike, empty/permission prompt) |
| `feature-cockpit` | `ui/compose/cockpit/components/NavigationStandbyCard.kt` | Standby view for empty/unlaunched navigation zone |
| `feature-cockpit` | `ui/compose/cockpit/CockpitApp.kt` | Adaptive 3-zone / 2-zone / fullscreen cockpit shell + overlay host |
| `feature-cockpit` | `ui/compose/drawer/AppDrawerOverlay.kt` | App catalog (`FAV/FREQ/RECENT/ALPHA`), categories, search, target-zone launch |
| `feature-cockpit` | `ui/compose/menus/StartMenuOverlay.kt` | Quick start menu & mode launcher |
| `feature-cockpit` | `ui/compose/scenes/ScenePickerOverlay.kt` | Visual scene preset selector (`city_70_30`, `split_50_50`, `info_50_25_25`, `focus_100`, `media_100`, `custom_split`) |
| `feature-cockpit` | `ui/compose/scenes/WorkspaceStudioOverlay.kt` | Interactive split ratio slider, zone order swap, per-scene app assignment |
| `feature-cockpit` | `ui/compose/scenes/ZoneActionsOverlay.kt` | Per-zone quick actions (swap app, focus, fullscreen, hide/restore) |
| `feature-cockpit` | `ui/compose/scenes/AppTargetPickerOverlay.kt` | Pick target app for nav/media/zone slot |
| `feature-cockpit` | `ui/compose/menus/NightDriveOverlay.kt` | Low-glare night drive dimmed overlay |
| `feature-cockpit` | `ui/compose/menus/VehicleCenterOverlay.kt` | Vehicle center / COMAND hub |
| `feature-cockpit` | `ui/compose/settings/SettingsScreen.kt` | Full editable settings (all `DriveSettings` groups + `ThemePreviewCard` + backup export/import) |
| `feature-cockpit` | `ui/compose/settings/ThemePreviewCard.kt` | Live preview of theme/appearance/accent |
| `feature-cockpit` | `ui/compose/quickcontrols/QuickControlsSheet.kt` | Styled quick controls (brightness, screen off, night drive, HU/all settings, Wi-Fi ADB, preferred Wi-Fi) |
| `feature-cockpit` | `ui/compose/diagnostics/DiagnosticsScreen.kt` | Complete CAN/telemetry/source/freshness/EventService/VD diagnostics + live event log |
| `feature-cockpit` | `ui/compose/journal/JournalOverlay.kt` | Real multi-tab Board Journal (`Обзор`, `Текущая`, `Поездки`, `Графики`, `Расходы`, `Шины`, `Сигналы`), 0–100 timer, export JSON/CSV |
| `app` | `ui/controllers/VdHostController.kt` | Measured container bounds, `ZoneFrameOverlay`, `ZoneTransitionVeilOverlay`, safe profile ordering |
| `app` | `MainActivity.kt` | Thin composition root wiring Hilt deps, `MediaAutostartCoordinator`, `MediaSessionController`, `SettingsBackupManager`, `CockpitComposeTheme(settings)`, `CockpitApp` |
| `infra-can` | `vehicle/RawCanC207Decoder.kt` | Dec 22 confirmed `CAN1` signals (`0x02ee` PDC, `0x0180`/`0x0181` ESP, `0x034d` sunroof, `0x0069.b1` auto high beam, `0x0045.b0` LIM, `0x010d` windows) |

---

### Task 1: Branch Setup & Compose BOM Alignment

**Files:**
- Modify: `app/build.gradle.kts:69-88`
- Modify: `core-ui/build.gradle.kts:26-34`
- Modify: `feature-cockpit/build.gradle.kts:40-45`

**Interfaces:**
- Produces: new git branch `parity-compose-ui` from `75e4aeb`; unified Compose BOM across `app`, `core-ui`, and `feature-cockpit`.

- [ ] **Step 1: Create branch `parity-compose-ui`**

Run: `Set-Location D:\GT7\C207Drive; git checkout -b parity-compose-ui redesign-techdebt`
Expected: `Switched to a new branch 'parity-compose-ui'`

- [ ] **Step 2: Check which Compose BOM version is cached locally**

Run: `Get-ChildItem "$env:USERPROFILE\.gradle\caches\modules-2\files-2.1\androidx.compose\compose-bom" -Name -ErrorAction SilentlyContinue`
Expected: Lists cached BOM versions (e.g., `2024.02.01`, `2024.06.00`). Pick the newest available (prefer `2024.06.00`, falling back to downloading if online or `2024.02.01` if strictly offline).

- [ ] **Step 3: Align Compose BOM in `app/build.gradle.kts`, `core-ui/build.gradle.kts`, `feature-cockpit/build.gradle.kts`**

Ensure `implementation(platform("androidx.compose:compose-bom:<chosen>"))` and `androidTestImplementation(platform("androidx.compose:compose-bom:<chosen>"))` match across all three files so `ui-test-junit4` and runtime Compose never diverge.

- [ ] **Step 4: Verify compilation**

Run: `& $gradle --offline :app:testDebugUnitTest :app:assembleDebug -x lint -x lintVitalAnalyzeRelease -x extractDebugAnnotations --no-daemon`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit**

```bash
git add app/build.gradle.kts core-ui/build.gradle.kts feature-cockpit/build.gradle.kts
git commit -m "build: align compose BOM across modules on parity-compose-ui"
```

---

### Task 2: Core UI Design System & Fixed `CockpitComposeTheme`

**Files:**
- Create: `core-ui/src/main/java/com/c207/drive/ui/compose/theme/CockpitDesignTokens.kt`
- Create: `core-ui/src/main/java/com/c207/drive/ui/compose/components/CockpitPrimitives.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/theme/CockpitComposeTheme.kt`
- Test: `feature-cockpit/src/test/java/com/c207/drive/ui/compose/theme/CockpitComposeThemeTest.kt`

**Interfaces:**
- Produces:
  - `data class CockpitPalette(val background: Color, val surface: Color, val surfaceElevated: Color, val panel: Color, val glassBorder: Color, val goldAccent: Color, val goldGlow: Color, val redline: Color, val warning: Color, val textPrimary: Color, val textSecondary: Color, val textMuted: Color, val isDay: Boolean)`
  - `val LocalCockpitPalette = staticCompositionLocalOf { CockpitDesignTokens.nightPalette(AccentTheme.NTG_AMBER) }`
  - `@Composable fun CockpitGlassCard(modifier: Modifier = Modifier, cornerRadius: Dp = 18.dp, highlighted: Boolean = false, content: @Composable ColumnScope.() -> Unit)`
  - `@Composable fun LuxuryPillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false, leadingIcon: (@Composable () -> Unit)? = null)`
  - `@Composable fun GoldWaveDivider(modifier: Modifier = Modifier)`
  - `fun resolveCockpitPalette(theme: CockpitTheme, appearance: CockpitAppearance, accent: AccentTheme, systemIsDark: Boolean): CockpitPalette`

- [ ] **Step 1: Write failing unit test (including Review Focus #1 — DAY light palette & accent override)**

```kotlin
class CockpitComposeThemeTest {
    @Test
    fun dayAppearance_usesLightBackgroundAndDarkInk() {
        val p = resolveCockpitPalette(CockpitTheme.CLASSIC, CockpitAppearance.DAY, AccentTheme.NTG_AMBER, systemIsDark = true)
        assertFalse(p.isDay.not())
        assertEquals(Color(0xFFDBE0E2), p.background)
        assertEquals(Color(0xFF27303A), p.textPrimary)
        assertEquals(Color(0xFF765B34), p.goldAccent)
    }

    @Test
    fun nightAppearance_usesExplicitAccentWhenNotDefaultAmber() {
        val p = resolveCockpitPalette(CockpitTheme.CLASSIC, CockpitAppearance.NIGHT, AccentTheme.AMG_ICE, systemIsDark = false)
        assertFalse(p.isDay)
        assertEquals(Color(0xFF8EAECF), p.goldAccent)
    }

    @Test
    fun autoAppearance_followsSystemDarkFlag() {
        assertTrue(resolveCockpitPalette(CockpitTheme.CLASSIC, CockpitAppearance.AUTO, AccentTheme.NTG_AMBER, systemIsDark = false).isDay)
        assertFalse(resolveCockpitPalette(CockpitTheme.CLASSIC, CockpitAppearance.AUTO, AccentTheme.NTG_AMBER, systemIsDark = true).isDay)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle --offline :feature-cockpit:testDebugUnitTest --tests com.c207.drive.ui.compose.theme.CockpitComposeThemeTest --no-daemon`
Expected: FAIL (`Unresolved reference: resolveCockpitPalette`)

- [ ] **Step 3: Implement `CockpitDesignTokens.kt`, `CockpitPrimitives.kt`, and fix `CockpitComposeTheme.kt`**

Ensure `CockpitComposeTheme` uses `lightColorScheme(...)` when `palette.isDay` and `darkColorScheme(...)` otherwise, and provides `LocalCockpitPalette` via `CompositionLocalProvider`. Match exact luxury palette from `hu_v522_live.png` (`#090A0C` bg, `#141416` panel, `#C4A77A`/`#E0BD87` champagne gold, `#48433C` hairline border, `#D46D66` redline, `#E6AD58` amber warning).

- [ ] **Step 4: Run test to verify it passes**

Run: `& $gradle --offline :feature-cockpit:testDebugUnitTest --tests com.c207.drive.ui.compose.theme.CockpitComposeThemeTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add core-ui feature-cockpit
git commit -m "feat(ui): add luxury cockpit design tokens, glass primitives, and DAY/NIGHT theme"
```

---

### Task 3: Expand `CockpitModels` & `CockpitReducer` (Full Telemetry, Russian Labels, Overlays)

**Files:**
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitModels.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitReducer.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitViewModel.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/cockpit/CockpitReducerTest.kt`

**Interfaces:**
- Expands `CockpitPanel` to: `NONE, QUICK_CONTROLS, SETTINGS, JOURNAL, DIAGNOSTICS, APP_DRAWER, START_MENU, SCENE_PICKER, WORKSPACE_STUDIO, ZONE_ACTIONS, APP_TARGET_PICKER, NIGHT_DRIVE, VEHICLE_CENTER`
- Expands `ECoupeUiModel` with: `gearLabel`, `outsideTempText`, `batteryVoltageText`, `fuelPercent`, `fuelLiters`, `odometerText`, `tripText`, `warnings: List<String>`, `leftTurn`, `rightTurn`, `holdActive`, `ecoActive`, `pdcOff`, `autoHighBeam`, `sunroofState`, `driverDoorOpen`, `passengerDoorOpen`, `hoodOpen`, `trunkOpen`, `windowsOpenCount`, `climate: ClimateUiModel`, `gearboxTempC: Int? = null` (always null).
- Fixes `limLabel`: `"Режим LIM"` / `"Режим TEMPO"` / `""` (never English `"mode LIM"`).
- Expands `CockpitIntent` with: `TogglePlayPause`, `MediaNext`, `MediaPrevious`, `MediaLike`, `MediaDislike`, `OpenMediaApp`, `OpenNotificationListenerSettings`, `LaunchApp(pkg, zoneId)`, `UpdateSettings((DriveSettings) -> DriveSettings)`, `ExportSettingsBackup`, `ImportSettingsBackup(json)`, `SetCustomPrimaryPercent(percent)`, `SwapSceneZones(sceneId)`, `SetSceneApp(sceneId, navPkg, mediaPkg)`, `SelectJournalTab(JournalTab)`, `ResetTrip`, `OpenZoneActions(zoneId)`.

- [ ] **Step 1: Write failing tests for Russian `LIM/TEMPO`, warnings, climate, fuel toggle, `0x355.b1` exclusion**

Assert:
- `limActive = valid(true)` → `"Режим LIM"`, `valid(false)` → `"Режим TEMPO"`, unavailable → `""`
- `showFuelLiters = false` → `"83%"`, `true` → `"55 л"`
- `diagnostics.items` contains `0x355.b1` labeled `"Темп. 0x355.b1 (не КПП)"` with `diagnosticOnly = true`
- `ecoupe.gearboxTempC == null`
- `outsideTempC = 4.5f` → `"4.5°"`, `batteryVoltage = 14.8f` → `"14.8В"`, `seatbeltAlert = true` → warnings contains `"РЕМЕНЬ"`

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.compose.cockpit.CockpitReducerTest --no-daemon`
Expected: FAIL

- [ ] **Step 3: Implement expanded `CockpitModels.kt`, `CockpitReducer.kt`, and `CockpitViewModel.kt`**

Keep `CockpitReducer.reduce(...)` pure (no Android imports except formatting helpers from `core-ui`/`core-domain`). Wire `MediaUiState` flow into `CockpitViewModel` via `CockpitMediaSource` interface.

- [ ] **Step 4: Run tests**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.compose.cockpit.* --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature-cockpit app/src/test
git commit -m "feat(cockpit): expand MVI models and reducer with full telemetry and Russian labels"
```

---

### Task 4: Fix `VdHostController`, Zone Overlays, and `MainActivity` Wiring Bugs

**Files:**
- Modify: `app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/VdHostControllerTest.kt`

**Interfaces:**
- Produces: `VdHostController.onContainerResized(widthPx: Int, heightPx: Int)` computing VD zone rects from measured container dimensions (safe no-op when `widthPx <= 0 || heightPx <= 0`); attaches `ZoneFrameOverlay` and `ZoneTransitionVeilOverlay`; tracks `pendingProfileId` so `applyProfile` called before `createContainer()` applies cleanly once mounted.
- Fixes in `MainActivity.kt`:
  - Pass `settingsState` theme/appearance/accent into `CockpitComposeTheme`.
  - Wire `diagnosticsEventsSupplier` to a real bounded ring buffer of recent telemetry/lifecycle events (never `{ "" }`).
  - Pass feedback toast/snackbar callback to `boardJournalServiceInjected.calibrateTpms { msg -> ... }`.
  - Wire `settingsBackupManager` (no unused injection).

- [ ] **Step 1: Write failing unit tests (including Review Focus #2 — zero & measured container bounds)**

Test:
- `applyProfile` called before `createContainer` stores `pendingProfileId`.
- `onContainerResized(0, 0)` does not crash or emit zero-sized rects.
- `computeZoneRects("city_70_30", 1200, 760)` returns left rect width `840` (`70%`), height `760` — not full screen `displayMetrics`.

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.VdHostControllerTest --no-daemon`
Expected: FAIL

- [ ] **Step 3: Implement `VdHostController` measured bounds + overlays and `MainActivity` wiring fixes**

- [ ] **Step 4: Run test**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.VdHostControllerTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/ui/controllers/VdHostControllerTest.kt
git commit -m "fix(windowing): use measured VD container bounds and attach frame/veil overlays"
```

---

### Task 5: Luxury `CommandBar` & Adaptive 3-Zone `CockpitApp` Layout

**Files:**
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/components/CommandBar.kt`
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/components/NavigationStandbyCard.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitApp.kt`
- Reference: `git show main:app/src/main/res/layout/view_shell_dock.xml` and `hu_v522_live.png`

- [ ] **Step 1: Implement `CommandBar.kt`**

Left group: `←` (back/close overlay or focus), `Приложения` (opens `APP_DRAWER`), `Сцена` (opens `SCENE_PICKER`).  
Center: sculpted golden wave bezel (`Canvas` bezier curves mirroring `hu_v522_live.png`) with live clock `HH:mm` (or speed when `clockShowsSpeed = true`).  
Right group: `COMAND` (opens `VEHICLE_CENTER`), `Управление` (opens `QUICK_CONTROLS`), `E COUPÉ` pill (opens `JOURNAL` / `SETTINGS` or toggles focus). Active panel gets gold glow ring.

- [ ] **Step 2: Implement `NavigationStandbyCard.kt`**

Matches `view_navigation_standby.xml` — dark glass chamfered card with `Запустить навигацию`, current scene badge, and quick app launch buttons when VD zone is empty.

- [ ] **Step 3: Rebuild `CockpitApp.kt` as the adaptive 3-zone / 2-zone / fullscreen shell**

- Top: `CommandBar` (`height = 68.dp` on `2400×896`).
- Body (`Row` with `12.dp` spacing and `12.dp` padding):
  - Zone 1 (VD / Nav): `VdZoneHostView` wrapped in rounded gold-bordered container (`weight` from active `WorkspaceProfile`, e.g., `0.50f`–`0.70f`), with `onGloballyPositioned` reporting size to `VdHostController`.
  - Zone 2 (Media): `MediaCompanionCard` (`weight = 0.25f`–`0.28f` in split/city modes).
  - Zone 3 (E-Coupe): `ECoupeWidget` (`weight = 0.25f`–`0.28f`).
- Overlay layer (`Box` animated `AnimatedVisibility`): renders active `CockpitPanel` (`APP_DRAWER`, `START_MENU`, `SCENE_PICKER`, `WORKSPACE_STUDIO`, `ZONE_ACTIONS`, `APP_TARGET_PICKER`, `NIGHT_DRIVE`, `VEHICLE_CENTER`, `QUICK_CONTROLS`, `SETTINGS`, `JOURNAL`, `DIAGNOSTICS`) over dimmed glass scrim.

- [ ] **Step 4: Compile & test**

Run: `& $gradle --offline :feature-cockpit:compileDebugKotlin :app:testDebugUnitTest --tests com.c207.drive.ui.compose.cockpit.* --no-daemon`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit**

```bash
git add feature-cockpit
git commit -m "feat(ui): restore luxury CommandBar and adaptive 3-zone CockpitApp shell"
```

---

### Task 6: Full-Parity `ECoupeWidget` & `ClimateStrip` (with C207 Car Artwork)

**Files:**
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/components/ClimateStrip.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/components/ECoupeWidget.kt`
- Reference: `git show main:app/src/main/java/com/c207/drive/ui/SportCockpitView.kt`, `git show main:app/src/main/java/com/c207/drive/ui/MiniCockpitWidgetView.kt`, `core-ui/.../CarRenderView.kt`, `core-ui/.../VehicleArtwork.kt`, `core-ui/.../ClimateComposer.kt`

- [ ] **Step 1: Implement `ClimateStrip.kt`**

Renders driver temp (`20°`), center status (`AC · AUTO`, 5-step fan bar `max = 5`, airflow mode icon, `MAX`, `ZONE`, seat heat/vent indicators for driver & passenger), passenger temp (`20°`). Uses `--` gracefully when unavailable.

- [ ] **Step 2: Upgrade `ECoupeWidget.kt` to match `hu_v522_live.png`**

Top row: outside temp (`4.5°`), warning pill (`РЕМЕНЬ`, `HOLD`, `ECO`, `ESP OFF`, `PDC OFF`, door/hood/trunk), live RPM label (`613 об/м`).  
Center gauge: sweeping champagne-gold RPM arc with tick marks & redline segment, italic speed (`0` + `км/ч`), gear letter (`P/R/N/D/M` in gold).  
4 metric tiles: `ОЖ`, `АКБ`, `БАК` (`testTag("fuel_toggle")`, clickable `%`/`л`), `ЗАПАС` (marked `~` when estimated).  
Climate strip: `ClimateStrip(state.climate)`.  
Car render: `AndroidView` hosting `CarRenderView` (reusing existing `VehicleArtwork` & all 52 drawables; updates steering angle, blinkers, lights, doors, hood, trunk).  
Footer: `120 702 км · Поездка 0.0 км ▸` (tap opens Journal).  
Never render `0x355.b1` here.

- [ ] **Step 3: Write/update unit test `ECoupeWidgetModelTest`**

Verify all Russian labels, `gearboxTempC == null`, fuel toggle text, climate 5-step fan clamp, warnings priority.

- [ ] **Step 4: Compile & test**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.compose.cockpit.ECoupeWidgetModelTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature-cockpit app/src/test
git commit -m "feat(ui): restore full luxury ECoupeWidget with climate strip and C207 artwork"
```

---

### Task 7: `MediaCompanionCard` & Lifecycle Wiring of `MediaSessionController` / `MusicAutostartController`

**Files:**
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/components/MediaCompanionCard.kt`
- Create: `app/src/main/java/com/c207/drive/ui/controllers/MediaStateHolder.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitViewModel.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/MediaStateHolderTest.kt`
- Reference: `git show main:app/src/main/res/layout/view_media_companion.xml`

- [ ] **Step 1: Write failing test (including Review Focus #3 — missing notification listener permission)**

Verify `MediaStateHolder` exposes `missingListenerPermission = true` without crashing when `SecurityException` occurs, and maps track title, artist, duration, progress, like/dislike cleanly.

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.MediaStateHolderTest --no-daemon`
Expected: FAIL

- [ ] **Step 3: Implement `MediaStateHolder` and `MediaCompanionCard.kt`**

`MediaCompanionCard` mirrors `hu_v522_live.png`: full-bleed album cover with soft scrim/blur (`settings.musicArtworkBackground`/`musicArtworkBlur`), bold title + subtitle, champagne-gold seek/progress bar with `elapsed`/`duration`, bottom pill dock with `Like`, `Prev`, sculpted circular golden `Play/Pause`, `Next`, `Dislike`. When `missingListenerPermission`, show Russian prompt + button invoking `OpenNotificationListenerSettings`. Wire `MediaStateHolder` + `MediaAutostartCoordinator` in `MainActivity` (`onStart`/`onStop`/`onDestroy` lifecycle-bound).

- [ ] **Step 4: Run test**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.controllers.MediaStateHolderTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature-cockpit app/src/main/java/com/c207/drive/ui/controllers/MediaStateHolder.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/ui/controllers/MediaStateHolderTest.kt
git commit -m "feat(media): restore MediaCompanionCard and wire MediaSession/Autostart lifecycle"
```

---

### Task 8: `AppDrawer` & `StartMenu` Overlays (Compose)

**Files:**
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/drawer/AppDrawerOverlay.kt`
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/menus/StartMenuOverlay.kt`
- Reference: `git show main:app/src/main/res/layout/overlay_drawer.xml`, `overlay_start_menu.xml`, `item_catalog_card.xml`, `row_app_catalog.xml`, `AppDrawerCatalog.kt`

- [ ] **Step 1: Implement `AppDrawerOverlay.kt`**

Uses existing `AppDrawerCatalog` (`AppCategory`: `ALL`, `AUTO`, `NAVI`, `MEDIA`, `SYSTEM`; sort tabs `FAV`, `FREQ`, `RECENT`, `ALPHA`), search bar, app icons loaded via `PackageManager`, favorite toggle star, click to launch in active/chosen VD zone, long-press to open `APP_TARGET_PICKER`.

- [ ] **Step 2: Implement `StartMenuOverlay.kt`**

Quick actions grid: open Navigation, Music, Journal, Diagnostics, Settings, Scene Picker, Vehicle Center, Night Drive, Wi-Fi ADB status badge.

- [ ] **Step 3: Wire into `CockpitApp.kt` & `MainActivity.kt`**

- [ ] **Step 4: Compile & run unit tests**

Run: `& $gradle --offline :feature-cockpit:compileDebugKotlin :app:testDebugUnitTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature-cockpit app
git commit -m "feat(ui): migrate AppDrawer and StartMenu to Compose using AppDrawerCatalog"
```

---

### Task 9: `ScenePicker`, `WorkspaceStudio`, `ZoneActions` & `AppTargetPicker` (Compose)

**Files:**
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/scenes/ScenePickerOverlay.kt`
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/scenes/WorkspaceStudioOverlay.kt`
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/scenes/ZoneActionsOverlay.kt`
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/scenes/AppTargetPickerOverlay.kt`
- Reference: `git show main:app/src/main/res/layout/overlay_scene_picker.xml`, `overlay_workspace_studio.xml`, `overlay_zone_actions.xml`, `overlay_app_target_picker.xml`

- [ ] **Step 1: Implement `ScenePickerOverlay.kt`**

Visual zone-diagram cards for every profile in `BuiltInProfiles.all()` (`city_70_30`, `split_50_50`, `info_50_25_25`, `focus_100`, `media_100`, `custom_split`), highlighting active scene, button to open `WorkspaceStudio`.

- [ ] **Step 2: Implement `WorkspaceStudioOverlay.kt`**

Slider for `customPrimaryPercent` (`50%..80%`), zone order swap (`zoneOrder`), per-scene `navPackage`/`mediaPackage` selectors, live miniature zone preview, Save & Apply button persisting via `SettingsRepository`.

- [ ] **Step 3: Implement `ZoneActionsOverlay.kt` and `AppTargetPickerOverlay.kt`**

Swap app in zone, focus, fullscreen, hide/restore zone; pick target app for navigation/media/zone slot.

- [ ] **Step 4: Wire into `CockpitApp.kt` & `MainActivity.kt`, verify tests**

Run: `& $gradle --offline :app:testDebugUnitTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature-cockpit app
git commit -m "feat(ui): migrate ScenePicker, WorkspaceStudio, ZoneActions, and AppTargetPicker"
```

---

### Task 10: `NightDrive` & `VehicleCenter` (`COMAND`) Overlays (Compose)

**Files:**
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/menus/NightDriveOverlay.kt`
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/menus/VehicleCenterOverlay.kt`
- Reference: `git show main:app/src/main/res/layout/overlay_night_drive.xml`, `overlay_vehicle_center.xml`

- [ ] **Step 1: Implement `NightDriveOverlay.kt`**

Ultra-minimal deep-black low-glare overlay with soft warm amber clock, speed (`км/ч`), gear, outside temp, fuel, and tap-anywhere-to-exit hint.

- [ ] **Step 2: Implement `VehicleCenterOverlay.kt`**

COMAND-style vehicle hub showing live doors/hood/trunk/windows/sunroof/lights/ESP/ECO/HOLD/PDC statuses, climate summary, direct buttons to `Бортжурнал`, `Диагностика`, `Настройки`, and OEM screen launch via `PlatformActionsController`.

- [ ] **Step 3: Wire into `CockpitApp.kt`, verify compile & tests**

Run: `& $gradle --offline :app:testDebugUnitTest --no-daemon`
Expected: PASS

- [ ] **Step 4: Commit**

```bash
git add feature-cockpit
git commit -m "feat(ui): migrate NightDrive and VehicleCenter overlays to Compose"
```

---

### Task 11: Full Editable `SettingsScreen` (with `ThemePreview` & Backup) + Styled `QuickControlsSheet`

**Files:**
- Create: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/settings/ThemePreviewCard.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/settings/SettingsScreen.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/quickcontrols/QuickControlsSheet.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/settings/SettingsScreenStateTest.kt`
- Reference: `git show main:app/src/main/res/layout/overlay_settings_v3.xml`, `overlay_quick_controls.xml`, `view_theme_preview.xml`

- [ ] **Step 1: Write failing test (including Review Focus #4 — corrupt backup JSON import)**

Verify:
- Every setting group (`Внешний вид`, `Экраны и сцены`, `Автомобиль и телеметрия`, `Медиа`, `Система и отладка`) updates `DriveSettings` via `UpdateSettings`.
- Importing malformed JSON via `SettingsBackupManager` leaves current `DriveSettings` intact and emits Russian error status.

- [ ] **Step 2: Run test to verify it fails**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.compose.settings.SettingsScreenStateTest --no-daemon`
Expected: FAIL

- [ ] **Step 3: Implement full interactive `SettingsScreen.kt`, `ThemePreviewCard.kt`, and styled `QuickControlsSheet.kt`**

All `DriveSettings` fields editable (toggles, segmented chips, steppers, pickers): startup mode, nav package, media package, `musicAutostart`, `musicArtworkBackground`/`Blur`/`Center`, `cockpitTheme`, `cockpitAppearance`, `accentTheme`, `motionMode`, `speedSource`, `showFuelLiters`, `clockShowsSpeed`, `showSteeringArtwork`, `steeringThresholdDeg`, `blinkerHalfPeriodMs`, `windowSmartLogic`, `vdDpi` (`240`/`300`), `hideStatusBar`, `autoRestoreAfterAcc`, `autoRestoreAfter360`, `wifiAdbAutoStart`, `preferredWifiAutoConnect`, `debugHttpEnabled` (with loopback `127.0.0.1` warning), `Export/Import` backup via `SettingsBackupManager`.

- [ ] **Step 4: Run test**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.compose.settings.SettingsScreenStateTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature-cockpit app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/ui/compose/settings/SettingsScreenStateTest.kt
git commit -m "feat(settings): restore full editable SettingsScreen, ThemePreview, backup, and QuickControls"
```

---

### Task 12: Full `DiagnosticsScreen` & Multi-Tab `JournalOverlay` (Real Content & Charts)

**Files:**
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/diagnostics/DiagnosticsScreen.kt`
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/journal/JournalOverlay.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/diagnostics/DiagnosticsMappingTest.kt`
- Test: `app/src/test/java/com/c207/drive/ui/compose/journal/JournalOverlayTabsTest.kt`
- Reference: `app/src/main/java/com/c207/drive/journal/BoardJournalOverlay.kt`, `BoardJournalChartView.kt`, `git show main:app/src/main/res/layout/overlay_diagnostics.xml`

- [ ] **Step 1: Write failing tests (including Review Focus #5 — all 7 Journal tabs & empty state)**

Verify:
- Diagnostics contains `ОЖ (0x355.b0)`, `ОЖ (0x231.b1)`, `Темп. 0x355.b1 (не КПП)` (`diagnosticOnly = true`), `LIM/TEMPO`, freshness/source, `VD` summary, `EventService` summary, live events log.
- Each of the 7 Journal tabs (`OVERVIEW`, `CURRENT`, `TRIPS`, `CHARTS`, `COSTS`, `TPMS`, `SIGNALS`) maps to distinct view state and handles empty trip/refuel lists cleanly.

- [ ] **Step 2: Run tests to verify they fail**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.compose.diagnostics.DiagnosticsMappingTest --tests com.c207.drive.ui.compose.journal.JournalOverlayTabsTest --no-daemon`
Expected: FAIL

- [ ] **Step 3: Implement full `DiagnosticsScreen.kt` and multi-tab `JournalOverlay.kt`**

`JournalOverlay` uses Compose `Canvas` / `BoardJournalChartView` interop for speed/fuel/consumption charts, trip cards, refuel/cost accounting, TPMS wheel calibration with visible result banner, smart journey reset, event marker, and JSON/CSV export via `JournalExporter`.

- [ ] **Step 4: Run tests**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.ui.compose.diagnostics.DiagnosticsMappingTest --tests com.c207.drive.ui.compose.journal.JournalOverlayTabsTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature-cockpit app/src/test
git commit -m "feat(journal,diag): restore full DiagnosticsScreen and 7-tab BoardJournal in Compose"
```

---

### Task 13: Confirmed Dec 22 C207 `CAN1` Signals (`PDC`, `ESP`, `Sunroof`, `AutoHighBeam`, `LIM`, `Windows`)

**Files:**
- Modify: `infra-can/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt`
- Modify: `feature-vehicle/src/main/java/com/c207/drive/vehicle/domain/VehicleSignalReducer.kt` (if needed)
- Test: `app/src/test/java/com/c207/drive/vehicle/RawCanC207DecoderTest.kt`

Confirmed mappings from live Dec 21–22 `CAN1` logs (`D:\GT7\hu_logs_20261221_2300\`):
- `0x02ee`: `b0 & 0x80` / `b1 & 0x02` = PDC OFF (`0c 78` active, `8c 7a` disabled)
- `0x0180.b0` & `0x0181.b0`: ESP (`0x80` ON, `0x00` OFF)
- `0x034d.b0`: sunroof (`0x00` closed, `0x01` open, `0x02` tilt/vent)
- `0x0069.b1 & 0x08`: auto high beam (`0x44` off, `0x4c` on)
- `0x0045.b0 & 0x40`: `LIM / SPEEDTRONIC` mode (`0x00` off, `0x40` on)
- `0x0002.b2` & `0x010d`: frameless window monitor (`c0 00 02` all closed; `a0 3c 00` drv; `a1 27 00` rear; `80 00 00` pass front)

- [ ] **Step 1: Add characterization tests for each confirmed frame**

- [ ] **Step 2: Run tests to verify which ones fail / are missing**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.vehicle.RawCanC207DecoderTest --no-daemon`

- [ ] **Step 3: Implement only confirmed decoders (zero guesswork)**

- [ ] **Step 4: Run tests**

Run: `& $gradle --offline :app:testDebugUnitTest --tests com.c207.drive.vehicle.RawCanC207DecoderTest --no-daemon`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add infra-can feature-vehicle app/src/test
git commit -m "feat(can): wire confirmed Dec 22 C207 CAN1 signals with replay tests"
```

---

### Task 14: Dead-Code Cleanup, Quality Gates & Valid Binary Visual Acceptance on `emulator-5554`

**Files:**
- Delete (only after `rg` confirms 0 callers): superseded orphaned views/helpers (e.g., unused `BoardJournalOverlay.kt` once Compose parity verified, unused stubs `CockpitController.kt` / `VehicleHudController.kt` if unreferenced).
- Replace: corrupted UTF-16LE screenshots in `docs/acceptance/2026-12-25-emulator-5554/` with valid binary PNGs for every screen (`01-home-3zone.png`, `02-app-drawer.png`, `03-start-menu.png`, `04-scene-picker.png`, `05-workspace-studio.png`, `06-quick-controls.png`, `07-settings.png`, `08-theme-day.png`, `09-diagnostics.png`, `10-journal-overview.png`, `11-journal-trips.png`, `12-night-drive.png`, `13-vehicle-center.png`, `14-after-restore.png`).
- Update: `docs/acceptance/2026-12-25-emulator-5554/REPORT.md`

- [ ] **Step 1: Run all 4 quality gates**

Expected: all `OK`, 0 `canWrite` matches.

- [ ] **Step 2: Run full unit/replay test suite & build platform-signed APK**

Run: `& $gradle --offline testDebugUnitTest :app:assembleDebug -x lint -x lintVitalAnalyzeRelease -x extractDebugAnnotations --no-daemon` + `zipalign -p -f 4` + `apksigner`
Expected: `BUILD SUCCESSFUL`, 0 failures, `versionCode = 2`, `sharedUserId = android.uid.system`.

- [ ] **Step 3: Install on `emulator-5554` and capture valid binary PNGs for every screen**

Verify each PNG starts with bytes `89 50 4E 47 0D 0A 1A 0A`. Inspect **every screenshot visually** against `hu_v522_live.png`. Check `logcat -d -b crash` is empty and 0 `FATAL`/`ANR` for `com.c207.drive`. Test `force-stop` → relaunch restore.

- [ ] **Step 4: Commit**

```bash
git add -A
git commit -m "chore(parity): remove dead code and record valid emulator-5554 visual acceptance"
```

---

## Self-Review

- **Spec & Parity coverage:** Every deleted layout (`19` XMLs) and View (`14` classes), every orphaned engine (`MediaSessionController`, `MusicAutostartController`, `BoardJournalService`, `SettingsBackupManager`, `AppDrawerCatalog`, `CarRenderView`, `ClimateComposer`, `ZoneFrameOverlay`, `ZoneTransitionVeilOverlay`), every known bug (`CockpitComposeTheme`, `VdHostController`, `CockpitReducer` Russian labels, Compose BOM mismatch, `diagnosticsEventsSupplier`, `JournalCalibrateTpms`, UTF-16LE screenshots), and confirmed Dec 22 `CAN1` signals are explicitly mapped to a task.
- **Placeholder scan:** Zero `TBD`/`TODO` items; every task has concrete file paths, interfaces, verification commands, and commits.
- **Type consistency:** `CockpitPanel`, `CockpitIntent`, `CockpitUiState`, `ECoupeUiModel`, `CockpitPalette`, `MediaUiState`, `DriveSettings` names match existing repo classes and across tasks.
- **Review Focus:** All 5 high-risk failure modes (`DAY` palette, VD measured bounds, missing notification listener permission, corrupt backup JSON, 7-tab Journal empty state) are pinned in Tasks 2, 4, 7, 11, and 12.

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-12-25-compose-ui-parity-upgrade-plan.md`. Please review the plan. Which execution approach would you prefer?

- **Subagent-driven** — fresh subagent per task + review gate before moving to the next, plus whole-branch review at the end. Most thorough for 14 cross-module UI & wiring tasks.
- **Native** — I implement every task myself in this session, then one fresh reviewer checks the whole branch. Faster and lower overhead, since the plan carries the full design.

For this plan I recommend **Native** (since you granted full decision autonomy and we need tight visual/layout coherence across `CommandBar`, `ECoupeWidget`, `MediaCompanionCard`, and the 12 overlays inside one shared design system), followed by full binary-PNG visual verification of every screen on `emulator-5554`. Does the plan capture what you want, and which approach should we use?
