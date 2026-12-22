# Music Autostart Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** After the launcher loads (cold boot or ACC wake) launch Yandex Music on a hidden VirtualDisplay and start playback automatically; remember a manual pause for the current session and reset that memory on cold boot or after ≥20 minutes of ACC sleep.

**Architecture:** Pure-Kotlin decision core (`MusicAutostartPolicy` + `MusicAutostartController` over ports + `PlaybackTransitionTracker`) with thin Android adapters: `MusicAutostartStore` (SharedPreferences + `BOOT_COUNT`), `MediaSessionController` callbacks / `pauseForSuspend()`, `WarmMusicDisplayHost` (ImageReader-fed hidden VirtualDisplay + `TaskDisplayMover`), and `MainActivity` lifecycle wiring. The hidden task is reused/moved when Yandex Music is opened in a VD zone or fullscreen.

**Tech Stack:** Kotlin 1.9.22, AGP 8.2.2, Gradle 8.5, JDK 17, Android SDK 34, JUnit 4.13.2, Robolectric 4.12.2 (already cached offline), `VirtualDisplay`/`ImageReader`/`ActivityOptions`, existing `tools/build-platform-apk.ps1`.

**Spec:** `docs/superpowers/specs/2026-12-22-music-autostart-design.md`

## Global Constraints

- Branch `v3-living-cockpit`, base commit `1710e7f` (v5.24 foundation, 49 suites / 261 tests, tree clean). One commit per task; TDD: failing test first, run, implement, green, commit.
- Existing tests stay green (261 baseline). Do not change v5.24 behaviour outside this feature.
- Pure classes (no `android.*` imports): `media/MusicAutostartPolicy.kt`, `media/MusicAutostartController.kt` (+ `MusicSessionPort`, `WarmMusicPort`, `AutostartScheduler` ports), `media/PlaybackTransitionTracker.kt`. Android adapters: `media/MusicAutostartStore.kt`, `windowing/WarmMusicDisplayHost.kt`, `MediaSessionController`, `MainActivity`.
- `DriveSettings.musicAutostart: Boolean = true`; `versionCode` stays `2`; `versionName` becomes `"5.25"` only in Task 7; `minSdk/targetSdk/compileSdk = 34`.
- `IDLE_RESET_MS = 20 * 60_000L`; `START_DELAY_MS = 2_000L`; `POLL_MS = 200L`; `SESSION_WAIT_MS = 10_000L`; `PLAY_WAIT_MS = 3_000L`; target package `ru.yandex.music`.
- No CAN decoder changes, no new TTLs, no system-partition changes. Privacy: logs/diagnostics only show states/outcomes/package names, never track titles or VIN.
- UI strings Russian, files UTF-8. `C207AutoStart` log tag for autostart outcomes.
- Toolchain: Gradle `C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat`, `JAVA_HOME=...\scratch\tools\jdk`, `ANDROID_HOME=...\scratch\tools\android-sdk`; keys `...\scratch\tools\aosp_key`; AVD `C207_GT7HPro`, adb `D:\TCL\platform-tools\adb.exe` (`-s emulator-5554` only; never touch `192.168.1.92:5555`).
- Do not amend or rewrite existing commits; no ledger/workspace files committed.

## Review Focus

1. **Session reset boundary** — cold boot (`BOOT_COUNT` change) clears manual pause; exactly 20 minutes of ACC sleep resets it (`>=`), 19:59 does not; state survives process death via SharedPreferences. Pinned by `MusicAutostartPolicyTest` (boundary + boot change) and `MusicAutostartStoreTest`.
2. **Manual vs automatic pause** — PLAYING→PAUSED via dock/widget/hardware keys/Yandex UI sets the latch; `pauseForSuspend()` (ACC sleep) and pauses while `systemCallActive` do not; initial PAUSED at cold start does not; any transition to PLAYING clears it. Pinned by `PlaybackTransitionTrackerTest` and `MusicAutostartControllerTest`.
3. **Lifecycle races** — ACC sleep during the 2 s start delay, session wait or play wait cancels timers, releases the warm display and prevents late `play()`; duplicate `onLauncherReady()` does not double-attempt; `cancel()` on destroy leaves no scheduled task; temporary guard failures retry on next ready call. Pinned by `MusicAutostartControllerTest` (manual scheduler).
4. **Hidden task ownership** — an existing Yandex session is resumed without launching; showing Music in a VD zone moves the task via existing `VirtualDisplayZoneHost` logic; fullscreen launch moves the warm task to display 0; warm VD/task released on ACC sleep; no visible Music frame on the main display. Verified by compile + emulator smoke (Task 7) with car checklist.
5. **Feature-off/fallback safety** — switch off, no listener permission, package missing, Freeform host mode or failed launch produce no dialog/no crash/no audio and do not disturb launcher startup or the existing `MediaWakePlanner`. Pinned by controller guard tests + emulator smoke.

---

### Task 1: `musicAutostart` setting and Music-tab switch

**Files:**
- Modify: `app/src/main/java/com/c207/drive/settings/DriveSettings.kt`
- Modify: `app/src/main/java/com/c207/drive/system/SettingsBackup.kt`
- Modify: `app/src/main/res/layout/overlay_settings_v3.xml`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Test: extend `app/src/test/java/com/c207/drive/settings/DriveSettingsTest.kt`, `app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt`

**Interfaces:**
- Produces: `DriveSettings.musicAutostart: Boolean = true`; JSON key `"musicAutostart"`; layout id `switchMusicAutostart` (Switch in `settingsPageMusic`).

- [ ] **Step 1: Write failing tests**

In `DriveSettingsTest.kt`:
```kotlin
@Test fun musicAutostartDefaultsOnAndRoundTripsDisabled() {
    assertTrue(DriveSettings().musicAutostart)
    val decoded = DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(DriveSettings(musicAutostart = false)))
    assertFalse(decoded.musicAutostart)
    assertTrue(DriveSettingsCodec.fromJson("{}").musicAutostart)
}
```
In `SettingsBackupTest.kt` (follow the file's existing export/import helper style): export settings with `musicAutostart = false`, import strictly → `musicAutostart == false`; replace `"musicAutostart":true` with `"musicAutostart":"yes"` in exported JSON → `importStrictFromJson` returns failure.

- [ ] **Step 2: Run tests → FAIL** (`Unresolved reference: musicAutostart` / mismatch).

- [ ] **Step 3: Implement**

- `DriveSettings`: add `val musicAutostart: Boolean = true` (next to `musicBackgroundTexture`). `DriveSettingsCodec.toJson`: append `,"musicAutostart":` + value; `fromJson`: `musicAutostart = map["musicAutostart"]?.toBooleanStrictOrNull() ?: fallback.musicAutostart`.
- `SettingsBackup` (`importStrictFromJson`'s `DriveSettings(...)`): add `musicAutostart = reqBool("musicAutostart") ?: fallback.musicAutostart`.
- `overlay_settings_v3.xml`: add a fifth `Switch` `android:id="@+id/switchMusicAutostart"` in the left column of `settingsPageMusic` right after `switchMusicBackgroundTexture`, copying its attributes/weight/margins, `android:text="Автозапуск Яндекс Музыки"`. UTF-8.
- `MainActivity.setupAppearanceControls`: bind `val musicAutostartSwitch = panel.findViewById<Switch>(R.id.switchMusicAutostart)`; after the other `isChecked = settings...` lines set `musicAutostartSwitch.isChecked = settings.musicAutostart`; add `musicAutostartSwitch.setOnClickListener { saveMusicOptions(settings.copy(musicAutostart = musicAutostartSwitch.isChecked)) }` (wiring `onSettingChanged()` to the controller is added in Task 6; do not reference the controller yet).

- [ ] **Step 4: Run `gradle --offline testDebugUnitTest`** — green (261 + new tests).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/settings/DriveSettings.kt app/src/main/java/com/c207/drive/system/SettingsBackup.kt app/src/main/res/layout/overlay_settings_v3.xml app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/settings/DriveSettingsTest.kt app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt
git commit -m "feat: add musicAutostart setting and switch on the Music tab"
```

---

### Task 2: `MusicAutostartPolicy` + `MusicAutostartStore`

**Files:**
- Create: `app/src/main/java/com/c207/drive/media/MusicAutostartPolicy.kt`
- Create: `app/src/main/java/com/c207/drive/media/MusicAutostartStore.kt`
- Test: `app/src/test/java/com/c207/drive/media/MusicAutostartPolicyTest.kt`, `app/src/test/java/com/c207/drive/media/MusicAutostartStoreTest.kt`

**Interfaces:**
```kotlin
// media/MusicAutostartPolicy.kt (pure Kotlin, no android.*)
internal data class MusicAutostartState(
    val bootCount: Int = -1,
    val manualPause: Boolean = false,
    val accSleepStartedAtMs: Long = 0L
)
internal interface MusicAutostartStateStore {
    fun load(): MusicAutostartState
    fun save(state: MusicAutostartState)
}
internal class MusicAutostartPolicy(
    private val store: MusicAutostartStateStore,
    private val clockMs: () -> Long,
    private val idleResetMs: Long = IDLE_RESET_MS
) {
    fun onLauncherReady(bootCount: Int): Boolean
    fun onAccSleepStarted()
    fun onUserPaused()
    fun onPlaybackStarted()
    fun snapshot(): MusicAutostartState
    companion object { const val IDLE_RESET_MS = 1_200_000L }
}

// media/MusicAutostartStore.kt (Android adapter)
internal class MusicAutostartStore(context: Context) : MusicAutostartStateStore {
    override fun load(): MusicAutostartState
    override fun save(state: MusicAutostartState)
    fun currentBootCount(): Int
}
```

- [ ] **Step 1: Write failing tests**

`MusicAutostartPolicyTest.kt` — in-memory fake store (`var value = MusicAutostartState()`) and mutable `now`:
```kotlin
@Test fun `fresh state allows autostart and records boot count`()
// onLauncherReady(7) == true; store.value.bootCount == 7

@Test fun `manual pause survives same-boot short acc sleep`()
// onLauncherReady(7); onUserPaused(); now += 10 min; onAccSleepStarted(); now += 5 min;
// onLauncherReady(7) == false, state.manualPause == true, accSleepStartedAtMs == 0L

@Test fun `manual pause resets after at least twenty minutes of acc sleep`()
// onUserPaused() at t0; onAccSleepStarted() at t0; now = t0 + 1_199_999 → onLauncherReady(7) == false;
// onUserPaused(); onAccSleepStarted() at t1; now = t1 + 1_200_000 → onLauncherReady(7) == true; manualPause false

@Test fun `cold boot clears manual pause regardless of idle time`()
// onUserPaused(); onAccSleepStarted(); now += 1_000; onLauncherReady(8) == true; manualPause false; bootCount 8

@Test fun `playback start clears manual pause`()
// onUserPaused(); store.value.manualPause == true; onPlaybackStarted(); false; onLauncherReady(7) == true

@Test fun `interrupted sleep resets only the cleared timestamp not the latch`()
// onUserPaused(); onAccSleepStarted(); now += 5 min; onLauncherReady(7) == false; accSleepStartedAtMs == 0L
```

`MusicAutostartStoreTest.kt` (`@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])`, `RuntimeEnvironment.getApplication()`):
```kotlin
@Test fun `state round trips through shared preferences and defaults cleanly`() {
    val store = MusicAutostartStore(context)
    assertEquals(MusicAutostartState(), store.load())
    val saved = MusicAutostartState(bootCount = 42, manualPause = true, accSleepStartedAtMs = 123456L)
    store.save(saved)
    assertEquals(saved, MusicAutostartStore(context).load())
}
```

- [ ] **Step 2: Run tests → FAIL** (unresolved classes).

- [ ] **Step 3: Implement**

- `MusicAutostartPolicy.onLauncherReady(bootCount)`:
  ```kotlin
  val cur = store.load()
  val now = clockMs()
  val next: MusicAutostartState = when {
      cur.bootCount != bootCount -> MusicAutostartState(bootCount = bootCount)
      cur.manualPause && cur.accSleepStartedAtMs > 0L && now - cur.accSleepStartedAtMs >= idleResetMs ->
          cur.copy(manualPause = false, accSleepStartedAtMs = 0L)
      cur.accSleepStartedAtMs != 0L -> cur.copy(accSleepStartedAtMs = 0L)
      else -> cur
  }
  if (next != cur) store.save(next)
  return !next.manualPause
  ```
- `onAccSleepStarted()`: `store.save(store.load().copy(accSleepStartedAtMs = clockMs()))`.
- `onUserPaused()`: save `manualPause = true` only if not already true.
- `onPlaybackStarted()`: if `manualPause` save `copy(manualPause = false)`.
- `snapshot()`: `store.load()` (read-only for diagnostics/tests).
- `MusicAutostartStore`: prefs `"c207_music_autostart"`; keys `"boot"` (Int as string, absent → -1), `"manualPause"` (`"1"`/`"0"`, default false), `"accSleepAt"` (Long, default 0). `load()` tolerates missing/garbled values with sane defaults and only saves via `apply()`/`commit()` in `save`. `currentBootCount()`: `runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)`.

- [ ] **Step 4: Run full `gradle --offline testDebugUnitTest`** — green.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/media/MusicAutostartPolicy.kt app/src/main/java/com/c207/drive/media/MusicAutostartStore.kt app/src/test/java/com/c207/drive/media/MusicAutostartPolicyTest.kt app/src/test/java/com/c207/drive/media/MusicAutostartStoreTest.kt
git commit -m "feat: music autostart session policy and persisted store"
```

---

### Task 3: `PlaybackTransitionTracker` + `MediaSessionController` hooks

**Files:**
- Create: `app/src/main/java/com/c207/drive/media/PlaybackTransitionTracker.kt`
- Modify: `app/src/main/java/com/c207/drive/media/MediaSessionController.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` (ACC-sleep pause call site → `pauseForSuspend()`)
- Test: `app/src/test/java/com/c207/drive/media/PlaybackTransitionTrackerTest.kt`

**Interfaces:**
```kotlin
// media/PlaybackTransitionTracker.kt (pure)
internal enum class PlaybackEvent { PLAYBACK_STARTED, USER_PAUSED }
internal class PlaybackTransitionTracker(private val isPauseExempt: () -> Boolean) {
    fun onState(isPlaying: Boolean, isPaused: Boolean): PlaybackEvent?
    fun noteInternalPause()
    fun reset()
}
// MediaSessionController additions
class MediaSessionController(
    context: Context,
    onStateChanged: (MediaUiState) -> Unit,
    onUserPaused: () -> Unit = {},
    onPlaybackStarted: () -> Unit = {},
    isPauseExempt: () -> Boolean = { false }
) {
    fun pauseForSuspend()
    fun isPlaying(): Boolean
    fun isPlayingPackage(packageName: String): Boolean
    fun requestBackgroundPlay()
}
```

- [ ] **Step 1: Write failing tests**

`PlaybackTransitionTrackerTest.kt`:
```kotlin
@Test fun `playing to paused reports user pause`()
// tracker.onState(true,false) == PLAYBACK_STARTED; onState(false,true) == USER_PAUSED

@Test fun `internal pause is not a user pause`()
// onState(true,false); noteInternalPause(); onState(false,true) == null; subsequent cycle still reports USER_PAUSED

@Test fun `exempt pause is not a user pause`()
// exempt=true; onState(true,false); onState(false,true) == null

@Test fun `paused to playing reports playback started`()
// onState(true,false); onState(false,true); onState(true,false) == PLAYBACK_STARTED

@Test fun `initial paused state is not a user pause`() // onState(false,true) == null
@Test fun `initial playing state reports playback started`() // onState(true,false) == PLAYBACK_STARTED; repeat == null

@Test fun `stopped state clears pending internal pause and emits nothing`()
// onState(true,false); noteInternalPause(); onState(false,false) == null;
// onState(false,true) == null; onState(true,false) == PLAYBACK_STARTED

@Test fun `reset forgets previous state and pending pause`()
```

- [ ] **Step 2: Run → FAIL**.

- [ ] **Step 3: Implement**

- `PlaybackTransitionTracker`: fields `lastPlaying: Boolean? = null`, `internalPausePending = false`.
  - `onState(isPlaying, isPaused)`: if `isPlaying`: `val was = lastPlaying; lastPlaying = true; internalPausePending = false; return if (was != true) PLAYBACK_STARTED else null`. If `isPaused`: `val was = lastPlaying; lastPlaying = false; if (was == true) { val internal = internalPausePending; internalPausePending = false; return if (internal || isPauseExempt()) null else USER_PAUSED }; internalPausePending = false; return null`. Otherwise (`stopped/none/error`): `lastPlaying = false; internalPausePending = false; return null`.
  - `noteInternalPause()` sets `internalPausePending = true`; `reset()` clears both.
- `MediaSessionController`:
  - constructor gains the three defaulted params as above; `private val playbackTracker = PlaybackTransitionTracker(isPauseExempt)`.
  - Add `private fun handlePlaybackState(state: PlaybackState?) { cachedPlaybackState = state; val event = playbackTracker.onState(state?.state == PlaybackState.STATE_PLAYING, state?.state == PlaybackState.STATE_PAUSED); when (event) { PlaybackEvent.PLAYBACK_STARTED -> onPlaybackStarted(); PlaybackEvent.USER_PAUSED -> onUserPaused(); null -> Unit } }`.
  - `callback.onPlaybackStateChanged`: `handlePlaybackState(state); emitState()`.
  - `bindBestController`: when attaching a new target, call `playbackTracker.reset()` then `handlePlaybackState(target.playbackState)` in place of `cachedPlaybackState = target.playbackState`; same-session early return keeps `emitState()` only. `detachController()` calls `playbackTracker.reset()`.
  - `pauseForSuspend()`: `if (activeController != null) { playbackTracker.noteInternalPause(); activeController?.transportControls?.pause() }`. Leave `pause()` unchanged (user pause path).
  - `isPlaying()`, `isPlayingPackage(pkg)`, `requestBackgroundPlay() { startWake() }`.
- `MainActivity` in `applySystemPriority` ACC-sleep block: replace `mediaController.pause()` with `mediaController.pauseForSuspend()`. Leave `handleHardwareMedia(KEYCODE_MEDIA_PAUSE)` calling `mediaController.pause()`.

- [ ] **Step 4: Run full `gradle --offline testDebugUnitTest`** — green. Commit.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/media/PlaybackTransitionTracker.kt app/src/main/java/com/c207/drive/media/MediaSessionController.kt app/src/main/java/com/c207/drive/MainActivity.kt app/src/test/java/com/c207/drive/media/PlaybackTransitionTrackerTest.kt
git commit -m "feat: classify manual versus automatic media pauses in MediaSessionController"
```

---

### Task 4: `TaskDisplayMover` + `WarmMusicDisplayHost`

**Files:**
- Create: `app/src/main/java/com/c207/drive/windowing/TaskDisplayMover.kt`
- Modify: `app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt`
- Create: `app/src/main/java/com/c207/drive/windowing/WarmMusicDisplayHost.kt`

**Interfaces:**
```kotlin
// windowing/TaskDisplayMover.kt
internal object TaskDisplayMover {
    /** Moves an existing root task for packageName to targetDisplayId; when fromDisplayId is non-null only
     *  tasks currently on that display are considered. Removes stale freeform tasks as before. */
    fun moveExistingTaskToDisplay(packageName: String, targetDisplayId: Int, fromDisplayId: Int? = null): Boolean
}
// windowing/WarmMusicDisplayHost.kt
class WarmMusicDisplayHost(private val context: Context) {
    companion object { const val WARM_WIDTH = 1280; const val WARM_HEIGHT = 576; const val WARM_DENSITY_DPI = 240 }
    fun ensureLaunched(packageName: String): Boolean
    fun moveTaskToDisplay(packageName: String, targetDisplayId: Int): Boolean
    fun isDisplayAlive(): Boolean
    fun release()
}
```

- [ ] **Step 1: Extract `TaskDisplayMover`**

Copy the reflection body of `VirtualDisplayZoneHost.tryMoveExistingTaskToDisplay` (lines ~875–920) into `TaskDisplayMover.moveExistingTaskToDisplay`; add optional `fromDisplayId`: when non-null, skip tasks whose `displayId` field != `fromDisplayId`. Return true when a task was moved/removed or none needed. In `VirtualDisplayZoneHost.launchOnDisplay` replace the private call with `TaskDisplayMover.moveExistingTaskToDisplay(packageName, vdId)` and delete the private method.

- [ ] **Step 2: Implement `WarmMusicDisplayHost`**

- Fields: `displayManager`, `mainHandler`, `imageReader: ImageReader?`, `virtualDisplay: VirtualDisplay?`, `displayId = -1`.
- `ensureLaunched(packageName)`:
  - if no VD yet: `ImageReader.newInstance(WARM_WIDTH, WARM_HEIGHT, PixelFormat.RGBA_8888, 2)`; `setOnImageAvailableListener({ reader -> reader.acquireLatestImage()?.close() }, mainHandler)`; `displayManager.createVirtualDisplay("C207_music_warm", WARM_WIDTH, WARM_HEIGHT, WARM_DENSITY_DPI, reader.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL or DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED)`; on failure close reader, log `C207AutoStart`/`WarmMusic`, return false; store VD/displayId; `setDisplayState(true)` via reflection (`VirtualDisplay.setDisplayState(boolean)`, ignore failure).
  - `TaskDisplayMover.moveExistingTaskToDisplay(packageName, displayId)` then `intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false`, add `FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_RESET_TASK_IF_NEEDED`, `ActivityOptions.makeBasic()` with `launchDisplayId = displayId` and `setLaunchWindowingMode(1)` via reflection (same as `VirtualDisplayZoneHost.launchOnDisplay`), `context.startActivity(intent, options.toBundle())` inside runCatching; return success.
- `moveTaskToDisplay(packageName, targetDisplayId)`: `if (displayId <= 0) return false; return TaskDisplayMover.moveExistingTaskToDisplay(packageName, targetDisplayId, fromDisplayId = displayId)`.
- `isDisplayAlive()`: `virtualDisplay != null && displayId > 0`.
- `release()`: `runCatching { virtualDisplay?.release() }; virtualDisplay = null; displayId = -1; runCatching { imageReader?.close() }; imageReader = null`.

- [ ] **Step 3: Build + full tests**

Run: `gradle --offline testDebugUnitTest assembleDebug` → BUILD SUCCESSFUL, same 49+ suites / 261+ tests (no behavior change from the mover extraction).

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/c207/drive/windowing/TaskDisplayMover.kt app/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt app/src/main/java/com/c207/drive/windowing/WarmMusicDisplayHost.kt
git commit -m "feat: hidden warm VirtualDisplay host for background music launch"
```

---

### Task 5: Pure `MusicAutostartController` + tests

**Files:**
- Create: `app/src/main/java/com/c207/drive/media/MusicAutostartController.kt`
- Test: `app/src/test/java/com/c207/drive/media/MusicAutostartControllerTest.kt`

**Interfaces:**
```kotlin
// media/MusicAutostartController.kt (pure Kotlin; no android.*)
internal interface MusicSessionPort {
    fun activePackage(): String?
    fun isPlayingPackage(packageName: String): Boolean
    fun isListenerGranted(): Boolean
    fun isPackageInstalled(packageName: String): Boolean
    fun play()
    fun requestBackgroundPlay()
}
internal interface WarmMusicPort {
    fun ensureLaunched(packageName: String): Boolean
    fun release()
}
internal interface AutostartScheduler {
    fun schedule(delayMs: Long, task: () -> Unit)
    fun cancelAll()
}
internal class MusicAutostartController(
    private val settingsEnabled: () -> Boolean,
    private val canAttempt: () -> Boolean,
    private val session: MusicSessionPort,
    private val warm: WarmMusicPort,
    private val policy: MusicAutostartPolicy,
    private val scheduler: AutostartScheduler,
    private val bootCount: () -> Int,
    private val targetPackage: String = DEFAULT_TARGET_PACKAGE,
    private val startDelayMs: Long = 2_000L,
    private val pollMs: Long = 200L,
    private val sessionWaitMs: Long = 10_000L,
    private val playWaitMs: Long = 3_000L,
    private val log: (String) -> Unit = {}
) {
    fun onLauncherReady()
    fun onAccSleepStarted()
    fun onUserPaused()
    fun onPlaybackStarted()
    fun onSettingChanged()
    fun cancel()
    fun diagnosticsSummary(): String
    companion object { const val DEFAULT_TARGET_PACKAGE = "ru.yandex.music" }
}
```

- [ ] **Step 1: Write failing tests**

Test fakes: `FakeScheduler` (stores single `pending: Pair<Long, () -> Unit>?`, `cancels` count, `fun runNext()`), `FakeSession` (fields `active`, `playing`, `listenerGranted = true`, `installed = true`, counters `playCalls`, `backgroundPlayCalls`; `isPlayingPackage(pkg) = playing && active == pkg`), `FakeWarm` (`launched` list, `released` count, `launchResult = true`), `FakeStore`, mutable `wallMs`; helper builds `MusicAutostartPolicy(store, { wallMs })` + controller with small timings (`startDelayMs = 10`, `pollMs = 5`, `sessionWaitMs = 15`, `playWaitMs = 10` → deterministic poll counts 3/2 via integer division, coerceAtLeast(1)). Tests:

```kotlin
@Test fun `no session launches hidden display then plays when session appears and confirms playing`()
// onLauncherReady -> pending delay 10 -> runNext -> warm.ensureLaunched(target) called, play not yet;
// active=target, playing=false -> runNext -> session.playCalls == 1;
// playing=true -> runNext -> no pending left; logs include session_found/started

@Test fun `already playing target does nothing`()
// active=target, playing=true; onLauncherReady -> runNext -> warm.launched empty, playCalls 0, no pending

@Test fun `existing paused target session resumes without warm launch`()
// active=target, playing=false -> runNext -> playCalls == 1, warm.launched empty; playing=true; runNext -> done

@Test fun `session timeout tries background play once then gives up`()
// warm.ensureLaunched=true, active stays null; run delay + session polls; backgroundPlayCalls == 1;
// then active=target playing=false -> poll calls play(); playing=true; runNext -> done; no pending

@Test fun `background fallback also times out cleanly`()
// active stays null; after fallback polls pending == null; backgroundPlayCalls == 1

@Test fun `manual pause blocks autostart until twenty minute idle reset`()
// policy.onUserPaused(); onLauncherReady -> delay runs -> warm not launched; log manual_pause;
// onAccSleepStarted(); wallMs += IDLE_RESET_MS; onLauncherReady -> delay runs -> warm launched

@Test fun `cold boot resets latch and allows autostart`()
// onUserPaused(); policy.onLauncherReady(bootCount) with bootCount lambda changed → attempt runs

@Test fun `one attempt per activation and rearm after acc sleep`()
// first onLauncherReady schedules; second onLauncherReady ignores (pending delay unchanged / no duplicate);
// after attempt completes another onLauncherReady ignored; onAccSleepStarted() then onLauncherReady schedules again

@Test fun `guard failure at fire time skips without consuming activation`()
// canAttempt=false; onLauncherReady -> runNext -> no warm launch; canAttempt=true; onLauncherReady -> schedules/runs

@Test fun `disabled setting missing listener or missing package skip quietly`()
// settingsEnabled=false / listenerGranted=false / installed=false → runNext -> no warm, no play, no pending

@Test fun `acc sleep during waits cancels timers releases warm display and prevents late play`()
// start attempt until session wait poll pending; onAccSleepStarted() -> warm.released >= 1, scheduler pending == null,
// running nothing; playCalls == 0

@Test fun `diagnostics summary reports last outcome and pending state`()
```

- [ ] **Step 2: Run → FAIL**.

- [ ] **Step 3: Implement**

State/flow:
- Fields: `private var attemptInFlightOrDone = false`, `private var sessionPollsLeft = 0`, `private var playPollsLeft = 0`, `private var lastOutcome = "idle"`.
- `onLauncherReady()`: if `attemptInFlightOrDone` return; `scheduleNext(startDelayMs) { attempt() }`.
- `attempt()`: if `!settingsEnabled() || !canAttempt()` return (do NOT set `attemptInFlightOrDone`); if `attemptInFlightOrDone` return; set `attemptInFlightOrDone = true`.
  - if `!session.isListenerGranted()` → `finish("no_listener")`; if `!session.isPackageInstalled(targetPackage)` → `finish("not_installed")`; `finish(msg, keepActivation=true)` sets lastOutcome/log and leaves `attemptInFlightOrDone = true` (so no retry loop this activation).
  - `if (!policy.onLauncherReady(bootCount())) { finish("manual_pause"); return }`
  - `if (session.isPlayingPackage(targetPackage)) { finish("already_playing"); return }`
  - if `session.activePackage() == targetPackage`: log `"resume_existing"`; `session.play()`; `playPollsLeft = max(1, playWaitMs / pollMs)`; schedule poll `playTick()`; return.
  - `if (!warm.ensureLaunched(targetPackage)) log("warm_launch_failed")`; `sessionPollsLeft = max(1, sessionWaitMs / pollMs)`; schedule `sessionTick()`.
- `sessionTick()`: if `!settingsEnabled() || !canAttempt()` → log `"aborted"`; if `session.isPlayingPackage(targetPackage)` → finish `"playing"`; if `session.activePackage() == targetPackage` → log `"session_found"`; `session.play()`; `playPollsLeft = ...`; schedule `playTick()`; return. If `--sessionPollsLeft <= 0`: log `"session_timeout_fallback"`; `session.requestBackgroundPlay()`; `playPollsLeft = ...`; schedule `fallbackTick()`; else schedule `sessionTick()` after `pollMs`.
- `playTick()`: guard check as above → log `"aborted"`; if `session.isPlayingPackage(targetPackage)` → finish `"started"`; if `--playPollsLeft <= 0` → finish `"play_timeout"`; else reschedule `playTick()`.
- `fallbackTick()`: guard; if `session.activePackage() == targetPackage && !session.isPlayingPackage(targetPackage)` → `session.play()` once per poll? (call `session.play()` each tick is okay but might spam; track `fallbackPlayed = false` → call once when target session appears); if `session.isPlayingPackage(targetPackage)` → finish `"started_fallback"`; if `--playPollsLeft <= 0` → finish `"fallback_timeout"`; reschedule.
- `finish(msg, ...)`: log(msg), lastOutcome = msg, scheduler has no pending (don't schedule).
- `scheduleNext(delayMs, block)`: `scheduler.cancelAll(); scheduler.schedule(delayMs, block)`.
- `onAccSleepStarted()`: `policy.onAccSleepStarted(); scheduler.cancelAll(); attemptInFlightOrDone = false; warm.release(); lastOutcome = "acc_sleep"`.
- `onUserPaused()`: `policy.onUserPaused(); lastOutcome = "user_paused"` (do not cancel an in-flight attempt? If user pauses during autostart attempt, cancellation is reasonable: cancel scheduled + leave activation? If user manually pauses while attempt in flight (edge), cancel pending polls to avoid overriding their pause; set lastOutcome; keep `attemptInFlightOrDone=true` until acc sleep; `scheduler.cancelAll()`).
- `onPlaybackStarted()`: `policy.onPlaybackStarted()`.
- `onSettingChanged()`: if `!settingsEnabled()` → `scheduler.cancelAll(); lastOutcome = "disabled"`; (if enabled nothing).
- `cancel()`: `scheduler.cancelAll()`, `lastOutcome = "cancelled"`.
- `diagnosticsSummary()`: `"${if (settingsEnabled()) "on" else "off"}; attempt=${if (attemptInFlightOrDone) "done" else "idle"}; last=$lastOutcome; policy=${...}"` — keep concise; include the policy snapshot (`manualPause`, `accSleepStartedAtMs != 0L`, `bootCount`).
- No android imports.

- [ ] **Step 4: Run full suite** — green. 

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/c207/drive/media/MusicAutostartController.kt app/src/test/java/com/c207/drive/media/MusicAutostartControllerTest.kt
git commit -m "feat: pure music autostart orchestration state machine with session policy"
```

---

### Task 6: MainActivity wiring (hidden launch, hooks, diagnostics)

**Files:**
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- (Update existing tests if compilation requires imports only.)

**Interfaces:**
- Consumes: `WarmMusicDisplayHost`, `MusicAutostartController` + ports, `MusicAutostartPolicy`, `MusicAutostartStore`, `MediaSessionController` callbacks/`pauseForSuspend`/`isPlayingPackage`/`requestBackgroundPlay`, `TaskDisplayMover`.

- [ ] **Step 1: Wire fields & controllers**

- Add fields `private lateinit var warmMusicHost: WarmMusicDisplayHost`, `private lateinit var musicAutostart: MusicAutostartController`.
- In `setupCoreControllers()`:
  - construct `mediaController = MediaSessionController(this, onStateChanged = { state -> renderMedia(state) }, onUserPaused = { if (::musicAutostart.isInitialized) musicAutostart.onUserPaused() }, onPlaybackStarted = { if (::musicAutostart.isInitialized) musicAutostart.onPlaybackStarted() }, isPauseExempt = { cockpitStore.state.systemCallActive || cockpitStore.state.accSleeping })`.
  - create `warmMusicHost = WarmMusicDisplayHost(this)`.
  - create `val autostartStore = MusicAutostartStore(this)` and `musicAutostart = MusicAutostartController(...)`:
    - `settingsEnabled = { settings.musicAutostart }`
    - `canAttempt = { useVirtualDisplay && cockpitStarted && !isDestroyed && !cockpitStore.state.accSleeping && !cockpitStore.state.windowChangesSuspended && !waitingForDisplayReturn }`
    - session port mapping to `mediaController` (activePackage, isPlayingPackage, isListenerGranted, `packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))` in runCatching, play, requestBackgroundPlay)
    - warm port to `warmMusicHost`
    - `policy = MusicAutostartPolicy(autostartStore, clockMs = System::currentTimeMillis)`
    - `scheduler = object : AutostartScheduler { private val handler = Handler(Looper.getMainLooper()); override fun schedule(delayMs: Long, task: () -> Unit) { handler.postDelayed(task, delayMs) }; override fun cancelAll() { handler.removeCallbacksAndMessages(null) } }`
    - `bootCount = { autostartStore.currentBootCount() }`
    - `log = { message -> android.util.Log.d("C207AutoStart", message) }`

- [ ] **Step 2: Lifecycle hooks**

- `applySystemPriority`: in the top `if (::telemetryController.isInitialized && state.accSleeping != previous?.accSleeping)` block add:
  ```kotlin
  if (::musicAutostart.isInitialized) {
      if (state.accSleeping) musicAutostart.onAccSleepStarted() else musicAutostart.onLauncherReady()
  }
  ```
  In the `if (state.accSleeping && previous?.accSleeping != true)` block replace `mediaController.pause()` with `mediaController.pauseForSuspend()`.
- `onCreate` end (after `mediaController.start()` and other start calls): `window.decorView.post { if (!isDestroyed && ::musicAutostart.isInitialized) musicAutostart.onLauncherReady() }`.
- `onResume`: after `renderBlinker()` / end of method add `if (::musicAutostart.isInitialized) musicAutostart.onLauncherReady()`.
- `recheckDisplayOwnership`: after the restore block (`if (restoreAfterPriority || !initialSceneDispatched) scheduleForegroundRestore()`) add `if (::musicAutostart.isInitialized) musicAutostart.onLauncherReady()`.
- `onDestroy`: before `mediaController.stop()` add `if (::musicAutostart.isInitialized) musicAutostart.cancel(); if (::warmMusicHost.isInitialized) warmMusicHost.release()`.
- `launchAppFullscreen`: at the beginning, before `val started = ...`, add `if (useVirtualDisplay && ::warmMusicHost.isInitialized) warmMusicHost.moveTaskToDisplay(packageName, Display.DEFAULT_DISPLAY)`.
- `setupAppearanceControls`: in the new `switchMusicAutostart` click listener (Task 1), after `saveMusicOptions(...)` add `if (::musicAutostart.isInitialized) musicAutostart.onSettingChanged()`.
- In `applyImportedSettings` (settings replacement path) after saving/replacing settings call `if (::musicAutostart.isInitialized) musicAutostart.onSettingChanged()`.
- `updateDiagnosticsView`: add a line with `musicAutostart.diagnosticsSummary()` (find the diagnostics text builder; append `"Автозапуск музыки: " + musicAutostart.diagnosticsSummary()` when initialized).

- [ ] **Step 3: Build & full tests**

Run: `gradle --offline testDebugUnitTest assembleDebug` → BUILD SUCCESSFUL (tests unchanged + new from earlier tasks).

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/c207/drive/MainActivity.kt
git commit -m "feat: wire hidden Yandex Music autostart into launcher lifecycle"
```

---

### Task 7: Docs, v5.25 APK, emulator smoke

**Files:**
- Modify: `app/build.gradle.kts` (`versionName = "5.25"`, `versionCode = 2` stays)
- Modify: `docs/ARCHITECTURE.md` (new section)
- Create: `docs/MUSIC_AUTOSTART_RESULTS.md`
- Build artifact: `E-Coupe-v5.25-music-autostart-platform.apk` (gitignored)

- [ ] **Step 1: Docs**

- `docs/ARCHITECTURE.md`: add section «Автозапуск Яндекс Музыки» — components/ports, state machine, session/20-min rule, `c207_music_autostart` keys, hidden `C207_music_warm` VD (ImageReader 1280×576@240), task moving on zone/fullscreen, ACC sleep (`pauseForSuspend`, warm release), Freeform no-op, `C207AutoStart` log + diagnostics line, tests, caveats.
- `docs/MUSIC_AUTOSTART_RESULTS.md`: task commits, tests totals (expected 49+ suites / 261+ tests), APK facts, emulator smoke results, deviations, manual car checklist (cold start → plays; manual pause → short ACC sleep → silent; ≥20 min → plays; cold boot → plays; play/pause from dock/widget/hardware keys/app; phone call does not latch; media zone/fullscreen adopts warm task; ACC sleep releases hidden display).

- [ ] **Step 2: Build signed APK**

Run:
```
powershell -ExecutionPolicy Bypass -File tools\build-platform-apk.ps1 -PlatformKeyDir "<...\scratch\tools\aosp_key>" -OutFile "E-Coupe-v5.25-music-autostart-platform.apk"
```
with `JAVA_HOME`, `ANDROID_HOME`, `C207_GRADLE` set as in Global Constraints. Expected: `BUILD SUCCESSFUL`, `Platform APK ready.`, cert SHA-256 `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`. Record size/SHA-256 in results doc.

- [ ] **Step 3: Emulator smoke (`emulator-5554`)**

- Check `adb devices`; start AVD `C207_GT7HPro` background if needed; wait boot; `adb install -r E-Coupe-v5.25-music-autostart-platform.apk`.
- `adb shell cmd notification allow_listener com.c207.drive/com.c207.drive.media.MusicNotificationListener`; `logcat -c`; force-stop + start `com.c207.drive/.MainActivity`; wait ~5 s.
- Verify: no crash/FATAL; screenshot of main screen unchanged (no Yandex Music frame on top); `adb logcat -d -s C207AutoStart` shows attempt outcome; `adb shell dumpsys media_session` grep `ru.yandex.music` (session presence if the AVD has it / logged in); `adb shell dumpsys display | grep -i C207_music_warm`; `dumpsys activity` shows Yandex Music task on the warm display if launched. Save screenshots to `D:\GT7\pass5_final\music_autostart_screens\` (outside repo).
- Open settings → «Музыка»: switch `switchMusicAutostart` present, toggles and persists after relaunch (uiautomator dump / screencap).
- If AVD lacks Yandex Music or login blocks playback, record exactly what was observed (hidden launch/task/session/log lines) and mark real playback as car-only; never invent success.

- [ ] **Step 4: Final verification & commit**

Run: `gradle --offline testDebugUnitTest` green; `git status --short` clean after commit.

```bash
git add app/build.gradle.kts docs/ARCHITECTURE.md docs/MUSIC_AUTOSTART_RESULTS.md
git commit -m "docs: v5.25 music autostart architecture, results and signed build"
```
