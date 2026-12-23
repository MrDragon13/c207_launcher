# C207 Drive тАФ v5.29: ╨╕╤В╨╛╨│╨╕

**╨Ф╨░╤В╨░:** 2026-12-23
**╨Т╨╡╤В╨║╨░:** `v3-living-cockpit`
**╨С╨░╨╖╨░:** `aa6a746` (perf(ui): reduce redundant Signals/MainActivity renders) ╨┐╨╛╨▓╨╡╤А╤Е v5.28 `c29e821`
**╨Я╨╗╨░╨╜:** `docs/superpowers/plans/2026-12-23-v5.29-no-car-foundation.md`
**Spec:** `docs/superpowers/specs/2026-12-23-v5.29-no-car-foundation-design.md`
**APK:** `E-Coupe-v5.29-no-car-foundation-platform.apk` тАФ 38 730 399 ╨С,
SHA-256 `9835721b807357ab18440ba73ac2013a51c84d505b1c89959a8cdb1f6b4390a4`,
╨┐╨╛╨┤╨┐╨╕╤Б╤М platform `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`.
**╨в╨╡╨│:** `v5.29-no-car-foundation` (╤А╨╡╨╗╨╕╨╖╨╜╤Л╨╣ ╨║╨╛╨╝╨╝╨╕╤В, ╤Б╨╝. git).
**Bundle:** `D:\GT7\backup\C207Drive-v3-living-cockpit-v5.29-no-car-foundation.bundle` тАФ 64 948 406 ╨С,
SHA-256 `6e49855eacfa9807d075707c9251133d35d82642c7a030bd2b7a552c6987bbe1`,
`git bundle verify` тАФ okay, ╨┐╨╛╨╗╨╜╨░╤П ╨╕╤Б╤В╨╛╤А╨╕╤П.

## ╨з╤В╨╛ ╤А╨╡╨░╨╗╨╕╨╖╨╛╨▓╨░╨╜╨╛ (Tasks 1-8)

- **Debug snapshot formatter (pure).** `system/DebugSnapshotFormatter`: JSON-╤Б╨╜╨╕╨╝╨╛╨║ `VehicleState` + ╨║╨░╨╜╨┤╨╕╨┤╨░╤В╤Л ╤Б╨╕╨│╨╜╨░╨╗╨╛╨▓ + `nowMs/kind`; NDJSON-╤Б╤В╤А╨╛╨║╨░ (`formatNdjsonLine`). ╨Я╨╛╨╗╨╜╤Л╨╣ VIN/╤Б╤Л╤А╨╛╨╣ ╨╗╨╕╤З╨╜╤Л╨╣ ╨┤╨░╨╝╨┐ ╨╜╨╡ ╨┐╨╕╤И╨╡╤В╤Б╤П.
- **NDJSON recorder.** `system/DebugRecorder`: ╨╖╨░╨┐╨╕╤Б╤М NDJSON ╨▓ ╤Д╨░╨╣╨╗, ╤А╨╛╤В╨░╤Ж╨╕╤П ╨┐╨╛ ╤А╨░╨╖╨╝╨╡╤А╤Г (╨┐╨╛ ╤Г╨╝╨╛╨╗╤З╨░╨╜╨╕╤О 2 000 000 ╨С), ╤Г╨┤╨╡╤А╨╢╨░╨╜╨╕╨╡ ╨┤╨╛ 3 ╤Д╨░╨╣╨╗╨╛╨▓, `start/append/stop/isRunning/currentFile`.
- **Localhost debug endpoint (OFF by default).** `system/DebugHttpServer` (`127.0.0.1`, ╨┐╨╛╤А╤В ╨┐╨╛ ╤Г╨╝╨╛╨╗╤З╨░╨╜╨╕╤О 8765): `GET /state` -> JSON ╤Б╨╜╨░╨┐╤И╨╛╤В╨░, `GET /health` -> `{"ok":true}`, ╨┐╤А╨╛╤З╨╡╨╡ -> 404, ╨╜╨╡-GET -> 405. ╨Т╨║╨╗╤О╤З╨╡╨╜╨╕╨╡ ╨╕╨╖ ╨┤╨╕╨░╨│╨╜╨╛╤Б╤В╨╕╨║╨╕/╨╜╨░╤Б╤В╤А╨╛╨╡╨║ (`DriveSettings.debugHttpEnabled = false` ╨┐╨╛ ╤Г╨╝╨╛╨╗╤З╨░╨╜╨╕╤О, backup key). ╨Ф╨╛╤Б╤В╤Г╨┐ ╤Б ╨Я╨Ъ: `adb forward tcp:8765 tcp:8765`.
- **Replay corpus.** `RealCanReplayCorpusTest` ╤А╨░╤Б╤И╨╕╤А╨╡╨╜ ╤А╨╡╨░╨╗╤М╨╜╤Л╨╝╨╕ gzip-╤Б╤А╨╡╨╖╨░╨╝╨╕ ╨╕╨╖ `hu_logs_20261222` (╨╖╨╡╤А╨║╨░╨╗╨░ fold/unfold, ╨┐╨╗╨░╤Д╨╛╨╜ on/off, PDC levels, ╨╛╨║╨╜╨╛ ╨▓╨╛╨┤╨╕╤В╨╡╨╗╤П ╨╕ ╨┤╤А.); `tools/extract-log-slice.js` ╨╛╤В╨▒╤А╨░╤Б╤Л╨▓╨░╨╡╤В CAN `0x204` (VIN). ╨Р╤Б╤Б╨╡╤А╤В╤Л ╤В╨╛╨╗╤М╨║╨╛ ╨╜╨░ ╨┤╨╛╨║╨░╨╖╨░╨╜╨╜╤Л╤Е ╨╗╨╛╨│╨░╨╝╨╕ ╤Д╨░╨║╤В╨░╤Е.
- **Unknown lock variant (observable, no guessing).** `0x012D` ╨▓╨░╤А╨╕╨░╨╜╤В `01 62 A0 AA ...` ╨╜╨╡ ╨╝╨╡╨╜╤П╨╡╤В `centralLock`; ╨┐╨╛╤Б╨╗╨╡╨┤╨╜╨╡╨╡ lock-╤Б╨╛╨▒╤Л╤В╨╕╨╡ ╤Б╨╛╤Е╤А╨░╨╜╤П╨╡╤В╤Б╤П ╨║╨░╨║ ╤З╨╕╤В╨░╨╡╨╝╨░╤П ╨┤╨╕╨░╨│╨╜╨╛╤Б╤В╨╕╨║╨░ (`╨╜╨╡╨╕╨╖╨▓╨╡╤Б╤В╨╜╤Л╨╣ ╨▓╨░╤А╨╕╨░╨╜╤В`) ╨╕ ╨┐╨╛╨║╨░╨╖╤Л╨▓╨░╨╡╤В╤Б╤П ╨▓ ┬л╨б╨╕╨│╨╜╨░╨╗╨░╤Е/╨Ъ╨░╨╜╨┤╨╕╨┤╨░╤В╨░╤Е┬╗.
- **Interior light hysteresis.** `interiorLightOn` ╨▓╤Л╨▓╨╛╨┤╨╕╤В╤Б╤П ╨┐╨╛ ╨┤╨▓╨╡╤А╤П╨╝ ╤Б ╨│╨╕╤Б╤В╨╡╤А╨╡╨╖╨╕╤Б╨╛╨╝ (hold window) ╨▒╨╡╨╖ ╨╝╨╡╤А╤Ж╨░╨╜╨╕╤П ╨╜╨░ ╨╕╨╝╨┐╤Г╨╗╤М╤Б╨░╤Е; `interiorLightLevel` (`0x31F.b7`) ╨╛╤Б╤В╨░╤С╤В╤Б╤П ╨▓╨╕╨┤╨╕╨╝╤Л╨╝ ╨║╨░╨║ ╤Г╤А╨╛╨▓╨╡╨╜╤М-╨╜╨░╨▒╨╗╤О╨┤╨╡╨╜╨╕╨╡.
- **PDC odd-frame regression.** ╨а╨╡╨░╨╗╤М╨╜╤Л╨╣ ╨║╨░╨┤╤А `0x2EE` `0c 79 05 92 f0 04 00 00` (`b3=0x92, b4=0xF0`) ╨╖╨░╤Д╨╕╨║╤Б╨╕╤А╨╛╨▓╨░╨╜ ╨║╨░╨║ ╨╜╨╛╤А╨╝╨░╨╗╤М╨╜╤Л╨╣ nibble-decode (╨╜╨╡ self-test); ╨╕╤Б╤В╨╕╨╜╨╜╤Л╨╣ self-test `b3==0x99 && b6==0x99` ╨╛╤Б╤В╨░╤С╤В╤Б╤П null.
- **Perf (Signals render path).** `SignalsTabModel.signature/needsSignalsRender` + ╨╛╨┤╨╜╨╛ ╨┐╨╛╤Б╤В╤А╨╛╨╡╨╜╨╕╨╡/╨║╤Н╤И ╨│╤А╤Г╨┐╨┐ ╨▓ `BoardJournalOverlay` ╨┐╤А╨╕ ╨╜╨╡╨╕╨╖╨╝╨╡╨╜╨╜╨╛╨╣ ╤Б╨╕╨│╨╜╨░╤В╤Г╤А╨╡; ╨║╤Н╤И ╨╕╨╜╨▓╨░╨╗╨╕╨┤╨╕╤А╤Г╨╡╤В╤Б╤П ╨┐╤А╨╕ ╨╛╨▒╨╜╨╛╨▓╨╗╨╡╨╜╨╕╨╕ ╤Б╨╛╤Б╤В╨╛╤П╨╜╨╕╤П ╨▓╨╜╨╡ ╨▓╨║╨╗╨░╨┤╨║╨╕ ┬л╨б╨╕╨│╨╜╨░╨╗╤Л┬╗.

## ╨Я╤А╨╛╨▓╨╡╤А╨║╨░

- **Unit/Robolectric:** `JAVA_HOME=...jdk ANDROID_HOME=...android-sdk gradle --offline testDebugUnitTest --rerun-tasks` тЖТ
  **71 suites / 405 tests, 0 failures, 0 errors, 0 skipped** (╨▒╤Л╨╗╨╛ 68/385 ╨▓ v5.28).
- **╨б╨▒╨╛╤А╨║╨░ APK:** `tools/build-platform-apk.ps1 -OutFile D:\GT7\pass5_final\v529\E-Coupe-v5.29-no-car-foundation-platform.apk -SkipTests` (tests ╤Г╨╢╨╡ ╨┐╤А╨╛╨│╨╜╨░╨╜╤Л ╨╛╤В╨┤╨╡╨╗╤М╨╜╨╛) тАФ BUILD SUCCESSFUL, ╨┐╨╛╨┤╨┐╨╕╤Б╤М platform ╨┐╤А╨╛╨▓╨╡╤А╨╡╨╜╨░.
- **╨н╨╝╤Г╨╗╤П╤В╨╛╤А (`emulator-5554`, ╤В╨╛╨╗╤М╨║╨╛ ╨╛╨╜, `192.168.1.92:5555` ╨╜╨╡ ╤В╤А╨╛╨│╨░╨╗╤Б╤П):** `adb -s emulator-5554 install -r ...` тЖТ Success; `am start com.c207.drive/.MainActivity` тЖТ ╨┐╤А╨╛╤Ж╨╡╤Б╤Б ╨╖╨░╨┐╤Г╤Й╨╡╨╜ (pid 21652), ╤Б╨║╤А╨╕╨╜╤И╨╛╤В `D:\GT7\pass5_final\v529\v529_emulator_smoke.png`, FATAL/╨║╤А╨░╤И╨╡╨╣ ╨▓ logcat ╨╜╨╡ ╨╜╨░╨▒╨╗╤О╨┤╨░╨╗╨╛╤Б╤М.

## Perf numbers (emulator, no car / no live CAN)

Baseline gfxinfo on `emulator-5554` (v5.28 build, Board Journal -> Signals tab, static/no-car session):
- Total frames rendered: 354
- Janky frames: 151 (42.66%) / legacy 193 (54.52%)
- 50th percentile: 20ms
- 90th percentile: 32ms
- 95th percentile: 46ms
- 99th percentile: 500ms
- Missed Vsync: 13 / Slow UI thread: 25 / Slow issue draw commands: 134 / Frame deadline missed: 151 (legacy 32)

After `gfxinfo reset` + 5s idle on Signals tab (no live CAN updates): 0 frames rendered in reset window.
Honest note: live before/after jank delta cannot be claimed without car data; this pass removes redundant Signals rebuild/render work by signature guard.

## ╨з╤В╨╛ ╨┐╤А╨╛╨▓╨╡╤А╨╕╤В╤М ╨╜╨░ ╤Б╨╗╨╡╨┤╤Г╤О╤Й╨╡╨╝ ╨▓╤Л╨╡╨╖╨┤╨╡ (car checklist)

1. **Debug endpoint:** ╨▓╨║╨╗╤О╤З╨╕╤В╤М ╨▓ ╨┤╨╕╨░╨│╨╜╨╛╤Б╤В╨╕╨║╨╡, `adb forward tcp:8765 tcp:8765`, ╨╛╤В╨║╤А╤Л╤В╤М `http://127.0.0.1:8765/health` ╨╕ `/state`; ╤Г╨▒╨╡╨┤╨╕╤В╤М╤Б╤П ╤З╤В╨╛ JSON ╨╛╨▒╨╜╨╛╨▓╨╗╤П╨╡╤В╤Б╤П ╨╕ endpoint ╨╜╨╡╨┤╨╛╤Б╤В╤Г╨┐╨╡╨╜ ╨╜╨╡ ╤Б loopback.
2. **NDJSON ╨╖╨░╨┐╨╕╤Б╤М:** ╨▓╨║╨╗╤О╤З╨╕╤В╤М ╨╖╨░╨┐╨╕╤Б╤М, ╤Б╨┤╨╡╨╗╨░╤В╤М ╨║╨╛╤А╨╛╤В╨║╤Г╤О ╨┐╨╛╨╡╨╖╨┤╨║╤Г/╤Ж╨╕╨║╨╗ ACC, ╨▓╤Л╨│╤А╤Г╨╖╨╕╤В╤М ╤Д╨░╨╣╨╗, ╨┐╤А╨╛╨▓╨╡╤А╨╕╤В╤М ╤А╨╛╤В╨░╤Ж╨╕╤О ╨╕ ╨╛╤В╤Б╤Г╤В╤Б╤В╨▓╨╕╨╡ ╨┐╨╛╨╗╨╜╨╛╨│╨╛ VIN/╤Б╤Л╤А╨╛╨│╨╛ ╨╗╨╕╤З╨╜╨╛╨│╨╛ ╨┤╨░╨╝╨┐╨░.
3. **╨Ч╨░╨╝╨╛╨║:** ╨┐╨╛╨┤╤В╨▓╨╡╤А╨┤╨╕╤В╤М ╨┐╨╛╨╗╤П╤А╨╜╨╛╤Б╤В╤М ╨╕ ╨░╨▓╤В╨╛╨╖╨░╨┐╨╕╤А╨░╨╜╨╕╨╡ >20 ╨║╨╝/╤З; ╨┐╨╛╨╣╨╝╨░╤В╤М ╨▓╨░╤А╨╕╨░╨╜╤В `01 62 A0 AA ...` тАФ ╨▓ UI/╨┤╨╕╨░╨│╨╜╨╛╤Б╤В╨╕╨║╨╡ ╨┤╨╛╨╗╨╢╨╡╨╜ ╨▒╤Л╤В╤М ┬л╨╜╨╡╨╕╨╖╨▓╨╡╤Б╤В╨╜╤Л╨╣ ╨▓╨░╤А╨╕╨░╨╜╤В┬╗, ╤Б╨╛╤Б╤В╨╛╤П╨╜╨╕╨╡ ╨╖╨░╨╝╨║╨░ ╨╜╨╡ ╨┤╨╛╨╗╨╢╨╜╨╛ ╤Г╨│╨░╨┤╤Л╨▓╨░╤В╤М╤Б╤П.
4. **╨Я╨╗╨░╤Д╨╛╨╜/╨┤╨▓╨╡╤А╨╕:** ╤Б╨▓╨╡╤А╨╕╤В╤М `interiorLightLevel` ╨╕ `interiorLightOn` ╤Б ╤А╨╡╨░╨╗╤М╨╜╤Л╨╝ ╨┐╨╗╨░╤Д╨╛╨╜╨╛╨╝ ╨┐╤А╨╕ ╨╛╤В╨║╤А╤Л╤В╨╕╨╕/╨╖╨░╨║╤А╤Л╤В╨╕╨╕ ╨┤╨▓╨╡╤А╨╡╨╣; ╤Г╨▒╨╡╨┤╨╕╤В╤М╤Б╤П ╤З╤В╨╛ ╨╜╨╡╤В ╨╝╨╡╤А╤Ж╨░╨╜╨╕╤П ╨╜╨░ ╨╕╨╝╨┐╤Г╨╗╤М╤Б╨░╤Е.
5. **PDC odd frame:** ╨┐╤А╨╕ ╨╝╨░╨╜╤С╨▓╤А╨╡ ╤Г ╨┐╤А╨╡╨┐╤П╤В╤Б╤В╨▓╨╕╤П ╨┐╤А╨╛╨▓╨╡╤А╨╕╤В╤М, ╤З╤В╨╛ `0x2EE` `b3=0x92,b4=0xF0` ╨┤╨░╤С╤В ╨╛╤Б╨╝╤Л╤Б╨╗╨╡╨╜╨╜╤Г╤О ╨┤╨╕╤Б╤В╨░╨╜╤Ж╨╕╤О, ╨░ ╨╜╨╡ ╨╗╨╛╨╢╨╜╤Л╨╣ self-test/null.
6. **╨Ч╨╡╤А╨║╨░╨╗╨░/╨╛╨║╨╜╨░/PDC replay scenarios:** ╨┐╨╛╨┤╤В╨▓╨╡╤А╨┤╨╕╤В╤М ╨╜╨░ ╨╝╨░╤И╨╕╨╜╨╡ ╤Б╤Ж╨╡╨╜╨░╤А╨╕╨╕, ╨┤╨╛╨▒╨░╨▓╨╗╨╡╨╜╨╜╤Л╨╡ ╨▓ replay corpus (fold/unfold, ╨╛╨║╨╜╨╛ ╨▓╨╛╨┤╨╕╤В╨╡╨╗╤П, PDC ╤Г╤А╨╛╨▓╨╜╨╕).
7. **Perf:** ╨┤╨╗╨╕╨╜╨╜╨░╤П ╤Б╨╡╤Б╤Б╨╕╤П ╤Б ╨╢╨╕╨▓╤Л╨╝ CAN тАФ ╤Б╨╜╤П╤В╤М `dumpsys gfxinfo com.c207.drive` ╨┤╨╛/╨┐╨╛╤Б╨╗╨╡ (╤Б╤А╨░╨▓╨╜╨╕╤В╤М ╤Б baseline 42.66% janky).

## ╨Ю╨│╤А╨░╨╜╨╕╤З╨╡╨╜╨╕╤П

- ╨Ш╤Б╤В╨╕╨╜╨╜╨░╤П ╨Ю╨Ц, ╨░╨▓╤В╨╛╨╖╨░╨┐╨╕╤А╨░╨╜╨╕╨╡/╨┐╨╛╨╗╤П╤А╨╜╨╛╤Б╤В╤М ╨╖╨░╨╝╨║╨░, ╤Б╨╝╤Л╤Б╨╗ `0x31F.b7`, ╤Б╨╡╨╝╨░╨╜╤В╨╕╨║╨░ PDC `92 F0`, GPS/╨░╨╜╤В╨╡╨╜╨╜╨░ тАФ ╤В╨╛╨╗╤М╨║╨╛ ╨╜╨░ ╨╝╨░╤И╨╕╨╜╨╡.
- Debug endpoint ╨▓╤Л╨║╨╗╤О╤З╨╡╨╜ ╨┐╨╛ ╤Г╨╝╨╛╨╗╤З╨░╨╜╨╕╤О ╨╕ ╤Б╨╗╤Г╤И╨░╨╡╤В ╤В╨╛╨╗╤М╨║╨╛ loopback; ╤Н╤В╨╛ ╨┤╨╕╨░╨│╨╜╨╛╤Б╤В╨╕╤З╨╡╤Б╨║╨╕╨╣ ╨╕╨╜╤Б╤В╤А╤Г╨╝╨╡╨╜╤В, ╨╜╨╡ ╨║╨░╨╜╨░╨╗ ╤Г╨┐╤А╨░╨▓╨╗╨╡╨╜╨╕╤П.
- ╨н╨╝╤Г╨╗╤П╤В╨╛╤А╨╜╤Л╨╣ smoke ╨┐╨╛╨┤╤В╨▓╨╡╤А╨╢╨┤╨░╨╡╤В ╨╖╨░╨┐╤Г╤Б╨║/╤Г╤Б╤В╨░╨╜╨╛╨▓╨║╤Г, ╨╜╨╛ ╨╜╨╡ system-signed ╨┐╨╛╨▓╨╡╨┤╨╡╨╜╨╕╨╡ ╨╜╨░ ╤А╨╡╨░╨╗╤М╨╜╨╛╨╝ ╨У╨г.


## Post-release rebuild (2026-12-23)

- Post-release commits included in tag/bundle: `8689756` (fix(debug): wire NDJSON recording and harden snapshot server), `12e92d1` (docs: restore V5_29_RESULTS.md UTF-8 after fix-pass encoding corruption), `2c8c847` (debug: add adb intent toggle for http/rec).
- Tag `v5.29-no-car-foundation` moved to `2c8c847` (HEAD of `v3-living-cockpit` at rebuild time).
- Bundle rebuilt from `v3-living-cockpit` and verified (`git bundle verify` okay).
- APK rebuilt from same HEAD with `tools/build-platform-apk.ps1` (platform key, SkipTests after separate test run).
- Emulator smoke (`emulator-5554` only): install OK, launch OK, `versionName=5.29` confirmed, screenshot `D:\GT7\pass5_final\v529\smoke_postfix.png`.
- Unit tests (rebuild): **71 suites / 406 tests, 0 failures, 0 errors, 0 skipped** (`:app:testDebugUnitTest --rerun-tasks --offline`).

## Post-v5.29 cleanup (2026-12-23)

- VD-only cleanup (commit `4271df4`): removed `FreeformTaskController` and `WindowHostMode` (freeform window host path and mode toggle). VirtualDisplay is the only window host (not a fallback). See `docs/ARCHITECTURE.md` section 6.