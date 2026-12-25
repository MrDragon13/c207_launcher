# Найденные баги: текущий HEAD против `main`

**Дата аудита:** 2026-12-25
**Текущее состояние:** ветка `part5-exact-parity`, HEAD `d53129e`
**База сравнения:** `main@8b17617`
**Источник:** свежее независимое ревью текущего дерева (session `ses_d513fa5e0ffeHfUXzNaqsVDwoE`); ниже также включены minor-замечания предыдущего ревью на `9452be9`, не повторённые свежим.

**Вердикт:** визуальный/XML parity высокий, поведенческий — нет. Все 20 layout из `main` сохранены, но ряд несущих проводок при декомпозиции `MainActivity` потерян/упрощён. На эмуляторе со свежими настройками и дефолтными приложениями это почти незаметно; на реальном ГУ — критично.

---

## Critical

### 1. Мёртвый CAN-фид бортжурнала

- **Суть:** `BoardJournalService` стартовал, но не получает сырые CAN-данные: callbacks `McuLogObserver` в журнал не проброшены.
- **Доказательство (fresh review):** main: `McuLogObserver.onRawCanObservation` → `boardJournalService.setCanStreamOwned(owned)` + `onRawCanBatch(frames, wheelTimestamp)`, `onHighRateWheelSpeeds` → `boardJournalService.onHighRateWheelSpeeds(...)`. HEAD: только `onFrame` + telemetry `onRawCanBatch`; `onRawCanObservation` по умолчанию no-op, `onHighRateWheelSpeeds` не передаётся.
- **Impact:** `BoardJournalService.processSampleLocked` (trips, refuels, counters/engine hours, accel 0–100, wheel diagnostics, battery/thermal) не выполняется — до журнала доходят только нормализованные GPS/climate/contour callbacks через TelemetryController. Оверлей открывается с навсегда устаревшим snapshot.
- **Фикс:** восстановить оба callback’а `McuLogObserver` в месте создания (`MainRuntimeFactory.createMcuLogObserver` / call site в `MainActivity`), включая gating `ownsCan1Stream()`/ACC.

### 2. VD-зоны игнорируют per-scene и изменённые дефолтные приложения

- **Суть:** VD запускает приложения не из настроек сцены.
- **Доказательство:** main использовал `settings.profile(sceneId)` (`liveProfile`, включая `sceneContents`, порядок зон, custom %). HEAD: `VdHostController` создан без resolver’а (`MainActivity.kt:145`), дефолт `BuiltInProfiles.byId(id)` — захардкоженные `ru.yandex.yandexnavi`/`ru.yandex.music`, 70% custom. `CockpitShellBinder.buildProfile()` учитывает настройки только для stage layout, а `applyProfile` передаёт в VD только id профиля. Прод-код нигде не зовёт `withSceneContent()` (grep: только codec/tests), поэтому Studio/catalog assignments пишут глобалы (`defaultNavPackage`/`preferredMediaPackage`, Binder:188-189).
- **Impact:** любое не-дефолтное навигационное/медиа-приложение, per-scene назначение, swap/order зон или non-70 custom split рендерится правильно в native stage, но запускает не то приложение (или не тот %) в VD.
- **Фикс:** внедрить resolver `{ id -> settings.profile(id, customPrimaryPercent = ...) }` и персистить `withSceneContent` из Studio/zone-choose/swap. Требуется верификация на реальном ГУ.

### 3. Потеряны оба файловых пикера; journal restore miswired в settings restore

- **Доказательство:** main: `updateFilePicker` → `verifyAndInstallSelectedApk()` (copy ≤256 MB → `verifyCandidateApk` → FileProvider `ACTION_VIEW` installer); `journalBackupPicker` → confirm dialog → `boardJournalService.restoreBackup(uri)`. HEAD: нет `registerForActivityResult`/`OpenDocument` в прод-коде. `CockpitShellBinder.runCheckLocalApk()` (566-579) только находит/верифицирует APK из Downloads и показывает toast — установщик не запускает. Restore журнала (`BoardJournalHost`, Binder:302) привязан к `runRestoreBackup()`, т.е. импорт настроек из `Downloads/c207_settings_backup.json` — кнопка «Восстановить журнал» (`BoardJournalOverlay.kt:706`) восстанавливает настройки и тостит «Настройки восстановлены».
- **Фикс:** заново зарегистрировать оба пикера в `MainActivity` (activity-scoped), восстановить confirm dialog и install intent, journal restore должен получать выбранный Uri и идти в `BoardJournalService.restoreBackup(Uri)`.

### 4. Заморожен debug HTTP/recorder snapshot; ADB debug intent потерян

- **Доказательство:** main: `renderVehicleState` → `publishDebugSnapshot(state)` на каждый telemetry update, candidates через `CandidateSignals.build(rawFrameCache, now)`, `/state` envelope включает `debug:{httpEnabled,httpRunning,recording,recordFile}`; `handleDebugIntent` (`com.c207.drive.action.DEBUG --ez http/rec`) переключал оба. HEAD: `publishSnapshot` зовётся только из toggle/start путей самого `DebugToolsController` — никогда из telemetry callback (`MainActivity.kt:146-154`); `candidatesSupplier` и `sensorSnapshotSupplier` не передаются фабрикой (`MainRuntimeFactory.createDebugTools`, 49-77), дефолт `emptyList()`/`""`. `buildDebugSnapshotJson` (244-252) также потерял `debug` envelope.
- **Impact:** `/state` и NDJSON recorder отдают snapshot с момента toggle навсегда (signature-dedupe сводит запись к ~0 строк); candidates всегда пусты; документированный в main ADB-toggle больше не существует.
- **Фикс:** звать `publishSnapshot` из telemetry callback, передать реальный `CandidateSignals` supplier (нужен владелец `LiveFrameCache` из main), восстановить `handleDebugIntent` в `onCreate`/`onNewIntent`, восстановить envelope (или явно версионировать breaking change).

### 5. Потерян display-priority / ACC / 360 / phone-call lifecycle

- **Доказательство:** main (`applySystemPriority`, `refreshCockpitDisplayState/ComandDisplayOwnership`, DisplayListener, `scheduleForegroundRestore`, `snapBackRunnable`): suspension смены окон при ACC sleep, display off, OEM camera, system call, COMAND takeover; остановка MCU observer + CAN gather + SysVar monitoring + preferred-WiFi; `boardJournalService.onAccSleeping`; hide night overlay; restore сцены по возврату gated by `autoRestoreAfterAcc/360`. HEAD: `CockpitStore`/`CommandRouter` есть в `feature-cockpit`, но прод-код их не использует (grep). `MainActivity.handleAccSleepChanged` (247-251) только ставит telemetry ACC + media pause/autostart. Callbacks `EventCenterBridge` `onAccPrepare`, `onComandDisplayHint`, `onCameraClosed` захардкожены в `{}` (`MainRuntimeFactory:125-131`); `onSystemCallChanged` — `{}` (`MainActivity:165`); `onCameraStarted` даже не является параметром фабрики. Нет `DisplayListener`, нет `onTrimMemory` (main отпускал неактивные зоны на `TRIM_MEMORY_RUNNING_LOW`), нет `onPause`/`onPostResume` layout refresh.
- **Impact на ГУ:** сцена борется с COMAND/360/phone UI, нет foreground restore после окончания приоритета, журнал не флашит поездки на ACC-off (`onAccSleeping` без прод-вызывающих).
- **Фикс:** вернуть priority owner (существующий `CockpitStore` или малый эквивалент) и подключить все шесть bridge callbacks + display listener + trim-memory.

---

## Important

### 6. Деградированы OEM knob + hardware media

- **Доказательство:** main: rotary на главном экране = media next/prev; в панелях = focus traversal с wrap-around, ENTER кликает сфокусированную вью, tilt двигает слайдеры; `handleHardwareMedia` дедупит cross-source (Android vs EventCenter CAN) нажатия в пределах 100 ms, игнорирует repeats и трактует `MEDIA_PAUSE` в ACC sleep как suspend-pause (не manual pause). HEAD (`CockpitInputRouter.kt:156-180`): rotary всегда `focusSearch(LEFT/RIGHT)` (Binder:390-393), ENTER всегда play/pause, `MEDIA_PLAY`/`MEDIA_PAUSE` не обрабатываются, нет dedupe/repeat guards; EventCenter media callbacks зовут `mediaSessionController.next/prev/toggle` напрямую (`MainActivity:166`).
- **Фикс:** портировать семантику `handleHardwareMedia`/`rotateFocus` в router/Binder.

### 7. Потеряны OEM catalog specials

- **Доказательство:** main `openCatalogApp`: `com.ivicar.avm` → `OpenOemCamera`, `com.szchoiceway.customerui` → `OpenOemComand`. HEAD Binder catalog callbacks запускают всё через VD/fullscreen launch intents (184-197); `OemActionGate.openCamera360()` существует, но вызывающих нет.
- **Фикс:** special-case обоих пакетов в `AppCatalogController.Callbacks`.

### 8. Settings import не транзакционный

- **Доказательство:** main `applyImportedSettings`: сначала `saveConfirmed`, rollback к предыдущим настройкам + `recreate()` при BLOCKED/FAILED смене сцены; на старте также резолвился persisted `pendingHostImport` rollback. HEAD: `runRestoreBackup` (Binder:553-564) — fire-and-forget `updateSettings { loaded }` с success toast; `SettingsRepository.pendingHostImport/finishHostImport/saveConfirmed` без прод-вызывающих.
- **Impact:** битая импортированная сцена (нет приложения, невалидная зона) теперь «залипает».
- **Фикс:** портировать confirm-then-rollback flow.

### 9. SysVar diagnostics toggle меняет семантику

- **Доказательство:** main переключал `iEventServiceBridge.setMonitoringEnabled(!monitoringEnabled)` и автоотключался на закрытии панели/ACC sleep. HEAD Binder:343-347 переключает целиком bridge `start()/stop()` — заодно рвёт CAN/connection state, принадлежащий `hardwareLifecycle`.
- **Фикс:** звать `setMonitoringEnabled`.

### 10. Мёртвые `startupMode` и auto-restore settings

- **Доказательство:** `DRIVING_7030` рендерится только как label (`QuickControlsAndSettingsController:608-610`); начальная сцена всегда берёт `loaded.activeProfileId` (`MainActivity:213`), игнорируя правило main «70/30 на старте». Тогглы `autoRestoreAfterAcc/360` персистятся, но никем не читаются (см. #5).
- **Фикс:** уважать `startupMode=DRIVING_7030` для начальной сцены; подключить или удалить `autoRestoreAfterAcc/360`.

### 11. Scene transaction/rollback деградирован (из предыдущего ревью, не повторён свежим как отдельный пункт)

- **Доказательство (пред. ревью, `9452be9`):** main `applySceneV3/submitSceneV3` нёс generation-tagged commit/rollback с per-zone `activities`/`rollbackActivities` maps и `pendingImportRollback` в store listener. HEAD `VdHostController.applyProfile` передаёт пустые maps, `reconcileSceneGeometry/zonesToRefocus` без прод-вызывающих. Требует перепроверки на `d53129e`.

### 12. Lifecycle gaps (из предыдущего ревью, частично пересекается с #5)

- **Доказательство (пред. ревью):** удалены `onPause` (stop blinker), `onPostResume` (initial layout), `onTrimMemory` (release inactive VD zones); `stop()` hardware-lifecycle фабрики не зовёт `telemetryController.stop()/iEventServiceBridge.stop()`, а `release()` гейтится на `running`, который `stop()` уже сбросил — после `onStop→onDestroy` эти остановки не происходят; `clockTick.run()` зовётся вручную на каждый telemetry frame при `clockShowsSpeed` и сам себя репостит — накапливаются дублирующиеся handler-цепочки. Требует перепроверки на `d53129e`.

### 13. Blinker не тикает по таймеру вне Vehicle Center (из предыдущего ревью)

- **Доказательство (пред. ревью):** main `renderBlinker`+`blinkerTickRunnable` репостился на `nextToggleInMs`, гейтился на `telemetryController.isTurnSignalSourceFresh`. HEAD `VehicleCenterController.blinkerAnimator` переоценивается только при смене vehicle state, `WorkspaceStageController.renderVehicle` передаёт статус без анимации — фаза мигания замирает между CAN-апдейтами. Визуальная строгость — на ГУ.

---

## Minor

### 14. Потеряны тапы переключения единиц топлива

- **Доказательство:** main: тап по mini-widget / zone-3 power переворачивал `%`↔литры. HEAD персистит `showFuelLiters` (codec/backup/tests), но единственный flipper — неиспользуемый Compose `CockpitViewModel.toggleFuelUnit`; XML click handler’а нет.

### 15. Потерян gear snapshot-on-connect

- **Доказательство:** main `receiveVehicleReading` троттлил `iEventServiceBridge.readGearType()`, когда controls приходили без gear; HEAD кормит telemetry напрямую. Вероятно ок там, где broadcast’ы несут gear; проверить на ГУ.

### 16. Мёртвые/дублирующиеся владельцы состояния

- `CockpitStore`, `CommandRouter`, `ShellOverlayWindowHost` (feature-cockpit), Compose `CockpitViewModel/Reducer` + `CockpitModule`, `MediaAutostartCoordinator.onSceneApplied/onMusicVisibilityChanged` (без вызывающих) не используются работающей XML-оболочкой, а Binder держит свой `maximizedZoneId/activeZoneId` — три конкурирующие модели состояния.
- `DebugToolsController.updateDebugButtons()` — намеренный no-op (строка 286): подписи кнопок обновляются только через re-render diagnostics.

### 17. Мёртвый ключ `hideStatusBar`

- HEAD всегда прячет status+navigation bars (`MainActivity:235`), а main форсил status bar видимым (workaround flicker ZXW child-task, main:4090-4094); ключ импортируется/персистится, но не читается. Нужна проверка на ГУ.

### 18. Night Drive / brightness упрощены (из предыдущего ревью)

- **Доказательство (пред. ревью):** main сохранял точные SysVar day/night/system значения, диммил до ~¼ (5–30), восстанавливал на finish/`onStop`/`onDestroy`, слайдер был disabled-until-known с лейблом Авто день/ночь, debounce 120 ms, rollback при ошибке. HEAD `enterNightDrive` диммит в фиксированные 10% и восстанавливает значение слайдера; нет restore на stop/destroy; `applyBrightness` стреляет на каждый тик слайдера, неизвестный light-sensor дефолтится в day key, лейбл — простой `"$pct%"`. Требует перепроверки на `d53129e`.

### 19. Media autostart hooks мертвы (из предыдущего ревью)

- `MediaAutostartCoordinator.onSceneApplied/onMusicVisibilityChanged` без прод-вызывающих (потерян visibility hysteresis из main); coordinator читает свежесозданный `ShellStateV3(accSleeping=...)`, из-за чего scene/panel guards вакуумы; `thirdPartyMediaBroadcast` персистится, но `notifyThirdPartyMediaActive` в проде не зовётся; EventCenter `onMediaPlay/onMediaPause` callbacks потеряны фабрикой.

### 20. Preferred-Wi-Fi клик изменил поведение (из предыдущего ревью)

- Main ветвил по статусу (connected → Wi-Fi settings, иначе connect); HEAD всегда `connect()` по клику, long-click открывает generic settings.

### 21. VD-DPI тоггл врёт (из предыдущего ревью)

- HEAD циклит 240→280→300→320, но `DriveSettingsCodec` всё, что ≠240, приводит к 300 при сохранении — лейбл и эффективное значение расходятся (main переключал 240|300).

### 22. Удалены тесты без замены (из предыдущего ревью)

- `ui/VehicleStatusChipsTest.kt`, `ui/InstrumentMotionTest.kt` удалены без замены, код при этом остался.

---

## Упрощения UI/дизайна (не баги сами по себе)

- Layout’ы не упрощены: все 20 файлов из main на месте; единственное изменение — settings «Автомобиль» page завёрнут в `ScrollView`, кнопки 82px→70px (аргументируемо лучше).
- Dock context slot упрощён: main гонял CLOCK / MEDIA_PILL / STATUS_CAPSULE (verified vehicle alerts, scene-recovery) от `CockpitStore.currentContextSlot()`; HEAD `CockpitShellHost.ContextSlotMode` показывает только STATUS_CAPSULE при VD apply failures (Binder:730) — vehicle-alert/recovery capsules не появляются.
- Boot veil + `Theme.C207Drive.Boot` и centered-clock alignment — добавки поверх main, не регрессии (верифицированы на эмуляторе).
- Compose-слой кокпита (~390 LOC) в проде мёртв: не инстанцируется, `setContent` в `MainActivity` нет. Риск — путаница при поддержке, не визуальная регрессия.

## Непортированная / заглушённая проводка (сводно)

- `MainRuntimeFactory.createEventCenterBridge`: `onAccPrepare={}`, `onComandDisplayHint={}`, `onCameraClosed={}` захардкожены; `onCanLogEvent` передан `{}` из `MainActivity:165` (main обновлял diagnostics events при видимости).
- `DebugToolsController`: `candidatesSupplier={emptyList()}`, `sensorSnapshotSupplier={""}` по умолчанию никогда не переопределяются; `updateDebugButtons()=Unit`.
- `MediaAutostartCoordinator.onSceneApplied/onMusicVisibilityChanged`: определены, не вызываются (autostart теперь только на start/resume/ACC-wake — близко к main, но scene-change retrigger потерян).
- `ZoneWindowController.reconcileSceneGeometry/awaitSceneWindows/zonesToRefocus` (instance + companion): без прод-вызывающих — geometry reconcile при смене insets/display отсутствует; ротации/смены дисплея — проверка на ГУ.
- Journal export/backup/restore *сервисные* API выжили (`BoardJournalService.exportBackup/restoreBackup`, `JournalExporter` перенесён целиком) — сломан только picker/UI-вход (см. #3).

## Constraint-регрессии: не найдены

- `versionCode`/`sharedUserId`: нет — `versionCode = 2`, `versionName = "5.29"`, `android:sharedUserId="android.uid.system"` без изменений.
- CAN writes / фейковые данные: нет новых CAN-send путей; `Fake*` классы только в тестах; artwork-motion demo — та же помеченная visual-QA ветка, что в main.
- Debug endpoint: нет — по-прежнему `127.0.0.1:8765`, `debugHttpEnabled=false` по умолчанию (потерян только ADB debug intent, см. #4).
- DB name/migration: нет destructive — по-прежнему `board_journal.db`, Room `version = 5`, нет `fallbackToDestructiveMigration`, identity bootstrap только на проверенной v5-схеме. Settings DataStore migration также не-деструктивна (legacy prefs остаются, `cleanUp()` no-op).
- Wi-Fi ADB через импорт бэкапа: нет — `BackupCodec` форсит `wifiAdbAutoStart = false` при импорте (строка 222), при этом тип ключа всё равно проверяется.
- Записи в OEM/system-партиции: новых нет; только pre-existing property sets (`service.adb.tcp.port`, `ctl.start/stop adbd`) из `WifiAdbAdapter`, перенесённые из main.

## Приоритет фиксов

1. Восстановить CAN-фид журнала: `onRawCanObservation` (`setCanStreamOwned` + `BoardJournalService.onRawCanBatch`) и `onHighRateWheelSpeeds`.
2. Сделать VD resolve профилей из настроек (`settings.profile(id)`) и персистить per-scene content (`withSceneContent`) из Studio/zone actions/swap.
3. Вернуть оба `OpenDocument` пикера: APK verify+install intent и journal restore (picker + confirm dialog → `restoreBackup(Uri)`); отвязать кнопку журнала от settings restore.
4. Публиковать живые debug snapshots из telemetry callback; передать реальные candidates (и sensor) suppliers; восстановить `com.c207.drive.action.DEBUG` intent handling; вернуть `/state` `debug` envelope.
5. Вернуть display-priority lifecycle: подключить `onCameraStarted/Closed`, `onSystemCallChanged`, `onComandDisplayHint`, `onAccPrepare`, journal `onAccSleeping`, DisplayListener/foreground-restore, `onTrimMemory`.
6. Портировать hardware-media dedupe + ACC-pause семантику и knob focus/ENTER-click поведение в `CockpitInputRouter`/Binder; добавить `MEDIA_PLAY`/`PAUSE`.
7. Special-case `com.ivicar.avm` / `com.szchoiceway.customerui` в catalog launches через `OemActionGate`.
8. Сделать settings import транзакционным (`saveConfirmed` + rollback при неудачном применении сцены; резолв pending host-import rollback на старте).
9. Починить SysVar-тоггл на `setMonitoringEnabled`; уважать `startupMode=DRIVING_7030` для начальной сцены; подключить или удалить `autoRestoreAfterAcc/360`.
10. Удалить или принять мёртвые стеки (`CockpitStore`/`CommandRouter`/`ShellOverlayWindowHost`, Compose MVI), чтобы закончить тройное владение состоянием; вернуть тапы переключения единиц топлива и решить `hideStatusBar` (показывать status bar как в main) после ГУ-чека.
