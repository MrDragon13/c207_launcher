# Emulator acceptance (emulator-5554)

Date: 2026-12-25
Branch: redesign-techdebt
Device: emulator-5554 only (192.168.1.92:5555 not used)

## Build/install
- Built: `:app:assembleDebug --offline` (BUILD SUCCESSFUL)
- Signed: AOSP platform key (zipalign + apksigner, v4 disabled), installed on emulator-5554 (Success)
- Launch: `adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity` (pid observed)

## Interactive checklist (screenshots)
Screenshots in `docs/acceptance/2026-12-25-emulator-5554/`:
- `01-home-compose.png` ? Home / Compose shell + E-Coupe widget + VD host
- `02-quick-controls.png` ? Quick Controls panel
- `03-journal.png` ? Journal panel
- `04-journal-tab-switched.png` ? Journal tab switch
- `05-settings.png` ? Settings panel
- `06-diagnostics.png` ? Diagnostics panel
- `07-after-restore.png` ? after force-stop + relaunch (restore)
- `08-scene-city-70-30.png` ? scene applied (city_70_30)
- `09-scene-switch-split-50-50.png` ? scene switched to split_50_50 via intent
- `10-scene-restored-after-restart.png` ? restart without extra restores split_50_50

## Logcat
- `logcat -b crash`: no entries
- `logcat -d | FATAL EXCEPTION / ANR in com.c207.drive / Process: com.c207.drive`: no matches
- AndroidRuntime/uiautomator lines present were from shell uiautomator commands (uid 2000), not app crashes.

## Notes
- Legacy board-journal overlay could appear over Compose on first frame; after close, Compose shell is visible and interactive.
- VD scene switch+restore verified: switched city_70_30 -> split_50_50 (intent delivered to running activity), then force-stop + relaunch without extra restored persisted split_50_50.
- No FATAL EXCEPTION / ANR / Process crash for com.c207.drive in logcat.
