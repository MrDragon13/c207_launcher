# Повторное независимое ревью: текущий HEAD против main (чистый контекст, 09255ab)

**Дата:** 2026-12-25
**Текущее состояние:** ветка `part5-exact-parity`, HEAD `09255ab`, рабочее дерево чистое
**База сравнения:** `main@8b17617` (merge-base main HEAD)
**Источник:** независимое ревью с чистым контекстом (session `ses_d51328c2affe333NZp3qR2PP19`), без опоры на предыдущие отчёты и `REVIEW_BUGS_CURRENT_VS_MAIN.md`.
**Вердикт:** parity **PARTIAL** — архитектура/гигиена (модули, Hilt, DataStore, Room, Compose-shell) сильно продвинулись, но ряд ключевых HU-поведений main упрощён или потерян.

---

## Critical (must fix)

1. **Журнал не получает CAN-данные (CAN feeding мёртв).** `MainRuntimeFactory` передаёт только `onRawCanBatch→telemetry`; `onRawCanObservation` — no-op, `onHighRateWheelSpeeds` не передаётся. `IEventServiceBridge` constructed without `onConnectionChanged` callback. Impact: trips/refuels/accel/wheel diagnostics не наполняются; оверлей открывается со stale snapshot.
2. **VD-зоны игнорируют per-scene приложения.** `VdHostController` без resolver’а, дефолт `BuiltInProfiles.byId` (хардкод Yandex Navi/Music, 70% custom); `withSceneContent()` в проде не вызывается. Impact: не-дефолтные приложения/сцены запускают не те приложения в VD.
3. **Потеряны оба файловых пикера; journal restore miswired в settings restore.** Нет `registerForActivityResult`; `BoardJournalHost` restore привязан к `runRestoreBackup()` (импорт настроек), APK install не запускается.
4. **Заморожен debug HTTP/recorder snapshot; ADB debug intent потерян.** `publishSnapshot` не зовётся из telemetry callback; candidates/sensor suppliers пустые; ADB debug intent `com.c207.drive.action.DEBUG` не обрабатывается; из `/state` выпал `debug` envelope.
5. **Display-priority / ACC / 360 / phone-call lifecycle отсутствует.** Callbacks `EventCenterBridge` захардкожены в `{}`; нет `DisplayListener`, `onTrimMemory`, `onPause/onPostResume`, `onAccSleeping` для журнала.

---

## Important

6. **OEM knob + hardware media деградировали:** нет scanCode/source-проверок, 100 ms cross-source dedupe, back long-press/short-press семантики, panel focus history, suspend guards. Возможен двойной next/prev.
7. **Потеряны OEM catalog specials:** `com.ivicar.avm` / `com.szchoiceway.customerui` не special-case в `AppCatalogController`.
8. **Settings import не транзакционный:** `runRestoreBackup` — fire-and-forget `updateSettings`, нет `saveConfirmed`/rollback/recreate; `pendingHostImport` handling partial.
9. **SysVar diagnostics toggle меняет семантику:** `start()/stop()` вместо `setMonitoringEnabled`.
10. **Мёртвые `startupMode` и auto-restore settings:** `DRIVING_7030` только label; `autoRestoreAfterAcc/360` не читаются.
11. **Scene transaction/rollback деградирован:** пустые `activities/rollbackActivities`, `reconcileSceneGeometry/zonesToRefocus` без прод-вызывающих.
12. **Lifecycle gaps:** `onPause`/`onPostResume`/`onTrimMemory` удалены; `stop()`/`release()` не останавливают telemetry/bridge; дублирующиеся `clockTick` handler chains.
13. **Blinker не тикает по таймеру вне Vehicle Center:** фаза замирает между CAN-апдейтами.
14. **Dock context slot упрощён:** main гонял CLOCK/MEDIA_PILL/STATUS_CAPSULE; HEAD показывает только STATUS_CAPSULE при VD apply failures.
15. **Vehicle center zone3 telemetry упрощён:** `renderVehicle` обновляет только mini widget + climate + trip footer, не zone3 speed/rpm/temps.

---

## Minor

16. **Потеряны тапы переключения единиц топлива** (main: тап по mini-widget / zone-3 power flipped `%`↔литры; HEAD только Compose `toggleFuelUnit`, не подключённый).
17. **Gear snapshot-on-connect потерян** (throttle `readGearType()`).
18. **Мёртвые/дублирующиеся владельцы состояния:** `CockpitStore`, `CommandRouter`, `ShellOverlayWindowHost`, Compose `CockpitViewModel/Reducer` + `CockpitModule`, `MediaAutostartCoordinator` — не используются в проде.
19. **Мёртвый ключ `hideStatusBar`** (HEAD всегда прячет bars; main форсил visible).
20. **Night Drive/brightness упрощены** (10% фикс, нет restore, нет debounce, нет disabled-until-known).
21. **Media autostart hooks мертвы** (visibility hysteresis потерян).
22. **Preferred-Wi-Fi клик изменил поведение** (всегда connect, нет ветвления по статусу).
23. **VD-DPI тоггл врёт** (UI 240→280→300→320, кодек сводит к 300).
24. **Удалены тесты без замены:** `VehicleStatusChipsTest`, `InstrumentMotionTest`.

---

## Simplified UI/design deltas

- Layouts не упрощены: все 20 файлов из main на месте; единственное изменение — settings «Автомобиль» page завёрнут в `ScrollView`, кнопки 82px→70px (аргументируемо лучше). Boot veil + `Theme.C207Drive.Boot` — добавки, не регрессии.
- Dock context slot упрощён (см. Important #14).
- Compose-слой кокпита (~390 LOC) в проде мёртв: не инстанцируется, `setContent` в `MainActivity` нет. Риск — путаница при поддержке, не визуальная регрессия.

---

## Unported/stubbed wiring

- `MainRuntimeFactory.createEventCenterBridge`: `onAccPrepare={}`, `onComandDisplayHint={}`, `onCameraClosed={}` захардкожены; `onCanLogEvent` передан `{}` из `MainActivity:165`.
- `DebugToolsController`: `candidatesSupplier={emptyList()}`, `sensorSnapshotSupplier={""}` по умолчанию никогда не переопределяются; `updateDebugButtons()=Unit`.
- `MediaAutostartCoordinator.onSceneApplied/onMusicVisibilityChanged`: определены, не вызываются.
- `ZoneWindowController.reconcileSceneGeometry/awaitSceneWindows/zonesToRefocus` (instance + companion): без прод-вызывающих.
- Journal export/backup/restore *сервисные* API выжили (`BoardJournalService.exportBackup/restoreBackup`, `JournalExporter` перенесён целиком) — сломан только picker/UI-вход.

---

## Constraint regressions

1. **versionCode/sharedUserId:** не найдены — `versionCode = 2`, `versionName = "5.29"`, `android:sharedUserId="android.uid.system"` сохранены.
2. **CAN writes:** не найдены — нет новых CAN-send путей; `RawCanC207Decoder` изменения только decode-only.
3. **Fake vehicle data:** не найдены в проде — `Fake*` только в тестах; artwork-motion demo — та же помеченная visual-QA ветка, что в main.
4. **Debug endpoint:** соответствует — `127.0.0.1:8765`, `debugHttpEnabled=false` по умолчанию (потерян только ADB debug intent, см. Critical #4).
5. **DB migration/name:** нет destructive — по-прежнему `board_journal.db`, Room `version = 5`, нет `fallbackToDestructiveMigration`, identity bootstrap только на проверенной v5-схеме. Settings DataStore migration не-деструктивна.
6. **Wi-Fi ADB via backup import:** не найден — `BackupCodec` форсит `wifiAdbAutoStart = false` при импорте, тип ключа всё равно проверяется.
7. **System/OEM partition writes:** новых нет — только pre-existing property sets (`service.adb.tcp.port`, `ctl.start/stop adbd`) из `WifiAdbAdapter`, перенесённые из main.

---

## Top 10 fixes in priority order

1. Восстановить CAN-фид журнала: `onRawCanObservation` (`setCanStreamOwned` + `BoardJournalService.onRawCanBatch`) и `onHighRateWheelSpeeds`.
2. Сделать VD resolve профилей из настроек (`settings.profile(id)`) и персистить per-scene content (`withSceneContent`) из Studio/zone actions/swap.
3. Вернуть оба `OpenDocument` пикера: APK verify+install intent, и journal restore (picker + confirm dialog → `restoreBackup(Uri)`); отвязать кнопку журнала от settings restore.
4. Публиковать живые debug snapshots из telemetry callback; передать реальные candidates (и sensor) suppliers; восстановить `com.c207.drive.action.DEBUG` intent handling; вернуть `/state` `debug` envelope.
5. Вернуть display-priority lifecycle: подключить `onCameraStarted/Closed`, `onSystemCallChanged`, `onComandDisplayHint`, `onAccPrepare`, journal `onAccSleeping`, DisplayListener/foreground-restore, `onTrimMemory`.
6. Портировать hardware-media dedupe + ACC-pause семантику и knob focus/ENTER-click поведение в `CockpitInputRouter`/Binder; добавить `MEDIA_PLAY`/`PAUSE`.
7. Special-case `com.ivicar.avm` / `com.szchoiceway.customerui` в catalog launches через `OemActionGate`.
8. Сделать settings import транзакционным (`saveConfirmed` + rollback при неудачном применении сцены; резолв pending host-import rollback на старте).
9. Починить SysVar-тоггл на `setMonitoringEnabled`; уважать `startupMode=DRIVING_7030` для начальной сцены; подключить или удалить `autoRestoreAfterAcc/360`.
10. Удалить или принять мёртвые стеки (`CockpitStore`/`CommandRouter`/`ShellOverlayWindowHost`, Compose MVI), чтобы закончить тройное владение состоянием; вернуть тапы переключения единиц топлива и решить `hideStatusBar` (показывать status bar как в main) после ГУ-чека.

---

*Свежий ревьюер повторил выводы предыдущего обзора: между ними был всего 1 коммит (`d53129e fix(shell): resolve independent audit findings...`), и главные потери функционала он не закрыл.*