# Архитектура C207 Drive

**Версия:** v5.24 (foundation, 2026-12-22)
**Пакет:** `com.c207.drive` · `minSdk/targetSdk/compileSdk = 34` · `versionCode = 2` · `versionName = "5.24"`
**Спецификация фазы:** `docs/superpowers/specs/2026-12-22-foundation-burndown-design.md`
**Итоги фазы:** `docs/FOUNDATION_PHASE_RESULTS.md`

Приложение — single-activity лаунчер/кокпит для штатного ГУ MEKEDE GT7HPro (ZXW/FIBO, Android 14, 2400×896).
`MainActivity` остаётся клеем (view binding, handlers, side effects); вся проверяемая решениями логика
вынесена в небольшие классы без зависимостей от `android.*` и покрыта JVM-тестами. Системные разделы
(`/system`, SystemUI, boot, super, vbmeta) приложением не изменяются.

---

## 1. Слои

| Слой | Пакеты / классы | Ответственность |
|---|---|---|
| Приём CAN и OEM-событий | `vehicle/`: `McuLogObserver`, `CanFrameCoalescer`, `FactoryMcuFrame`, `RawCanC207Decoder`, `VinAccumulator`, `SourceFreshness`, `EventCenterBridge`, `BroadcastSanitizer`, `CallPriorityTracker`, `OemActionGate`, `FactoryDashboard`, `IEventServiceBridge`, `SysVarProbe` | Пассивное чтение лога OEM MCU (`logcat SerialPortData:D`), декодирование CAN1, коалесинг/подтверждение доставки, нормализация широковещательных событий EventCenter, VIN только в маске |
| Состояние автомобиля | `vehicle/`: `VehicleStateRepository`, `VehicleStatus`, `VehicleTripCache`, `TripFuelTracker`, `ClimateState`; `core/model/`: `VehicleSignal`, `VehicleState`, `BuiltInProfiles`, `WorkspaceModels` | Единое состояние сигналов (`VehicleSignal` с `quality/source/observedAt`), удержание последних CAN-значений, `VehicleStatus.from(state, now)` — снимок для UI; кэш поездки и оценка запаса хода |
| Телеметрия | `telemetry/TelemetryController` | Оркестрация: ACC-сон/пробуждение, источник скорости, GPS, погода, свежесть топлива, синхронизация с бортжурналом, `emitState()` → `onVehicleStateChanged` |
| Бортжурнал | `journal/`: `BoardJournalService`, `BoardJournalDb`, `EnginePhaseResolver`, `BootStartDetector`, `TripAggregator`, `SmartJourneyTracker`, `JournalConsumptionBaseline`, `TripFuelTracker`-метрики, `RefuelDetector`, `ConsumptionRegressionEngine`, `RouteClusterer`, `AccelerationTimerEngine`, `AssystOilEstimator`, `BatteryAndThermalTracker`, `WheelDiagnosticsEngine`, `JournalCostAccounting`, `JournalExporter`, `OwnerHistorySeed`, `JournalModels`, `BoardJournalOverlay`, `BoardJournalChartView` | Поездки, умный маршрут, фазы двигателя и ECO Start/Stop, отложенный старт, расход/запас хода, стоимость, сервисная история; SQLite `c207_journal.db` (версия 5) |
| Презентеры и UI | `ui/`: `BlinkerAnimator`, `VehicleStatusChips`, `RangeFormatter`, `SportCockpitView`, `MiniCockpitWidgetView`, `CarTelemetryOverlayView`, `InstrumentMotion`, `InstrumentTexture`; `ui/climate/ClimateComposer`; `ui/art/`: `VehicleArtwork` (`VehicleAppearance`, `VehicleArtworkRenderer`), `CarRenderView`, `AlbumBackdrop`; `ui/panels/`, `ui/theme/` | Чистые функции представления (мигание, климат, плашки, запас хода, слои арта) и кастомные View/темы |
| Оболочка v3 | `shell/v3/`: `ShellStateV3`, `ShellReducer`, `CockpitStore`, `Commands`, `CommandRouter`, `CockpitEffectHandler`, `ShellOverlayWindowHost`, `AdaptiveSurfacePolicy`, `MotionChoreographer`, `NativeLayoutMotion`, `ArtworkTransition`, `SceneLayoutDrawable`; `shell/CockpitCoordinator` | Единая точка входа пользовательских интентов, детерминированная state machine сцен/панелей, хосты overlay-окон (Top Command Bar, панели), политика контекстного слота |
| Оконные хосты | `windowing/`: `AppTaskController`, `FreeformTaskController`, `TaskGeometryResolver`, `VirtualDisplayZoneHost`, `ZoneFrameOverlay`, `ZoneTransitionVeilOverlay` | Размещение чужих приложений в зонах: freeform-задачи (fallback) и VirtualDisplay-хосты, геометрия задач, рамки/переходы |
| Настройки и система | `settings/`: `DriveSettings`, `DriveSettingsCodec`, `DriveSettingsStore`; `system/`: `SettingsBackup`, `DiagnosticsExporter`, `NetworkTimeProbe`, `PreferredWifiController`, `WifiAdbController`, `SensorProbe` | Модель настроек, JSON-кодек с клампами, SharedPreferences-хранилище, строгий импорт/экспорт бэкапа, диагностика, Wi-Fi/ADB/время/сенсоры |
| Медиа | `media/`: `MediaSessionController`, `MediaSessionMapper`, `MediaWakePlanner`, `MusicNotificationListener` | MediaSession-управление, маппинг пакетов, один подтверждённый путь фонового запуска музыки |
| Каталог и лаборатория | `catalog/`: `AppDrawerCatalog`, `CatalogPresentation`; `vdlab/VirtualDisplayLabActivity` | Каталог приложений (поиск/сортировка/категории), лаборатория VirtualDisplay |

Корневой пакет `com.c207.drive` содержит только `MainActivity.kt` (и два телеметрических теста
`TelemetryControllerFreshnessTest`, `TelemetryControllerObservedTest`, которые импортируют типы из подпакетов).

---

## 2. Поток данных CAN → HUD

```
logcat SerialPortData:D
  └─ McuLogObserver (поток чтения → main Handler)
       ├─ FactoryMcuFrame / RawCanC207Decoder.decode(id, payload)
       └─ CanFrameCoalescer.enqueue(id, reading, timestampMs)
            ├─ observe(все pending-кадры, wheelTimestamp) ──► onRawCanObservation
            └─ deliver(изменившиеся кадры) : Boolean ◄────── onRawCanBatch (ack)
                 │
MainActivity
  ├─ onRawCanBatch ──► TelemetryController.onRawCanBatch ──► VehicleStateRepository
  │                                              └─────────► BoardJournalService.onRawCanBatch
  ├─ onRawCanObservation ──► BoardJournalService.setCanStreamOwned(owned)
  │                     ──► TelemetryController.onRawCanObserved(frames, now) : Boolean
  │                     ──► renderBlinker(now) только при true (переход stale→fresh)
  └─ TelemetryController.onVehicleStateChanged(VehicleState)
        └─ MainActivity.renderVehicleState(state)
             ├─ VehicleStatus.from(state, elapsedRealtime)
             ├─ VehicleStatusChips.build(status)            → плашки HUD
             ├─ ClimateComposer.compose(can, factory)       → климат (zone3 и центр)
             ├─ RangeFormatter.label/basisNote              → запас хода «~N км»
             ├─ BlinkerAnimator.update(...)                 → визуальные поворотники
             ├─ VehicleAppearance.from / VehicleArtworkRenderer.update → слои арта
             └─ CarTelemetryOverlayView.update(status), диагностика
```

### 2.1 `CanFrameCoalescer` (P1 №5)

`vehicle/CanFrameCoalescer.kt` — чистый single-thread класс (вызывается на main):

- `enqueue(id, reading, timestampMs)`: копит кадры в `pending` (`LinkedHashMap`), планирует один flush
  через `windowMs = 100L` (инъектируемый `schedule`).
- `flush`: игнорирует устаревшее поколение; вызывает `observe` **со всеми** pending-кадрами (включая
  повторяющиеся идентичные значения) и `wheelTimestamp` для `0x203`; затем `deliver` получает только
  изменившиеся относительно `delivered` кадры. `delivered` обновляется **только при `deliver == true`**;
  при отказе (нет ownership / ACC-сон) следующий кадр, даже с тем же значением, снова попадёт в доставку.
- Urgent-кадры: `VinFragment` всегда; `DriverControls` (`0x045`), если `leftBlinker`/`rightBlinker`
  отличаются от последнего доставленного. Urgent вызывает `deliver` немедленно, остаётся в `pending`
  до планового flush (для observation-потока); при отказе повторяется на flush/следующем кадре.
- `reset()`: инкремент поколения, очистка карт; запланированный flush старого поколения — no-op.

`McuLogObserver` держит coalescer в `Session`, `enqueue` вызывается на main; высокочастотные
скорости колёс `0x203` приходят через `onHighRateWheelSpeeds`.

### 2.2 Свежесть источника (observation-поток)

Постоянные CAN-кадры (`0x045`, `0x10c`) декодируются в одинаковые `Reading` секундами и не проходят
`deliver`-дедуп. Поэтому свежесть источника считается по **observation-потоку** (`observe` на каждом
flush), а не по `deliver`:

- `TelemetryController.onRawCanObserved(frames, nowMs): Boolean` — при наличии `Reading.DriverControls`
  отмечает `VehicleStateRepository.noteDriverControlsObserved(nowMs)`; возвращает `true` только на
  переходе stale→fresh (чтобы `MainActivity` вызвал `renderBlinker(now)` без перерисовки HUD на ~9 Гц).
  При `Reading.Fuel` с литрами обновляет свежесть топлива и синхронизирует метрики, не меняя контракт
  возвращаемого значения.
- `MainActivity` в `onRawCanObservation` вызывает `boardJournalService.setCanStreamOwned(owned)`,
  `telemetryController.onRawCanObserved(frames, now)` и при `true` — `renderBlinker(now)`.

---

## 3. Правила качества сигналов

### 3.1 Аксиома удержания CAN-значений

Для всего, что приходит из CAN: **после начала поступления данных отсутствие обновления означает, что
значение не изменилось**. TTL на удерживаемые CAN-состояния не добавляются. `VehicleStateRepository`
хранит последние известные CAN-значения до конца ACC-сессии; `resetVehicleReadings()` вызывается при
новом ACC-сеансе. Единственное исключение по TTL — GPS-скорость (не CAN-сигнал): `SPEED_TTL_MS = 2500L`.

Свежесть источника — это отдельные часы «жив ли поток», а не TTL значения:

| Часы | Константа | Где | Смысл |
|---|---|---|---|
| Свежесть поворотников | `VehicleStateRepository.TURN_SIGNAL_SOURCE_FRESH_MS = 3000L` | `SourceFreshness` в `VehicleStateRepository` | `0x045` наблюдается ~9 Гц; 3 с — консервативный запас. Отмечается из observation-потока (`noteDriverControlsObserved`), сбрасывается в `resetVehicleReadings()`. Управляет только **анимацией** мигания |
| Свежесть топлива | `TelemetryController.FUEL_FRESH_MS = 30_000L` | `SourceFreshness` в `TelemetryController` | `0x10c` с литрами продлевает свежесть; `fuelExpiryRunnable` пересинхронизирует метрики (каждую 1 с, пока свежо, и на `FUEL_FRESH_MS + 250L`). Если топливо протухло (`syncTripFuelStats` передаёт `null`) или контроллер в ACC-сне — оценка запаса хода исчезает, а не показывается устаревшей. `setAccSleeping(true)`/`stop()` снимают callback и сбрасывают свежесть |
| Сборка VIN | `VinAccumulator.STALE_FRAGMENT_MS = 500L` | `VinAccumulator` | Неполная группа фрагментов `0x0204` старше 500 мс с момента последнего принятого фрагмента отбрасывается перед новым фрагментом; порядок 2→0→1 внутри 500 мс собирается. Это не TTL CAN-состояния |

`SourceFreshness(ttlMs)` — чистый класс: `mark(nowMs)`, `isFresh(nowMs)` (включительно `0..ttlMs`,
до первого `mark` — `false`), `reset()`.

### 3.2 Мигание поворотников (`BlinkerAnimator`)

`ui/BlinkerAnimator.kt` — чистый класс, время передаётся параметром:

- вход: `left, right, sourceFresh, eligible, nowMs, halfPeriodMs`;
- выход: `BlinkFrame(visualLeft, visualRight, nextToggleInMs)`;
- мигает только при `sourceFresh && eligible && (left || right)`; первый полупериод — «вкл»
  (немедленный первый кадр), переключение по времени каждые `halfPeriodMs` (кламп `>= 1`), а не по тикам;
- смена набора сторон перезапускает фазу с «вкл»; оба поворотника мигают синхронно;
- `eligible = cockpitResumed && !windowChangesSuspended && !accSleeping`;
- `stop()` / невыполнение условий → оба `false`, `nextToggleInMs = null`.

`MainActivity` планирует следующий тик через `snapBackHandler` на `nextToggleInMs`; `onPause`/`onStop`
и уход в `windowChangesSuspended`/ACC-сон останавливают и гасят картинку.

### 3.3 Запас хода и происхождение оценки (P1 №9)

- `TripFuelTracker`: база расчёта — живой средний расход текущей поездки (`LIVE_TRIP_AVG`: ≥10 км,
  ≥1 л, 3..35 л/100 км) → выученный baseline (`LEARNED_HISTORY`, 3..35) → `DEFAULT_L100 = 12.5f`
  (`DEFAULT_ESTIMATE`). Без известного уровня топлива запас — `null`. `Snapshot` несёт `rangeBasisL100`
  и `rangeSource`.
- `JournalConsumptionBaseline.estimate(trips, nowMs)`: только завершённые поездки, `distanceKm >= 10`,
  `avgL100 in 3..35`; вес 2.0 для поездок, начатых ≤30 дней назад, 1.0 для 31..90 дней, старше 90 —
  отбрасываются; средневзвешенное по `distanceKm * weight`; требуется ≥200 взвешенных км, иначе `null`.
  `BoardJournalService.refreshSnapshotLocked` кладёт результат в `JournalSummarySnapshot.learnedL100`.
- `VehicleState.rangeBasisL100` (source `c207_trip_calc`, `PROVISIONAL`); `VehicleStatus.from` выставляет
  `rangeKmIsEstimate = true`, когда source запаса — `c207_trip_calc` или `trip_cache_estimate`, и
  `rangeBasisL100`.
- `VehicleTripCache` кодирует `rangeEst` и `rangeBasis`; при восстановлении оценённый запас получает
  source `trip_cache_estimate` и не превращается в «точное» OEM-число. `onTripFuelMetrics(null)` чистит
  и `c207_trip_calc`, и `trip_cache_estimate`.
- `RangeFormatter.label(km, estimated)` → `"~528 км"` / `"528 км"`; `basisNote(basisL100)` →
  `"оценка 12.5 л/100"`. Используется в строке питания zone3, мини-виджете и gauge; в диагностике
  выводятся `est` и `basis`.

---

## 4. Бортжурнал

### 4.1 Фазы двигателя, ECO Start/Stop, отложенный старт (P1 №8, №12)

- `EnginePhaseResolver.resolve(ignition, rpm, speedKmh)` → `EnginePhase { OFF, ACC, CRANK, RUNNING,
  IDLE_STOP, STOPPED, UNKNOWN }`: `OFF/ACC/CRANK` — по зажиганию; `rpm > 150` → `RUNNING`;
  `rpm <= 150` при `ignition == "ON"` и `speed < 1` (или `speed == null`) → `IDLE_STOP`, иначе
  `STOPPED`; `rpm == null` → `UNKNOWN`.
- `TripAggregator.onSample(..., ignition = ignition)`: `IDLE_STOP` и `UNKNOWN` замораживают активную
  поездку (без накопления и без завершения, `lastTickMs = 0`); `RUNNING` продолжает ту же поездку;
  `OFF/ACC/CRANK/STOPPED` завершают её. Новая поездка стартует только в `RUNNING`.
- `SmartJourneyTracker.onSample(..., idleStop = ...)`: при `IDLE_STOP` маршрут остаётся живым, но
  `drivingSec`, дистанция, топливо, `stopCount`, `stopSec`, `segmentCount` не меняются.
- `BootStartDetector` (`confirmMs = 3000L`): если до первого `RUNNING` наблюдались `OFF/ACC/CRANK` →
  `NORMAL_START`; если `RUNNING` непрерывно ≥3 с без предстартовых фаз → `STARTED_AFTER_BOOT`
  (решение однократное за процесс, `reset()` при ACC-сне). `BoardJournalService` вызывает
  `tripAggregator.markBootDelayedStart()`; `TripRecord.startedAfterBootDelay` сохраняется в БД.
- `BoardJournalService`: `engineHours` и часы света/противотуманок начисляются только в `RUNNING`.

### 4.2 Тормоз

- Механическая педаль `brakePedalCan1` сводится `applyMultiSource` из `0x0001.b1&0x02`,
  `0x0388.b0&0x10`, `0x041f.b5&0x80`.
- `brakeActive` — стоп-сигналы (`0x007.b2&0x02`); `holdActive` — HOLD отдельно.
- `Fuel.brakePressed` (`0x010c.b0&1`) в педаль не подмешивается: в D/R бит всегда 1; используется
  только как диагностика. Закреплено тестами `VehicleStateRepositoryTest`.

### 4.3 SQLite: версия 5 и совместимость бэкапов

- `BoardJournalDb.DB_VERSION = 5`; в `trips` добавлена колонка
  `started_after_boot_delay INTEGER NOT NULL DEFAULT 0`.
- `onUpgrade`: при `oldVersion < 5` — `ALTER TABLE trips ADD COLUMN started_after_boot_delay INTEGER NOT NULL DEFAULT 0`.
- `restoreBackup`: для бэкапов версии `< 5` строки таблицы `trips` без колонки `started_after_boot_delay`
  получают значение `0` до проверки совпадения набора колонок; экспорт — версия 5.
- `OwnerHistorySeed`: сид/ремонт истории обслуживания матчит элементы по точному имени
  (`SeedServiceUpdate.serviceItemName`, `OIL_SERVICE_ITEM_NAME = "Моторное масло и фильтр"`), а не по
  подстроке; посторонние элементы с похожим названием не затрагиваются.
- Миграция v4→v5, восстановление v4-бэкапа, сид/ремонт и круговой рейс бэкапа покрыты
  Robolectric-тестами в `BoardJournalDbRobolectricTest`.

---

## 5. Климат, плашки, арт

- **Климат (P1 №14).** `RawCanC207Decoder.ClimateAirflow` содержит `driverDirCode` (старший ниббл
  `0x00bb.b0`) и `passengerDirCode` (младший ниббл); `frontDefrost` сводится из `0x00bb.maxDefrost` и
  `0x020b.maxDefrost`. `ui/climate/ClimateComposer.compose(ClimateCanInput, ClimateState?)` —
  чистый композитор: `ZoneMode { NONE, ZONE, SYNC, DUAL, UNKNOWN }` (CAN `zoneSplit == true` → `ZONE`
  и никогда вместе с `SYNC/DUAL`; `false` → `DUAL` при заводском `dualOn`, иначе `SYNC` при `sync`,
  иначе `NONE`; `null` → заводской фолбэк), `autoOn` = CAN `autoOn || factory.autoOn || factory.fanAuto
  || factory.rightFanAuto`, `maxDefrost` = CAN `maxDefrost || factory.frontDefrost`, раздельные
  направления/сетпоинты сторон, `FAN_LEVEL_MAX = 12` (в разметке оба `ProgressBar` имеют `max = 12`),
  `fanSidesDiffer`, подписи `Вент. n`, `Стекло · Лицо · Ноги` и т. д. Центр «Автомобиль» и полоса
  zone3 используют один `CombinedClimate`.
- **Плашки статуса (P1 №15).** `ui/VehicleStatusChips.build(status)` — `S/M` не показывается никогда;
  `E` — только при `economyMode == true`; `ECO Start/Stop` — включённость функции; дворники 1..4 —
  `Дворники AUTO 1..4`; тормоз — `HOLD` / `Тормоз` (педаль) / `Стоп-сигналы` (стоп-сигналы без педали);
  отладочные `Клим. …`, `Передача …`, `Тормоз CAN1` в HUD не выводятся (остаются в диагностике/полосе
  климата/приборке).
- **Арт и порог руля (P1 №13).** `VehicleAppearance.from` заполняет `mirrorsFolded` и `brake`
  (стоп-сигналы), слои `mirrors_folded` / `brake` берутся из `assets/vehicle_artwork`. В
  `overlay_settings_v3.xml` на вкладке «Автомобиль» (`settingsPageCar`) рядом с `btnToggleWheelArtwork`
  добавлена кнопка `btnSteeringThreshold`: циклит `SteeringThresholdSteps.STEPS = [10, 15, 20, 25, 30, 45]`
  (`SteeringThresholdSteps.next`), сохраняет `steeringThresholdDeg` (кламп 5..60 в `DriveSettingsCodec`)
  и обновляет подпись `Порог поворота руля: N°`; long-press на `btnToggleWheelArtwork` удалён.

---

## 6. Оболочка v3 и оконные хосты

- `CockpitStore` хранит `ShellStateV3` (активная сцена, панели, поколение транзакции
  `transactionGeneration`, `TransactionPhase`, `windowChangesSuspended`, `MotionMode` и т. д.) и
  применяет `ShellEvent` через чистый `ShellReducer`; слушатели получают `(ShellStateV3,
  ContextSlotState)`; `AdaptiveSurfacePolicy.select(state)` вычисляет контекстный слот Dock.
- `CommandRouter(store, effects)` — единая точка входа для Dock, каталога, Zone Actions и COMAND:
  `dispatch(CockpitCommand)` проверяет `windowChangesSuspended` (кроме `ClosePanels`/разрешённых
  OEM-команд), вызывает `store.dispatch(...)` и `CockpitEffectHandler`, возвращает
  `CommandResult(traceId, command, progress, reason)`; последние 32 трассы хранятся для диагностики.
- `CockpitEffectHandler` реализован в `MainActivity` (`createEffectHandler()`): `applyScene` /
  `restoreScene` → `applySceneV3`/`restoreCockpitScene` → `FreeformTaskController` (fallback) или
  `VirtualDisplayZoneHost` (VD-режим по умолчанию), `launchAppInZone`, `maximizeZone`, `swapZones`,
  OEM-камера/COMAND, медиа, тема, screen off, status bar.
- `ShellOverlayWindowHost` размещает Top Command Bar и панели (settings, scene picker, vehicle center,
  board journal, diagnostics, drawer, quick controls, workspace studio и др.) в геометрии
  `DisplayLayoutSnapshot` (`core/geometry/WorkspaceGeometryEngine`).
- `FreeformTaskController` работает через `AppTaskController` и `TaskGeometryResolver`
  (`TaskSummary`, `PlacementPhase.PENDING/VERIFIED`); `VirtualDisplayZoneHost` хостит приложения в
  `SurfaceView` на trusted VirtualDisplay (требует `android.uid.system`). Оверлеи
  `ZoneFrameOverlay`/`ZoneTransitionVeilOverlay` рисуют рамки зон и вуаль перехода.

---

## 7. Настройки, бэкап, медиа

- `settings/DriveSettings.kt` — data class настроек (тема, раскладка, сцена, зоны, порог руля
  `steeringThresholdDeg = 15`, `blinkerHalfPeriodMs`, каталог, медиа-фон и т. д.) и `DriveSettingsCodec`
  (`toJson`/`fromJson`): одиночный типизированный разбор JSON с клампами (например,
  `steeringThresholdDeg.coerceIn(5, 60)`).
- `DriveSettingsStore` — `SharedPreferences("c207_drive_settings")`: `settings_json`, откат хост-импорта
  (`host_import_rollback`, `pendingHostImport`/`finishHostImport`), счётчики использования приложений.
- `system/SettingsBackup` — экспорт/импорт `Download/c207_settings_backup.json` (≤64 КБ, схемы 1..4,
  строгая проверка типов/границ/пакетов/сцен, атомарная запись с fsync и откатом); импорт **никогда**
  не включает `wifiAdbAutoStart`.
- `media/MediaSessionController` + `MediaSessionMapper` + `MediaWakePlanner`: при отсутствии активной
  сессии `play()/togglePlayPause()` запускают один подтверждённый путь пробуждения —
  `WAIT_TARGET_SESSION` (package-scoped `ACTION_MEDIA_BUTTON` PLAY для `ru.yandex.music`, ожидание
  1500 мс) → при таймауте один `SEND_GLOBAL_PLAY` (`AudioManager.dispatchMediaKeyEvent`) →
  `WAIT_GLOBAL_SESSION` (тот же таймаут 1500 мс) → `IDLE`. Появление целевой/музыкальной сессии
  завершает ожидание; повторные нажатия во время ожидания игнорируются; `stop()` отменяет план и
  снимает callback. `com.szchoiceway.eventcenter` не считается музыкальным пакетом.
- `vehicle/EventCenterBridge` — приём OEM-шины (`BroadcastSanitizer`, `CallPriorityTracker`,
  `OemActionGate`), статус вызовов/медиа, команды COMAND/screen off.

---

## 8. Новые чистые классы и тесты (v5.24)

| Класс | Пакет | Назначение | Тест |
|---|---|---|---|
| `CanFrameCoalescer` | `vehicle` | Коалесинг 100 мс, ack-доставка, urgent-кадры, observation-поток | `vehicle/CanFrameCoalescerTest` |
| `SourceFreshness` | `vehicle` | Часы свежести источника (включительный TTL) | `vehicle/SourceFreshnessTest` |
| `BlinkerAnimator`, `BlinkFrame` | `ui` | Временная анимация поворотников | `ui/BlinkerAnimatorTest` |
| `MediaWakePlanner` | `media` | План фонового пробуждения музыки | `media/MediaWakePlannerTest` |
| `EnginePhaseResolver`, `EnginePhase` | `journal` | Фазы двигателя, ECO Start/Stop | `journal/EnginePhaseResolverTest`, `journal/JournalEnginesTest` |
| `BootStartDetector` | `journal` | Детектор отложенного старта после boot | `journal/BootStartDetectorTest` |
| `JournalConsumptionBaseline` | `journal` | Выученный расход по истории поездок | `journal/JournalConsumptionBaselineTest` |
| `ClimateComposer`, `ClimateCanInput`, `CombinedClimate`, `ZoneMode` | `ui.climate` | Единая модель климата двух сторон | `ui/climate/ClimateComposerTest` |
| `VehicleStatusChips`, `StatusChip` | `ui` | Правдивые плашки HUD | `ui/VehicleStatusChipsTest` |
| `RangeFormatter` | `ui` | Подпись запаса хода и базиса | `ui/RangeFormatterTest` |
| `SteeringThresholdSteps` | `settings` (`DriveSettings.kt`) | Шаги порога руля 10..45 | `settings/DriveSettingsTest` |
| `VehicleAppearance` (обновлён) | `ui.art` (`VehicleArtwork.kt`) | Слои `mirrors_folded`, `brake` | `ui/art/VehicleArtworkTest` |
| `VinAccumulator` (обновлён) | `vehicle` | Сброс устаревших фрагментов VIN >500 мс | `vehicle/VinAccumulatorTest` |
| `OwnerHistorySeed` (обновлён) | `journal` | Точное имя масляного сервиса | `journal/OwnerHistorySeedTest`, `OwnerHistorySeedRepairTest` |

Robolectric-тесты (SQLite и `TelemetryController`):

- `journal/BoardJournalDbRobolectricTest` — круговой рейс БД, миграция v4→v5, восстановление v4-бэкапа,
  точный матчинг сида (включая decoy-элемент).
- `TelemetryControllerObservedTest` — stale→fresh переход по `0x045`, `0x10c` не влияет на
  поворотники, `suspended`.
- `TelemetryControllerFreshnessTest` — истечение свежести топлива (`FUEL_FRESH_MS`).

Остальные изменённые тесты фазы: `JournalEnginesTest`, `TripFuelTrackerTest`, `VehicleTripCacheTest`,
`VehicleStateRepositoryTest`, `RawCanC207DecoderTest`, `ClimateAndTelemetryTest`, `DriveSettingsTest`,
`SettingsBackupTest`, `RealCanLogReplayTest` (реплей реального лога не ломается).

Чистые классы не импортируют `android.*`; адаптеры (`MainActivity`, `McuLogObserver`,
`MediaSessionController`, `TelemetryController`, `VehicleTripCache`) остаются тонкими.

---

## 9. Тесты

### 9.1 JVM + Robolectric (offline)

```powershell
$env:JAVA_HOME = '<jdk-17>'
$env:ANDROID_HOME = '<android-sdk>'   # или sdk.dir в local.properties
& '<gradle>\bin\gradle.bat' --offline testDebugUnitTest
```

- JUnit 4.13.2; Robolectric 4.12.2 (`@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])`),
  `testOptions.unitTests.isIncludeAndroidResources = true`.
- **Результат Robolectric-спайка (Task 1): успех, fallback не потребовался.** Зависимость
  `org.robolectric:robolectric:4.12.2` и runtime-артефакт
  `android-all-instrumented:14-robolectric-10818077-i6` (кэш `%USERPROFILE%\.m2\repository\...`)
  закэшированы; полный прогон `--offline` зелёный, Robolectric-тесты реально исполняются (проверено
  с `--rerun-tasks`). На свежей машине нужен один онлайн-прогон для наполнения кэшей Gradle/Maven.
- Результаты: `app/build/test-results/testDebugUnitTest/TEST-*.xml`; итог фазы v5.24 — 48 suites /
  257 tests / 0 failures / 0 errors / 0 skipped (см. `docs/FOUNDATION_PHASE_RESULTS.md`).
- Проверка кириллицы: `Select-String -Path <файл> -Pattern ... -Encoding utf8` или тесты (консоль
  Windows PowerShell может искажать вывод).

### 9.2 Эмуляторный smoke (AVD `C207_GT7HPro`)

```powershell
$adb = '<platform-tools>\adb.exe'
$emu = '<android-sdk>\emulator\emulator.exe'
Start-Process $emu -ArgumentList '-avd','C207_GT7HPro','-no-snapshot-save'
& $adb -s emulator-5554 wait-for-device
& $adb -s emulator-5554 shell getprop sys.boot_completed   # ждать 1
& $adb -s emulator-5554 logcat -c
& $adb -s emulator-5554 install -r E-Coupe-v5.24-foundation-platform.apk
& $adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
& $adb -s emulator-5554 logcat -d -b crash                  # пусто
& $adb -s emulator-5554 shell pidof com.c207.drive           # непусто
```

Всегда указывать `-s emulator-5554`: в сети может присутствовать постороннее устройство
(`192.168.1.92:5555`, Smart TV) — его трогать нельзя. Сценарий: холодный/тёплый запуск (повторный
`am force-stop` + `am start`), главный экран, «Сцена», «Авто», «Настройки → Автомобиль»
(`settingsPageCar`, кнопка порога руля рядом с `btnToggleWheelArtwork`), «Бортжурнал»; скриншоты —
`adb exec-out screencap -p > file.png`, координаты — через `uiautomator dump`. Скриншоты фазы лежат
вне репозитория: `D:\GT7\pass5_final\foundation_v524_screens\`.

---

## 10. Сборка и подпись platform-APK

```powershell
$env:JAVA_HOME = '<jdk-17>'
$env:C207_GRADLE = '<gradle>\bin\gradle.bat'      # опционально; иначе gradle из PATH
powershell -ExecutionPolicy Bypass -File tools\build-platform-apk.ps1 `
    -PlatformKeyDir '<внешняя папка с platform.pk8 и platform.x509.pem>' `
    -OutFile 'E-Coupe-v5.24-foundation-platform.apk'
```

`tools/build-platform-apk.ps1`:

- параметры: `-OutFile` (обязательный, относительный путь разрешается от текущей папки),
  `-PlatformKeyDir` (или env `C207_PLATFORM_KEY_DIR`), `-SkipTests`;
- repo root = родитель `$PSScriptRoot`; SDK из `local.properties` (`sdk.dir`, `\\` разэкранируется)
  или `$env:ANDROID_HOME`; build-tools — старшая версия в `$sdk\build-tools` (проверяются
  `zipalign.exe` и `apksigner.bat`), fallback — `$env:C207_BUILD_TOOLS`;
- Gradle из `$env:C207_GRADLE` или `gradle.bat`/`gradle` в PATH; `JAVA_HOME` обязателен; при отсутствии
  ключей/тулзов/сертификата — понятная ошибка и ненулевой код возврата;
- шаги: `gradle --offline clean testDebugUnitTest assembleDebug` (или `--offline assembleDebug` при
  `-SkipTests`) → `zipalign -p -f 4` во временный файл → `apksigner sign --key platform.pk8 --cert
  platform.x509.pem --out <OutFile>` → `apksigner verify --print-certs` → проверка SHA-256 сертификата
  подписанта `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8` → печать пути, размера и
  SHA-256 APK;
- ключи и тулзы в репозитории не хранятся; в скрипте нет абсолютных путей конкретной машины.
  Platform-подпись нужна для `android.uid.system` и прав манифеста; `versionCode = 2` сохраняется для
  отката поверх Pass 4.

---

## 11. Что требует проверки на машине (car-only)

Без туннеля до ГУ (`172.16.6.2:5555`) и реального CAN1 эти пункты не проверяются на эмуляторе:

- Установка и запуск на ГУ: `adb -s <head-unit> install -r`, `cmd notification allow_listener
  com.c207.drive/com.c207.drive.media.MusicNotificationListener`, `am start -n
  com.c207.drive/.MainActivity`; проверка `android.uid.system`/прав и того, что системные разделы не
  затронуты.
- Устойчивые одинаковые кадры CAN1: `0x045` держит мигание поворотников, `0x10c` держит оценку запаса
  хода; после >3 с пропадания `0x045` мигание гаснет, после возврата — возобновляется; rejected
  доставка (нет ownership/ACC-сон) не «съедает» фронт поворотника; после возврата ownership первый
  такой же кадр доставляется.
- ECO Start/Stop на реальном авто: остановка в D при ignition ON и перезапуск без CRANK — поездка и
  умный маршрут остаются одними, топливо/моточасы/время в движении не начисляются; `startedAfterBootDelay`
  после реального boot; тормоз: педаль `0x0001/0x0388/0x041f`, стоп-сигналы `0x007`, HOLD; `0x010c` в
  D не выставляет педаль.
- Запас хода: приоритет live avg → learned → default, пометка `~` и «оценка N л/100»; исчезновение
  оценки после 30 с без топлива; оценка переживает перезапуск процесса как `trip_cache_estimate`
  (не как точное OEM-число).
- Климат: оба ниббла `0x00bb`, `maxDefrost` из `0x020b`, приоритет ZONE над SYNC/DUAL, AUTO из всех
  источников, вентилятор 0..12, фолбэк на заводские данные, подписи направлений; центр «Обогрев» —
  заводской (CAN `0x007` задний обогрев виден в плашках).
- Плашки HUD: отсутствие `S/M`, `E` только в экономичном режиме, `ECO Start/Stop`, `Дворники AUTO 1..4`,
  `HOLD`/`Тормоз`/`Стоп-сигналы`, отсутствие отладочных плашек.
- Арт: `mirrors_folded` при закрытых зеркалах, `brake` при стоп-сигналах, порог руля 10..45 и его
  сохранение после перезапуска; отсутствие long-press на переключателе колёс.
- Медиа: пробуждение Яндекс.Музыки при отсутствии активной сессии (package-scoped PLAY → при таймауте
  global PLAY), отсутствие двойного запуска/чужого плеера, 1500 мс таймауты, `eventcenter` не
  считается музыкой, повторные нажатия игнорируются; фоновое воспроизведение на ГУ.
- VIN: сборка 2→0→1 в пределах 500 мс, отбрасывание неполной группы старше 500 мс, в состоянии/логах/
  диагностике только маска `WDD…237426`, полный VIN нигде не появляется; `0x0204` на реальном ГУ.
- Бортжурнал на реальной БД: обновление существующей БД v4→v5 без потери поездок, восстановление
  старого бэкапа v4 (флаг `started_after_boot_delay = 0`), сид/ремонт истории с точным именем
  `Моторное масло и фильтр` на уже засеянном устройстве (посторонний элемент с подстрокой не
  меняется), экспорт дампа/бэкапа, `learnedL100` из реальной истории.
- Настройки: экспорт/импорт `Download/c207_settings_backup.json` (схемы 1..4), откат хост-импорта,
  импорт никогда не включает `wifiAdbAutoStart`.
- Оболочка/окна на ГУ: порядок окон и z-order, freeform-fallback и VD-режим, жесты, фокус, DPAD/крутилка,
  OEM-камера/COMAND, системный приоритет и ACC-сон (мигание и устаревший запас хода гаснут).
- Вне рамок фазы (не-цели): CAN2/CAN3 дамп (решение владельца №1), заднее водительское стекло при
  обоих открытых, кнопки руля, физические ACC/360/HOLD/HFP/55 Гц, калибровка вентилятора/климата,
  RIFE, левый профиль, новые экраны.
