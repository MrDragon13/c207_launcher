# Архитектура C207 Drive

**Версия:** v5.29 (no-car foundation: debug, replay, fixes, 2026-12-23)
**Пакет:** `com.c207.drive` · `minSdk/targetSdk/compileSdk = 34` · `versionCode = 2` · `versionName = "5.29"`
**Спецификация v5.25:** `docs/superpowers/specs/2026-12-22-music-autostart-design.md`
**Итоги v5.25:** `docs/MUSIC_AUTOSTART_RESULTS.md`
**Спецификация фундамента:** `docs/superpowers/specs/2026-12-22-foundation-burndown-design.md`
**Итоги фундамента:** `docs/FOUNDATION_PHASE_RESULTS.md`
**Спецификация v5.29:** `docs/superpowers/specs/2026-12-23-v5.29-no-car-foundation-design.md`
**Итоги v5.29:** `docs/V5_29_RESULTS.md`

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
| Оконные хосты | `windowing/`: `AppTaskController`, `FreeformTaskController`, `TaskGeometryResolver`, `VirtualDisplayZoneHost`, `TaskDisplayMover`, `WarmMusicDisplayHost`, `ZoneFrameOverlay`, `ZoneTransitionVeilOverlay` | Размещение чужих приложений в зонах: freeform-задачи (fallback) и VirtualDisplay-хосты, геометрия задач, перенос существующих задач между дисплеями, скрытый тёплый дисплей музыки, рамки/переходы |
| Настройки и система | `settings/`: `DriveSettings`, `DriveSettingsCodec`, `DriveSettingsStore`; `system/`: `SettingsBackup`, `DiagnosticsExporter`, `NetworkTimeProbe`, `PreferredWifiController`, `WifiAdbController`, `SensorProbe` | Модель настроек, JSON-кодек с клампами, SharedPreferences-хранилище, строгий импорт/экспорт бэкапа, диагностика, Wi-Fi/ADB/время/сенсоры |
| Медиа | `media/`: `MediaSessionController`, `MediaSessionMapper`, `MediaWakePlanner`, `MusicNotificationListener`; `MusicAutostartPolicy`, `MusicAutostartStore`, `MusicAutostartController`, `AccSleepSessionGate`, `PlaybackTransitionTracker` | MediaSession-управление, маппинг пакетов, один подтверждённый путь фонового запуска музыки; автозапуск Яндекс Музыки (сессионная политика, скрытый старт, классификация ручной/автопаузы) |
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
  направления/сетпоинты сторон, `FAN_LEVEL_MAX = 5` (скорость вентилятора в `0x1C.b9/b10` —
  младший ниббл / 2, 0..5; в разметке оба `ProgressBar` имеют `max = 5`),
  `fanSidesDiffer`, подписи `Вент. n`, `Стекло · Лицо · Ноги` и т. д. Полоса zone3 и центр
  «Автомобиль» используют один `CombinedClimate`; обдув выводится и в `tvZone3ClimStatus`, и в
  `tvClimateStatus` (последний сделан видимым). `0x00BB.b0` (enum 1/3/5/6/8/9/C/FF) и `0x1C.b6`
  (mask+AUTO) декодируются раздельно и не смешиваются.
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

## 8. Автозапуск Яндекс Музыки (v5.25)

После появления лаунчера (холодный старт или выход из ACC-сна) Яндекс Музыка (`ru.yandex.music`)
запускается на скрытом VirtualDisplay и сразу получает `play()`; ручная пауза уважается до конца
сессии и сбрасывается холодным стартом или простоем ≥ 20 минут. Спецификация —
`docs/superpowers/specs/2026-12-22-music-autostart-design.md`, итоги и чек-лист машины —
`docs/MUSIC_AUTOSTART_RESULTS.md`.

### 8.1 Компоненты и порты

- **Настройка.** `DriveSettings.musicAutostart: Boolean = true` (JSON-ключ `"musicAutostart"`,
  отсутствие/невалидное значение → `true`); строгий импорт `SettingsBackup.importStrictFromJson` —
  `reqBool("musicAutostart") ?: fallback.musicAutostart` (неверный тип отвергается). UI: `Switch`
  `switchMusicAutostart` «Автозапуск Яндекс Музыки» на вкладке «Музыка» (`settingsPageMusic`, пятый
  переключатель, после `switchMusicBackgroundTexture`).
- **`media/MusicAutostartPolicy.kt`** (чистый, без `android.*`): `MusicAutostartState(bootCount = -1,
  manualPause = false, accSleepStartedAtMs = 0L)`, `MusicAutostartStateStore { load(); save(state) }`,
  `MusicAutostartPolicy(store, clockMs, idleResetMs = IDLE_RESET_MS)`, `IDLE_RESET_MS = 1_200_000L`.
  `onLauncherReady(bootCount): Boolean` — отрицательный `bootCount` (сбой чтения
  `Settings.Global.BOOT_COUNT`) игнорируется: берётся сохранённый `cur.bootCount`, поэтому сбой
  чтения не выглядит как новый boot и не снимает `manualPause` (если и сохранённый `bootCount`
  равен -1, он остаётся -1); смена `bootCount` сбрасывает всё состояние на новый boot;
  при `manualPause && accSleepStartedAtMs > 0 && now - accSleepStartedAtMs >= idleResetMs` латч
  снимается и timestamp обнуляется; иначе ненулевой timestamp очищается с сохранением латча; возвращает
  `!manualPause`, пишет в store только при изменении. `onAccSleepStarted()` записывает
  `accSleepStartedAtMs = clockMs()`; `onUserPaused()` ставит `manualPause = true`; `onPlaybackStarted()`
  снимает `manualPause`; `snapshot()` — read-only снимок для диагностики и тестов.
- **`media/AccSleepSessionGate.kt`** (чистый, без `android.*`): сессионный детектор фронта ACC-сна.
  `sync(sleepingNow)` сверяет baseline с системным свойством (`zxw.sys.data.acc_state`) и никогда не
  сообщает о начале сна; `onOemAccSleepState(sleepingNow): Boolean` возвращает `true` только на
  наблюдённом OEM-вещании перехода `awake → sleeping`. Начало сна фиксируется только по такому
  фронту; синхронизация при старте/пересоздании Activity не запускает и не перезаписывает сон,
  поэтому пересоздание/перезапуск процесса во время сна не сдвигает сохранённый `accSleepAt` и
  20-минутное окно.
- **`media/MusicAutostartStore.kt`** (Android-адаптер): `SharedPreferences("c207_music_autostart")`,
  ключи `boot` (Int строкой; нет/мусор → -1), `manualPause` (`"1"`/`"0"`), `accSleepAt` (Long, 0 —
  нет сна). `currentBootCount()` читает `Settings.Global.BOOT_COUNT` (фолбэк -1). Битые/отсутствующие
  значения → дефолты; запись только в `save()` одним `apply()`.
- **`media/PlaybackTransitionTracker.kt`** (чистый): `PlaybackEvent { PLAYBACK_STARTED, USER_PAUSED }`;
  `onState(isPlaying, isPaused)` выдаёт `PLAYBACK_STARTED` на переходе в PLAYING из не-PLAYING (и
  сбрасывает pending-внутреннюю паузу), `USER_PAUSED` — на PAUSED после PLAYING, если не было
  `noteInternalPause()` и не выполнен `isPauseExempt()`; начальный PAUSED, STOPPED/NONE/ERROR и
  повторные состояния → `null` (STOPPED/NONE/ERROR также сбрасывают pending-паузу). `reset()`
  забывает предыдущее состояние.
- **`media/MediaSessionController.kt`** — новые defaulted-параметры `onUserPaused`, `onPlaybackStarted`,
  `isPauseExempt`; `handlePlaybackState()` обновляет `cachedPlaybackState`, вызывает трекер и
  диспатчит события; при подключении нового контроллера и в `detachController()` трекер сбрасывается,
  затем начальное состояние обрабатывается. Новые методы: `pauseForSuspend()` (при активном
  контроллере: `noteInternalPause()` → `transportControls.pause()`), `isPlaying()`,
  `isPlayingPackage(pkg)`, `requestBackgroundPlay()` (существующий `startWake()`/`MediaWakePlanner`).
  `pause()` остаётся пользовательской (кнопка паузы на руле); `play()`, `togglePlayPause()`,
  `next/prev/like/seek` и `MediaWakePlanner` не изменены.
- **`windowing/WarmMusicDisplayHost.kt`**: дефолт `WARM_WIDTH = 586`, `WARM_HEIGHT = 756`,
  `WARM_DENSITY_DPI = 300` (размер медиа-зоны/виджета 70/30); перед первым `ensureLaunched`
  `MainActivity` через `VirtualDisplayZoneHost.zoneSurfaceSize("media")` вызывает
  `setTargetSize(width, height, settings.vdDpi)`, чтобы скрытый экземпляр изначально совпадал по
  размеру/плотности с видимой медиа-зоной. Имя дисплея `C207_music_warm`. `ImageReader.newInstance(width, height,
  RGBA_8888, 2)` с main-handler слушателем, который сразу закрывает `acquireLatestImage()`; из его
  `surface` лениво создаётся `VirtualDisplay` с флагами `PUBLIC | OWN_CONTENT_ONLY |
  DESTROY_CONTENT_ON_REMOVAL (1 shl 8) | TRUSTED (1 shl 10)` (два последних — сырые значения, т. к.
  их нет в публичных стабах SDK 34) и `setDisplayState(true)` через рефлексию. `ensureLaunched(pkg)`:
  создаёт VD при необходимости, вызывает `TaskDisplayMover.moveExistingTaskToDisplay(pkg, vdId)`,
  затем `startActivity` launch-интента с `FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_RESET_TASK_IF_NEEDED`,
  `launchDisplayId = vdId` и `setLaunchWindowingMode(1)` (FULLSCREEN); ошибки → `false` и warning в
  `C207AutoStart` (`WarmMusic ... failed`). `moveTaskToDisplay(pkg, targetDisplayId)` двигает таск
  только с тёплого дисплея; `isDisplayAlive()`; `release()` освобождает VD, сбрасывает `displayId`
  и закрывает `ImageReader`.
- **`windowing/TaskDisplayMover.kt`** (internal object): вынесенная из `VirtualDisplayZoneHost`
  рефлексия `ActivityTaskManager.getService()` → `getTasks(40, false, false, -1)`; матчинг по
  `baseActivity.packageName`; `moveRootTaskToDisplay(taskId, targetDisplayId)`. При заданном
  `fromDisplayId` рассматриваются только таски на этом дисплее. Встреченный Freeform-таск
  (`windowingMode == 5`) удаляется (`removeTask`, лог `ZoneHost`), чтобы `startActivity` перезапустил
  его в FULLSCREEN на VD. Возвращает `true`, если таск перемещён/удалён или перемещение не требовалось;
  `false` — API недоступен/ошибка. `VirtualDisplayZoneHost.launchOnDisplay` делегирует сюда без
  изменения поведения.
- **`media/MusicAutostartController.kt`** (чистый, без импортов): порты `MusicSessionPort {
  activePackage(): String?, isPlayingPackage(pkg): Boolean, isListenerGranted(): Boolean,
  isPackageInstalled(pkg): Boolean, play(), requestBackgroundPlay() }`, `WarmMusicPort {
  ensureLaunched(pkg): Boolean, release() }`, `AutostartScheduler { schedule(delayMs, task);
  cancelAll() }`; предикаты `settingsEnabled`, `canAttempt`, `bootCount`; `targetPackage =
  "ru.yandex.music"`; тайминги `startDelayMs = 2_000`, `pollMs = 200`, `sessionWaitMs = 15_000`,
  `playWaitMs = 12_000` (по логам 23.12: сессия Яндекса после холодного старта появляется за
  9.3–10.5 с, а `PLAYING` на crank-старте — за 8.7 с); колбэк `log` (в `MainActivity` —
  `Log.d("C207AutoStart", message)`).

### 8.2 Состояния попытки

```
onLauncherReady() ──(2 с, один раз на активацию)──► attempt()
  guard settingsEnabled && canAttempt; no_listener; not_installed; manual_pause; already_playing
  ├─ activePackage == ru.yandex.music ─► resume_existing → play() → playTick (до 12 с) ─► started | play_timeout
  └─ иначе warm_launch / warm_launch_failed → sessionTick (до 15 с, шаг 200 мс)
        ├─ activePackage == target ─► session_found → play() → playTick ─► started | play_timeout
        └─ таймаут ─► session_timeout_fallback → requestBackgroundPlay() → fallbackTick (до 12 с)
              ├─ PLAYING ─► started_fallback;  target paused и ещё не играли ─► fallback_play (play() один раз)
              └─ таймаут ─► fallback_timeout
```

- `onLauncherReady()` игнорируется, пока старт уже запланирован или попытка в полёте/выполнена
  (`startScheduled`, `attemptInFlightOrDone`). Отказ guard в `attempt()` тихий и не расходует
  активацию; отказ guard в `sessionTick`/`playTick`/`fallbackTick` → `aborted`, сбрасывает
  `attemptInFlightOrDone` (следующий `onLauncherReady()` повторит попытку).
- `onAccSleepStarted()` безусловный: `policy.onAccSleepStarted()`, `scheduler.cancelAll()`, сброс
  всех флагов/счётчиков, `attemptInFlightOrDone = false` (перевзвод), `warm.release()`, исход
  `acc_sleep`. Отменяет попытку на любой стадии (старт-дилей, ожидание сессии/`play`/fallback) и
  исключает поздний `play()`.
- `onUserPaused()` → `policy.onUserPaused()`, отмена запланированного, `attemptInFlightOrDone = true`
  (активация израсходована до ACC-сна), исход `user_paused`. `onPlaybackStarted()` →
  `policy.onPlaybackStarted()` (снимает латч; активацию не перевзводит).
- `onSettingChanged()` при выключенной настройке отменяет запланированное (`disabled`), при
  включённой — no-op. `cancel()` (`onDestroy`) отменяет запланированное (`cancelled`).
- Журнал исходов (тег `C207AutoStart`, уровень D): `warm_launch`, `warm_launch_failed`,
  `resume_existing`, `session_found`, `session_timeout_fallback`, `fallback_play`, `started`,
  `started_fallback`, `already_playing`, `playing`, `play_timeout`, `fallback_timeout`,
  `manual_pause`, `no_listener`, `not_installed`, `aborted`, `user_paused`, `acc_sleep`, `disabled`,
  `cancelled`. Только состояния/исходы/имена пакетов — без названий треков и VIN.

### 8.3 Сессия, ручная пауза и сброс через 20 минут

- **Сессия** — от холодного старта ГУ до следующего холодного старта. Состояние хранится в
  `c207_music_autostart` и переживает смерть процесса.
- **Сброс по boot:** `boot` в store не равен текущему `Settings.Global.BOOT_COUNT` → состояние
  целиком сбрасывается на новый boot, `manualPause` снят. Отрицательный `bootCount` (сбой чтения
  `BOOT_COUNT`) политикой игнорируется — используется сохранённый `boot`, поэтому транзиентный сбой
  не сбрасывает латч ручной паузы.
- **Сброс по простою:** `onAccSleepStarted()` фиксирует `accSleepAt`; при следующем
  `onLauncherReady()` простой `>= IDLE_RESET_MS` (1 200 000 мс = 20 мин; ровно 20:00 сбрасывает,
  19:59 — нет) снимает `manualPause`. Более короткий сон очищает только `accSleepAt`, латч остаётся.
- **Ручная пауза:** `PLAYING → PAUSED` без `pauseForSuspend()` и при `!windowChangesSuspended`
  (`isPauseExempt`) → `manualPause = true`. `windowChangesSuspended` покрывает ACC-сон, звонок
  (`systemCallActive`), OEM-приоритеты (камера 360, COMAND) и погашенный экран (`!displayAwake`),
  поэтому паузы не по воле пользователя латч не ставят; пауза из-за перехвата фокуса другим
  приложением считается ручной (безопасный дефолт). Любой переход в `PLAYING` снимает латч;
  начальный `PAUSED` при холодном старте — не ручная пауза.

### 8.4 Скрытый дисплей, перенос задач и ACC-сон

- **Скрытый `C207_music_warm`:** `VirtualDisplay` 1280×576, плотность 240 dpi, `ImageReader`
  RGBA_8888 `maxImages = 2` (кадры сразу закрываются), флаги `PUBLIC | OWN_CONTENT_ONLY |
  DESTROY_CONTENT_ON_REMOVAL | TRUSTED`; на main display не прикреплён ни один surface — кадры
  Яндекс Музыки не видны. Создаётся лениво при первом `warm_launch`, живёт до ACC-сна/`onDestroy`.
- **Перенос существующей задачи:** `TaskDisplayMover.moveExistingTaskToDisplay` вызывается:
  (1) `WarmMusicDisplayHost.ensureLaunched` перед запуском (переиспользовать уже существующий таск);
  (2) `WarmMusicDisplayHost.moveTaskToDisplay(pkg, Display.DEFAULT_DISPLAY)` из
  `MainActivity.launchAppFullscreen` до `freeformTasks.openFullscreen`/OEM-запуска при
  `useVirtualDisplay` — fullscreen-запуск поднимает тёплый таск на display 0; (3) в VD-зоне —
  `VirtualDisplayZoneHost.launchOnDisplay` → `TaskDisplayMover` переносит таск на VD зоны. Второй
  экземпляр/дубль сессии не создаётся; после закрытия медиа-зоны играющая музыка продолжает работу.
- **ACC-сон:** старт сна фиксируется только по наблюдённому OEM-вещанию через
  `AccSleepSessionGate`. Baseline затравочно синхронизируется в `onCreate` сразу после
  `oemGate = OemActionGate(this)` (`accSleepStartGate.sync(oemGate.accSleeping() == true)`), до
  старта приёмников; `syncOemAccSleeping()` (вызывается в конце `onCreate` и в `onStart`) читает
  `oemGate.accSleeping()`, вызывает `accSleepStartGate.sync(sleeping)` и диспатчит
  `ShellEvent.AccSleepChanged(sleeping)` — без запуска сна. В `EventCenterBridge.onAccSleepChanged`
  (`ACTION_ACC_SLEEP` / `ACC_DISCONNECTED`) вызов `accSleepStartGate.onOemAccSleepState(sleeping)`
  возвращает `true` только на фронте `awake → sleeping`; только тогда вызывается
  `musicAutostart.onAccSleepStarted()` → `warm.release()` (скрытый дисплей и таск снимаются).
  `applySystemPriority` сон не запускает: при переходе `accSleeping == false` вызывается только
  `musicAutostart.onLauncherReady()`. Поэтому пересоздание Activity или перезапуск процесса во время
  ACC-сна (когда системное свойство уже говорит «спит») не перезаписывает сохранённое время начала
  сна и не сдвигает 20-минутное окно. Существующая ветка ACC-сна вызывает
  `mediaController.pauseForSuspend()` вместо `pause()` — пауза помечается внутренней и не ставит
  `manualPause`. На пробуждении (`accSleeping true → false`) и в `recheckDisplayOwnership()` после
  снятия `waitingForDisplayReturn` вызывается `onLauncherReady()`.
- **Точки запуска `onLauncherReady()`:** конец `onCreate` (через `decorView.post`), `onResume()`,
  `recheckDisplayOwnership()`, пробуждение ACC. `canAttempt = useVirtualDisplay && cockpitStarted &&
  !isDestroyed && !accSleeping && !windowChangesSuspended && !waitingForDisplayReturn`. Повторные
  вызовы дедуплицируются контроллером; возврат в лаунчер из другого приложения в ту же сессию
  повторный запуск не инициирует.
- **Freeform no-op:** при `windowHostMode = Freeform` (`useVirtualDisplay == false`) `canAttempt`
  ложен — автозапуск тихо не выполняется, без диалогов, крашей и звука.
- **`onDestroy`:** `musicAutostart.cancel()` и `warmMusicHost.release()` до `mediaController.stop()`.
- **Настройка и импорт:** клик по `switchMusicAutostart` → `saveMusicOptions(...)` +
  `musicAutostart.onSettingChanged()`; `applyImportedSettings` (ветка без смены режима окон) →
  `onSettingChanged()`; при смене режима окон `recreate()` → `onDestroy` (`cancel` + `release`).
- **Диагностика:** в `updateDiagnosticsView` строка `Автозапуск музыки: <diagnosticsSummary()>` —
  `on|off; attempt=idle|in_flight|done; pending=none|start|session|play|fallback; last=<исход>;
  policy=manualPause=...,accSleepRecorded=...,bootCount=...` (без названий треков/VIN).

### 8.5 Тесты и ограничения

- JVM: `media/AccSleepSessionGateTest` (6: наблюдённый фронт `awake → sleeping`; повторное
  `sleeping` и `sleeping → awake` не дают старта; `sync(true)` при пересоздании/перезапуске во сне
  не даёт старта и подавляет повторное `sleeping`; `sync(true) → sync(false)` разрешает следующий
  наблюдённый сон; начальное состояние/`sync(false)` старта не дают),
  `media/MusicAutostartPolicyTest` (10: сброс по `bootCount`, сбой чтения `bootCount < 0` сохраняет
  латч и не перезаписывает state, порог 20 мин (`>=`): 19:59.999 не сбрасывает, ровно 20:00
  сбрасывает; короткий сон сохраняет латч и чистит timestamp; `onPlaybackStarted` снимает латч;
  прерванный сон; `snapshot()` read-only; повторные переходы не перезаписывают store),
  `media/PlaybackTransitionTrackerTest` (8),
  `media/MusicAutostartControllerTest` (26, фейковые порты и ручной планировщик: полный flow,
  существующая paused-сессия, fallback, таймауты, ручная пауза, границы 19:59/20:00, смена boot,
  один запуск на активацию, guard-фейлы и `aborted` с перевзводом, ACC-сон на всех стадиях
  включая fallback, диагностика, `cancel`, выключение настройки). Robolectric:
  `media/MusicAutostartStoreTest` (4), `settings/DriveSettingsTest` (18, +1),
  `system/SettingsBackupTest` (5, +1). Итого 54 suites / 323 tests, 0 failures
  (см. `docs/MUSIC_AUTOSTART_RESULTS.md` и `docs/CAR_SESSION_FIXES_RESULTS.md`).
- `WarmMusicDisplayHost`/`TaskDisplayMover` — Android/рефлексия-адаптеры без отдельных юнит-тестов:
  проверены компиляцией и эмуляторным smoke (создание `C207_music_warm` 586×756/целевой размер
  media-зоны, таск на display тёплого VD, освобождение); живое воспроизведение и ACC-сон — только
  на машине.
- **Ограничения:** включение тумблера в середине сессии не запускает музыку мгновенно —
  `onSettingChanged()` при включении no-op, попытка произойдёт по следующему `onLauncherReady()`
  (а если активация уже израсходована — после ACC-сна/нового boot). При непоявлении сессии за 15 с
  выполняется один запасной `requestBackgroundPlay()` (targeted PLAY → при таймауте global PLAY
  через `MediaWakePlanner`), повторных скрытых запусков нет. Если `ensureLaunched` вернул `false`,
  контроллер всё равно ждёт сессию и делает fallback. Таймаут `play()`/fallback тихий
  (`play_timeout`/`fallback_timeout`), без повторов до следующего ACC-цикла. Реальная проверка
  воспроизведения на ГУ — в `docs/MUSIC_AUTOSTART_RESULTS.md` (на эмуляторе Яндекс Музыка не
  авторизована и её сессия в состоянии `ERROR`: «Log in to manage music via Android Auto»).

---

## 9. Новые чистые классы и тесты (v5.24)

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

## 10. Тесты

### 10.1 JVM + Robolectric (offline)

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
- Результаты: `app/build/test-results/testDebugUnitTest/TEST-*.xml`; итог v5.24 — 49 suites /
  261 tests / 0 failures / 0 errors / 0 skipped (см. `docs/FOUNDATION_PHASE_RESULTS.md`), итог v5.25 —
  54 suites / 317 tests / 0 failures / 0 errors / 0 skipped (см. `docs/MUSIC_AUTOSTART_RESULTS.md`).
- Проверка кириллицы: `Select-String -Path <файл> -Pattern ... -Encoding utf8` или тесты (консоль
  Windows PowerShell может искажать вывод).

### 10.2 Эмуляторный smoke (AVD `C207_GT7HPro`)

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

## 11. Сборка и подпись platform-APK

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

## 12. Что требует проверки на машине (car-only)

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
- Автозапуск Яндекс Музыки (v5.25): холодный старт/ACC-пробуждение → скрытый старт и `PLAYING`;
  ручная пауза → короткий ACC-сон → тишина, ≥20 мин → сброс; полный ребут сбрасывает латч; Play/пауза
  с дока/виджета/кнопок/приложения; звонок не ставит латч; медиа-зона/fullscreen подхватывают тёплый
  таск без второго экземпляра; ACC-сон освобождает `C207_music_warm`; чек-лист —
  `docs/MUSIC_AUTOSTART_RESULTS.md`.
- Оболочка/окна на ГУ: порядок окон и z-order, freeform-fallback и VD-режим, жесты, фокус, DPAD/крутилка,
  OEM-камера/COMAND, системный приоритет и ACC-сон (мигание и устаревший запас хода гаснут).
- Вне рамок фазы (не-цели): CAN2/CAN3 дамп (решение владельца №1), заднее водительское стекло при
  обоих открытых, кнопки руля, физические ACC/360/HOLD/HFP/55 Гц, калибровка вентилятора/климата,
  RIFE, левый профиль, новые экраны.

---

## 13. Исправления по итогам выездной сессии 2026-12-23 (v5.26)

Источник решений — логи `D:\GT7\hu_logs_20261223_car\` и два разбора
(`research_focus_20261223.md`, `research_fresh_20261223.md`); итоги — `docs/CAR_SESSION_FIXES_RESULTS.md`.

- **ОЖ и масло.** Исключён ложный `0x105.b2` (константа 0x80/0x7F → 88 °C). ОЖ: `0x0231.b1`
  (°C) с EMA τ=15 с в `VehicleStateRepository`; fallback `0x0355.b0 − 40` при отсутствии
  первичного сигнала. Масло: `0x0355.b2 − 40` с отбрасыванием `0xFF`/all-FF и подтверждением
  скачков >2 °C двумя кадрами подряд (глитч `b2=0x84` на прокрутке). В zone3 выводится
  `ОЖ / МАСЛО / УЛИЦА`. `McuLogObserver.SUPPORTED_CAN_IDS` дополнен `0x231`, `0x355`, `0x04b`.
- **Климат.** `FactoryClimate`: скорость вентилятора = `(byte & 0x0F) / 2` (0..5; нечётные/вне
  0..10 невалидны), `fanAuto` — бит 0x10. `ClimateComposer.FAN_LEVEL_MAX = 5`, оба ProgressBar
  `max=5` (5 секций). `0x00BB.b0` (enum 1/3/5/6/8/9/C/FF=AUTO) и `0x1C.b6` (mask+AUTO) не
  смешиваются. Airflow выводится в `tvZone3ClimStatus` и в `tvClimateStatus`
  (`overlay_vehicle_center.xml` теперь visible).
- **Плафон.** `0x031F.b7` — уровень 0..0x1F, не bool. Спецкадр `00 00 FF FE FF FE 00 E0`
  игнорируется. В репозитории: `on = level ≥ 0x08 || открыта дверь || ≤1 с после последнего
  свидетельства` (двери — `doorDriver`/`doorPassenger` из MCU 0x12), поэтому импульсы 0/1/2 при
  открытой двери не мигают.
- **Тормоз и стоп-сигналы.** `0x041F` используется только как fallback при отсутствии свежих
  `0x0001/0x0388` (>2 с); быстрые источники им не перетираются. `brakeActive` собирается из
  `0x0007.b2&2` и `0x010C.b0&1`. Новый `brakeLightsOnly` (в `VehicleState/Status`) — чип
  «Стоп-сигналы» только после 250 мс устойчивого `brakeActive && !pedal && !hold`; «Тормоз» — как
  раньше.
- **Парктроник.** Уровни `0x02EE` (`nibble − 2`) без изменений; self-test `b3==0x99 && b6==0x99`
  отбрасывается. В `VehicleStatusChips` вместо общего `max` с порогом ≥4 — покомпонентные чипы
  `Парктр. ПЛ/ПП/ЗЛ/ЗП N` при уровне ≥1.
- **Парковочные огни.** `0x004B.b0`: `0x04` — только левый, `0x02` — только правый (`0x80` —
  обычный режим). `Reading.ParkingLights`, `parkingLightLeft/Right`, чипы `Габарит Л/П` в боковом
  режиме.
- **Режимы коробки.** На CAN1 доступно только E vs не-E (`0x0388.b2 & 0x04`); S/A/M между собой
  не различаются (проверены 147 CAN ID и MCU-кадры; `0x03FC.b0` — только импульс кнопки). UI
  показывает честный чип `E`, без выдуманных S/A/M.
- **Автозапуск музыки.** Тайминги `sessionWaitMs = 15_000`, `playWaitMs = 12_000` (логи: сессия
  Яндекса 9.3–10.5 с, PLAYING после crank до 8.7 с). `WarmMusicDisplayHost` получает целевой
  размер `setTargetSize(mediaZone.width, mediaZone.height, settings.vdDpi)` из
  `VirtualDisplayZoneHost.zoneSurfaceSize("media")` (дефолт 586×756@300) — скрытый экземпляр
  стартует в формате виджета. `EventService.mcuAccOff` инжектит `KEYCODE_MEDIA_PAUSE`: при
  `oemGate.accSleeping() == true` `MainActivity.handleHardwareMedia` вызывает
  `musicAutostart.onAccSleepStarted()` + `mediaController.pauseForSuspend()`, не ставя
  `manualPause`. Версия `5.26`; тесты 54 suites / 323 tests.
- **Отложено:** FBE/`directBootAware`, `C207_nav` OFF после `warm_launch`, индикация замков,
  short-drop стёкол, CAN2-режимы S/A/M, Backcar-аномалия, `LayerDrawable`, GC-нагрузка.

---

## 14. Все подтверждённые исправления и новые декодеры (v5.27)

Реализованы все решения 1–9 (`docs/superpowers/plans/2026-12-23-deferred-decisions.md`) и три
новых надёжных декодера; итоги и ограничения — `docs/V5_27_RESULTS.md`.

- **FBE/HOME.** Отдельный `BootHomeActivity` (`directBootAware`, HOME) показывает нейтральный
  экран без credential-protected хранилища и один раз передаёт управление в `MainActivity`
  после `USER_UNLOCKED`/`USER_PRESENT` (или сразу, если пользователь уже разблокирован).
  `MainActivity` остаётся обычной; её HOME-фильтр имеет приоритет 1.
- **VD `C207_nav`.** `VirtualDisplayZoneHost` логирует причину и состояние каждого
  `setDisplayState` (`C207.VD`); `ZoneAwakePolicy` не даёт авто-закрывать/гасить expected-зону,
  которая ещё ни разу не презентовалась (cold boot / `warm_launch`); после warm launch и в
  `reconcileSceneGeometry` выполняется `reconcileExpectedZonesAwake`.
- **Замки.** Импульсы `0x012D` (основной) и `0x0002.b0` биты `0x20/0x10` (дубль) защёлкиваются
  в `centralLock` (`LOCKED`/`UNLOCKED`, старт и сброс на ACC — `UNLOCKED`, без персистентности);
  чипы `Замок: заперт/отперт`, лог `C207Lock`.
- **Окна.** Позиции всех четырёх стёкол из `0x0002/0x0004/0x010D/0x010E` (`0x8F` — служебный
  кадр, игнорируется); настройка `windowSmartLogic` (по умолчанию вкл): ON — открыто при
  позиции `>= 0x50`, OFF — любое движение/legacy-бит. `0x03D1` — только зеркала.
- **Режимы коробки.** `driveMode` E/S/A/M: старт E, фронт `0x03FC.b0 & 0x20` шагает по кругу
  E→S→A→M→E, бит E в `0x0388.b2 & 0x04` ресинхронизирует; гонка 500 мс, потеря импульса →
  `UNKNOWN`; чип текущего режима, лог `C207Mode`.
- **Новые декодеры.** Двери `0x002F.b5` (bit0 водительская, bit1 пассажирская) + `doorAnyOpen`
  из `0x0002.b0&2` для плафона; вентилятор CAN1 `0x00BB` (`fanAuto = b1&0x80`,
  `fanLevel = b3>>4` 1..5) как fallback к MCU `0x1C`; температура АКПП `0x0355.b1 − 40`
  (UI: `ОЖ / МАСЛО / АКПП / УЛИЦА`).
- **Иконки/GC.** `SceneLayoutDrawable.constantState` + безопасный `cloneDrawable` (без чужого
  drawable в `TransitionDrawable`); allocation-free `McuLogLineParser` и `isValid` без
  `Regex`/`drop().sumOf`.
- **OEM-ограничение.** Ложное «мало топлива» EventService (`0x27`) и нули `subtype=25`
  игнорируются UI (топливо/запас — из `0x010C`/`TripFuelTracker`); `0x0339`, `0x000C`,
  `0x01E9`, `0x037B/0x03BB`, `0x062F` не декодируются.

---

## 15. Выездные фиксы и вкладка «Сигналы» (v5.28)

План: `docs/superpowers/plans/2026-12-23-v5.28-signals-and-field-fixes.md`; итоги и ограничения: `docs/V5_28_RESULTS.md`.

- **Режимы.** `vehicle/DriveModeTracker` считает импульсы `0x03FC.b0 & 0x20` (rising edge) от последнего известного режима (`E→S→A→M→E`), `0x0388.b2 & 0x04` принудительно ставит `E`. Окна 500 мс больше нет: E-бит и импульс приходят с разницей до нескольких секунд.
- **Замок.** `vehicle/CentralLockLatch` + `LockLatchStore`/`SharedPrefsLockLatchStore` (prefs `c207_lock_latch`): состояние защёлкивается по пульсам и восстанавливается только при совпадении `BOOT_COUNT`; новый boot или ACC-сессия → `UNLOCKED`. `Reading.LockFrameUnknown` для похожих на lock кадров с неизвестным `b2` только логируется.
- **Двери.** `VehicleStateRepository` хранит последнее значение каждого источника (`mcu_12`, `0x002f`) и отдаёт OR: закрытый кадр одного источника не гасит открытую дверь другого.
- **Температуры/плафон.** `VehicleState.coolantSecondaryC` (`0x355.b0−40`) и `interiorLightLevel` (`0x031F.b7`) доходят до `VehicleStatus` для диагностики и вкладки «Сигналы».
- **Запуск приложений.** `windowing/LaunchWatch` (30 с, `CONFIRMED/WAITING/FAILED`); `MainActivity.rememberFullscreenApp` опрашивает видимость каждые 100 мс и показывает тост только при `FAILED`.
- **Климат.** `ClimateComposer.airflowLabel(c)` возвращает `AUTO` при `autoOn == true`, иначе склейку направлений; используется в zone3 и в центре.
- **Вкладка «Сигналы».** `journal/SignalsTabModel.build(state, candidates)` даёт группы `Температуры`, `Климат`, `Свет и поворотники`, `Двери, окна, замок`, `Двигатель и КПП`, `Топливо и электрика`, `Парктроник и тормоз`, `Кандидаты и наблюдения`, `Прочее` (свёрнута). `vehicle/CandidateSignals` читает последние кадры из `vehicle/LiveFrameCache` (`McuLogObserver.rawFrameCache`) и подписывает вторичную ОЖ, уровень плафона, `0x105.b2`, локальные часы `0x39F` и UTC `0x3E9` с уровнем уверенности. Значения только человекочитаемые, сырые массивы не выводятся.
- **Реплей-корпус.** `journal/RealCanReplayCorpusTest` гоняет gzip-срезы реальных логов через боевой конвейер; `tools/extract-log-slice.js` вырезает срез по времени и отбрасывает CAN `0x204`.
