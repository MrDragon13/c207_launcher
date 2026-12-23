# C207 Drive — v5.29: итоги

**Дата:** 2026-12-23
**Ветка:** `v3-living-cockpit`
**База:** `aa6a746` (perf(ui): reduce redundant Signals/MainActivity renders) поверх v5.28 `c29e821`
**План:** `docs/superpowers/plans/2026-12-23-v5.29-no-car-foundation.md`
**Spec:** `docs/superpowers/specs/2026-12-23-v5.29-no-car-foundation-design.md`
**APK:** `E-Coupe-v5.29-no-car-foundation-platform.apk` — 38 730 399 Б,
SHA-256 `9c1c8522ca88e889b7eeeaec2593c02fac46b56c76062cb8b17f36ec86ab943e`,
подпись platform `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`.
**Тег:** `v5.29-no-car-foundation` (релизный коммит, см. git).
**Bundle:** `D:\GT7\backup\C207Drive-v3-living-cockpit-v5.29-no-car-foundation.bundle` — 64 948 406 Б,
SHA-256 `f8767f3ac778c99142c2ea027bce7953a0b943e1dd119e611babcc3c66e74ef1`,
`git bundle verify` — okay, полная история.

## Что реализовано (Tasks 1-8)

- **Debug snapshot formatter (pure).** `system/DebugSnapshotFormatter`: JSON-снимок `VehicleState` + кандидаты сигналов + `nowMs/kind`; NDJSON-строка (`formatNdjsonLine`). Полный VIN/сырой личный дамп не пишется.
- **NDJSON recorder.** `system/DebugRecorder`: запись NDJSON в файл, ротация по размеру (по умолчанию 2 000 000 Б), удержание до 3 файлов, `start/append/stop/isRunning/currentFile`.
- **Localhost debug endpoint (OFF by default).** `system/DebugHttpServer` (`127.0.0.1`, порт по умолчанию 8765): `GET /state` -> JSON снапшота, `GET /health` -> `{"ok":true}`, прочее -> 404, не-GET -> 405. Включение из диагностики/настроек (`DriveSettings.debugHttpEnabled = false` по умолчанию, backup key). Доступ с ПК: `adb forward tcp:8765 tcp:8765`.
- **Replay corpus.** `RealCanReplayCorpusTest` расширен реальными gzip-срезами из `hu_logs_20261222` (зеркала fold/unfold, плафон on/off, PDC levels, окно водителя и др.); `tools/extract-log-slice.js` отбрасывает CAN `0x204` (VIN). Ассерты только на доказанных логами фактах.
- **Unknown lock variant (observable, no guessing).** `0x012D` вариант `01 62 A0 AA ...` не меняет `centralLock`; последнее lock-событие сохраняется как читаемая диагностика (`неизвестный вариант`) и показывается в «Сигналах/Кандидатах».
- **Interior light hysteresis.** `interiorLightOn` выводится по дверям с гистерезисом (hold window) без мерцания на импульсах; `interiorLightLevel` (`0x31F.b7`) остаётся видимым как уровень-наблюдение.
- **PDC odd-frame regression.** Реальный кадр `0x2EE` `0c 79 05 92 f0 04 00 00` (`b3=0x92, b4=0xF0`) зафиксирован как нормальный nibble-decode (не self-test); истинный self-test `b3==0x99 && b6==0x99` остаётся null.
- **Perf (Signals render path).** `SignalsTabModel.signature/needsSignalsRender` + одно построение/кэш групп в `BoardJournalOverlay` при неизменной сигнатуре; кэш инвалидируется при обновлении состояния вне вкладки «Сигналы».

## Проверка

- **Unit/Robolectric:** `JAVA_HOME=...jdk ANDROID_HOME=...android-sdk gradle --offline testDebugUnitTest --rerun-tasks` →
  **71 suites / 405 tests, 0 failures, 0 errors, 0 skipped** (было 68/385 в v5.28).
- **Сборка APK:** `tools/build-platform-apk.ps1 -OutFile D:\GT7\pass5_final\v529\E-Coupe-v5.29-no-car-foundation-platform.apk -SkipTests` (tests уже прогнаны отдельно) — BUILD SUCCESSFUL, подпись platform проверена.
- **Эмулятор (`emulator-5554`, только он, `192.168.1.92:5555` не трогался):** `adb -s emulator-5554 install -r ...` → Success; `am start com.c207.drive/.MainActivity` → процесс запущен (pid 21652), скриншот `D:\GT7\pass5_final\v529\v529_emulator_smoke.png`, FATAL/крашей в logcat не наблюдалось.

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

## Что проверить на следующем выезде (car checklist)

1. **Debug endpoint:** включить в диагностике, `adb forward tcp:8765 tcp:8765`, открыть `http://127.0.0.1:8765/health` и `/state`; убедиться что JSON обновляется и endpoint недоступен не с loopback.
2. **NDJSON запись:** включить запись, сделать короткую поездку/цикл ACC, выгрузить файл, проверить ротацию и отсутствие полного VIN/сырого личного дампа.
3. **Замок:** подтвердить полярность и автозапирание >20 км/ч; поймать вариант `01 62 A0 AA ...` — в UI/диагностике должен быть «неизвестный вариант», состояние замка не должно угадываться.
4. **Плафон/двери:** сверить `interiorLightLevel` и `interiorLightOn` с реальным плафоном при открытии/закрытии дверей; убедиться что нет мерцания на импульсах.
5. **PDC odd frame:** при манёвре у препятствия проверить, что `0x2EE` `b3=0x92,b4=0xF0` даёт осмысленную дистанцию, а не ложный self-test/null.
6. **Зеркала/окна/PDC replay scenarios:** подтвердить на машине сценарии, добавленные в replay corpus (fold/unfold, окно водителя, PDC уровни).
7. **Perf:** длинная сессия с живым CAN — снять `dumpsys gfxinfo com.c207.drive` до/после (сравнить с baseline 42.66% janky).

## Ограничения

- Истинная ОЖ, автозапирание/полярность замка, смысл `0x31F.b7`, семантика PDC `92 F0`, GPS/антенна — только на машине.
- Debug endpoint выключен по умолчанию и слушает только loopback; это диагностический инструмент, не канал управления.
- Эмуляторный smoke подтверждает запуск/установку, но не system-signed поведение на реальном ГУ.
