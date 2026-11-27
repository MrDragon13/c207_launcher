# C207 Drive — Design Specification (v1.0)

**Date:** 2026-11-27  
**Target Device:** MEKEDE `W207BP-685B-2K` (`GT7HPro-CAR`, ZXW platform, Snapdragon 685, 8/128 GB, Android 14 / SDK 34)  
**Target Vehicle:** Mercedes-Benz E-Class Coupe C207 (2013, LHD, COMAND NTG 4.5, Harman/Kardon Logic 7, OEM 360 camera)  
**Package:** `com.c207.drive` (`android:sharedUserId="android.uid.system"`, signed with AOSP `platform` key `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`)

---

## 1. Goals & Constraints

### Goals
- Provide a distraction-free, Mercedes-aligned Android launcher tailored to the ultrawide `2400×896` (`300 dpi`, `55 Hz`) display.
- Deliver instant **"70/30 Driving Mode"**:
  - **Left 70% (`0, 112 – 1680, 896`):** Full native navigation app (`ru.yandex.yandexnavi`, `ru.dublgis.dgismobile`, or `com.google.android.apps.maps`).
  - **Right 30% (`1680, 112 – 2400, 896`):** Compact telemetry bar (Speed + Weather) + Yandex Music control card + 4-button quick dock.
- Provide a clean **Dashboard Mode** when no navigation window is active, plus an organized **App Drawer** with human-readable labels for stock ZXW apps and direct **COMAND NTG 4.5** / **360 Camera** integration via `EventCenter`.

### Hard Constraints (Non-Negotiable)
- **Zero system-partition risk:** No modifications to `/system`, `/system_ext`, `/product`, `/vendor`, `boot`, `super`, or `vbmeta`. Delivered as a single `platform`-signed APK.
- **Keep stock status bar (`112 px` top inset):** Dynamic layout calculation via `WindowMetrics` and `WindowInsets.Type.systemBars()` (effective workspace `2400×784`).
- **Coexist with ZXW services:** Never kill or block `SystemUI`, `EventCenter`, MCU, CAN, or OEM camera handling.
- **No background polling:** Use event-driven callbacks (`MediaController.Callback`, `OnActiveSessionsChangedListener`, `TaskStackListener`, `BroadcastReceiver`, `LocationListener` only while active).
- **LHD & COMAND Knob ergonomics:** Touch targets $\ge 64\text{ dp}$, primary actions biased toward the driver side (left edge of the right column), full `DPAD` focus navigation with `#86B4FF` (or chosen accent) focus ring.

---

## 2. Visual System & Layout (Mercedes-Benz NTG 4.5 / MBUX OEM Aesthetic)

### Visual Philosophy — "OEM Factory Integration"
- Designed to look like a factory Mercedes-Benz multimedia system bridging **C207 NTG 4.5** hardware and **modern MBUX Zero Layer** clarity rather than a generic Android tablet UI:
  - **Surface Hierarchy:** Deep obsidian root `#0C0F14`, brushed-slate cards `#161B22` with subtle hairline metallic borders (`1 dp` `#2C3440`), active tile subtle top highlight (`#222933`).
  - **C207 Cabin Accents (selectable):**
    - **C207 NTG Amber (default):** `#F5A642` (matches the 2013 E-Class Coupe physical cabin button/instrument backlighting).
    - **AMG Ice Silver:** `#86B4FF` / `#D8E2EE`.
    - **AMG Performance Red:** `#E04848`.
  - **Typography:** Crisp sans-serif with wide-tracked (`letterSpacing = 0.08f`) uppercase OEM section labels (`НАВИГАЦИЯ`, `МЕДИА`, `АВТОМОБИЛЬ`), `fontFeatureSettings = "tnum"` on numeric speed/timers.
  - **Iconography:** Custom monochrome/silver Android VectorDrawable icons (`2 dp` stroke, Mercedes COMAND/MBUX style) — zero emoji glyphs or cartoon icons.
  - **COMAND Selector Feel:** `DPAD` focus renders a crisp metallic + accent outer halo (`2.5 dp`) and subtle elevation shift so navigating with the C207 rotary knob feels native.

### Display Zones (`2400×784` below `112 px` status bar)

#### A. Right 30% Column (`720×784`, persistent across Dashboard & 70/30)
1. **Top Telemetry Strip (compact, single row):**
   - Current speed in `km/h` (from `EventCenter` CAN `originalSpeed`, fallback to GPS `Location.getSpeed()`; shows `P` / park status cleanly when `0 km/h` and handbrake/park is engaged).
   - Outside/weather temperature & minimal vector condition icon (cached HTTP weather refresh every 45 min when network available; degrades gracefully when offline).
2. **Center Media Card (`ru.yandex.music` primary, fallback to active media session whitelist):**
   - Large square album cover framed with a hairline metallic border (tap toggles full Yandex Music; horizontal swipe skips prev/next track).
   - Track title + artist (single-line ellipsized).
   - Thin progress bar + `elapsed / total` timer (updates at 1 Hz *only* when `PlaybackState.STATE_PLAYING`; supports seek).
   - Large vector transport row: `Prev` (`64×64 dp`), `Play/Pause` (`80×64 dp`), `Next` (`64×64 dp`).
   - Conditional `Dislike` / `Like` vector row bound to Yandex Music `PlaybackState.CustomAction`.
3. **Bottom Quick Dock (4 large `64+ dp` OEM-styled buttons):**
   - **Apps:** Toggles App Drawer overlay (in the left 70% area when in Dashboard, or floating cleanly without killing music).
   - **COMAND:** Triggers `EventCenter` switch to OEM NTG 4.5 (`ACTION_SWITCH_ORIGINACAR`).
   - **360 Cam:** Launches `com.ivicar.avm/com.szchoiceway.AvmActivity` (or `com.szchoiceway.ksw_fc` per user preference).
   - **Map / Layout:** Tap switches `70/30 ↔ 100% Fullscreen Map` (or launches last map if closed); long-press cycles active map provider (`Яндекс → 2ГИС → Google`).

#### B. Left 70% Area (`1680×784`)
- **In Dashboard Mode (MBUX / NTG Fusion):**
  - Primary zone: **C207 Navigation & Quick Drive** — 3 sleek dark-metallic map cards (`Яндекс Навигатор`, `2ГИС`, `Google Карты`) launching directly into `70/30`, paired with a clean **C207 Coupe Vehicle Card** showing live CAN states where available (door open status, park brake, seat belt, outside temp, TPMS shortcut).
  - Secondary row: Quick vehicle tiles (`COMAND NTG`, `Приборка`, `360 Камера`, `DSP / Logic 7`, `Bluetooth`, `ZLink5`, `Настройки C207`).
- **In Driving 70/30 Mode:**
  - `FreeformNavigationHost` positions the active navigation task directly over `Rect(0, sysTop, width * 0.70, sysBottom)` (`0, 112 - 1680, 896`) while `C207 Drive` remains visible underneath on the right 30%.
  - Note: Because `SystemUI` stays unmodified, `C207 Drive` keeps its full window (`0..2400`) or occupies the right side while the navigation `freeform` task sits on top of the left 70% (`0..1680`). Touch events in `0..1680` go directly to the navigation window; touch events in `1680..2400` go directly to `C207 Drive`.

---

## 3. Windowing Architecture (`NavigationHost`)

### Interface Contract
```kotlin
interface NavigationHost {
    fun launchAppInZone(context: Context, packageName: String, activityName: String?, bounds: Rect): Boolean
    fun resizeActiveTask(bounds: Rect): Boolean
    fun toggleFullscreen(context: Context, fullBounds: Rect, zoneBounds: Rect): Boolean
    fun ensureZoneGeometry(zoneBounds: Rect)
    fun release()
}
```

### `FreeformNavigationHost` (v1.0 Implementation)
1. **Launch + Immediate Resize:**
   - Creates launch `Intent` (`FLAG_ACTIVITY_NEW_TASK`, **no** `FLAG_ACTIVITY_LAUNCH_ADJACENT` so Android does not trigger 50/50 split-screen).
   - Sets `ActivityOptions.setLaunchWindowingMode(5)` (`WINDOWING_MODE_FREEFORM`) and `setLaunchBounds(bounds)`.
   - Because Android ignores `setLaunchBounds` when bringing an *existing* task forward or applies default freeform dimensions to new tasks, `FreeformNavigationHost` resolves the target package's `taskId` via `IActivityTaskManager.getTasks(...)` (permitted via `android.uid.system` + `MANAGE_ACTIVITY_TASKS`) and calls `IActivityTaskManager.resizeTask(taskId, bounds, RESIZE_MODE_FORCED)` (plus `setTaskWindowingMode(taskId, 5)` if the task was previously `fullscreen`), with short retry verification (`100 ms`, `350 ms`).
2. **Task & Geometry Guard (`TaskStackListener`):**
   - Registers a `TaskStackListener` (or `TaskStackChangeListener` via `IActivityTaskManager`) to detect when:
     - The navigation task is closed or minimized → `C207 Drive` cleanly transitions back to Dashboard Mode.
     - Another fullscreen app (e.g. Play Store, Settings) is opened → `C207 Drive` yields without fighting focus.
3. **Future `TaskViewNavigationHost` & `VirtualDisplayNavigationHost`:**
   - Preserved behind `NavigationHost` interface with zero UI changes needed if a future ROM/SystemUI allows `TaskViewTransitions` binding.

---

## 4. Hardware Integration (`EventCenterBridge`) & Tesla-Style CAN Telemetry

- **Full CAN Bus Subscription (`com.szchoiceway.eventcenter`):**
  - Listens to all available ZXW CAN/MCU channels simultaneously:
    - `com.choiceway.eventcenter.EventUtils.ZXW_CAN_SPEED_EVT` (`ZXW_CAN_SPEED_EVT_EXTRA`) — vehicle speed.
    - `com.choiceway.eventcenter.EventUtils.ZXW_CAN_ROTATING_SPEED_EVT` (`ZXW_CAN_ROTATING_SPEED_EVT_EXTRA`) — engine RPM.
    - `com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT` (`ZXW_CAN_SEATBELT_EVT_EXTRA`) — seatbelt warning.
    - `com.szchoiceway.eventcenter.EventUtils.MCU_CAR_CAN_INFO` (`EventUtils.CAR_CAN_DATA`) & `ACTION_WYD_WIDGETS_CAR_INFOR_EVT` & `CAN_NEW_CAR_AIR_DATA_INFO_EVT` & `ACTION_WYD_CAN_TPMS_INFOR_EVT` — doors (FL/FR/RL/RR/trunk/hood), handbrake/park (`KESAIWEI_RECORD_PARK`), outside temp, fuel level, climate/air info, TPMS pressures, and raw byte frame for live diagnostics.
  - Binds optionally to `com.szchoiceway.eventcenter.EventService` (`IEventService`) and reads `SysVarProvider` (`KESAIWEI_RECORD_PARK`, `KESAIWEI_RECORD_BELT`, etc.) when available.
- **Tesla-Style Dynamic C207 Coupe Visualization:**
  - **In Dashboard Mode (C207 Live Car Card):** Vector silhouette of the Mercedes-Benz C207 Coupe with live animated/accented **open-door / trunk highlights**, **park `(P)` / seatbelt badges**, **engine RPM power bar**, **fuel & outside temp**, and **live speed** (`tnum` tabular numerals).
  - **Context-Aware Right 30% Telemetry Strip:** While driving (`speed > 0`), displays crisp Speed (`km/h`) + subtle AMG/Tesla-style thin **RPM progress arc/bar** + outside temp; when parked (`speed == 0` / handbrake engaged), smoothly surfaces **Park (`P`)** indicator + quick **360 Cam / COMAND / Screen Off** pills.
- **OEM COMAND & MIPI Switch:** Sends `ACTION_SWITCH_ORIGINACAR` / `MIPI_ORIGINAL_ACTION_ENTER` to switch cleanly to NTG 4.5.
- **Rotary Knob & Key Events:** Listens for `ZXW_CAN_KEY_EVT` and `ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_EVT` (`LEFT_HANDED` / `RIGHT_HANDED`) alongside standard Android `DPAD` focus events.
- **Sleep / Wake & 360 Camera Recovery:** Listens for `ACTION_ACC_SLEEP_STATUS_EVT` and `IS_360CAMERA_START_STOP` to restore `70/30` geometry after ACC wake or camera exit.
- **Display Blackout:** Sends `EventUtils.ZXW_ACTION_SHOW_BLACK_SCREEN` for instant night parking screen-off.
- **Live CAN Inspector (in Settings):** Real-time read-only log of all incoming `EventCenter` actions/extras and raw CAN bytes (`MCU_CAR_CAN_INFO`) for in-car verification on C207 (`canProtocolSelection=33`).

---

## 5. App Drawer & Settings

### App Drawer (`AppDrawerOverlay`)
- Triggered from the Dock `Apps` button; renders inside the Left 70% container (so Music stays controllable).
- **Categories:** `Все`, `Авто`, `Навигация`, `Медиа`, `Система`.
- **Curated Labels & Hiding:** Maps ZXW technical package names (`com.ivicar.avm` → `Камера 360`, `com.szchoiceway.ksw_fc` → `Фронт. камера`, `com.szchoiceway.ksw_dashboard` → `Приборка`, `com.szchoiceway.dsp` → `DSP`) and hides installer/factory clutter (`FatSet`, `ApkInstall`, `LogCapture`, `TestTools`, `UpdateMCU`) behind an optional "Показать системные" toggle.
- **Long-Press Menu:** Launch in `70%` left zone / Launch `100%` fullscreen / Pin to Dashboard shortcuts.

### Settings Screen (`SettingsActivity` or Overlay)
- Startup mode: `Дашборд` vs `Автозапуск 70/30` (and preferred default navigator).
- Auto-restore `70/30` after `ACC Wake` and `360 Camera`.
- Speed source: `Авто (CAN → GPS)` / `Только GPS` / `Скрыть`.
- Accent color: `Лёд (#86B4FF)` / `Янтарь (#FFB35C)` / `Белый (#E1E6ED)`.
- Screen Off (`ZXW_ACTION_SHOW_BLACK_SCREEN`) trigger.
- Diagnostics panel (read-only): App UID, `NotificationListener` status, active `MediaController` package, `WindowMetrics` & `Insets`, `EventCenter` status, plus JSON config export/import to `/sdcard/Download/`.

---

## 6. Verification Plan

1. **Unit tests (JVM):**
   - Bounds calculation from `WindowMetrics` + `WindowInsets` (`70/30` & `100%`).
   - Media session priority & custom action (`like` / `dislike`) matching.
   - App categorization, label mapping, and settings JSON serialization.
2. **On-device ADB verification (`GT7HPro-CAR`):**
   - Install `platform`-signed APK (NOT set as default `HOME` until user confirms).
   - Verify `FreeformNavigationHost` launches & auto-resizes `ru.yandex.yandexnavi`, `ru.dublgis.dgismobile`, and `com.google.android.apps.maps` into exact `Rect(0, 112, 1680, 896)` with zero ADB intervention.
   - Verify touch passthrough on both halves, `DPAD` knob focus ring, Yandex Music controls + swipe + Like/Dislike, App Drawer 70%/100% launch, and `COMAND` / `360 Camera` triggers via `screencap` + `dumpsys activity activities`.
