# Emulator acceptance (emulator-5554)

Date: 2026-12-25
Branch: `redesign-techdebt`
Device: `emulator-5554` only (`192.168.1.92:5555` not used)

## Build / install (S1–S8 verification)
- Built: `:app:testDebugUnitTest :app:assembleDebug --offline` (`BUILD SUCCESSFUL`, 225 tasks)
- Quality gates: `check-no-raw-thread`, `check-no-double-bang`, `check-utf8` (154 files across all 11 modules), `check-modules` — all `OK`
- Signed: AOSP platform key (`zipalign -p -f 4` + `apksigner --v4-signing-enabled false`, `versionCode = 2`, `sharedUserId = android.uid.system`), SHA-256 `70AAC2E105683C6EE9C52262EA5106D97C4BC4BF1841EC52A4CE7F28DC6C5447`
- Install: `adb -s emulator-5554 install -r app-debug-platform.apk` → `Success`
- Launch PID: `1928`
- Scene switch (`--es switch_profile split_50_50`) → `force-stop` → relaunch PID: `1987`

## Logcat
- `logcat -d -b crash`: empty (0 crashes)
- `FATAL EXCEPTION / ANR in com.c207.drive / Process: com.c207.drive`: 0 matches

## Previous Interactive Checklist Screenshots (same directory)
- `01-home-compose.png` — Home / Compose shell + E-Coupe widget + VD host
- `02-quick-controls.png` — Quick Controls panel
- `03-journal.png` — Journal panel
- `04-journal-tab-switched.png` — Journal tab switch
- `05-settings.png` — Settings panel
- `06-diagnostics.png` — Diagnostics panel
- `07-after-restore.png` — after force-stop + relaunch (restore)
- `08-scene-city-70-30.png` — scene applied (`city_70_30`)
- `09-scene-switch-split-50-50.png` — scene switched to `split_50_50` via intent
- `10-scene-restored-after-restart.png` — restart without extra restores `split_50_50`
