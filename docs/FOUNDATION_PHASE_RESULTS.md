# C207 Drive — Foundation Burn-Down (v5.24): итоги фазы

**Дата:** 2026-12-22
**Ветка:** `v3-living-cockpit`
**База фазы (до Task 1):** `83db997` (v5.23 owner oil-date repair; 37 suites / 173 tests)
**База Task 14:** `ae4cbe6f1c1a60ead075abe3d61666d247d5ec01` (refactor: group root-package files into feature packages)
**Коммит документации и логов:** `3ae9b83` (docs: commit canonical project logs and architecture overview)
**Финальный коммит Task 14:** `2a2f390` (chore: v5.24 foundation build script and verification results); докфикс `3a40bf1`
**Финальная фикс-волна после whole-branch ревью:** `8b0ba2a`, `48831b5`, `54c1753` (2 Important исправлены, scoped re-review чистый; APK пересобран, отчёт обновлён)
**Спецификация:** `docs/superpowers/specs/2026-12-22-foundation-burndown-design.md`
**Архитектура:** `docs/ARCHITECTURE.md`

---

## 1. Коммиты фазы

| Коммит | Задача | Сообщение |
|---|---|---|
| `78eef2e` | 1 | test: add Robolectric for SQLite-backed journal tests |
| `23c0389` | 2 | fix: acknowledge coalesced CAN batches before marking them delivered |
| `737e4f0` | 3 | fix: blink turn signals only from fresh CAN observations with a testable animator |
| `bb55e71` | 3 (fix round 1) | fix: re-render blinkers when CAN freshness returns after a dropout |
| `7ea8aa8` | 4 | fix: wake background music through one acknowledged, timed-out path |
| `6349424` | 5 | feat: engine phase model with ECO idle stop and boot-delayed start detector |
| `aa479eb` | 6 | fix: journal trips survive ECO Start/Stop and persist boot-delayed starts (DB v5) |
| `986264d` | 7 | fix: mark estimated range, learn consumption baseline from journal, expire stale fuel |
| `f8d0c29` | 8 | feat: combined climate model for both sides, AUTO/MAX/ZONE precedence and fan range |
| `62635f5` | 9 | fix: truthful HUD status chips (no false S/M, ECO Start/Stop, wipers AUTO, brake meanings) |
| `75ec600` | 10 | feat: render folded mirrors and brake layers; expose steering threshold setting |
| `2b2ac5c` | 11 | fix: drop stale VIN fragments and match seeded service items by exact name |
| `1a824d3` | 12 | chore: remove unused legacy navigation/telemetry helpers |
| `ae4cbe6` | 13 | refactor: group root-package files into feature packages |
| `3ae9b83` | 14 | docs: commit canonical project logs and architecture overview |
| `2a2f390` | 14 | chore: v5.24 foundation build script and verification results |
| `3a40bf1` | 14 (fix round 1) | docs: correct steering-threshold tab location in architecture |
| `8b0ba2a` | final fix wave 1 | fix(telemetry): emit HUD updates on fuel range expiry and restore |
| `48831b5` | final fix wave 2 | fix(journal): limit boot-delay flag to the first trip after boot |
| `54c1753` | final fix wave 2 (follow-up) | fix(journal): show boot-delay note from the displayed trip flag |

---

## 2. P1 и Minor замечания ревью

| № | Замечание | Исправление (файлы, коммит) | Тесты |
|---|---|---|---|
| P1 #5 | Подтверждение доставки CAN1: rejected urgent/батч не должен подавлять следующий кадр; observations для immediate-кадров | `vehicle/CanFrameCoalescer.kt` (окно 100 мс, `observe` со всеми pending-кадрами, `deliver` только изменившихся, `delivered` обновляется только при `true`, urgent `VinFragment`/`DriverControls` по фронту поворотника, `reset()` по поколению); `vehicle/McuLogObserver.kt` переведён на coalescer — `23c0389` | `vehicle/CanFrameCoalescerTest` (9 тестов: коалесинг/дедуп, urgent-фронт, отказ immediate → повтор, отказ батча → повтор, F→T→F, VIN-фрагменты, reset, wheelTimestamp); `vehicle/McuLogObserverTest` |
| P1 #6 | Жизненный цикл мигания: мигать только от свежих CAN-наблюдений, гаснуть при stale/скрытии/ACC, сброс фазы при смене стороны | `vehicle/SourceFreshness.kt`; `ui/BlinkerAnimator.kt`; `VehicleStateRepository` (`TURN_SIGNAL_SOURCE_FRESH_MS = 3000L`, `noteDriverControlsObserved`, `isTurnSignalSourceFresh`, сброс в `resetVehicleReadings`); `TelemetryController.onRawCanObserved` (возвращает `true` только на переходе stale→fresh, обрабатывает `Reading.Fuel`); `MainActivity` (`renderBlinker`/`stopBlinker`, хуки observation/lifecycle/priority) — `737e4f0`, `bb55e71` | `ui/BlinkerAnimatorTest` (9), `vehicle/SourceFreshnessTest` (1), `vehicle/VehicleStateRepositoryTest` (свежесть/сброс), `TelemetryControllerObservedTest` (3 Robolectric: stale→fresh, Fuel-only, suspended) |
| P1 #7 | Фоновое пробуждение музыки: один подтверждённый путь с таймаутами, без двойного dispatch | `media/MediaWakePlanner.kt` (`WAIT_TARGET_SESSION` → `SEND_GLOBAL_PLAY` по таймауту 1500 мс → `WAIT_GLOBAL_SESSION` → `IDLE`; защита от повторного нажатия); `MediaSessionMapper.isMusicPackage`; `MediaSessionController` (удалён `wakeMusicInBackground`, адаптеры targeted/global PLAY, один перевзводимый timeout, `cancel` в `stop`) — `7ea8aa8` | `media/MediaWakePlannerTest` (9), `media/MediaSessionMapperTest` |
| P1 #8 | Бортжурнал: ECO Start/Stop не режет поездку, нет начислений на idle stop, механика тормоза | `journal/EnginePhaseResolver.kt`; `TripAggregator` (freeze на `IDLE_STOP`/`UNKNOWN`, старт только в `RUNNING`, завершение на `OFF/ACC/CRANK/STOPPED`); `SmartJourneyTracker` (`idleStop` без начисления stop/segment/топлива); `BoardJournalService` (фазы, моточасы/свет только в `RUNNING`); `BoardJournalDb` v5; `VehicleStateRepositoryTest` фиксирует: `0x10c` в D не выставляет `brakePedalCan1`, педаль сводится из `0x0001/0x0388/0x041f` — `6349424`, `aa479eb` | `journal/EnginePhaseResolverTest` (3), `journal/JournalEnginesTest` (17, включая idle stop freeze/resume, SmartJourney, фазы), `journal/BootStartDetectorTest` (8), `vehicle/VehicleStateRepositoryTest` (тормоз) |
| P1 #12 | Отложенный старт после boot: не теряется без RPM в первом батче, пишется в `TripRecord`/БД | `journal/BootStartDetector.kt` (`confirmMs = 3000L`, `NORMAL_START`/`STARTED_AFTER_BOOT`, однократное решение, `reset()` при ACC-сне); `TripRecord.startedAfterBootDelay`; `TripAggregator.markBootDelayedStart()`; `BoardJournalService` (детектор → флаг); `BoardJournalDb` (`DB_VERSION = 5`, колонка `started_after_boot_delay`, `ALTER TABLE` для v4, дефолт `0` при восстановлении бэкапа < 5) — `6349424`, `aa479eb` | `journal/BootStartDetectorTest` (8: >3 с без prestart, CRANK в первые 3 с, отсутствие RPM в первом батче, прерывание, однократность), `journal/BoardJournalDbRobolectricTest` (5: round-trip, миграция v4→v5, v4-бэкап) |
| P1 #9 | Запас хода: происхождение оценки, обучение по истории, истечение свежести топлива | `vehicle/TripFuelTracker.kt` (`RangeSource`, `rangeBasisL100`, live avg → learned → `DEFAULT_L100 = 12.5f`); `journal/JournalConsumptionBaseline.kt` (вес 2.0 ≤30 дней / 1.0 31–90 дней, порог 200 взвешенных км); `JournalSummarySnapshot.learnedL100`; `VehicleState.rangeBasisL100`; `VehicleStateRepository`/`VehicleStatus` (`rangeKmIsEstimate`); `VehicleTripCache` (`rangeEst`, `rangeBasis`, `trip_cache_estimate`); `TelemetryController` (`FUEL_FRESH_MS = 30_000L`, `fuelExpiryRunnable`, свежесть по observation-потоку); `ui/RangeFormatter.kt` (`~N км`, `оценка N л/100`); `MiniCockpitWidgetView`, `SportCockpitView`, `MainActivity` (диагностика `est`/`basis`) — `986264d` | `vehicle/TripFuelTrackerTest` (6), `journal/JournalConsumptionBaselineTest` (3), `ui/RangeFormatterTest` (2), `vehicle/VehicleTripCacheTest` (4), `vehicle/VehicleStateRepositoryTest` (13), `TelemetryControllerFreshnessTest` (1 Robolectric), `TelemetryControllerObservedTest` (3), `RealCanLogReplayTest` (4) |
| P1 #13 | Слои арта `mirrors_folded`/`brake` и доступная настройка порога руля | `ui/art/VehicleArtwork.kt` (`VehicleAppearance.from`: `mirrorsFolded`, `brake`); `settings/DriveSettings.kt` (`SteeringThresholdSteps.STEPS = [10, 15, 20, 25, 30, 45]`, `next`); `overlay_settings_v3.xml` (`btnSteeringThreshold` рядом с `btnToggleWheelArtwork`); `MainActivity` (клик циклит и сохраняет `steeringThresholdDeg`, подпись `Порог поворота руля: N°`, long-press удалён) — `75ec600` | `ui/art/VehicleArtworkTest` (5), `settings/DriveSettingsTest` (17, включая цикл/обёртку и кламп 5..60). Эмулятор: кнопка `btnSteeringThreshold` 15° → 20° → … → 15° (см. §5) |
| P1 #14 | Единая модель климата двух сторон, AUTO/MAX/ZONE, диапазон вентилятора 0..12 | `RawCanC207Decoder` (`driverDirCode`/`passengerDirCode`); `VehicleSignal`/`VehicleStatus` (`climatePassengerDirCode`); `VehicleStateRepository` (`frontDefrost` из `0x00bb` и `0x020b` через `applyMultiSource`); `ui/climate/ClimateComposer.kt` (`ZoneMode`, `CombinedClimate`, `FAN_LEVEL_MAX = 12`, `ZONE` не совмещается с `SYNC/DUAL`, `autoOn`/`maxDefrost` из всех источников, фолбэк на заводские); `MainActivity` (zone3 и центр); `overlay_vehicle_center.xml` (`max = 12`) — `f8d0c29` | `ui/climate/ClimateComposerTest` (8), `vehicle/RawCanC207DecoderTest` (12), `vehicle/VehicleStateRepositoryTest`, `vehicle/FactoryClimateTest`, `vehicle/ClimateAndTelemetryTest` |
| P1 #15 | Правдивые плашки статуса | `ui/VehicleStatusChips.kt` (`StatusChip`, `build(status)`: нет `S/M`, `E` только при `economyMode`, `ECO Start/Stop` как включённость функции, `Дворники AUTO 1..4`, `HOLD`/`Тормоз`/`Стоп-сигналы`, без отладочных `Клим. …`/`Передача …`/`Тормоз CAN1`); `MainActivity` использует `VehicleStatusChips.build` — `62635f5` | `ui/VehicleStatusChipsTest` (6) |
| Minor #1 | Устаревшие фрагменты VIN | `vehicle/VinAccumulator.kt`: инъектируемые часы, `STALE_FRAGMENT_MS = 500L`, сброс неполной группы старше 500 мс, порядок 2→0→1 в пределах 500 мс собирается; только маска `WDD…237426` — `2b2ac5c` | `vehicle/VinAccumulatorTest` (5, синтетический VIN) |
| Minor #4 | Точное имя масляного сервиса | `journal/OwnerHistorySeed.kt`: `SeedServiceUpdate.serviceItemName` (точные имена по умолчанию), `OIL_SERVICE_ITEM_NAME = "Моторное масло и фильтр"`, `legacyOilServiceItemDateMs` по точному имени; `BoardJournalDb` — поиск по `==` — `2b2ac5c` | `journal/OwnerHistorySeedTest` (2), `journal/OwnerHistorySeedRepairTest` (3), `journal/BoardJournalDbRobolectricTest` (decoy-тесты, включая decoy раньше точного элемента) |

Дополнительно по плану: Robolectric-инфраструктура (Task 1, `78eef2e`); удалён мёртвый код
`NavigationHost.kt`, `TelemetryResolver.kt` + тест, `DisplayMetricsCalculator.kt` + тест
(Task 12, `1a824d3`); корневые файлы перенесены в подпакеты `catalog`, `media`, `settings`,
`system`, `telemetry`, `ui.art`, `ui.panels`, `ui.theme`, `windowing`, `vehicle`
(Task 13, `ae4cbe6`); `versionName = "5.24"` при `versionCode = 2`; скрипт сборки
`tools/build-platform-apk.ps1`; документация `docs/ARCHITECTURE.md` и этот отчёт; закоммичены
канонические логи `docs/PROJECT_LOG_*.md` (`3ae9b83`).

---

## 3. Тесты

Команда (запускалась скриптом `tools/build-platform-apk.ps1`):

```
gradle --offline clean testDebugUnitTest assembleDebug
```

Результат: **BUILD SUCCESSFUL in 45s** (42 actionable tasks: 42 executed).

| Метрика | База (до Task 1) | Итог v5.24 |
|---|---|---|
| Suites | 37 | **49** |
| Tests | 173 | **261** |
| Failures / Errors / Skipped | 0 / 0 / 0 | **0 / 0 / 0** |

Итог получен суммированием `app/build/test-results/testDebugUnitTest/TEST-*.xml` после чистого
прогона (`clean` + `--offline`) и перепроверен после финальной фикс-волны (`54c1753`, 49 suites /
261 tests / 0 failures / 0 errors / 0 skipped). Прирост: +12 suites, +88 тестов, в том числе
фикс-волна: `BootStartGateTest` (3 теста) и второй тест в `TelemetryControllerFreshnessTest`.
Итоговый APK пересобран скриптом уже с этими исправлениями (§4).

Robolectric-тесты (3 suites / 10 тестов, все зелёные offline):

| Suite | Тестов | Что покрывает |
|---|---|---|
| `journal/BoardJournalDbRobolectricTest` | 5 | round-trip поездки; миграция v4→v5 и флаг `started_after_boot_delay`; восстановление v4-бэкапа с дефолтом `false`; сид только точных сервисных элементов; decoy-элемент с подстрокой «Моторное масло» |
| `TelemetryControllerObservedTest` | 3 | `0x045` stale→fresh переход; `0x10c` не влияет на свежесть поворотников; `suspended` не отмечает свежесть |
| `TelemetryControllerFreshnessTest` | 2 | истечение свежести топлива (`FUEL_FRESH_MS = 30_000L`); emit в HUD при истечении оценки и её восстановлении по steady-наблюдению |

### Итог Robolectric-спайка

**Успех, fallback (ручной прогон БД-тестов на эмуляторе) не потребовался.** Зависимость
`org.robolectric:robolectric:4.12.2` и runtime-артефакт
`android-all-instrumented:14-robolectric-10818077-i6` закэшированы локально (Gradle cache и
`%USERPROFILE%\.m2\repository\org\robolectric\android-all-instrumented\14-robolectric-10818077-i6`),
`gradle --offline` исполняет Robolectric-тесты без сети (в Task 1 проверено с `--rerun-tasks`).
На свежей машине для наполнения кэшей нужен один онлайн-прогон. «Бортжурнал» дополнительно открыт
на эмуляторе поверх существующих данных приложения (см. §5).

---

## 4. APK

Сборка скриптом (Windows PowerShell 5.1, `JAVA_HOME` = JDK 17, `C207_GRADLE` = Gradle 8.5):

```
powershell -ExecutionPolicy Bypass -File tools\build-platform-apk.ps1 `
    -PlatformKeyDir "<внешняя папка aosp_key>" `
    -OutFile "E-Coupe-v5.24-foundation-platform.apk"
```

Скрипт напечатал `Platform APK ready.`, код возврата 0; `apksigner verify --print-certs` подтвердил
подпись.

| Параметр | Значение |
|---|---|
| Путь | `D:\GT7\C207Drive\E-Coupe-v5.24-foundation-platform.apk` (корень репозитория, gitignored `*.apk`) |
| Размер | **38 509 136 байт** (пересобран после финальной фикс-волны `54c1753`; первый прогон Task 14 — 38 505 040 байт) |
| SHA-256 APK | `ab0df760a76de1be2c43ca2a56a90921cec46495015b9a7f576e714f06e4444e` (первый прогон Task 14 — `7a4f923f4ab47b2bb24a250f357100d23549b8c5532d3117fd95f5004959cf04`) |
| Сертификат подписанта SHA-256 | `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8` (совпадает с эталоном ГУ) |
| Сертификат DN | `EMAILADDRESS=android@android.com, CN=Android, OU=Android, O=Android, L=Mountain View, ST=California, C=US` |
| versionName / versionCode | `5.24` / `2` |
| minSdk / targetSdk / compileSdk | 34 / 34 / 34 |
| Доп. артефакт | `E-Coupe-v5.24-foundation-platform.apk.idsig` (309 061 байт, gitignored `*.idsig`) |

Проверка скрипта: `tools/build-platform-apk.ps1` не содержит абсолютных путей машины; gradle берётся
из `$env:C207_GRADLE` или PATH, SDK — из `local.properties`/`ANDROID_HOME`, build-tools — старшая
версия в SDK (здесь `34.0.0`) с fallback на `$env:C207_BUILD_TOOLS`, ключи — из `-PlatformKeyDir`
или `$env:C207_PLATFORM_KEY_DIR`. Негативная проверка (без ключей) завершается понятной ошибкой и
кодом 1.

---

## 5. Эмуляторный smoke (`C207_GT7HPro`)

**Итог: PASS.** Эмулятор запущен с `-avd C207_GT7HPro -no-snapshot-save` (AVD: Android 14,
2400×896, 300 dpi, x86_64; ускорение WHPX), загрузился с первой попытки
(`sys.boot_completed = 1`). Все команды выполнялись только к `-s emulator-5554`; постороннее
устройство `192.168.1.92:5555` не затрагивалось.

После финальной фикс-волны пересобранный APK (`ab0df760…`) установлен на тот же `emulator-5554`
повторно: `adb install -r` → **Success**; `am force-stop` + `am start -W` → `LaunchState: COLD`,
`TotalTime: 954 ms`, `pidof = 4723`, `logcat -d -b crash` пуст, `FATAL EXCEPTION|AndroidRuntime`
в main нет, `versionName=5.24`, `versionCode=2`.

| Шаг | Команда / действие | Результат |
|---|---|---|
| Установка | `adb -s emulator-5554 install -r E-Coupe-v5.24-foundation-platform.apk` | `Performing Incremental Install` / `Performing Streamed Install` / **Success**; обновление поверх установленной v5.6 (versionCode 2) с сохранением данных |
| Версия пакета | `dumpsys package com.c207.drive` | `versionName=5.24`, `versionCode=2`, `minSdk=34`, `targetSdk=34` |
| Запуск 1 (холодный) | `am start -W -n com.c207.drive/.MainActivity` | `Status: ok`, `LaunchState: COLD`, `TotalTime: 972 ms`; `pidof` = 3008 |
| Холодный старт 1 после `force-stop` | `logcat -c`; `am force-stop`; `am start -W` | `pidof` после force-stop пуст; `LaunchState: COLD`, `TotalTime: 846 ms`, pid 4025 |
| Холодный старт 2 после `force-stop` | `am force-stop`; `am start -W` | `pidof` после force-stop пуст; `LaunchState: COLD`, `TotalTime: 877 ms`, pid 4122 |
| Crash-буфер | `logcat -d -b crash` после каждого запуска | **пусто** |
| FATAL в main | `logcat -d` фильтр `FATAL EXCEPTION|AndroidRuntime` | **пусто** |
| Процесс | `pidof com.c207.drive` | непусто (4122 на момент завершения проверки) |
| Фокус | `dumpsys window` | `C207TopCommandBar` / `com.c207.drive/.MainActivity` на дисплее C207 |
| Логи приложения | `logcat -d` фильтр `c207|C207` | только безобидные предупреждения `ContextImpl: Calling a method in the system process without a qualified user … IEventServiceBridge.start` (на эмуляторе нет OEM-сервиса EventCenter) |

### Проверенные экраны

- **Главный экран (home cockpit):** Top Command Bar (`Приложения`, `Сцена`, часы, `COMAND`,
  `Управление`, `E COUPÉ`), зона навигации (Яндекс Навигатор), медиа-зона («Яндекс Музыка»), зона
  авто (спидометр 0 км/ч, арт E-Coupé, «БОРТЖУРНАЛ >»). После повторного холодного запуска
  главный экран отрисовался идентично.
- **Выбор сцены (tap «Сцена»):** `Музыка 100%`, `Навигация 100%`, `Город 70/30`, `Баланс 50/50`,
  `Инфо 50/25/25`, `Настройки`, кнопка закрытия; закрытие работает.
- **Центр «Авто» (tap `E COUPÉ`):** арт автомобиля, дуга тахометра/скорости, «За бортом —»,
  вертикальная кнопка «БОРТЖУРНАЛ», закрытие.
- **Бортжурнал (tap «БОРТЖУРНАЛ»):** оверлей открылся; вкладки `Обзор`, `Текущая`, `История`,
  `Заправки`, `Диагностика`, `0–100`, `ТО и заметки`; «С запуска двигателя» / «Умная поездка»;
  пустое состояние «Двигатель не запущен или данные CAN1 ещё не поступили.»; вкладка «Обзор» —
  8 плиток (пробег, средний расход, АКБ, масло, запас город/трасса, до заправки, свет/часы,
  аналитика, учтённые расходы). БД открылась без ошибок.
- **Настройки:** `Управление` → `Интерфейс` → оверлей настроек, 6 вкладок. Вкладка **«Автомобиль»**
  содержит новую кнопку `btnSteeringThreshold` рядом с `btnToggleWheelArtwork`:
  - исходно `Порог поворота руля: 15°` и `Поворот колёс: вкл (15°)`;
  - tap по `btnSteeringThreshold` → `Порог поворота руля: 20°` и `Поворот колёс: вкл (20°)`;
  - ещё 5 tap'ов (20→25→30→45→10→15) → снова `15°` (настройка возвращена к значению по умолчанию);
  - вкладка **«Оформление»** содержит предпросмотр темы, `Тема · Modern`, `Режим · Ночь`,
    `Анимации · Полные`, `Применить`, `Акцент · Шампань` (кнопки порога руля на ней нет — см. §6).

### Скриншоты

Папка (вне репозитория, по решению контроллера — чтобы `git status` оставался чистым):
**`D:\GT7\pass5_final\foundation_v524_screens\`**

| Файл | Экран |
|---|---|
| `01_home.png` | Главный экран (home cockpit) после установки |
| `02_scene_picker.png` | Выбор сцены («Сцена») |
| `03_vehicle_center.png` | Центр «Авто» (`E COUPÉ`) |
| `04_board_journal.png` | Бортжурнал, вкладка «Текущая» |
| `04b_board_journal_overview.png` | Бортжурнал, вкладка «Обзор» |
| `05_settings_car_steering_threshold_15.png` | Настройки → «Автомобиль»: `btnSteeringThreshold` = 15° |
| `05a_settings_appearance_tab.png` | Настройки → «Оформление» (для сверки: кнопки порога руля здесь нет) |
| `06_settings_car_steering_threshold_after_tap.png` | Настройки → «Автомобиль» после tap: порог 20° |
| `07_home_after_restart.png` | Главный экран после `force-stop` + повторного запуска |

---

## 6. Отклонения, ограничения и примечания

- **Финальная фикс-волна после whole-branch ревью.** Финальное ревью (`8cda715..3a40bf1`) дало
  вердикт «With fixes» с 2 Important: (1) истечение свежести топлива очищало репозиторий, но не
  обновляло HUD; (2) sticky-решение `BootStartDetector` переразмечало `startedAfterBootDelay = true`
  у следующих поездок в той же ACC-сессии. Исправлено: `8b0ba2a` (emit в HUD на переходе оценки при
  истечении/восстановлении; `TelemetryControllerFreshnessTest` — 2 теста) и `48831b5` + `54c1753`
  (`BootStartGate`: одноразовая отметка + перевзвод на OFF/ACC, `BootStartGateTest` — 3 теста;
  заметка в `BoardJournalOverlay` читает флаг показываемой поездки). Scoped re-review фикс-волны:
  все находки ADDRESSED, новых Critical/Important нет. Полный прогон после фиксов: 49 suites /
  261 tests / 0 failures.
- **Откат на v5.23 при БД v5.** Открытие `c207_journal.db` версии 5 сборкой v5.23 (DB v4) приведёт к
  `SQLiteOpenHelper` onDowngrade-исключению; журнал в этой сборке будет недоступен до очистки данных
  приложения или повторной установки v5.24. Осознанно: `versionCode = 2` сохранён по требованию
  владельца для отката установки; поведение унаследовано от прежних повышений `DB_VERSION`.
- **Расположение кнопки порога руля.** В плане/задаче указано «Настройки → Оформление», но Task 10
  разместил `btnSteeringThreshold` рядом с `btnToggleWheelArtwork` в `settingsPageCar` — это вкладка
  **«Автомобиль»**. Кнопка работает и проверена там (15° → 20° → … → 15°); скриншоты обеих вкладок
  приложены. Код и разметка не менялись.
- **Robolectric-кэш.** Полностью офлайновый прогон работает на этой машине; на свежей машине нужен
  один онлайн-прогон для загрузки `robolectric:4.12.2` и `android-all-instrumented` (см. §3).
- **Эмулятор без CAN1/OEM.** На эмуляторе нет реального CAN1, EventCenter, медиа-сессий Яндекс.Музыки
  и системных прав ГУ; живое поведение поворотников, климата, запаса хода, плашек, пробуждения музыки,
  VIN и бортжурнала по CAN проверяется только юнит-тестами и вынесено в список «требует машины» (§7).
- **Без изменения поведения на ГУ.** `versionCode = 2` сохранён; `minSdk/targetSdk/compileSdk = 34`;
  системные разделы не затрагивались; приватность VIN соблюдена (в тестах только синтетические VIN и
  маска `WDD…237426`).
- **Мелкие решения по ходу задач** (зафиксированы в отчётах задач): Task 2 — `generation` захватывается
  до `schedule`, чтобы `reset()` реально отменял старый flush; Task 5 — в тесте `distanceKm` 0.1/0.3
  при `endOdoKm` 100.1/100.3 (арифметическая опечатка брифа); Task 7 — декодирование `rangeEst=1`
  через `int(...) == 1` и `fuelExpiryRunnable` как `object : Runnable`; Task 8 — `0x80.toByte()` в
  тесте и центр «Обогрев» только по заводским данным (CAN `0x007` задний обогрев остаётся в плашках);
  Task 11 — добавлен decoy-тест с decoy раньше точного элемента для настоящего RED.
- **Скриншоты вне репозитория.** `D:\GT7\pass5_final\foundation_v524_screens\` — по решению
  контроллера (в брифе было `screenshots_foundation/` в репозитории). APK и `.idsig` в корне
  игнорируются git и не коммитились.
- **Эмулятор оставлен запущенным** (`emulator-5554`, процесс `emulator`/`qemu-system-x86_64`) на
  момент завершения задачи; запуск был с `-no-snapshot-save`, состояние AVD не перезаписывалось.
- Во время исследования UI случайный tap по зоне навигации открыл диалог Яндекс Навигатора
  «Road events / Sign in» (стороннее приложение); закрыт кнопкой «Not now», на C207 Drive не влияет.

---

## 7. Открытые блокеры

**Нет.** Эмулятор загрузился с первой попытки, установка и холодный/тёплый запуск прошли,
`logcat -b crash` пуст, процесс жив, ключевые экраны и новая кнопка порога руля проверены.

---

## 8. Что осталось проверить на машине (car-only)

- Установка и запуск на ГУ (нужен туннель до `172.16.6.2:5555`): `adb install -r`,
  `cmd notification allow_listener com.c207.drive/com.c207.drive.media.MusicNotificationListener`,
  `am start -n com.c207.drive/.MainActivity`; `android.uid.system` и права манифеста.
- Реальный CAN1: устойчивые одинаковые `0x045` (мигание) и `0x10c` (запас хода); погасание мигания
  после >3 с пропадания `0x045` и возобновление после возврата; rejected доставка при отсутствии
  ownership/ACC-сне не съедает фронт; первый такой же кадр после возврата ownership доставляется.
- ECO Start/Stop на реальном авто: остановка в D при ignition ON и перезапуск без CRANK — одна
  поездка/один умный маршрут, без начисления топлива/моточасов/времени в движении; отложенный старт
  после реального boot; тормоз (`0x0001/0x0388/0x041f`, `0x007`, HOLD; `0x010c` в D не педаль).
- Запас хода: приоритет live avg → learned → default, `~` и «оценка N л/100»; исчезновение оценки
  после 30 с без топлива; оценка переживает перезапуск процесса как `trip_cache_estimate`.
- Климат: оба ниббла `0x00bb`, `maxDefrost` из `0x020b`, приоритет ZONE над SYNC/DUAL, AUTO, вентилятор
  0..12, заводской фолбэк, подписи направлений; центр «Обогрев» — заводской.
- Плашки HUD на живых сигналах: без `S/M`, `E` только в экономичном режиме, `ECO Start/Stop`,
  `Дворники AUTO 1..4`, `HOLD`/`Тормоз`/`Стоп-сигналы`, без отладочных плашек.
- Арт: `mirrors_folded`, `brake`, порог руля 10..45 с сохранением после перезапуска.
- Медиа: пробуждение Яндекс.Музыки без активной сессии (targeted PLAY → при таймауте один global
  PLAY), без двойного запуска/чужого плеера, таймауты 1500 мс, `eventcenter` не музыка, повторные
  нажатия игнорируются; фоновое воспроизведение на ГУ.
- VIN: сборка 2→0→1 ≤500 мс, отбрасывание неполной группы >500 мс, только маска `WDD…237426`
  в состоянии/логах/диагностике.
- Бортжурнал на реальной БД: обновление v4→v5 без потери поездок, восстановление v4-бэкапа
  (`started_after_boot_delay = 0`), сид/ремонт истории с точным именем `Моторное масло и фильтр`
  на уже засеянном устройстве, экспорт дампа/бэкапа, `learnedL100` из реальной истории.
- Настройки: экспорт/импорт `Download/c207_settings_backup.json` (схемы 1..4), откат хост-импорта,
  импорт никогда не включает `wifiAdbAutoStart`.
- Оболочка/окна на ГУ: порядок окон и z-order, freeform-fallback и VD-режим, жесты, фокус,
  DPAD/крутилка, OEM-камера/COMAND, системный приоритет и ACC-сон.
- Вне рамок фазы (не-цели): CAN2/CAN3 дамп (решение владельца №1), заднее водительское стекло при
  обоих открытых, кнопки руля, физические ACC/360/HOLD/HFP/55 Гц, калибровка вентилятора/климата,
  RIFE, левый профиль, новые экраны.
