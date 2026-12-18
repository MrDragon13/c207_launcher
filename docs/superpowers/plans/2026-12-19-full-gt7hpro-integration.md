# Full GT7HPro-CAR Integration & C207 Drive Evolution — Master Spec & Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:subagent-driven-development` (recommended) or `superpowers:executing-plans` to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver the complete, unified upgrade of **C207 Drive** (`com.c207.drive`, branch `v3-living-cockpit`) integrating all verified hardware/firmware capabilities of MEKEDE `GT7HPro-CAR` (Mercedes-Benz C207 / NTG 4.5 `BC_Protocol_type_4.5`), keeping `VirtualDisplay + SurfaceView` as default with `Freeform` fallback, zero system-partition risk, and full WireGuard remote-debug readiness.

**Architecture:** Build incrementally on top of commit `5d41b1c` (all prior Codex work from `1e6155d` preserved intact). Every vehicle signal flows through `VehicleStateRepository` with explicit `SignalQuality` (`VALID` / `STALE` / `UNAVAILABLE` / `UNVERIFIED`), fed by both broadcasts (`EventCenterBridge`) and Binder AIDL (`IEventServiceBridge`). All firmware integrations start strictly read-only until verified against real `c207_diag_*.txt` dumps from the car over WireGuard (`172.16.6.2:5555`).

**Tech Stack:** Kotlin 1.9+, Android SDK 34 (`minSdk = 34`, `targetSdk = 34`), AGP 8, `androidx.core:core-ktx:1.12.0`, `androidx.appcompat:appcompat:1.6.1`, JUnit 4.13.2, AOSP platform signing (`sharedUserId="android.uid.system"` / UID 1000).

**Spec / Ground Truth Sources:**
- [FIRMWARE_BACKUP_REFERENCE.md](file:///d:/GT7/FIRMWARE_BACKUP_REFERENCE.md)
- [C207_DRIVE_IMPROVEMENTS_ROADMAP.md](file:///d:/GT7/C207_DRIVE_IMPROVEMENTS_ROADMAP.md)
- [eventcenter-broadcast-map.md](file:///d:/GT7/C207Drive/docs/eventcenter-broadcast-map.md)

---

## Global Constraints

- **Target device:** MEKEDE `GT7HPro-CAR`, Qualcomm `SM6225` (`bengal`), Adreno (`320–1260 MHz`), `8 GB RAM` + `4 GB zram`, logical display `2400×896 @ 55 Hz` (`VSYNC = 18.18 ms`), physical `RoundedCorners radius = 38 px`, CAN protocol `33` (`[3]BC_Protocol_type_4.5`, Mercedes NTG 4.5), MCU UART `/dev/ttyHS1` (`0xF2` frames).
- **Red lines (never violate):**
  - Never modify `/system`, `/system_ext`, `/vendor`, `boot_a/b`, `super`, `vbmeta*`, or `SystemUI` (`dm-verity` is `enforcing`; no convenient physical USB/EDL in the car).
  - Never write blindly to `SysVarProvider`, `sendMcuData_KSW`, `sendCanbusData`, or `SendFactorySetToMCU` until exact byte formats are confirmed from DEX and live car dumps.
  - Keep `VirtualDisplay + SurfaceView` as default with 1-tap `Freeform` fallback in `Управление → Все настройки → Система`.
  - Never make `C207Drive` an inescapable `HOME` launcher without quick access to `ZXW_Launcher3` / `CustomerUI`.
- **City GPS constraint:** GPS barely works in the city — **CAN is the primary speed source**. Never reset displayed speed to `0` on GPS dropout, and never depend on GPS for RTC/time sync.
- **Preserved prior work:** Keep all themes (`MODERN DARK`, `MODERN LIGHT`, `CLASSIC`), `CockpitThemeEngine`, `GrandTouringMedia`, `MotionChoreographer`, `ScenePickerLayout`, and existing unit tests passing.
- **No unverified external deps:** Stick to standard Android SDK + existing Gradle dependencies.
- **Signing & build:** Signed APK output at `d:\GT7\C207Drive\C207Drive-v3-rc-platform.apk`, verified via `apksigner verify` and `gradle testDebugUnitTest assembleDebug --no-daemon`.
- **Secrets:** Never commit WireGuard configs, keys, or home IPs to git.

## Explicit Non-Goals (Excluded / Deferred)

- **Excluded (per owner feedback):**
  - Automatic day/night theme switching (`KSW_DATA_SMALL_LIGHT_ON` / `stk3x3x_0`).
  - Parktronic & 360° camera overlay/UI (`ivicar` / `MCU_CAR_CAN_RADAR_INFO`) — cameras route into COMAND directly.
  - Equalizer / DSP / Balance / Fader control (`sendEQMode`, `SendVol_KSW`, `SendBALFADVal`) — ineffective with AUX audio routing.
  - Ambient interior RGB lighting sync (`KESAIWEI_AMBIENT_LIGHT_*` / `Ambient.apk`) — vehicle has no ambient lighting.
- **Deferred (separate future track):**
  - Compact Bluetooth incoming/active call overlay (`BTSuite` / `com.szchoiceway.btsuite.provider`).

## Review Focus

1. **Non-existent / unbindable `EventService` (e.g., on emulator or after EventCenter crash):** `IEventServiceBridge` must catch `SecurityException` / `IllegalStateException` / `RemoteException`, stay disconnected gracefully with zero UI freeze or crash, and automatically keep broadcast telemetry working.
2. **Garbage / truncated `notifyEvt` payloads or `data == null`:** All callbacks and parsers must reject null/short byte arrays, out-of-range speeds/RPMs/temperatures/voltages, and preserve prior `STALE` values without crashing or showing `0`.
3. **City GPS dropout while CAN is absent or stale:** Speed display must show last valid/stale value clearly (or `—` when `UNAVAILABLE`), never flicker to `0 km/h` when GPS drops out, and RTC sync must never overwrite valid car/network time with an invalid GPS timestamp.
4. **System property / `sepolicy` denial on Wi-Fi ADB toggle:** Tapping `Wi-Fi ADB: 5555` must run off the main thread, catch denial exceptions, show an explicit Russian status message (`успешно` vs `нет прав sepolicy`), and never crash or hang `MainActivity`.
5. **Adreno `SurfaceView` lifecycle & black-screen recovery:** Resuming after `onStop()`, `Night Drive` screen-off, or exiting an embedded app via `dockBack` must re-attach `vd.setSurface(...)`, call `vd.setDisplayState(true)`, and collapse empty `VD` displays cleanly to standby widgets (no orphaned black boxes or leaked displays).

---

## File Structure Overview

- **New files:**
  - `app/src/main/java/com/c207/drive/vehicle/IEventServiceBridge.kt` — safe raw-Binder client (matching `EventCenter.apk` transaction codes verified via `dexdump`) for `com.szchoiceway.eventcenter.EventService` (`IEventService` + `ICallbackfn`), read-only callback ring buffer + direct getters (`getMCUVer`, `getTFTVer`, `getGearType`, `get_kesaiwei_bPark`, `IsBrakeConneted`) + optional brightness/black-screen/RTC wrappers.
  - `app/src/main/java/com/c207/drive/vehicle/ClimateState.kt` — `ClimateState` model, `Ntg45ProtocolDecoder` (for `BC_Protocol_type_4.5`, id `33` — verified against DEX before populating non-trivial byte offsets).
  - `app/src/main/java/com/c207/drive/vehicle/SysVarProbe.kt` — strictly read-only `ContentResolver` helper for `content://com.szchoiceway.eventcenter.SysVarProvider/SysVar` (reads `Sys_StatusBar_NaviBar_Auto_Hide_Pkg_Class`, `KSW_DATA_SMALL_LIGHT_ON`, `KSW_AGREEMENT_SELECT_INDEX`, `KESAIWEI_RECORD_IAP_VER`, `COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS`, `KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT`).
  - `app/src/main/java/com/c207/drive/system/WifiAdbController.kt` — `SystemProperties.set("service.adb.tcp.port", "5555")` + `ctl.stop/start adbd` wrapper (matching `EventCenter.apk`'s `NetworkManager$WifiX.adb`) with status query & `sepolicy`-safe error reporting.
  - `app/src/main/java/com/c207/drive/system/SettingsBackup.kt` — export/import `settings_json` to/from `Download/c207_settings_backup.json` + APK installer launcher helper for `Download/*.apk`.
  - `app/src/main/java/com/c207/drive/system/SensorProbe.kt` — read-only probe for `bmp285_0` (pressure/temp) and `ak0991x_0` (compass/magnetometer) + `ActivityManager.MemoryInfo`.
  - `app/src/main/java/com/c207/drive/ui/SportCockpitOverlay.kt` (or layout `overlay_sport_cockpit.xml`) — full-screen `MODERN`-styled instrument cluster alternative to `Dashboard.apk`.
  - `app/src/main/java/com/c207/drive/ui/NightDriveOverlay.kt` (or layout `overlay_night_drive.xml`) — minimal black fullscreen clock + CAN speed view, tap anywhere to exit (manual trigger only).
  - Unit tests:
    - `app/src/test/java/com/c207/drive/vehicle/ClimateAndTelemetryTest.kt`
    - `app/src/test/java/com/c207/drive/vehicle/IEventServiceBridgeTest.kt`
    - `app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt`
- **Modified files:**
  - `app/src/main/java/com/c207/drive/DriveSettings.kt` — add `vdDpi: Int = 300`, `clockShowsSpeed: Boolean = false`, `wifiAdbAutoStart: Boolean = false`, `thirdPartyMediaBroadcast: Boolean = true`.
  - `app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt` — add `setDisplayState(true/false)`, configurable `vdDpi`, `restartZoneApp(context, zoneId)`, optional `zxw.virtualdisplay.id` sync, `setIdleDisplaySleep(...)`.
  - `app/src/main/java/com/c207/drive/core/model/VehicleSignal.kt` — extend `VehicleState` with `coolantTempC`, `outsideTempC`, `batteryVoltage`, `gearLabel`, `climate`.
  - `app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt` — add `onClimateState`, `onCoolantTemp`, `onOutsideTemp`, `onBatteryVoltage`, `onGear`, `onParkBrake`, enforce CAN-first / no-reset-to-zero policy.
  - `app/src/main/java/com/c207/drive/EventCenterBridge.kt` — add `notifyThirdPartyMediaActive(pkg)` (`ZXW_ACTION_ENTER_THIRD_MEDIA`), `ACC_SLEEP` media-pause/save callback hook.
  - `app/src/main/java/com/c207/drive/AppDrawerCatalog.kt` — hide unused factory packages (`com.ucloudlink.*`, `com.ecar.*`, `com.szchoiceway.carktv`, `com.szchoiceway.ksw_dvd`, `com.szchoiceway.ksw_cmmb`).
  - `app/src/main/java/com/c207/drive/DiagnosticsExporter.kt` — append `IEventService` raw `notifyEvt` log, MCU/TFT version, `SysVarProbe` snapshot, `SensorProbe`, `MemoryInfo`, and `WifiAdbController` status.
  - `app/src/main/java/com/c207/drive/MainActivity.kt` — wire all tasks cleanly without breaking existing `Freeform` fallback.
  - Layouts: `overlay_vehicle_center.xml`, `overlay_quick_controls.xml`, `overlay_settings_v3.xml`, `overlay_diagnostics.xml`, `activity_main.xml` (50/25/25 vehicle card + Sport Cockpit / Night Drive overlays).

---

### Task 1: Hardening `VirtualDisplayZoneHost` (Factory Parity + `55 Hz` + DPI Switch + Restart Zone)

**Files:**
- Modify: `app/src/main/java/com/c207/drive/DriveSettings.kt`
- Modify: `app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt`
- Modify: `app/src/main/java/com/c207/drive/shell/v3/MotionChoreographer.kt` (align animation cadence / frame budget note with `55 Hz` / `18.18 ms`)
- Modify: `app/src/main/res/layout/overlay_zone_actions.xml` (add `Перезапустить приложение` button)
- Modify: `app/src/main/res/layout/overlay_settings_v3.xml` (add `VD DPI: 300` / `VD DPI: 240` toggle)
- Test: `app/src/test/java/com/c207/drive/DriveSettingsCodecTest.kt` (extend existing test file, or create if absent)

**Interfaces:**
- Produces on `DriveSettings`: `vdDpi: Int = 300` (clamped to `240` or `300`), `clockShowsSpeed: Boolean = false`, `wifiAdbAutoStart: Boolean = false`, `thirdPartyMediaBroadcast: Boolean = true`.
- Produces on `VirtualDisplayZoneHost`:
  - `fun setDensityDpi(dpi: Int)`
  - `fun setDisplayAwake(zoneId: String? = null, awake: Boolean)` (invokes `VirtualDisplay.setDisplayState(awake)`)
  - `fun restartZoneApp(zoneId: String): Boolean` (re-launches current zone package with `FLAG_ACTIVITY_CLEAR_TASK`)
  - `fun releaseInactiveZones(keepZones: Set<String>)`

- [ ] **Step 1: Add failing codec round-trip test for new `DriveSettings` fields** (including `vdDpi` clamping: invalid `999` → `300`, `240` → `240`).
- [ ] **Step 2: Run unit test and verify FAIL.**
  Run: `gradle testDebugUnitTest --no-daemon --tests "*DriveSettings*"`
- [ ] **Step 3: Implement `DriveSettings` fields + codec serialization/parsing.**
- [ ] **Step 4: Harden `VirtualDisplayZoneHost`:**
  - Call `runCatching { vd.setDisplayState(true) }` immediately after `createVirtualDisplay(...)` and inside `surfaceChanged(...)` after `vd.setSurface(holder.surface)` (matching `CustomerUI.apk`'s `VirtualDisplayTextureView` & `VirtualDisplayManager`).
  - Pass `currentDpi` (default `300`, toggleable `240` matching `ro.sf.lcd_density=240`) to `createVirtualDisplay(...)` and `vd.resize(w, h, currentDpi)`.
  - On `onStop()`, optionally pause display updates with `setDisplayState(false)` (only for `nav`, keeping `media` untouched so background audio stays safe; verify on real device).
  - Add `restartZoneApp(zoneId)` triggered from `overlay_zone_actions.xml`.
  - Add `releaseInactiveZones(keepZones)` called if `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` fires.
- [ ] **Step 5: Run unit tests + commit.**
  ```bash
  git add app/src/main/java/com/c207/drive/DriveSettings.kt app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt app/src/main/res/layout/overlay_settings_v3.xml app/src/main/res/layout/overlay_zone_actions.xml
  git commit -m "feat(vd): add setDisplayState(true), VD DPI toggle (240/300), and restart zone action"
  ```

---

### Task 2: `IEventService` AIDL Bridge (Read-Only First) & Raw `notifyEvt` Ring Buffer

**Files:**
- Inspect first (before coding): `d:\GT7\backup\apks\zxw_product\EventCenter\EventCenter.apk` via `dexdump.exe` to capture **exact** `TRANSACTION_*` integers from `com.szchoiceway.eventcenter.IEventService$Stub` and `com.szchoiceway.eventcenter.ICallbackfn$Stub` (plus exact `DESCRIPTOR` strings).
- Create: `app/src/main/java/com/c207/drive/vehicle/IEventServiceBridge.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/IEventServiceBridgeTest.kt`

**Interfaces:**
- Consumes: `EventCenter` service intent `Intent("com.szchoiceway.eventcenter.EventService").setPackage("com.szchoiceway.eventcenter")`.
- Produces on `IEventServiceBridge`:
  - `data class RawEvt(val channel: String, val p1: Int, val p2: Int, val p3: Int, val hexData: String, val extra: String?, val atMs: Long)`
  - `fun start()` / `fun stop()`
  - `fun isConnected(): Boolean`
  - `fun readMcuVersion(): String?`
  - `fun readTftVersion(): String?`
  - `fun readParkBrake(): Boolean?`
  - `fun readGearType(): Int?`
  - `fun recentEventsDump(limit: Int = 80): String`
  - `fun setBacklight(day: Int, night: Int): Boolean` (gated behind explicit user action only)
  - `fun setBlackScreen(black: Boolean): Boolean` (gated behind explicit user action only)
  - `fun sendRtcTime(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int): Boolean` (optional, network time only)

- [ ] **Step 1: Extract exact `IEventService$Stub` transaction codes from `EventCenter.apk` with `dexdump.exe`** (verify `DESCRIPTOR`, `setDashBoardCallback`, `setAirDataCallback`, `setKnobCallback`, `setOriginalVehicleCallback`, `getMCUVer`, `getTFTVer`, `get_kesaiwei_bPark`, `IsBrakeConneted`, `getGearType`, `SendBLVal`, `SendBlackState`, `SendSysRTCTimeMCU` — never guess a single code!).
- [ ] **Step 2: Write unit tests for `RawEvt` formatting, bounded ring buffer (max 120 items), null/empty `byte[]` safety, and disconnected fallback.**
- [ ] **Step 3: Implement `IEventServiceBridge.kt` using raw `Binder` / `Parcel` (no need to enable AGP `aidl = true`, zero build-system churn!)**
  - Subscribe strictly read-only to `dashBoard`, `airData`, `knob`, `originalVehicle`.
  - Wrap every `bindService` / `transact` call in `runCatching` (catch `SecurityException`, `RemoteException`, `DeadObjectException`, `IllegalArgumentException`).
  - Forward parsed events via callbacks to `MainActivity` / `VehicleStateRepository`.
- [ ] **Step 4: Run unit tests + commit.**

---

### Task 3: NTG 4.5 Telemetry + Climate State Model & CAN-First Speed Policy

**Files:**
- Inspect first: `EventCenter.apk`, `CustomerUI.apk`, `Dashboard.apk` DEX for `BC_Protocol_type_4.5` (`id = 33`) byte offsets (doors, trunk/hood, coolant, outside temp, fuel/range, voltage, gear, climate). Only decode fields proven from DEX; keep unverified fields tagged `SignalQuality.UNVERIFIED` or logged raw in `rawHex`.
- Create: `app/src/main/java/com/c207/drive/vehicle/ClimateState.kt`
- Modify: `app/src/main/java/com/c207/drive/core/model/VehicleSignal.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStateRepository.kt`
- Modify: `app/src/main/java/com/c207/drive/vehicle/VehicleStatus.kt`
- Test: `app/src/test/java/com/c207/drive/vehicle/ClimateAndTelemetryTest.kt`

**Interfaces:**
- Produces:
  - `data class ClimateState(val powerOn: Boolean?, val acOn: Boolean?, val autoOn: Boolean?, val dualOn: Boolean?, val recircOn: Boolean?, val frontDefrost: Boolean?, val rearDefrost: Boolean?, val leftTempC: Float?, val rightTempC: Float?, val fanLevel: Int?, val airflowMode: Int?, val rawHex: String = "")`
  - Extended `VehicleState` fields: `coolantTempC: VehicleSignal<Int>`, `outsideTempC: VehicleSignal<Float>`, `batteryVoltage: VehicleSignal<Float>`, `gearLabel: VehicleSignal<String>`, `climate: VehicleSignal<ClimateState>`
  - `VehicleStateRepository` methods: `onCoolantTemp(Int)`, `onOutsideTemp(Float)`, `onBatteryVoltage(Float)`, `onGearLabel(String)`, `onClimate(ClimateState)`

- [ ] **Step 1: Write failing unit tests** covering:
  - CAN speed priority over GPS when both present.
  - **City GPS dropout:** valid CAN speed persists; when GPS drops to `null` and CAN is stale, speed stays `STALE` (not reset to `0`).
  - Out-of-range coolant (`-60..200`), outside temp (`-60..80`), battery voltage (`5.0..20.0`), fan level (`0..12`).
  - Truncated/null `ClimateState` raw bytes return `UNAVAILABLE` without throwing.
- [ ] **Step 2: Run unit test to verify FAIL.**
- [ ] **Step 3: Implement `ClimateState.kt`, extend `VehicleSignal.kt`, `VehicleStateRepository.kt`, and `VehicleStatus.kt`.**
- [ ] **Step 4: Run tests and verify PASS + commit.**

---

### Task 4: Unified Live `E COUPÉ` + `MODERN` Climate Panel & `50/25/25` Vehicle Card

**Files:**
- Modify: `app/src/main/res/layout/overlay_vehicle_center.xml`
- Modify: `app/src/main/res/layout/activity_main.xml` (compact live summary inside `vehicleZoneCard`)
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` (`renderVehicleCenter`, `tvZone3CanStatus`)
- Modify: `app/src/main/java/com/c207/drive/CockpitThemeEngine.kt` (ensure all new tags theme cleanly in `MODERN DARK`, `MODERN LIGHT`, and `CLASSIC`)

- [ ] **Step 1: Extend `overlay_vehicle_center.xml`** into a clean two-column glass cockpit layout:
  - Left: `CarRenderView` + concise live badges (`Двери / Багажник / Капот`, `Ремень`, `P/R/N/D`, `АКБ В`) when `isUsable()`.
  - Right top: key metrics grid (`Скорость CAN`, `Обороты`, `ОЖ °C`, `Улица °C`, `Топливо %`) — displays `—` when unavailable (never fake `0`).
  - Right bottom: **integrated `MODERN` Climate block** (L/R temperature `°C`, `AC`, `AUTO`, `DUAL`, `Рециркуляция`, `Обдув`, шкала скорости вентилятора `0..7/12`), hidden or labeled `Ожидание данных климата (NTG 4.5)` until live `airData` arrives.
  - Header action button: **`Приборка`** (opens Task 8 `Sport Cockpit`).
- [ ] **Step 2: Update `vehicleZoneCard` (`50/25/25`)** to show compact live CAN speed / RPM / outside temp / voltage summary.
- [ ] **Step 3: Verify visually on `emulator-5554`** in `MODERN DARK`, `MODERN LIGHT`, and `50/25/25` with simulated CAN/Climate broadcasts.
- [ ] **Step 4: Build, test, commit.**

---

### Task 5: Top Command Bar Clock ↔ CAN Speed Toggle

**Files:**
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` (`dockIdleClockBar`, `tvDockClock`, `updateTopClockAndConn`)
- Modify: `app/src/main/res/layout/view_shell_dock.xml` (ensure `dockIdleClockBar` handles tap cleanly alongside existing swipe-down shade gesture!)

- [ ] **Step 1: Wire `onSingleTapConfirmed` inside existing `shadeSwipeDetector`** on `dockIdleClockBar` (so tapping toggles `clockShowsSpeed` **without** breaking swipe-down notification shade!).
- [ ] **Step 2: Render `tvDockClock`:**
  - When `!settings.clockShowsSpeed`: `HH:mm`.
  - When `settings.clockShowsSpeed`: `<speed> км/ч` from CAN-first `VehicleStatus` (if `STALE`, dimmer alpha; if `UNAVAILABLE`, `— км/ч` — never `0` from lost GPS!).
- [ ] **Step 3: Persist `clockShowsSpeed` in `DriveSettingsStore` and verify both tap-toggle and swipe-down shade on `emulator-5554`.**
- [ ] **Step 4: Commit.**

---

### Task 6: Extended COMAND Knob, Third-Party Media Registration & Clean ACC Sleep/Wake

**Files:**
- Modify: `app/src/main/java/com/c207/drive/EventCenterBridge.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

- [ ] **Step 1: Wire `IEventService.setKnobCallback`:**
  - Rotate left/right: cycle focused item when an overlay panel is open, or adjust zoom/track if desired (keep existing up=prev, down=next track mapping untouched!).
  - Long Back / Menu: return cleanly to `MainActivity` home scene.
- [ ] **Step 2: Register active third-party player with `EventCenter`:**
  - When `settings.thirdPartyMediaBroadcast` is true and a third-party app (`ru.yandex.music`, etc.) enters `media` zone or starts playing, send `com.szchoiceway.eventcenter.EventUtils.ZXW_ACTION_ENTER_THIRD_MEDIA` with package extra (so wheel/COMAND don't bounce back to stock player). Verify exact extra key from `EventCenter.apk` DEX before sending!
- [ ] **Step 3: Clean ACC sleep/wake handling:**
  - On `ACC_SLEEP = true` (`ACTION_ACC_SLEEP_STATUS_EVT` / `MCU_MSG_ACC_DISCONNECTED_EVT` / `KSW_ZXW_ACC_CONTROL_BEFORE`): pause active media playback, persist `activeZoneApps` + `activeProfileId`, hide transient overlays, call `vdHost.setDisplayAwake("nav", false)`.
  - On `ACC_SLEEP = false`: call `vdHost.setDisplayAwake("nav", true)`, restore saved `activeProfileId` + `activeZoneApps` softly without false `Сцена не применилась` toasts.
- [ ] **Step 4: Unit test state transitions + commit.**

---

### Task 7: Manual Brightness, «Погасить экран» & «Ночная трасса» Minimal Mode

**Files:**
- Create: `app/src/main/res/layout/overlay_night_drive.xml`
- Modify: `app/src/main/res/layout/overlay_quick_controls.xml` (add brightness slider + `Ночная трасса` button)
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

- [ ] **Step 1: Wire `btnQuickScreenOff`** to `iEventService.setBlackScreen(true)` with fallback to `EventCenterBridge.triggerScreenOff(this)`.
- [ ] **Step 2: Add manual brightness SeekBar (`0..100`)** in `Управление` calling `iEventService.setBacklight(val, nightVal)` (reads initial values from `SysVarProbe` / `COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS`).
- [ ] **Step 3: Add `overlay_night_drive.xml`** — pure `#000000` full-screen view showing dim centered `HH:mm` + CAN `<speed> км/ч` (manual button `Ночная трасса` only, **no auto day/night**). Single tap anywhere exits back to active scene.
- [ ] **Step 4: Verify visually on `emulator-5554` + commit.**

---

### Task 8: Full-Screen «Приборка / Sport Cockpit» Mode

**Files:**
- Create: `app/src/main/res/layout/overlay_sport_cockpit.xml`
- Create: `app/src/main/java/com/c207/drive/ui/SportCockpitView.kt` (lightweight custom arc gauge respecting `55 Hz` / `MotionMode`)
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

- [ ] **Step 1: Build clean `MODERN`-themed full-screen instrument panel** displaying large CAN speed, smooth RPM arc (`0..7000`), gear `P/R/N/D`, coolant temp, outside temp, battery voltage, fuel %, and door/trunk/hood alert icons (strictly `—` when `UNAVAILABLE`).
- [ ] **Step 2: Launchable from `E COUPÉ` header button** (`Приборка`); dismisses cleanly via `×` or `dockBack`.
- [ ] **Step 3: Visually verify on `emulator-5554` (`MODERN DARK` + `MODERN LIGHT`) with simulated CAN data + commit.**

---

### Task 9: Wi-Fi ADB (`5555`), WireGuard Quick Controls, Settings Backup/Restore, Clean Catalog & Full Diagnostics

**Files:**
- Create: `app/src/main/java/com/c207/drive/system/WifiAdbController.kt`
- Create: `app/src/main/java/com/c207/drive/system/SettingsBackup.kt`
- Create: `app/src/main/java/com/c207/drive/vehicle/SysVarProbe.kt`
- Create: `app/src/main/java/com/c207/drive/system/SensorProbe.kt`
- Modify: `app/src/main/java/com/c207/drive/AppDrawerCatalog.kt`
- Modify: `app/src/main/java/com/c207/drive/DiagnosticsExporter.kt`
- Modify: `app/src/main/res/layout/overlay_diagnostics.xml`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Test: `app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt`

- [ ] **Step 1: Write `WifiAdbController.kt`** implementing `enableTcp5555()` (`SystemProperties.set("service.adb.tcp.port", "5555")` + `ctl.stop/start adbd`, matching `EventCenter.apk`), `disableTcp()`, `currentPort()`, `isRunning()`, returning explicit `Result<String>` so `sepolicy` denial displays cleanly without crashing.
- [ ] **Step 2: Add `Wi-Fi ADB: 5555` + `WireGuard` buttons** in `Диагностика` (WireGuard button opens `com.wireguard.android` if installed, else shows short hint) + optional `wifiAdbAutoStart` toggle in `Система` (default `false` until confirmed in the car!).
- [ ] **Step 3: Implement `SettingsBackup.kt`** (export/import `settings_json` to `Download/c207_settings_backup.json` + helper to open downloaded APK via `FileProvider` `ACTION_VIEW`) + unit tests for malformed JSON / missing file / round-trip.
- [ ] **Step 4: Implement read-only `SysVarProbe.kt` & `SensorProbe.kt`** (`bmp285_0`, `ak0991x_0`, `ActivityManager.MemoryInfo`) and append everything (`IEventService` raw dump, MCU/TFT ver, `SysVar`, sensors, memory, `WifiAdb` status, `Sys_StatusBar_NaviBar_Auto_Hide_Pkg_Class` current value) into `DiagnosticsExporter.kt`!
- [ ] **Step 5: Clean `AppDrawerCatalog.kt` `HIDDEN_BY_DEFAULT`** to hide unused `com.ucloudlink.uservice`, `com.szchoiceway.carktv`, `com.szchoiceway.ksw_dvd`, `com.szchoiceway.ksw_cmmb` (still accessible via «Показывать системные»).
- [ ] **Step 6: Verify `Wi-Fi ADB`, `SettingsBackup`, and full `c207_diag_*.txt` export on `emulator-5554` + commit.**

---

### Task 10: Scene-Switch Gestures, Optional Network-Time RTC Sync & Full Verification / Sign

**Files:**
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`

- [ ] **Step 1: Add 2-finger horizontal swipe on `workspaceLayer`** (optional/guarded so single-finger map pan on `C207_nav` is never affected!) to cycle `Город 70/30 ↔ Баланс 50/50 ↔ Навигация 100%`.
- [ ] **Step 2: Add manual button «Синхр. время авто»** in `Система` calling `iEventService.sendRtcTime(...)` using **current system/network time** (only if `year >= 2026`, never relying on GPS!).
- [ ] **Step 3: Run full verification gate:**
  - `gradle testDebugUnitTest assembleDebug --no-daemon` (all tests pass!)
  - Sign `d:\GT7\C207Drive\C207Drive-v3-rc-platform.apk` + `apksigner verify`
  - Install and visually inspect on `emulator-5554` (`2400×896`, `300 dpi`):
    - `MODERN DARK` + `MODERN LIGHT` standby
    - `70/30`, `50/50`, `50/25/25` dual `VirtualDisplay`
    - Unified `E COUPÉ` + Climate panel
    - `Sport Cockpit` full-screen gauge view
    - `Night Drive` minimal black view
    - Clock ↔ Speed tap toggle + top-bar swipe-down shade
    - `Диагностика` + `c207_diag_*.txt` export + `Share` sheet
    - `VirtualDisplay ↔ Freeform` round-trip toggle
    - Zero `AndroidRuntime:E` crashes in `logcat`
- [ ] **Step 4: Commit all remaining changes cleanly on `v3-living-cockpit`.**

---

## Self-Review Summary

- **Spec coverage:** Every accepted item from `C207_DRIVE_IMPROVEMENTS_ROADMAP.md` and user feedback is mapped to Tasks 1–10. Excluded items (auto day/night, 360°/parktronic, EQ/DSP, ambient RGB) and deferred BT call overlay are explicitly listed under Non-Goals.
- **No placeholders:** Every file path, interface, model field, method signature, and test class is specified concretely; DEX transaction codes & NTG 4.5 byte offsets are explicitly gated by Step 1 inspection of the backed-up APKs before writing decoder code.
- **Safety:** Zero system partition writes, strictly read-only initial probes for `IEventService` and `SysVarProvider`, CAN-first speed policy with no GPS-dropout `0` reset, and preserved `Freeform` fallback + WireGuard-friendly `Wi-Fi ADB: 5555`.
- **Review Focus coverage:** All 5 failure modes (`EventService` absent, bad `notifyEvt` bytes, GPS dropout, `sepolicy` denial on Wi-Fi ADB, `SurfaceView`/empty-VD lifecycle) have explicit handling and verification steps in Tasks 1, 2, 3, and 9.
