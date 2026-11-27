# C207 Drive (v1.0) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the complete `C207 Drive` v1.0 Mercedes-aligned Android car launcher (`com.c207.drive`) with dual Dashboard / 70-30 Driving modes, `IActivityTaskManager.resizeTask` freeform control, Yandex Music `MediaSession` panel, ZXW `EventCenter` CAN/COMAND/360 integration, curated App Drawer, and Settings/Diagnostics.

**Architecture:** Clean modular Kotlin components on native Android Views/XML (`minSdk = 34`, `targetSdk = 34`) signed with the public AOSP `platform` key (`android:sharedUserId="android.uid.system"`). Pure domain helpers (geometry calculation, settings serialization, media state mapping, app drawer catalog, task selection) are separated from Android framework wrappers (`MainActivity`, `FreeformNavigationHost`, `EventCenterBridge`, `MediaSessionController`) so all core logic is JVM unit-tested before device verification.

**Tech Stack:** Kotlin 1.9.22, Android SDK 34, JDK 17, Gradle 8.5, AppCompat 1.6.1, JUnit 4.13.2, `apksigner` (AOSP `platform` key).

**Spec:** [2026-11-27-c207-drive-launcher-design.md](file:///d:/GT7/C207Drive/docs/superpowers/specs/2026-11-27-c207-drive-launcher-design.md)

## Global Constraints
- Package: `com.c207.drive`, `android:sharedUserId="android.uid.system"`, `minSdk = 34`, `targetSdk = 34`, JDK 17.
- Signed with AOSP `platform` key (`c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`).
- Zero changes to `/system`, `/system_ext`, `/product`, `/vendor`, `boot`, `super`, `vbmeta`; never kill `SystemUI`, `EventCenter`, MCU, or CAN services.
- Preserve stock top `112 px` status bar; compute work area dynamically via `WindowMetrics` + `WindowInsets.Type.systemBars()`.
- Event-driven callbacks only (no aggressive background polling); touch targets $\ge 64\text{ dp}$; full `DPAD` focus support.
- Do NOT register `android.intent.category.HOME` as default or overwrite the user's HOME launcher automatically during dev/test unless requested.

## Review Focus
1. **Malformed or partial JSON on settings import** — importing corrupted or unrecognized enum values must preserve defaults rather than crashing `DriveSettingsStore` (pinned in Task 2).
2. **Existing fullscreen navigation task failing to enter freeform** — `FreeformNavigationHost` must resolve the target package's `taskId`, switch its windowing mode to `5`, and resize even when the app already has a running task (pinned in Task 3).
3. **Null or zero-duration media metadata / competing EventCenter media sessions** — `MediaSessionController` must ignore `com.szchoiceway.eventcenter` and never divide by zero when `duration <= 0` (pinned in Task 5).
4. **Malformed or missing extras in `EventCenter` CAN/sleep/camera broadcasts** — `EventCenterBridge` must gracefully fall back to GPS speed and ignore unknown action payloads without throwing (pinned in Task 4).
5. **Unusual or zero-inset display metrics** — `DisplayMetricsCalculator` must clamp coordinates safely and never produce negative width/height bounds (pinned in Task 1).

---

### Task 1: Unit Test Setup & Layout Geometry Calculator (`DisplayMetricsCalculator`)

**Files:**
- Modify: `d:\GT7\C207Drive\app\build.gradle.kts`
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\DisplayMetricsCalculator.kt`
- Test: `d:\GT7\C207Drive\app\src\test\java\com\c207\drive\DisplayMetricsCalculatorTest.kt`

**Interfaces:**
- Consumes: `widthPx: Int, heightPx: Int, insetLeft: Int, insetTop: Int, insetRight: Int, insetBottom: Int`
- Produces: `data class ZoneBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)`, `DisplayMetricsCalculator.calculateLeft70Bounds(...)`, `DisplayMetricsCalculator.calculateFullscreenBounds(...)`, `DisplayMetricsCalculator.calculateRight30Width(...)`

- [ ] **Step 1: Add JUnit 4 test dependency to `app/build.gradle.kts`**

```kotlin
dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    testImplementation("junit:junit:4.13.2")
}
```

- [ ] **Step 2: Write the failing unit tests** (`DisplayMetricsCalculatorTest.kt`)

```kotlin
package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayMetricsCalculatorTest {
    @Test
    fun gt7DisplayWith112TopInsetProducesExact7030Bounds() {
        val nav = DisplayMetricsCalculator.calculateLeft70Bounds(2400, 896, 0, 112, 0, 0)
        assertEquals(ZoneBounds(0, 112, 1680, 896), nav)

        val full = DisplayMetricsCalculator.calculateFullscreenBounds(2400, 896, 0, 112, 0, 0)
        assertEquals(ZoneBounds(0, 112, 2400, 896), full)

        assertEquals(720, DisplayMetricsCalculator.calculateRight30Width(2400, 0, 0))
    }

    @Test
    fun zeroOrOversizedInsetsClampSafely() {
        val zero = DisplayMetricsCalculator.calculateLeft70Bounds(1920, 720, 0, 0, 0, 0)
        assertEquals(ZoneBounds(0, 0, 1344, 720), zero)

        val clamped = DisplayMetricsCalculator.calculateLeft70Bounds(100, 100, 80, 90, 80, 90)
        assertEquals(0, clamped.right - clamped.left)
        assertEquals(0, clamped.bottom - clamped.top)
    }
}
```

- [ ] **Step 3: Run test to verify it fails**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: FAIL (`Unresolved reference: DisplayMetricsCalculator`).

- [ ] **Step 4: Implement `DisplayMetricsCalculator.kt`**

```kotlin
package com.c207.drive

data class ZoneBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

object DisplayMetricsCalculator {
    fun calculateLeft70Bounds(
        widthPx: Int,
        heightPx: Int,
        insetLeft: Int,
        insetTop: Int,
        insetRight: Int,
        insetBottom: Int
    ): ZoneBounds {
        val safeLeft = insetLeft.coerceIn(0, widthPx)
        val safeRight = (widthPx - insetRight).coerceIn(safeLeft, widthPx)
        val safeTop = insetTop.coerceIn(0, heightPx)
        val safeBottom = (heightPx - insetBottom).coerceIn(safeTop, heightPx)
        val workWidth = safeRight - safeLeft
        val navRight = safeLeft + (workWidth * 70) / 100
        return ZoneBounds(safeLeft, safeTop, navRight, safeBottom)
    }

    fun calculateFullscreenBounds(
        widthPx: Int,
        heightPx: Int,
        insetLeft: Int,
        insetTop: Int,
        insetRight: Int,
        insetBottom: Int
    ): ZoneBounds {
        val safeLeft = insetLeft.coerceIn(0, widthPx)
        val safeRight = (widthPx - insetRight).coerceIn(safeLeft, widthPx)
        val safeTop = insetTop.coerceIn(0, heightPx)
        val safeBottom = (heightPx - insetBottom).coerceIn(safeTop, heightPx)
        return ZoneBounds(safeLeft, safeTop, safeRight, safeBottom)
    }

    fun calculateRight30Width(widthPx: Int, insetLeft: Int, insetRight: Int): Int {
        val safeLeft = insetLeft.coerceIn(0, widthPx)
        val safeRight = (widthPx - insetRight).coerceIn(safeLeft, widthPx)
        val workWidth = safeRight - safeLeft
        return workWidth - (workWidth * 70) / 100
    }
}
```

- [ ] **Step 5: Run test to verify it passes**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: PASS.

---

### Task 2: Settings Repository & JSON Export/Import (`DriveSettingsStore`)

**Files:**
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\DriveSettings.kt`
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\DriveSettingsStore.kt`
- Test: `d:\GT7\C207Drive\app\src\test\java\com\c207\drive\DriveSettingsTest.kt`

**Interfaces:**
- Produces: `enum class StartupMode { DASHBOARD, DRIVING_7030 }`, `enum class AccentTheme { NTG_AMBER, AMG_ICE, POLAR_WHITE }`, `enum class SpeedSource { AUTO_CAN_GPS, GPS_ONLY, HIDDEN }`, `data class DriveSettings(...)`, `DriveSettingsCodec.toJson(DriveSettings): String`, `DriveSettingsCodec.fromJson(String, DriveSettings): DriveSettings`, `DriveSettingsStore(context)`

- [ ] **Step 1: Write the failing unit test** (`DriveSettingsTest.kt`)

```kotlin
package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class DriveSettingsTest {
    @Test
    fun roundTripJsonPreservesAllFields() {
        val original = DriveSettings(
            startupMode = StartupMode.DRIVING_7030,
            defaultNavPackage = "ru.dublgis.dgismobile",
            accentTheme = AccentTheme.AMG_ICE,
            speedSource = SpeedSource.GPS_ONLY,
            autoRestoreAfterAcc = false,
            autoRestoreAfter360 = true,
            showSystemApps = true
        )
        val json = DriveSettingsCodec.toJson(original)
        val parsed = DriveSettingsCodec.fromJson(json, DriveSettings())
        assertEquals(original, parsed)
    }

    @Test
    fun malformedJsonOrUnknownEnumsFallBackSafely() {
        val fallback = DriveSettings()
        assertEquals(fallback, DriveSettingsCodec.fromJson("{not-valid", fallback))
        val badEnum = DriveSettingsCodec.fromJson(
            """{"startupMode":"BOGUS","accentTheme":"UNKNOWN","autoRestoreAfterAcc":false}""",
            fallback
        )
        assertEquals(StartupMode.DASHBOARD, badEnum.startupMode)
        assertEquals(AccentTheme.NTG_AMBER, badEnum.accentTheme)
        assertEquals(false, badEnum.autoRestoreAfterAcc)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: FAIL.

- [ ] **Step 3: Implement `DriveSettings.kt` and `DriveSettingsStore.kt`**
Use `org.json.JSONObject` in `DriveSettingsCodec` (works cleanly on Android runtime; wait: on local JVM `org.json` in `android.jar` is stubbed unless using a lightweight JSON builder/parser — therefore write pure Kotlin key-value JSON serialization in `DriveSettingsCodec` with zero `org.json` stub dependency so JVM unit tests run reliably!).

```kotlin
package com.c207.drive

enum class StartupMode { DASHBOARD, DRIVING_7030 }
enum class AccentTheme(val hexColor: Int) {
    NTG_AMBER(0xFFF5A642.toInt()),
    AMG_ICE(0xFF86B4FF.toInt()),
    POLAR_WHITE(0xFFE1E6ED.toInt())
}
enum class SpeedSource { AUTO_CAN_GPS, GPS_ONLY, HIDDEN }

data class DriveSettings(
    val startupMode: StartupMode = StartupMode.DASHBOARD,
    val defaultNavPackage: String = "ru.yandex.yandexnavi",
    val accentTheme: AccentTheme = AccentTheme.NTG_AMBER,
    val speedSource: SpeedSource = SpeedSource.AUTO_CAN_GPS,
    val autoRestoreAfterAcc: Boolean = true,
    val autoRestoreAfter360: Boolean = true,
    val showSystemApps: Boolean = false
)

object DriveSettingsCodec {
    fun toJson(s: DriveSettings): String = buildString {
        append('{')
        append("\"startupMode\":\"").append(s.startupMode.name).append("\",")
        append("\"defaultNavPackage\":\"").append(escape(s.defaultNavPackage)).append("\",")
        append("\"accentTheme\":\"").append(s.accentTheme.name).append("\",")
        append("\"speedSource\":\"").append(s.speedSource.name).append("\",")
        append("\"autoRestoreAfterAcc\":").append(s.autoRestoreAfterAcc).append(',')
        append("\"autoRestoreAfter360\":").append(s.autoRestoreAfter360).append(',')
        append("\"showSystemApps\":").append(s.showSystemApps)
        append('}')
    }

    fun fromJson(json: String, fallback: DriveSettings = DriveSettings()): DriveSettings {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return fallback
        val map = parseFlatObject(trimmed) ?: return fallback
        return DriveSettings(
            startupMode = parseEnum(map["startupMode"], fallback.startupMode),
            defaultNavPackage = map["defaultNavPackage"]?.takeIf { it.isNotBlank() } ?: fallback.defaultNavPackage,
            accentTheme = parseEnum(map["accentTheme"], fallback.accentTheme),
            speedSource = parseEnum(map["speedSource"], fallback.speedSource),
            autoRestoreAfterAcc = map["autoRestoreAfterAcc"]?.toBooleanStrictOrNull() ?: fallback.autoRestoreAfterAcc,
            autoRestoreAfter360 = map["autoRestoreAfter360"]?.toBooleanStrictOrNull() ?: fallback.autoRestoreAfter360,
            showSystemApps = map["showSystemApps"]?.toBooleanStrictOrNull() ?: fallback.showSystemApps
        )
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, default: T): T =
        raw?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    private fun escape(v: String): String = v.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun parseFlatObject(obj: String): Map<String, String>? {
        val inner = obj.substring(1, obj.length - 1).trim()
        if (inner.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, String>()
        val pairRegex = Regex("\"([^\"]+)\"\\s*:\\s*(\"([^\"]*)\"|true|false)")
        val matches = pairRegex.findAll(inner).toList()
        if (matches.isEmpty()) return null
        for (m in matches) {
            val k = m.groupValues[1]
            val v = if (m.groupValues[2].startsWith("\"")) m.groupValues[3] else m.groupValues[2]
            result[k] = v
        }
        return result
    }
}
```

And `DriveSettingsStore.kt`:

```kotlin
package com.c207.drive

import android.content.Context

class DriveSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("c207_drive_settings", Context.MODE_PRIVATE)

    fun load(): DriveSettings {
        val raw = prefs.getString("settings_json", null) ?: return DriveSettings()
        return DriveSettingsCodec.fromJson(raw, DriveSettings())
    }

    fun save(settings: DriveSettings) {
        prefs.edit().putString("settings_json", DriveSettingsCodec.toJson(settings)).apply()
    }
}
```

- [ ] **Step 4: Run test to verify it passes**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: PASS.

---

### Task 3: `NavigationHost` & `FreeformNavigationHost` (`resizeTask` + `TaskStackListener`)

**Files:**
- Modify: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\NavigationHost.kt`
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\TaskGeometryResolver.kt`
- Test: `d:\GT7\C207Drive\app\src\test\java\com\c207\drive\TaskGeometryResolverTest.kt`

**Interfaces:**
- Consumes: `ZoneBounds` (Task 1)
- Produces: `NavigationHost` (`launchAppInZone`, `resizeActiveTask`, `toggleFullscreen`, `ensureZoneGeometry`, `release`), `FreeformNavigationHost`, `TaskViewNavigationHost`, `VirtualDisplayNavigationHost`, `TaskGeometryResolver.findLatestTaskId(tasks, pkg)`

- [ ] **Step 1: Write the failing unit test** (`TaskGeometryResolverTest.kt`)

```kotlin
package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskGeometryResolverTest {
    @Test
    fun selectsMatchingPackageTaskIdAndHandlesMissing() {
        val entries = listOf(
            TaskSummary(taskId = 5, basePackage = "com.android.launcher3", topPackage = "com.android.launcher3"),
            TaskSummary(taskId = 61, basePackage = "ru.yandex.yandexnavi", topPackage = "ru.yandex.yandexnavi")
        )
        assertEquals(61, TaskGeometryResolver.findLatestTaskId(entries, "ru.yandex.yandexnavi"))
        assertNull(TaskGeometryResolver.findLatestTaskId(entries, "ru.dublgis.dgismobile"))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: FAIL.

- [ ] **Step 3: Implement `TaskGeometryResolver.kt` and update `NavigationHost.kt`**
Implement `FreeformNavigationHost` using `ActivityOptions.setLaunchWindowingMode(5)` + `setLaunchBounds(rect)` AND `ActivityTaskManager.getService()` reflection (`getTasks(20)`, `setTaskWindowingMode(taskId, 5)`, `resizeTask(taskId, rect, 1)`) posted at `+120ms` and `+350ms` via `Handler(Looper.getMainLooper())` so both brand-new and existing fullscreen tasks snap cleanly to `Rect(0, 112, 1680, 896)`.

- [ ] **Step 4: Run test to verify it passes**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: PASS.

---

### Task 4: `EventCenterBridge`, Full CAN Bus Decoder & Telemetry (`TelemetryController`)

**Files:**
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\TelemetryResolver.kt`
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\EventCenterBridge.kt`
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\TelemetryController.kt`
- Test: `d:\GT7\C207Drive\app\src\test\java\com\c207\drive\TelemetryResolverTest.kt`

**Interfaces:**
- Consumes: `SpeedSource` (Task 2)
- Produces: `CanCarState(speedKmh: Int?, rpm: Int?, isParked: Boolean?, seatbeltAlert: Boolean?, doorFL: Boolean, doorFR: Boolean, doorRL: Boolean, doorRR: Boolean, trunkOpen: Boolean, hoodOpen: Boolean, outsideTempC: Float?, fuelPercent: Int?, rawHexDump: String)`, `TelemetryState(speedKmh: Int?, rpm: Int?, isParked: Boolean, weatherTempC: Int?, weatherLabel: String, canState: CanCarState)`, `EventCenterBridge.switchToComand(context)`, `EventCenterBridge.triggerScreenOff(context)`, `TelemetryController`

- [ ] **Step 1: Write the failing unit test** (`TelemetryResolverTest.kt`)

```kotlin
package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryResolverTest {
    @Test
    fun selectsCanOverGpsInAutoAndRespectsHiddenMode() {
        assertEquals(64, TelemetryResolver.resolveSpeedKmh(SpeedSource.AUTO_CAN_GPS, canSpeed = 64, gpsSpeed = 62))
        assertEquals(62, TelemetryResolver.resolveSpeedKmh(SpeedSource.AUTO_CAN_GPS, canSpeed = null, gpsSpeed = 62))
        assertEquals(62, TelemetryResolver.resolveSpeedKmh(SpeedSource.GPS_ONLY, canSpeed = 64, gpsSpeed = 62))
        assertNull(TelemetryResolver.resolveSpeedKmh(SpeedSource.HIDDEN, canSpeed = 64, gpsSpeed = 62))
        assertNull(TelemetryResolver.resolveSpeedKmh(SpeedSource.AUTO_CAN_GPS, canSpeed = -5, gpsSpeed = null))
    }

    @Test
    fun parsesCanByteArraySafelyWithoutCrashingOnShortOrNullFrames() {
        val empty = TelemetryResolver.parseRawCanInfo(null)
        assertEquals("", empty.rawHexDump)

        val shortFrame = TelemetryResolver.parseRawCanInfo(byteArrayOf(0x01, 0x0A))
        assertEquals("01 0A", shortFrame.rawHexDump)
        assertTrue(shortFrame.rpm == null)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: FAIL.

- [ ] **Step 3: Implement `TelemetryResolver.kt`, `EventCenterBridge.kt`, and `TelemetryController.kt`**
Include receivers for all ZXW CAN/vehicle events (`com.choiceway.eventcenter.EventUtils.ZXW_CAN_SPEED_EVT`, `ZXW_CAN_ROTATING_SPEED_EVT`, `ZXW_CAN_SEATBELT_EVT`, `ZXW_CAN_KEY_EVT`, `ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_EVT`, `com.szchoiceway.eventcenter.EventUtils.MCU_CAR_CAN_INFO`, `ACTION_ACC_SLEEP_STATUS_EVT`, `IS_360CAMERA_START_STOP`, `ACTION_WYD_WIDGETS_CAR_INFOR_EVT`, `CAN_NEW_CAR_AIR_DATA_INFO_EVT`, `ACTION_WYD_CAN_TPMS_INFOR_EVT`), plus `ACTION_SWITCH_ORIGINACAR`, `ZXW_ACTION_SHOW_BLACK_SCREEN`, live CAN ring-buffer log for the in-app CAN Inspector, `LocationManager` GPS speed fallback, and 45-min cached Open-Meteo weather query.

- [ ] **Step 4: Run test to verify it passes**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: PASS.

---

### Task 5: Enhanced `MediaSessionController` (Priority, Custom Actions, Swipe & Seek)

**Files:**
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\MediaSessionMapper.kt`
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\MediaSessionController.kt`
- Test: `d:\GT7\C207Drive\app\src\test\java\com\c207\drive\MediaSessionMapperTest.kt`

**Interfaces:**
- Produces: `MediaUiState`, `MediaSessionMapper.selectPreferredPackage(packages)`, `MediaSessionMapper.matchLikeDislike(actions)`, `MediaSessionMapper.formatTime(ms)`, `MediaSessionController`

- [ ] **Step 1: Write the failing unit test** (`MediaSessionMapperTest.kt`)

```kotlin
package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaSessionMapperTest {
    @Test
    fun prioritizesYandexMusicOverEventCenterAndFormatsDurationSafely() {
        val chosen = MediaSessionMapper.selectPreferredPackage(
            listOf("com.szchoiceway.eventcenter", "ru.yandex.music", "com.szchoiceway.musicplayer")
        )
        assertEquals("ru.yandex.music", chosen)
        assertNull(MediaSessionMapper.selectPreferredPackage(listOf("com.szchoiceway.eventcenter")))
        assertEquals("03:25", MediaSessionMapper.formatTime(205_000L))
        assertEquals("00:00", MediaSessionMapper.formatTime(-10L))
        assertEquals(0, MediaSessionMapper.calculatePermille(10_000L, 0L))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: FAIL.

- [ ] **Step 3: Implement `MediaSessionMapper.kt` and `MediaSessionController.kt`**
Prioritize `ru.yandex.music` (and fallback whitelist `com.szchoiceway.musicplayer`, `com.google.android.youtube` — never `com.szchoiceway.eventcenter`), expose `seekTo(permille)`, `togglePlayPause()`, `next()`, `prev()`, `sendLike()`, `sendDislike()`, and callback updates with zero polling when paused.

- [ ] **Step 4: Run test to verify it passes**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: PASS.

---

### Task 6: Curated `AppDrawerCatalog` & Mercedes NTG/MBUX Vector UI Resources

**Files:**
- Create: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\AppDrawerCatalog.kt`
- Test: `d:\GT7\C207Drive\app\src\test\java\com\c207\drive\AppDrawerCatalogTest.kt`
- Create: `d:\GT7\C207Drive\app\src\main\res\drawable\` (vector icons `ic_apps.xml`, `ic_comand.xml`, `ic_camera360.xml`, `ic_map.xml`, `ic_prev.xml`, `ic_play.xml`, `ic_pause.xml`, `ic_next.xml`, `ic_like.xml`, `ic_dislike.xml`, `ic_c207_silhouette.xml`, `card_oem.xml`, `btn_oem.xml`)
- Update: `d:\GT7\C207Drive\app\src\main\res\values\colors.xml`

**Interfaces:**
- Produces: `enum class AppCategory { ALL, AUTO, NAVI, MEDIA, SYSTEM }`, `data class CuratedAppEntry(...)`, `AppDrawerCatalog.curate(rawApps, showSystemApps)`

- [ ] **Step 1: Write the failing unit test** (`AppDrawerCatalogTest.kt`)

```kotlin
package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDrawerCatalogTest {
    @Test
    fun mapsFriendlyNamesAndHidesUtilityAppsByDefault() {
        val raw = listOf(
            RawAppInfo("com.ivicar.avm", "com.szchoiceway.AvmActivity", "AVM"),
            RawAppInfo("com.szchoiceway.fatset", "com.szchoiceway.fatset.FatSetMainActivity", "FatSet"),
            RawAppInfo("ru.yandex.yandexnavi", "ru.yandex.yandexnavi.core.NavigatorActivity", "Яндекс Навигатор")
        )
        val defaultList = AppDrawerCatalog.curate(raw, showSystemApps = false)
        assertEquals(2, defaultList.size)
        assertEquals("Камера 360", defaultList.first { it.packageName == "com.ivicar.avm" }.displayLabel)
        assertEquals(AppCategory.AUTO, defaultList.first { it.packageName == "com.ivicar.avm" }.category)
        assertFalse(defaultList.any { it.packageName == "com.szchoiceway.fatset" })

        val fullList = AppDrawerCatalog.curate(raw, showSystemApps = true)
        assertTrue(fullList.any { it.packageName == "com.szchoiceway.fatset" })
    }
}
```

- [ ] **Step 2: Run test to verify it fails**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: FAIL.

- [ ] **Step 3: Implement `AppDrawerCatalog.kt` and Mercedes OEM drawables/colors**
Include exact ZXW package mapping (`com.ivicar.avm` → `Камера 360`, `com.szchoiceway.ksw_fc` → `Фронт. камера`, `com.szchoiceway.ksw_dashboard` → `Приборка`, `com.szchoiceway.dsp` → `DSP`, `com.szchoiceway.btsuite` → `Bluetooth`, `com.zjinnova.zlink` → `ZLink5 / CarPlay`, `com.tl.tpms` → `TPMS`) and hidden list (`FatSet`, `ApkInstall`, `LogCapture`, `TestTools`, `UpdateMCU`, `TransmitBt`).

- [ ] **Step 4: Run test to verify it passes**
Run: `gradle testDebugUnitTest --no-daemon`
Expected: PASS.

---

### Task 7: Wire Full `MainActivity`, Overlays, Build, AOSP Platform Sign & Device Verification

**Files:**
- Modify: `d:\GT7\C207Drive\app\src\main\AndroidManifest.xml` (add `ACCESS_FINE_LOCATION`, `INTERNET`, `ACCESS_NETWORK_STATE`, `QUERY_ALL_PACKAGES` for App Drawer)
- Modify: `d:\GT7\C207Drive\app\src\main\res\layout\activity_main.xml`
- Create: `d:\GT7\C207Drive\app\src\main\res\layout\overlay_drawer.xml`
- Create: `d:\GT7\C207Drive\app\src\main\res\layout\overlay_settings.xml`
- Modify: `d:\GT7\C207Drive\app\src\main\java\com\c207\drive\MainActivity.kt`

- [ ] **Step 1: Update `AndroidManifest.xml`, layouts, and `MainActivity.kt`**
Wire Dashboard Mode (left 70%: 3 navigation cards + C207 vehicle card + quick vehicle tiles), persistent Right 30% panel (Telemetry strip + Yandex Music card with cover tap, horizontal track swipe, seekable progress bar, transport & Like/Dislike + 4-button OEM Dock), App Drawer overlay (categories + long-press `70% / 100%`), Settings/Diagnostics overlay (accent switcher, startup mode, JSON export/import, live UID/EventCenter/Media status).

- [ ] **Step 2: Run full unit test suite & build**
Run: `gradle testDebugUnitTest assembleDebug --no-daemon`
Expected: `BUILD SUCCESSFUL`, all unit tests PASS.

- [ ] **Step 3: Sign with AOSP `platform` key & verify with `apksigner`**
Run:
```bash
apksigner sign --key platform.pk8 --cert platform.x509.pem --out app-platform.apk app-debug.apk
apksigner verify --verbose --print-certs app-platform.apk
```
Expected: `Verifies`, SHA-256 `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`.

- [ ] **Step 4: Install and verify on `GT7HPro-CAR` via ADB**
Run:
- `adb install -r app-platform.apk`
- `adb shell cmd notification allow_listener com.c207.drive/com.c207.drive.MusicNotificationListener`
- `adb shell am start -n com.c207.drive/.MainActivity`
- Verify Dashboard screenshot, launch `ru.yandex.yandexnavi`, confirm `dumpsys activity activities` shows `mBounds=Rect(0, 112 - 1680, 896)` and `mode=freeform`, verify `70/30 ↔ 100%` toggle, Music controls + swipe, App Drawer, Settings/Diagnostics, and `COMAND` / `360` action triggers.
