# E Coupé / C207 Drive — Emulator-5554 Acceptance Report

- **Branch:** `part5-exact-parity` (base `main` `8b17617` untouched)
- **APK:** AOSP platform-signed debug build (`zipalign -p -f 4` + `apksigner --v4-signing-enabled false`)
- **Signed APK SHA-256:** `D382E7EBB6A803301480588415AEA8AA2E32CF93A97FBAE6B77AC4E7E0B74F54`
- **Target:** `emulator-5554` (`2400×896`, `density=300`, `sharedUserId="android.uid.system"`, `versionCode=2`, `versionName="5.29"`)
- **Architecture:** `MainActivity.kt` = **276 LOC** (`≤ 280`, max line length **155** chars — down from 1386), `MainRuntimeWiring.kt`, `MainRuntimeFactory.kt`, `ActivityMediaAndPriorityHelper.kt`, 11 focused shell controllers/coordinators (`CockpitShellBinder.kt` 623 LOC down from 1033)
- **Quality gates:** 4/4 green (`check-modules`, `check-no-double-bang`, `check-no-raw-thread`, `check-utf8` — 214 files)
- **Unit tests:** `:app:testDebugUnitTest --offline` — **497/497 passed** + `:infra-windowing:testDebugUnitTest --offline` — **5/5 passed**
- **Crash check:** `AndroidRuntime errors: 0`

## Verified Live Fixes & 1:1 Parity Items (`emulator-5554`)

1. **Top Command Bar (`01_home_info_centered.png`, `01_home_centered_clock.png`):**
   - Floating `14px` L/R/T margins, `98px` height, champagne rim & dark underlay.
   - Removed Wi-Fi shade button (`dockSystemShade` stays `View.GONE`, matching `8b17617`).
   - Exact horizontal centering of `dockContextSlot` (`HH:mm` clock measured `x = 1142..1251`, center **`1196.5px`** vs `1200px`; previously `1161.5px`). Top Media Pill in `focus_100` also dead-centered in the silk arc.
   - Clock tap toggles `HH:mm ↔ speed` without recursion (`AndroidRuntime errors: 0`).
2. **Music Widget (`01_home_verified.png`, `01_home_after_playpause.png`, `01_home_liked.png`):**
   - Fixed root cause of dead buttons after `onStop() → onStart()`: `MainRuntimeFactory.createHardwareLifecycle().stop()` now resets `running = false`, so `mediaSessionController`, `eventCenterBridge`, `mcuLogObserver`, and `preferredWifiController` restart properly. Verified live: `PLAYING → PAUSED → Settings (onStop) → Home (onStart) → PLAYING`.
   - Fixed English-locale reaction detection (`"not selected"` alongside `"не выбрано"`) in `MediaSessionController.kt`.
   - Ported `updateReactionButton` (`alpha 1f / 0.62f`, accent amber tint, `contentDescription`, `motion.animateVisibility`). Verified live in `dumpsys media_session` (`Like Selected`) + visually (`01_home_liked.png`).
   - Ported `motion.flipIcon` on `btnPlayPause` & `btnDockPlayPause`, `transitionArtwork` / `transitionBackdropArtwork` + `deferredMedia` (1600ms), `btnPrev`/`btnNext` disabled alpha (`0.38f`), champagne focus rings, and full Amber→Blue `runArtworkMotionDemo()`.
   - Ported `musicArtworkGestures` (double-tap opens Yandex Music in `media` zone while preserving `nav`, single tap stays on widget, horizontal swipe ≥48dp skips Next/Prev). Verified live (`01_home_cover_singletap.png`, `01_home_music_doubletap.png`, `01_home_back_from_music.png`).
3. **Back Button & Recents (`recents_longpress.png`):**
   - `sendBackToActiveZone()` always injects system `KEYCODE_BACK` into the active VD zone — including temporary cover-tap Yandex Music (Search → keyboard/My Vibe → root exits cleanly back to the native music widget without a black screen).
   - Fixed `ZoneAwakePolicy.canAutoCloseEmpty(..., afterUserBack)` + `VirtualDisplayZoneHost.hideIfEmpty(..., afterUserBack)` so an explicit user Back press closes an empty VD after 2 consecutive polls even if `everPresented` was not yet set. Verified live on `emulator-5554` (`Empty display 49 in media` ×2 → native widget restored).
   - Ported `expandSystemRecents()` (`StatusBarManager.expandRecentsPanel` + `KEYCODE_APP_SWITCH` fallback). Verified live opening Android 14 Recents (`recents_longpress.png`).
   - Connected `onZoneTouchedListener` and `onZoneClosedListener` on `VdHostController` so closing a VD zone restores native `musicCompanionPanel` or `leftZonePlaceholder`.
4. **Multitouch Gestures:**
   - `CockpitInputRouter` + `CockpitShellBinder`: per-zone 3-finger swipe down (`vdHost.visibleZoneAt` across all 3 pointers + `closeZoneAnimated`), 2-finger horizontal swipe (`handleNavigationGesture`: RIGHT maximizes `nav`, LEFT restores previous snapshot), `gestureConsumed`, and `overlayOpen` gating.
5. **Startup Splash (`Theme.C207Drive.Boot` + `bootVeil`):**
   - Added `res/values/styles.xml` (`#0B0F14` window background, no window animation) on `BootHomeActivity` and `MainActivity`.
   - Added seamless `bootVeil` (`activity_boot_home.xml` reused verbatim) inside `CockpitShellHost` that stays visible until DataStore emits real settings, `applyTheme` + `applyActiveProfile` complete, and layout settles (`650ms` + `280ms` fade-out, `2500ms` safety cap).
6. **Catalog, Studio, Scene Picker, Night Drive, Diagnostics, Vehicle Center, Board Journal:**
   - Compact 3×3 (`03_apps_freq.png`) & Expanded 4-col (`17_apps_all.png`) 1:1 with `8b17617`, plus `handleBackStep()` (search → compact 3×3 → close).
   - Studio inline `ListPopupWindow` app picker, active preset highlight, `studioRatioControls` hidden unless `Своя`, `%` labels, friendly Russian app names (`resolveAppLabel`).
   - `Night Drive` smooth fade-out (`400/160/0ms`) + `nightHint` fade after `2800ms`.
   - `overlay_diagnostics.xml` restored byte-exact from `8b17617` with real `Wi-Fi ADB` status probe.
   - `Vehicle Center` single `E` chip + all 8 `Board Journal` tabs verified visually.
   - `applyTheme` now updates `vdHost.setBorderStyle` / `borderAnimations`, `sportCockpitGauge.setPalette`, and `carTelemetryOverlay.setPalette`.

## Retained Approved Improvements vs `8b17617`

1. Unclipped 2-line Car-tab hint in `overlay_settings_v3.xml`.
2. Real `Wi-Fi ADB: OFF` status via `probeStatus(checkSocket = true)` (no hardcoded `5555`).
3. Clean UTF-8 `IEventService` + `check-utf8.ps1` scanning `res/layout/*.xml`.
4. Real brightness/Night Drive restore + unit-tested settings labels.
5. Clean modular architecture (`MainActivity.kt` 277 LOC + 8 focused controllers + 10 dead files removed).

## Deferred to Live Head Unit (C207 Android 14 HU)

- `ShellOverlayWindowHost` (`TYPE_NAVIGATION_BAR_PANEL` window above system status bar).
- Hardware CAN / `IEventService` / OEM 360° camera / COMAND / ACC sleep / rotary knob / BT call audio / GPS.
- WireGuard VPN & real-car audio ducking.

## Post-Audit Fixes Verified (`18_studio_dropdown_real.png`, `01_home_audit_clean.png`, `01_home_audit_speed.png`)

- `MainActivity.dispatchTouchEvent`: sends `ACTION_CANCEL` to children and returns `true` when `inputRouter.onTouchEvent(ev)` consumes a 2/3-finger or shade swipe gesture.
- `MainActivity.dispatchKeyEvent`: hardware `KEYCODE_BACK` long-press opens App Catalog.
- `MainActivity.onStart`: guards `restoreCurrentScene` behind `if (initialSceneApplied)` to avoid racing DataStore initial settings.
- `MainRuntimeFactory`: tracks `telemetryStarted` so `onStart()` never re-registers GPS redundantly while `stop()` resets `running = false`.
- `AppCatalogController`: uses `AppDrawerCatalog.curate(...)` instead of hardcoded `AppCategory.ALL` + `handleBackStep(zoneCatalog)` closes immediately in zone-assign mode.
- `CockpitShellBinder`: calls `vd.setFocusedZone(activeZoneId)` on touch/close/launch/profile-apply, clears `temporaryMusicSceneId` on scene switch, clears `STATUS_CAPSULE` on successful launch, binds Studio draft on every open, applies `zoneFrameOverlay.useModernTrim`, `motionMode`, and climate progress bar tints, and removes write-only `lastMediaState`.
- `CockpitShellHost`: cancels `bootVeil` runnables on dismiss/release, removes dead `updateNetworkBadge()`, keeps `dockSystemShade` intentionally `GONE`, and makes `tvDockClock` non-clickable so swipe-down shade works from the clock digits too.
- `QuickControlsAndSettingsController`: adds `revertUnsavedAppearance()` on Settings dismiss without Apply.

## Review Bug Fixes (`docs/REVIEW_BUGS_CURRENT_VS_MAIN.md`)

Fixed & verified (`474/474` unit tests, live `DEBUG` intent `/state` envelope `{"debug":{"httpEnabled":true,"httpRunning":true,"recording":false,"recordFile":null}}`, `AndroidRuntime errors: 0`):
- **#1** `BoardJournalService` CAN feed (`rawFrameCache`, `onRawCanObservation` → `setCanStreamOwned` + `telemetryController.onRawCanObserved` + `onRawCanBatch`, `onHighRateWheelSpeeds`).
- **#2** Per-scene VD profiles (`settings.profile(id)` resolver in `VdHostController`, `withSceneContent` persisted on Studio Apply / zone assign / swap).
- **#3** Both `OpenDocument` pickers restored (`updateFilePicker` verify ≤256 MB + `FileProvider` install intent, `journalBackupPicker` confirm dialog → `boardJournalService.restoreBackup(uri)`).
- **#4** Live `debugToolsController.publishSnapshot(state)` from telemetry, real `CandidateSignals` & `SensorProbe.sensorSummary` suppliers, `com.c207.drive.action.DEBUG` intent handler, and `/state` `debug` envelope.
- **#5** Display-priority lifecycle wired (`onAccPrepare`, `onComandDisplayHint`, `onCameraStarted`, `onCameraClosed`, `onSystemCallChanged`, `boardJournalService.onAccSleeping`, `DisplayListener`, `onTrimMemory`, `autoRestoreAfterAcc`/`360`).
- **#6** Hardware media 100ms cross-source dedupe, repeat guard, `MEDIA_PLAY`/`MEDIA_PAUSE`, ACC-sleep suspend pause.
- **#7** OEM catalog specials (`com.ivicar.avm` → `openCamera360()`, `com.szchoiceway.customerui` → `openComand()`).
- **#8** Transactional settings import (`saveConfirmed` + rollback + startup `pendingHostImport()` resolution).
- **#9** SysVar diagnostics toggle uses `setMonitoringEnabled`.
- **#10** Respects `startupMode = DRIVING_7030` on cold start.
- **#12/#14/#18/#19/#20/#21** `clockTick` dedupe, fuel `% ↔ L` tap toggle, Night Drive SysVar save/dim/restore (`onStop`/`onDestroy`), `thirdPartyMediaBroadcast`, Preferred Wi-Fi branch (`connected` → settings), VD DPI `240 ↔ 300`.

- **#13** Standalone `blinkerTickRunnable` + `blinkerAnimator.stop()` in `VehicleCenterController`, stopped in `onPause()`, `onCloseVehicleCenter()`, and `dismissShellOverlays()`.
- **#15** `IEventServiceBridge.onConnectionChanged` wired in `MainActivity.kt`: reads `readGearType()` snapshot on connect (`CanReading.Gear(g)`) and notifies `shellBinder.onServiceConnectionChanged()`.
- **#22** Restored `VehicleStatusChipsTest.kt` and `InstrumentMotionTest.kt` verbatim from `8b17617` (+12 tests, total `486/486`).
- **Night Drive race fix** (`docs/REVIEW_BUGS_CURRENT_VS_MAIN_2.md`): `useExternalNightDim = true` passed from `CockpitShellBinder` to `QuickControlsAndSettingsController` to eliminate dual brightness writes with `PlatformActionsController.applyNightDriveDim()`.
- **Classic Zone 3 text views** (`WorkspaceStageController`): populated `tvZone3Gear`, `tvZone3Speed`, `tvZone3Rpm`, `tvZone3Temps`, `tvZone3Power` and section headers via `TemperatureStripFormatter` & `RangeFormatter`.
- **HU lifecycle & brightness parity** (`docs/REVIEW_BUGS_CURRENT_VS_MAIN_3.md`):
  - **#17** `AccSleepSessionGate`: `sync(accSleeping)` on startup and `onOemAccSleepState(sleeping)` gating `mediaAutostartCoordinator.onAccSleepStarted()`.
  - **#18** `onCanLogEvent`: live diagnostic events refresh via `CockpitShellBinder.refreshDiagnosticEventsIfVisible()` / `QuickControlsAndSettingsController.renderDiagnosticEvents(...)`.
  - **#19** `onAccPrepare`: persists `currentSettings` via `settingsRepository.saveConfirmed(s)` before `boardJournalService.onAccSleeping(true)`.
  - **#20** `ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM`: broadcast added in `PlatformActionsController.applyBacklightPair` & `applyBrightness`.
- **Rotary/DPAD focus engine & status bar parity** (`docs/REVIEW_BUGS_CURRENT_VS_MAIN_4.md`):
  - **#1/#2/#5/#7** Ported `onKnobAction` routing (`CockpitInputRouter`), `workspaceFocusTargets`, `claimDockKeyboard`, `moveWorkspaceFocus`, `rotateFocus` (incl. `seekArtworkMotion` SeekBar tilt, wrap-around, 15s timer & `clearKnobFocusVisuals`) in `CockpitShellBinder`, plus unit test in `CockpitInputRouterTest`.
  - **#3** `hideSystemBars()` keeps `statusBars()` visible (matching `8b17617` `applyStatusBarMode()`) and hides only `navigationBars()`.
  - **#4** `onPostResume()` calls `shellBinder.ensureInitialLayout()` when `!initialSceneApplied`.
- **Fresh-context independent audit fixes (`5a29a9b1`, 9/9 resolved):**
  - **#1** `VdHostController` `profileResolver` now uses `shellBinder.resolveVdProfile(id)` (respects `maximizedZoneId` & `customLeftPercentOverride`).
  - **#2/#6** `AppCatalogController.setAssignMode(true)` routes tap directly to `onLaunchInZone` only when choosing an app for a zone; normal catalog keeps fullscreen tap + long-press zone picker; `dismissShellOverlays()` clears `pendingAppAssignZoneId` & `assignMode`.
  - **#3** `DebugToolsController.syncHttp()` runs from `MainActivity.observeState()` & `onSettingsChanged()` (keeping `start()` contract pure); `MainRuntimeFactory` wires `diagnosticsSummarySupplier`, `onStatusChanged`, and `onBeforeShare`.
  - **#4** `PlatformActionsController.toggleWifiAdb(onFinished)` disables `btnToggleWifiAdb` during IO and refreshes diagnostics only after completion.
  - **#5/#7/#8/#9** Passed `navAppLabel` in `launchAppInZone`, wired `onBusyChanged` to `btnCheckLocalApk`, awaited `saveConfirmed(prev)` before `done(false)`, and reset `draftNavPackage`/`draftMediaPackage` on `btnStudioReset`.
- **Zero-Regression Refactor Hardening (`docs/superpowers/specs/2026-12-26-refactor-hardening-and-parity-spec.md`, Phases 0–6):**
  - **Phase 0 (`4cb26d0`):** committed spec, archived stale `REVIEW_BUGS_CURRENT_VS_MAIN_2/3/4.md` to `docs/archive/`, captured `baseline_368ac69/01_home.png`.
  - **Phase 1 (`12640ae`):** split `CockpitShellBinder.kt` (`1033 → 623 LOC`) into `KnobFocusController.kt` (208), `ZoneSceneCoordinator.kt` (268), `ShellPlatformCoordinator.kt` (179); moved wiring to `MainRuntimeWiring.kt`; uncompressed `MainActivity.kt` (`276 LOC`, max line len `155` vs `1386`).
  - **Phase 2 (`948986d`):** added `ZoneSceneCoordinatorTest`, `KnobFocusControllerTest`, `StudioReset` in `SceneMenuControllerTest`, `assignMode` (`onAppTap`) in `AppCatalogControllerTest`.
  - **Phase 3 (`fd43668`):** wired `VisibilityHysteresis(220ms)` in `MediaAutostartCoordinator` (+ `MediaAutostartHysteresisTest`), `STATUS_CAPSULE` arbitration via `AdaptiveSurfacePolicy` (`VERIFIED_VEHICLE_ALERT`, `SCENE_RECOVERY`), and `dockIdleClockBar.performClick()` accessibility tap.
  - **Phase 4 (`24f7ef2`):** unified Hilt `@Singleton VehicleStateStore` (with real `SharedPrefsLockLatchStore` & `BOOT_COUNT`) into `TelemetryController` / `VehicleStateRepository(externalStore = ...)` (+ `VehicleStateStoreSharingTest`); marked `ShellOverlayWindowHost` `HU-pending`; kept tested domain/Compose classes intact to avoid losing regression tests.
  - **Phase 5–6:** cleared all 10 warnings in `WorkspaceStageController.kt` + unused-param in `ZoneAwakePolicy.kt`; replaced `ActivityMediaAndPriorityHelper.ioWorker` executor with `CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))` + `cancel()`; visual parity verified (`baseline_368ac69/01_home.png` vs `final_phase6/01_home.png`, `AndroidRuntime errors: 0`).

Still tracked for follow-up / live HU verification: `#11` (generation-tagged `activities`/`rollbackActivities` + `reconcileSceneGeometry`), `#16` (removing unused Compose/`CockpitStore`/`CommandRouter`/`ShellOverlayWindowHost` stacks), `#17` (`hideStatusBar` HU check), `#19` (scene-change `MediaAutostartCoordinator` hysteresis).
