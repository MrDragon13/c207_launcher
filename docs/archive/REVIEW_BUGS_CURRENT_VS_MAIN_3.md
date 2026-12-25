# Итоговое ревью: текущий HEAD против `main`

**Дата:** 2026-12-25
**Текущее состояние:** ветка `part5-exact-parity`, HEAD `b5289c7` (рабочее дерево чистое)
**База сравнения:** `main@8b17617` (merge-base main HEAD)
**Источник:** два независимых ревью с чистым контекстом (сессии `ses_d513fa5e0ffeHfUXzNaqsVDwoE` и `ses_d511cdbb2ffeGPcZnsHlzHFTmv`), без опоры на прошлые отчёты.

**Вердикт:** parity **high but not exact** — архитектура/гигиена (модули, Hilt, DataStore, Room, Compose-shell) сильно продвинулись, но ряд несущего поведения main упрощён или потерян; на эмуляторе со свежими настройками и дефолтными приложениями это почти незаметно, на ГУ — критично.

---

## Critical (must fix)

### 1. Мёртвый CAN-фид бортжурнала
- **Суть:** `BoardJournalService` стартовал, но не получает сырые CAN-данные: callbacks `McuLogObserver` в журнал не проброшены.
- **Impact:** trips/refuels/accel/wheel diagnostics не наполняются; оверлей открывается со stale snapshot.
- **Фикс:** восстановить `onRawCanObservation` (`setCanStreamOwned` + `BoardJournalService.onRawCanBatch`) и `onHighRateWheelSpeeds`.

### 2. VD-зоны игнорируют per-scene и изменённые дефолтные приложения
- **Суть:** `VdHostController` без resolver’а, дефолт `BuiltInProfiles.byId` с хардкодом Yandex Navi/Music, 70% custom; `withSceneContent()` в проде не вызывается.
- **Impact:** не-дефолтные приложения/сцены запускают не те приложения в VD.
- **Фикс:** внедрить resolver `{ id -> settings.profile(id, customPrimaryPercent = ...) }` и персистить per-scene content.

### 3. Потеряны оба файловых пикера; journal restore miswired в settings restore
- **Суть:** Нет `registerForActivityResult`; journal restore привязан к settings restore (`c207_settings_backup.json`), APK install не запускается.
- **Фикс:** заново зарегистрировать оба пикера в `MainActivity` (activity-scoped), восстановить confirm dialog и install intent, journal restore должен получать выбранный Uri и идти в `BoardJournalService.restoreBackup(Uri)`.

### 4. Заморожен debug HTTP/recorder snapshot; ADB debug intent потерян
- **Суть:** `publishDebugSnapshot` не зовётся из telemetry callback, candidates/sensor suppliers пустые, ADB debug intent не обрабатывается, из `/state` выпал `debug` envelope.
- **Фикс:** звать `publishDebugSnapshot` из telemetry callback, передать реальные candidates/sensor suppliers, восстановить `com.c207.drive.action.DEBUG` intent handling, вернуть `/state` `debug` envelope.

### 5. Display-priority / ACC / 360 / phone-call lifecycle отсутствует
- **Суть:** callbacks EventCenter захардкожены в `{}`; нет `DisplayListener`, `onTrimMemory`, `onPause`/`onPostResume`, `onAccSleeping` для журнала.
- **Impact на ГУ:** сцена борется с COMAND/360/phone UI, нет foreground restore, журнал не флашит поездки на ACC-off.
- **Фикс:** вернуть priority owner (существующий `CockpitStore` или малый эквивалент) и подключить все шесть bridge callbacks + display listener + trim-memory.

---

## Important

6. **OEM knob + hardware media деградировали:** нет scanCode/source-проверок, 100 ms cross-source dedupe, back long-press/short-press семантики, panel focus history, suspend guards. Возможен двойной next/prev.
7. **Потеряны OEM catalog specials:** `com.ivicar.avm` / `com.szchoiceway.customerui` не special-case в `AppCatalogController`.
8. **Settings import не транзакционный:** fire-and-forget `updateSettings`, нет `saveConfirmed`/rollback/recreate; `pendingHostImport` handling partial.
9. **SysVar diagnostics toggle меняет семантику:** `start()/stop()` вместо `setMonitoringEnabled`.
10. **Мёртвые `startupMode` и auto-restore settings:** `DRIVING_7030` только label; `autoRestoreAfterAcc/360` не читаются.
11. **Scene transaction/rollback деградирован** (из предыдущего ревью, не повторён свежим как отдельный пункт).
12. **Lifecycle gaps** (из предыдущего ревью, частично пересекается с #5).
13. **Blinker не тикает по таймеру вне Vehicle Center** (из предыдущего ревью).
14. **Journal DB renamed без legacy migration/copy** — `c207_journal.db` → `board_journal.db` без копирования, риск потери истории при upgrade. **Рекомендация: добавить one-time copy/migration или вернуть legacy имя.**
15. **Temporary cover-tap Music Back регрессия (в uncommitted change)** — раньше `closeZoneExplicit("media")`, теперь всегда `KEYCODE_BACK`; компенсация через `ZoneAwakePolicy.canAutoCloseEmpty(..., afterUserBack=true)` может не закрыть black-frame. **Рекомендация: HU-тест + комбинация явного close + fallback.**
16. **Priority/display-ownership restore path не портирован** — нет `syncOemAccSleeping/applySystemPriority/...` под оригинальными именами; lifecycle через `VdHostController.restoreCurrentScene()` + `ZoneAwakePolicy`; нужна HU-верификация.
17. **ACC-sleep autostart gating убран** (`AccSleepSessionGate` есть в `feature-media`, но `MainActivity` его не использует).
18. **`onCanLogEvent` callback теперь no-op** (diagnostic events не рефрешатся).
19. **`onAccPrepare` settings persistence omitted.**
20. **OEM brightness broadcast omitted** (`ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM`).
21. **`sendBackToActiveZone` working-tree change** — не улучшение относительно main; удаляет temporary-music guard.

---

## Minor

22. Потеряны тапы переключения единиц топлива.
23. Потерян gear snapshot-on-connect.
24. Мёртвые/дублирующиеся владельцы состояния (`CockpitStore`, `CommandRouter`, `ShellOverlayWindowHost`, Compose MVI, `MediaAutostartCoordinator`).
25. Мёртвый ключ `hideStatusBar`.
26. Night Drive / brightness упрощены.
27. Media autostart hooks мертвы.
28. Preferred-Wi-Fi клик изменил поведение.
29. VD-DPI тоггл врёт.
30. Удалены тесты без замены: `VehicleStatusChipsTest`, `InstrumentMotionTest`.
31. Settings vehicle page UI compacted (`overlay_settings_v3.xml`: ScrollView, кнопки 82px→70px, 72px→62px, margins reduced).
32. `sendBackToActiveZone` working-tree change: не улучшение относительно main (см. #15).

---

## Упрощения UI/дизайна (не баги сами по себе)

- Layout’ы не упрощены: все 20 файлов из main на месте; единственное изменение — settings «Автомобиль» page завёрнут в `ScrollView`, кнопки 82px→70px, 72px→62px, margins reduced (аргументируемо лучше).
- Dock context slot упрощён: main гонял CLOCK / MEDIA_PILL / STATUS_CAPSULE (verified vehicle alerts, scene-recovery) от `CockpitStore.currentContextSlot()`; HEAD `CockpitShellHost.ContextSlotMode` показывает только STATUS_CAPSULE при VD apply failures — vehicle-alert/recovery capsules не появляются.
- Boot veil + `Theme.C207Drive.Boot` и centered-clock alignment — добавки поверх main, не регрессии.
- Compose-слой кокпита (~390 LOC) в проде мёртв: не инстанцируется, `setContent` в `MainActivity` нет. Риск — путаница при поддержке, не визуальная регрессия.

---

## Непортированная / заглушённая проводка (сводно)

- `MainRuntimeFactory.createEventCenterBridge`: `onAccPrepare={}`, `onComandDisplayHint={}`, `onCameraClosed={}` захардкожены; `onCanLogEvent` передан `{}` из `MainActivity:165` (main обновлял diagnostics events при видимости).
- `DebugToolsController`: `candidatesSupplier={emptyList()}`, `sensorSnapshotSupplier={""}` по умолчанию никогда не переопределяются; `updateDebugButtons()=Unit`.
- `MediaAutostartCoordinator.onSceneApplied/onMusicVisibilityChanged`: определены, не вызываются.
- `ZoneWindowController.reconcileSceneGeometry/awaitSceneWindows/zonesToRefocus` (instance + companion): без прод-вызывающих.
- Journal export/backup/restore *сервисные* API выжили (`BoardJournalService.exportBackup/restoreBackup`, `JournalExporter` перенесён целиком) — сломан только picker/UI-вход.

---

## Constraint-регрессии: не найдены

- `versionCode`/`sharedUserId`: нет — `versionCode = 2`, `versionName = "5.29"`, `android:sharedUserId="android.uid.system"` без изменений.
- CAN writes / фейковые данные: нет новых CAN-send путей; `Fake*` классы только в тестах; artwork-motion demo — та же помеченная visual-QA ветка, что в main.
- Debug endpoint: нет — по-прежнему `127.0.0.1:8765`, `debugHttpEnabled=false` по умолчанию (потерян только ADB debug intent).
- DB name/migration: нет destructive — по-прежнему `board_journal.db`, Room `version = 5`, нет `fallbackToDestructiveMigration`, identity bootstrap только на проверенной v5-схеме. Settings DataStore migration также не-деструктивна.
- Wi-Fi ADB через импорт бэкапа: нет — `BackupCodec` форсит `wifiAdbAutoStart = false` при импорте, тип ключа всё равно проверяется.
- Записи в OEM/system-партиции: новых нет; только pre-existing property sets (`service.adb.tcp.port`, `ctl.start/stop adbd`) из `WifiAdbAdapter`, перенесённые из main.

**Единственная потенциальная регрессия данных:** DB name change (`c207_journal.db` → `board_journal.db`) без legacy-data migration/copy.

---

## Приоритет фиксов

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

*Свежий ревьюер повторил выводы предыдущего обзора: между ним и текущим состоянием был всего 1 коммит (`d53129e fix(shell): resolve independent audit findings...`), и главные потери функционала он не закрыл.*