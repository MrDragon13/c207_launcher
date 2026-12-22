# C207 Drive — Foundation Burn-Down (Phase B) — Design

**Дата:** 2026-12-22
**База:** ветка `v3-living-cockpit`, HEAD `83db997` (v5.23 oilfix), 173 JVM-теста зелёные, дерево чистое (кроме 4 неотслеживаемых md-логов в `docs/`).
**Статус:** проект; вариант B («burn-down + умеренная архитектурная чистка») выбран владельцем 22.12.2026.

---

## 1. Зачем

Доступ к ГУ сейчас заблокирован (нет WireGuard-туннеля до `172.16.6.2:5555`), а в коде остались
P1-замечания ревью `E-Coupe-v5.23-full-review.md`, которые проверяются без машины, и накопленный
техдолг. Начинать дальнейшее развитие (RIFE, левый профиль, новые экраны) поверх этого — строить на
песке: часть логики живёт в 5631-строчном `MainActivity` без юнит-тестов, БД-миграции не покрыты
исполняемыми тестами, сборка APK с platform-подписью делается вручную.

Цель фазы — **закрыть всё, что честно закрывается без машины, и оставить после себя проверяемый
фундамент**, не меняя ничего из проверенного на ГУ поведения и не трогая системные разделы.

## 2. Цели, не-цели, анти-цели

### Цели
1. Закрыть оставшиеся P1 ревью CX (№5, 6, 7, 8, 9, 12, 13, 14, 15) и Minor-замечания (№1 VIN, №4 имя
   масляного сервиса) с тестами на каждый пункт и проверкой визуального на эмуляторе.
2. Техдолг:
   - вынести соответствующую логику из `MainActivity` в самостоятельные чистые классы с JVM-тестами
     (доставка CAN, мигание, media-wake, климат, плашки статуса, запас хода, слои арта);
   - Robolectric-тесты для SQLite-миграций `BoardJournalDb` и импорта/бэкапа настроек (если спайк
     пройдёт; иначе — JVM + ручной прогон на эмуляторе, что фиксируется в `ARCHITECTURE.md`);
   - удалить мёртвый код (`NavigationHost.kt`, `TelemetryResolver.kt`, `DisplayMetricsCalculator.kt`
     с их тестами) — проверено grep'ом: в проде не используются;
   - привести корневые файлы пакета `com.c207.drive` в логичные подпакеты (точечно, без переписывания
     архитектуры);
   - воспроизводимая сборка platform-подписанного APK скриптом `tools/build-platform-apk.ps1`
     (ключи не в репозитории);
   - `docs/ARCHITECTURE.md` (слои, потоки данных, как тестировать, как собирать) и коммит канонических
     логов `docs/PROJECT_LOG_*.md`;
   - финальная сборка `E-Coupe-v5.24-foundation-platform.apk` + эмуляторный smoke и отчёт.
3. Сохранить все решения владельца и подтверждённые на ГУ факты: VD-режим по умолчанию, Freeform
   fallback, правила качества сигналов, приватность VIN (только маска), `versionCode = 2`.

### Не-цели (в этой фазе не делаем)
- Установка и проверка на ГУ (нужен туннель), CAN2/CAN3 дамп (решение владельца №1), проверка
  заднего водительского стекла при обоих открытых, кнопки руля, физические ACC/360/HOLD/HFP/55 Гц,
  реальная калибровка вентилятора/климата.
- Новые фичи: RIFE, левый профиль, новые экраны/сцены, изменения навигации/окон.
- Переписывание `MainActivity` на фрагменты/MVVM/новую архитектуру.
- Robolectric -> androidTest/Espresso и автотесты UI (эмулятор используется как площадка для
  сценарного smoke, а не для инструментального CI).
- Изменение `versionCode` (остаётся 2 для отката), изменение `minSdk/targetSdk` (34).

### Анти-цели (признак провала)
- Симптоматический фикс вместо устранения причины (например, ещё один таймаут вместо подтверждения
  доставки кадров).
- Новые TTL/эвристики на удерживаемых CAN-значениях сверх явно оговорённых (свежесть источника
  поворотников для *анимации* и свежесть топлива для *оценки* запаса хода).
- Ломать работающее на ГУ поведение (порядок окон, жесты, VD, фокус, медиа, бэкапы).
- Зависимости, после установки которых `gradle --offline` перестаёт работать (всё скачанное должно
  кэшироваться Gradle).
- Полный VIN/ключи в коде, логах, тестах, коммитах.

## 3. Ограничения и среда

- Kotlin 1.9.22, AGP 8.2.2, Gradle 8.5, JDK 17, `compileSdk/targetSdk/minSdk = 34`; зависимости:
  `androidx.core:core-ktx:1.12.0`, `androidx.appcompat:appcompat:1.6.1`, JUnit 4.13.2.
- Сборка/тесты: `gradle --offline testDebugUnitTest assembleDebug` (JDK/Gradle/SDK — локальные пути;
  SDK указан в `local.properties`). Maven Central и `dl.google.com` с машины доступны (проверено
  HTTP 200), поэтому Robolectric можно скачать один раз; потом всё должно работать `--offline`.
- AVD `C207_GT7HPro` (2400×896, 300 dpi, Android 14) доступен для визуальной проверки.
- Правила проекта: TDD (красный тест → код → зелёный), один коммит на задачу, тесты JUnit 4,
  комментарии/KDoc в стиле существующего кода, сообщения коммитов на английском как в истории.
- Приватность: полный VIN никогда не попадает в состояние, логи, диагностику, исходники и тесты;
  только маска `WDD…237426` и SHA-256-сверка. В новых тестах — только вымышленный VIN.
- Запрещены любые операции с разделами `/system`, `/vendor`, SystemUI, boot, super, vbmeta; фаза
  полностью в коде приложения.
- `android.uid.system`, права манифеста, компоненты (кроме пути перенесённого
  `MusicNotificationListener`) не меняются.
- Ответственность GCSE/огонь: `git status` на старте чистый; не смешивать чужие изменения с задачей.

## 4. Подходы

- **A. Точечный burn-down** — только 9 пунктов + минимальные выносы. Риск минимальный, но
  `MainActivity` и тестовая инфраструктура не меняются; фундамент слабый.
- **B. Burn-down + умеренная архитектурная чистка (выбран).** Каждый чинимый пункт выносит свою
  логику из `MainActivity` в чистый класс с тестами; отдельно тестовая инфраструктура (Robolectric-
  спайк), порядок в пакетах, удаление мёртвого кода, скрипт сборки, документация. Без переписывания
  Activity целиком.
- **C. Глубокая перестройка Activity** — отклонён: нет инструментальных тестов на реальном ГУ,
  высокий риск регрессии в проверенном функционале.

## 5. Решения по направлениям

Общий принцип: чистая логика — в новых pure-Kotlin классах без `android.*` (кроме адаптеров), ввод/
вывод через маленькие data-классы и колбэки; `MainActivity` остаётся клеем (view binding, handlers,
side effects). Новые классы сразу кладутся в целевые пакеты; перенос старых корневых файлов — в
конце фазы.

### 5.1 Контракт доставки CAN1 (`McuLogObserver`) — P1 №5

**Корень:** urgent-кадр (смена поворотников, фрагменты VIN) помечался доставленным до подтверждения,
`onRawCanBatch` в immediate-ветке игнорирует `Boolean`; при отказе (`false`: нет ownership/ACC-сон)
`delivered` не чистится → после возврата ownership такой же кадр подавляется; observations для
immediate-only кадров не флашатся.

**Решение:**
- Новый `internal class CanFrameCoalescer` в `vehicle/` (single-thread, вызывается на main):
  - `enqueue(id: Int, reading: Reading, timestampMs: Long? = null)`;
  - `pending: LinkedHashMap<Int, Reading>` копится до flush; flush планируется один на окно
    `windowMs = 100L` через инъектируемый `schedule: (delayMs: Long, task: () -> Unit) -> Unit`;
  - `observe: (Map<Int, Reading>, Long?) -> Unit` вызывается на каждом flush со ВСЕМИ pending-кадрами
    (даже если доставка не удалась) и `wheelTimestamp` для `0x203`;
  - `deliver: (Map<Int, Reading>) -> Boolean` получает только изменившиеся относительно
    `delivered` кадры; `delivered` обновляется **только при `true`**; при `false` — ничего не
    обновляется, поэтому следующий кадр (даже с тем же значением) снова попадёт в доставку;
  - urgent: `VinFragment` всегда; `DriverControls` (`0x045`), если `leftBlinker`/`rightBlinker`
    отличаются от `delivered[0x045]`. Urgent вызывает `deliver(mapOf(id to reading))` немедленно, но
    остаётся в `pending` до планового flush (для observations); при успехе попадает в `delivered` и
    flush его не продублирует, при отказе — повторится на flush/следующем кадре;
  - `reset()`: поколение инкрементируется, карты чистятся; запланированный flush старого поколения —
    no-op.
- **Свежесть источника идёт по observation-потоку, а не по `deliver`.** Потребители, которым важен
  сам факт приёма кадра (свежесть `0x045` для мигания, свежесть `0x10c` для оценки запаса хода),
  получают его через `observe`, который на каждом flush отдаёт ВСЕ pending-кадры, включая равные
  предыдущему; дедуп `deliver` остаётся только про доставку изменившихся значений. Это важно, т.к.
  в реальных логах постоянные `0x045`/`0x10c` декодируются в одинаковые `Reading` кадр за кадром.
- `McuLogObserver` сохраняет публичный контракт конструктора и логику чтения `logcat`; создаёт
  coalescer на сессию, `enqueue` вызывается на main, высокочастотные wheel-скорости (`0x203`)
  остаются как есть.
- Тесты (`CanFrameCoalescerTest`): окно/коалесинг, дедуп равных значений, immediate-доставка
  поворотника, отказ immediate → повтор на следующем кадре, отказ батча → повтор, F→T→F все фронты,
  VIN-фрагменты по одному ID не затирают друг друга, reset отменяет старый flush, wheelTimestamp.

### 5.2 Жизненный цикл мигания поворотников (`BlinkerAnimator`) — P1 №6

**Корень:** `MainActivity` крутит вечный `blinkerTick` по последнему состоянию; без свежих кадров
CAN/на скрытых поверхностях продолжает мигать; фаза не сбрасывается при смене стороны.

**Решение:**
- Новый `internal class BlinkerAnimator` в `ui/` (pure Kotlin, время передаётся параметром):
  - вход: `left: Boolean, right: Boolean, sourceFresh: Boolean, eligible: Boolean, nowMs: Long,
    halfPeriodMs: Long`;
  - выход `BlinkFrame(visualLeft: Boolean, visualRight: Boolean, nextToggleInMs: Long?)`;
  - мигает только при `sourceFresh && eligible && (left || right)`; первый полупериод — «вкл»
    (немедленный первый кадр), далее переключение каждые `halfPeriodMs` по времени (не по тикам);
    при смене набора сторон или старте мигания фаза начинается заново с «вкл»; оба поворотника
    мигают в фазе; `stop()` и невыполнение условий → оба `false`, `nextToggleInMs = null`.
- Свежесть источника: постоянные кадры `0x045` (в них меняется только неиспользуемый счётчик, и
  `Reading.DriverControls` часто равен предыдущему) не проходят `deliver`-дедуп, поэтому приём
  считается по observation-потоку. `TelemetryController.onRawCanObserved(frames, nowMs)` вызывается
  из `MainActivity.onRawCanObservation`, когда поток принадлежит нам; при наличии
  `Reading.DriverControls` зовёт `VehicleStateRepository.noteDriverControlsObserved(nowMs)` (время
  последнего приёма; сбрасывается в `resetVehicleReadings`, не участвует в `equals` состояния,
  чтобы не гонять полный рендер HUD на ~9 Гц). TTL
  `VehicleStateRepository.TURN_SIGNAL_SOURCE_FRESH_MS = 3000L` (наблюдённая частота `0x045` ~9 Гц,
  3 с — консервативный запас). `TelemetryController.turnSignalObservedAtMs` читает репозиторий.
- `eligible = cockpitResumed && !windowChangesSuspended && !accSleeping`.
- `MainActivity`: удалить `blinkerActive/blinkerPhaseOn/blinkerTick`; в `renderVehicleState` и в тике
  вызывать `BlinkerAnimator`, планировать следующий тик через `snapBackHandler` на
  `nextToggleInMs`; `vehicleArtworkRenderer.update` получает `status.copy(leftTurn/rightTurn =
  visual)`; `onStop`/`onPause` и `applySystemPriority` при уходе в suspended/ACC останавливают и
  гасят картинку; `carTelemetryOverlay` получает исходный `status`.
- Тесты (`BlinkerAnimatorTest`): первый кадр вкл; переключение по времени; смена стороны — сброс
  фазы; stale/неeligible/stop → выключено и без планирования; оба поворотника синхронны; кламп
  `halfPeriodMs >= 1`. `VehicleStateRepositoryTest`: DriverControls обновляет время, reset обнуляет.

### 5.3 Фоновое пробуждение музыки (`MediaWakePlanner`) — P1 №7

**Корень:** `MediaSessionController.wakeMusicInBackground` шлёт и package-broadcast, и глобальный
`dispatchMediaKeyEvent`; возможен двойной запуск/чужой плеер, без подтверждения.

**Решение:** один подтверждённый путь с таймаутами и дедупликацией.
- Новый `internal class MediaWakePlanner` в `media/` (pure Kotlin, время/шины — снаружи):
  - фазы: `IDLE → WAIT_TARGET_SESSION → WAIT_GLOBAL_SESSION → DONE`;
  - `start(targetInstalled: Boolean, nowMs: Long): List<WakeAction>`:
    - если уже pending — пусто (защита от повторного нажатия);
    - если target не установлен — сразу `SEND_GLOBAL_PLAY` (фаза `WAIT_GLOBAL_SESSION`);
    - иначе `SEND_TARGETED_PLAY` (package-scoped `ACTION_MEDIA_BUTTON` PLAY, down/up) и ожидание
      1500 мс;
  - `onSessionsChanged(packages: List<String>, nowMs: Long): List<WakeAction>`:
    - в `WAIT_TARGET_SESSION` появление target-пакета → `DONE`;
    - в `WAIT_GLOBAL_SESSION` появление любого «музыкального» пакета (`MediaSessionMapper`
      priority: `ru.yandex.music`, `com.szchoiceway.musicplayer`, `com.google.android.youtube`;
      `eventcenter` игнорируется) → `DONE`;
  - `onTimeout(nowMs: Long)`: из `WAIT_TARGET_SESSION` → `SEND_GLOBAL_PLAY` (один раз, фаза
    `WAIT_GLOBAL_SESSION`); из `WAIT_GLOBAL_SESSION` → `DONE`;
  - `cancel()` / `isPending()`.
  - `WAIT_GLOBAL_SESSION` имеет тот же таймаут 1500 мс: контроллер после каждого действия
    `SEND_*` перевзводит один `Handler.postDelayed(onTimeout, 1500)` (снимает при `DONE`/`cancel`/
    `stop`); `onTimeout` в глобальной фазе → `DONE`, так что «зависшего» pending не бывает и
    следующее нажатие снова работает.
- `MediaSessionController`: при отсутствии активного контроллера `play()/togglePlayPause()` вызывают
  планировщик и исполняют действия через private-адаптеры (broadcast в пакет, глобальный
  `AudioManager.dispatchMediaKeyEvent`, `Handler.postDelayed`);
  `sessionsListener`/`bindBestController` передают список активных пакетов. Существующие
  `next/prev/like/seek` и работа с активной сессией не меняются. Пакет по умолчанию —
  `ru.yandex.music` (как сейчас).
- Тесты (`MediaWakePlannerTest`): успех по targeted-сессии (без global); таймаут → один global;
  появление сессии на global-фазе завершает; таймаут глобальной фазы завершает (следующий `start`
  снова работает); повторные нажатия игнорируются; пакет не установлен → сразу global; чужие сессии
  не завершают целевую фазу; после DONE можно начать заново. На эмуляторе — smoke (логи/поведение
  без двойного dispatch).

### 5.4 Бортжурнал: фазы двигателя, ECO Start/Stop, задержанный старт, тормоз — P1 №8, №12

**Корень:** `TripAggregator` завершает поездку при `rpm <= 150`, поэтому ECO Start/Stop (RPM=0 в D
на светофоре при ignition ON) режет поездку; `SmartJourneyTracker` считает это остановкой;
`startedAfterBootDelay` — эвристика только по первому сэмплу (без RPM в первом батче теряется),
не пишется в `TripRecord`; механическая педаль тормоза декодируется из `0x010c` (`Fuel.brakePressed`),
но в репозиторий не попадает.

**Решение:**
- Новый `internal object EnginePhaseResolver` в `journal/`:
  - `enum class EnginePhase { OFF, ACC, CRANK, RUNNING, IDLE_STOP, STOPPED, UNKNOWN }`;
  - `resolve(ignition: String?, rpm: Int?, speedKmh: Float?): EnginePhase`:
    - `ignition` ∈ OFF/ACC/CRANK → соответствующая фаза;
    - иначе: `rpm != null && rpm > 150` → `RUNNING`;
    - `rpm != null && rpm <= 150`: `ignition == "ON"` и `speed < 1` (или speed == null) →
      `IDLE_STOP`; иначе → `STOPPED`;
    - `rpm == null` → `UNKNOWN`.
- `TripAggregator.onSample(..., ignition: String? = null)` (новый последний параметр со значением по
  умолчанию — старые тесты совместимы):
  - активная поездка: `IDLE_STOP` и `UNKNOWN` → заморозка (ничего не накапливаем, не завершаем,
    `lastTickMs = 0`; любой не-`RUNNING` кадр обнуляет `lastTickMs`, чтобы после паузы/дропа `dtSec`
    не включал пропуск);
  - `RUNNING` → обычное накопление (после заморозки первый `dtSec = 0`);
  - `OFF/ACC/CRANK/STOPPED` → завершение поездки `snapshot(endedAtMs = lastActiveSampleMs)` (как
    раньше для `rpm <= 150` без ECO-контекста; `STOPPED` — заглох на ходу);
  - старт новой поездки — только при `phase == RUNNING` (старое условие «`rpm > 150 || speed > 1`»
    больше не стартует поездку от одной скорости; `UNKNOWN` без `rpm` не стартует и не завершает).
- `SmartJourneyTracker.onSample(..., idleStop: Boolean = false)`: при `idleStop` (и только при нём,
  без обычного `engineRunning`) маршрут остаётся живым: `lastActiveAtMs`/`lastTickMs`/`lastOdoKm`/
  `lastFuelL` обновляются, `engineWasOff = false`, но **`drivingSec`, дистанция, топливо, `stopCount`,
  `stopSec` и `segmentCount` не меняются** — стоянка с заглушённым мотором не считается ни ездой, ни
  остановкой.
- `BoardJournalService`: вычисляет `phase = EnginePhaseResolver.resolve(ignition, rpm, speedKmh)`;
  `engineHours` и beam/fog часы — только `phase == RUNNING`; `smartJourney.onSample(...,
  idleStop = phase == IDLE_STOP)`; `tripAggregator.onSample(..., ignition = ignition)`.
- **Тормоз:** единая механическая педаль `brakePedalCan1` уже сводится `applyMultiSource` из
  `0x0001.b1&0x02`, `0x0388.b0&0x10`, `0x041f.b5&0x80`; `brakeActive` — стоп-сигналы
  `0x007.b2&0x02`; `holdActive` — HOLD отдельно. `Fuel.brakePressed` (`0x010c.b0&1`) в педаль **не
  подмешивать**: в D/R бит всегда 1 (`D 0x21`, `R 0x49`), пригоден только как диагностика P/P+тормоз;
  это поведение закрепляется тестом (кадр `0x10c` в D не выставляет `brakePedalCan1`). Семантика в
  HUD — в задаче 5.7.
- **Задержанный старт:** новый `internal class BootStartDetector` в `journal/`:
  - `enum class StartObservation { UNDECIDED, NORMAL_START, STARTED_AFTER_BOOT }`;
  - `onSample(nowMs: Long, ignition: String?, rpm: Int?, speedKmh: Float?): StartObservation`;
    `reset()`;
  - если до первого подтверждённого пуска наблюдалась любая фаза OFF/ACC/CRANK → `NORMAL_START`
    (решение принимается при первом `RUNNING`);
  - если `RUNNING` держится непрерывно `CONFIRM_MS = 3000L` без предшествующих OFF/ACC/CRANK →
    `STARTED_AFTER_BOOT`; прерывание `RUNNING` до подтверждения сбрасывает таймер;
  - решение принимается один раз за процесс; `reset()` при ACC-сне.
- `TripRecord` получает поле `startedAfterBootDelay: Boolean = false`; `TripAggregator` —
  `markBootDelayedStart()`, которое выставляет флаг активной поездке (snapshot/finish/restore его
  сохраняют). `BoardJournalService` при решении детектора зовёт `tripAggregator.markBootDelayedStart()`,
  если поездка активна, и обновляет `JournalSummarySnapshot.startedAfterBootDelay`.
- БД: `DB_VERSION = 5`, `ALTER TABLE trips ADD COLUMN started_after_boot_delay INTEGER NOT NULL
  DEFAULT 0`; `toValues`/`toTrip`/`toValues`-сериализация; `restoreBackup` для версий < 5
  подставляет 0; экспорт версии 5.
- Тесты: `EnginePhaseResolverTest` (таблица фаз); `JournalEnginesTest`/`TripAggregatorTest`:
  idle stop не завершает поездку и не копит топливо/моточасы, resume продолжает ту же поездку,
  ignition OFF/ACC/CRANK завершает, STOPPED завершает, SmartJourney не считает idle stop остановкой;
  `BootStartDetectorTest`: уже работает >3 с без prestart → delayed, CRANK в первые 3 с → normal,
  отсутствие RPM в первом батче не мешает, прерывание running сбрасывает, решение однократно;
  `VehicleStateRepositoryTest`: `0x10c` в D (b0=0x21) не выставляет `brakePedalCan1`, а
  `0x0001/0x0388/0x041f` сводятся в один сигнал; Robolectric-тест миграции v4→v5 и бэкап-раундтрипа
  (если спайк прошёл).

### 5.5 Запас хода: происхождение оценки и обучение — P1 №9

**Корень:** `TripFuelTracker` подменяет отсутствие статистики константой 12.5 без пометки; UI
показывает «528 км» как факт; при пропаже кадров топлива `lastObservedFuelLiters` в
`TelemetryController` живёт до ACC; история бортжурнала не используется.

**Решение:**
- `TripFuelTracker`:
  - `update(odometerKm, fuelLiters, learnedL100: Float? = null)`;
  - `Snapshot` добавляет `rangeBasisL100: Float?` и `rangeSource: RangeSource?`
    (`LIVE_TRIP_AVG`, `LEARNED_HISTORY`, `DEFAULT_ESTIMATE`); выбор базовой линии:
    живой средний расход текущей поездки (≥10 км, ≥1 л, 3..35) → иначе выученный baseline (3..35)
    → иначе `DEFAULT_L100 = 12.5f` (помечен `DEFAULT_ESTIMATE`); запас считается только при
    известном уровне топлива (иначе `null`).
- Новый `internal object JournalConsumptionBaseline` в `journal/`:
  `estimate(trips: List<TripRecord>, nowMs: Long): Float?` — вход только завершённые поездки
  (`endedAtMs != null`), активная поездка исключается вызывающим (`db.queryTripsForRegression(200)
  .filter { it.id != activeTripId }`); учитываются `distanceKm >= 10` и `avgL100 in 3..35`; возраст
  считается от `startedAtMs`: `<= 30` дней — вес 2.0, `31..90` дней — вес 1.0, старше — отбрасываются;
  средневзвешенное по `distanceKm * weight`; принимать только если суммарный (взвешенный) пробег
  ≥ 200 км; иначе `null`.
- `JournalSummarySnapshot.learnedL100: Float?`; `BoardJournalService.refreshSnapshotLocked` считает
  его по `db.queryTripsForRegression(200).filter { it.id != activeTripId }`.
- `TelemetryController`: свежесть топлива тоже идёт по observation-потоку (постоянные одинаковые кадры
  `0x10c` не проходят `deliver`). `onRawCanObserved(frames, nowMs)`: на каждом `Reading.Fuel` c
  `liters` обновляет `lastObservedFuelLiters` и `lastFuelObservedAtMs`, перевзводит
  `fuelExpiryRunnable` на `FUEL_FRESH_MS = 30_000L` (снимает в `stop/setAccSleeping`; при срабатывании
  вызывает `syncTripFuelStats()`, если топливо уже протухло); `syncTripFuelStats` передаёт топливо
  только при `now - lastFuelObservedAtMs <= FUEL_FRESH_MS` и при `suspended == false`, иначе `null`
  (оценка запаса исчезает, пока топливо снова не придёт); `learnedL100` берёт из
  `boardJournalService?.currentSnapshot()?.learnedL100`.
- `VehicleState`: `onTripFuelMetrics(..., rangeBasisL100: Float? = null)`; новое
  `rangeBasisL100: VehicleSignal<Float>` (source `c207_trip_calc`, PROVISIONAL);
  `VehicleStatus.from` добавляет `rangeKmIsEstimate: Boolean` (`true`, когда source `rangeKm` —
  `c207_trip_calc` или `trip_cache_estimate`; OEM `zxw_8902_range` и прочие — `false`) и
  `rangeBasisL100: Float?`.
- **Провенанс переживает кэш:** `VehicleTripCache.encode` пишет `rangeEst` и `rangeBasis`;
  `restoreSnapshot` при `snapshot.rangeKmIsEstimate` восстанавливает `rangeKm` с source
  `"trip_cache_estimate"` и восстанавливает `rangeBasisL100`; `onTripFuelMetrics(null)` чистит и
  `c207_trip_calc`, и `trip_cache_estimate`. Так оценка не превращается в «точное» число после
  перезапуска.
- Презентация: pure-функция `rangeLabel(km: Int, estimated: Boolean)` (в `ui/`) → `"~$km км"` для
  оценки, `"$km км"` для OEM-запаса. Применяется в строке питания zone3, mini-виджете
  (`MiniCockpitWidgetView.State.rangeEstimated`) и gauge (`SportCockpitView` — `"~$it км"` в
  метрике/сводке); в диагностике — source и basis. Подпись «оценка» в деталях/диагностике:
  `оценка ${basis} л/100`.
- Тесты: дополнить `TripFuelTrackerTest`: live avg приоритетнее learned; learned приоритетнее
  default; default помечен; без топлива range null; 66 л / 12.5 → 528;
  `JournalConsumptionBaselineTest`: веса 30/90 дней по `startedAtMs`, порог 200 км, фильтрация
  мусора/незавершённых; `VehicleTripCacheTest`: оценка/базис переживают encode/restore, OEM-запас
  остаётся не-оценкой; `RealCanLogReplayTest` не ломается; Robolectric: `learnedL100` из БД-снимка
  (если спайк прошёл).

### 5.6 Климат: единая модель двух сторон — P1 №14

**Корень:** `0x00bb.b0` несёт два ниббла направлений, берётся только старший; `0x020b.maxDefrost`
теряется; в UI одновременно возможны `SYNC`/`DUAL` (заводской `0x1C`) и `ZONE` (`0x00bc`); `AUTO`
приходит из двух источников и не сводится; `pbClimateFan.max = 5` в центре против `max = 12` в
полосе — крайние уровни режутся.

**Решение:**
- Декодер `ClimateAirflow`: `driverDirCode: Int` (старший ниббл), `passengerDirCode: Int` (младший
  ниббл), `autoOn`, `maxDefrost`.
- `VehicleState`: `climateDirCode` (водитель) + новое `climatePassengerDirCode`;
  `frontDefrost` (MAX) обновляется через `applyMultiSource` из `0x00bb.maxDefrost` и
  `0x020b.maxDefrost` (суффиксы `_0x00bb`, `_0x020b`); `climateAutoCan1` — как сейчас
  (`_0x00bb`, `_0x020b`); сетпоинты — как сейчас.
- `VehicleStatus`: добавляет `climatePassengerDirCode`.
- Новый `ui/climate/ClimateComposer.kt` (pure):
  - `data class ClimateCanInput(driverDirCode, passengerDirCode, autoOn, maxDefrost, zoneSplit,
    driverSetpointC, passengerSetpointC)`;
  - `data class CombinedClimate(available, powerOn, acOn, ecoOn, recircOn, rearDefrost, autoOn,
    maxDefrost, zoneMode, driverTemp, passengerTemp, driverAirflowLabel, passengerAirflowLabel,
    fanLevel, fanMax, fanSidesDiffer, ...)`;
  - `enum class ZoneMode { NONE, ZONE, SYNC, DUAL, UNKNOWN }`: CAN `zoneSplit == true` → `ZONE`;
    `== false` → `DUAL` если заводской `dualOn == true`, иначе `SYNC` если `sync == true`, иначе
    `NONE`; CAN `null` → заводской фолбэк; `ZONE` никогда не показывается вместе с `SYNC/DUAL`;
  - `autoOn` = CAN `autoOn || factory.autoOn || factory.fanAuto || factory.rightFanAuto` (при null
    все — `null`/`false`); `maxDefrost` = CAN `maxDefrost || factory.frontDefrost`;
  - температуры: заводские `leftTempC/rightTempC` + `leftLimit/rightLimit`, если есть; иначе CAN
    сетпоинты (`%.0f°`);
  - направления: из CAN-кодов (карта `0x1 Стекло · Лицо`, `0x3 Стекло · Лицо · Ноги`,
    `0x5 Стекло · Ноги`, `0x6 Ноги`, `0x8 Лицо · Ноги`, `0x9 Лицо`, `0xC Стекло`) раздельно для
    водителя и пассажира; фолбэк — битовая маска заводского `airflowMode/rightAirflowMode`;
  - вентилятор: сырые уровни `0..12` сохраняются как есть (санитайзер не менять); оба
    `ProgressBar` в разметке переводятся на `max = 12`; `fanSidesDiffer` — если правый уровень
    отличается; подпись `Вент. n`.
- `MainActivity`: `renderVehicleState` в обеих зонах (zone3-полоса и центр «Автомобиль») использует
  `CombinedClimate` вместо `verifiedClim`/`status.climate*`; показ полосы — если `combined.available`
  (заводской verified ИЛИ любые CAN-сигналы климата). Диагностика показывает сырьё как раньше.
- Тесты: декодер `0x00bb` (нибблы), репозиторий (пассажирский код, `maxDefrost` из `0x020b`,
  `brake` не трогаем), `ClimateComposerTest`: мерж AUTO/MAX, конфликт ZONE/SYNC/DUAL во всех
  комбинациях, фолбэк на заводские, раздельные направления/сетпоинты, `fanMax == 12`, подписи.

### 5.7 Правдивые плашки статуса — P1 №15

**Корень:** `MainActivity` формирует список плашек инлайном; `S/M` выводится при любом
`economyMode == false` (включая режим A); `ECO Stop` читается как «двигатель остановлен», хотя это
включённая функция; дворники 1–4 подписаны как скорость, хотя это AUTO-ступени; отладочные
`Тормоз CAN1`, `Передача …`, `Клим. …` засоряют HUD.

**Решение:** новый `ui/VehicleStatusChips.kt`:
- `data class StatusChip(val label: String, val level: Int)`;
- `object VehicleStatusChips { fun build(status: VehicleStatus): List<StatusChip> }` — переносит
  текущий список и порядок, с изменениями:
  - `E` — при `economyMode == true`; плашку `S/M` не показывать никогда (сырьё — в диагностике);
  - `ECO Start/Stop` — при `ecoStartStop == true` (включённость функции);
  - дворники: `wiperStage` 1..4 → `"Дворники AUTO 1"`…`"AUTO 4"`;
  - тормоз: `HOLD` при `holdActive`; `Тормоз` при `brakePedalCan1 == true && holdActive != true`;
    `Стоп-сигналы` при `brakeActive == true && brakePedalCan1 != true`; плашку `Тормоз CAN1` убрать;
  - убрать из HUD отладочные `Клим. вод. X°`, `Клим. пасс. X°`, `Клим. AUTO`, `Передача X`
    (данные остаются в полосе климата/приборке/диагностике);
  - остальные плашки и уровни — без изменений.
- `MainActivity` использует `VehicleStatusChips.build(status)` для zone3-бейджей, `tvVehicleBadges`
  и hero-ряда (фильтр руля/газа как раньше).
- Тесты (`VehicleStatusChipsTest`): нет S/M при false; E при true; ECO Start/Stop; подписи дворников;
  три состояния тормоза; отсутствие отладочных плашек; сохранность остальных.

### 5.8 Слои арта и настройка порога руля — P1 №13

**Корень:** `VehicleAppearance.from` не заполняет `mirrorsFolded`/`brake` (патчи в
`assets/vehicle_artwork` уже есть, `layers()` их поддерживает); порог руля спрятан в long-press.

**Решение:**
- `VehicleAppearance.from`: `mirrorsFolded = status.mirrorsFolded == true`,
  `brake = status.brakeActive == true` (стоп-сигналы). Тесты в `VehicleArtworkTest`: поля
  заполняются; `layers()` содержат `mirrors_folded` (при закрытых дверях) и `brake` (вид сбоку).
- UI настроек: `btnSteeringThreshold` в `overlay_settings_v3.xml` рядом с `btnToggleWheelArtwork`
  (вкладка «Оформление»); общий список шагов `[10, 15, 20, 25, 30, 45]`; клик циклит
  `settings.steeringThresholdDeg` и сохраняет; подпись `Порог поворота руля: ${deg}°`; long-press
  с `btnToggleWheelArtwork` удалить (оставить переключатель вкл/выкл).
- Тесты: `VehicleArtworkTest`; `DriveSettingsTest` (round-trip порога уже проверяется, убедиться в
  клампе 5..60 при импорте). Эмулятор: появление кнопки и смена порога.

### 5.9 Minor-замечания ревью

- **VIN (`VinAccumulator`, №1):** устаревшие фрагменты сбрасываются по времени: у аккумулятора
  инъектируемые часы (по умолчанию `System.nanoTime() / 1_000_000`), `STALE_FRAGMENT_MS = 500`;
  если с предыдущего принятого фрагмента прошло больше, `parts` очищаются перед записью (порядок
  2,0,1 в пределах 500 мс по-прежнему собирается). Дедуп последнего observation прежний.
  Тесты `VinAccumulatorTest`: неполная группа → пауза >500 мс → новая группа не склеивается со
  старой; полный вымышленный VIN; дубль без изменений; сброс даёт то же наблюдение повторно.
- **Имя масляного сервиса (`OwnerHistorySeed`, №4):** убрать `contains("Моторное масло")`; в
  `SeedServiceUpdate` добавить точное `serviceItemName` (шесть дефолтных имён из
  `seedDefaultServiceItems`), матчить `==`; `legacyOilServiceItemDateMs` проверяет точное имя
  `"Моторное масло и фильтр"`. Тесты `OwnerHistorySeedTest`/`OwnerHistorySeedRepairTest`: сид
  обновляет только точные элементы; посторонний элемент с подстрокой «Моторное масло» не трогается.

### 5.10 Фундамент: тесты, сборка, структура, документация

**a) Robolectric-спайк (делать первым, т.к. от него зависят тесты БД):**
- добавить `testImplementation("org.robolectric:robolectric:4.12.2")`,
  `testOptions { unitTests.isIncludeAndroidResources = true }`;
- smoke-тест `BoardJournalDb` (`@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])`):
  создание БД, запись/чтение записи, v4→v5 миграция;
- если Gradle не может скачать/запустить — откатить зависимость и конфиг, зафиксировать в
  `ARCHITECTURE.md`, что БД-тесты остаются ручными на эмуляторе (JVM-тесты чистой логики — основа).

**b) Скрипт сборки `tools/build-platform-apk.ps1`:**
- параметры: `-OutFile` (обязательный или дефолт), `-PlatformKeyDir` (или env
  `C207_PLATFORM_KEY_DIR`), `-SkipTests`;
- шаги: `gradle --offline clean testDebugUnitTest assembleDebug` → `zipalign -p 4` → `apksigner
  sign --key platform.pk8 --cert platform.x509.pem` → проверка `apksigner verify --print-certs`
  (SHA-256 сертификата == `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`) →
  печать пути, размера и SHA-256 APK;
- ключи и тулзы берутся из параметров/окружения/`local.properties` (SDK); в репозиторий не
  попадают. При отсутствии ключей — понятная ошибка, не тихий пропуск.
- Прогон скрипта на финале фазы.

**c) Удаление мёртвого кода:**
- `NavigationHost.kt`, `TelemetryResolver.kt` + `TelemetryResolverTest.kt`,
  `DisplayMetricsCalculator.kt` + `DisplayMetricsCalculatorTest.kt` — подтверждено отсутствие
  прод-ссылок; удалить, сборка/тесты зелёные. `TaskGeometryResolver.kt` остаётся (используется
  `FreeformTaskController`).

**d) Пакеты (в конце фазы, механические переносы; manifest обновить для
`MusicNotificationListener`):**
- `com.c207.drive` — только `MainActivity`;
- `settings`: `DriveSettings`, `DriveSettingsStore`;
- `catalog`: `AppDrawerCatalog`, `CatalogPresentation`;
- `media`: `MediaSessionController`, `MediaSessionMapper`, `MusicNotificationListener`,
  `MediaWakePlanner`;
- `telemetry`: `TelemetryController`;
- `ui.theme`: `CockpitThemeEngine`, `CockpitMaterial`, `CockpitBackdrop`, `CommandBarGlass`,
  `ControlGlass`, `MediaGlassTrim`;
- `ui.panels`: `AdaptivePaneLayout`, `DockSelectionIndicator`, `GrandTouringMedia`,
  `NavigationStandbyLayout`, `ScenePickerLayout`, `SecondaryPanels`;
- `ui.art`: `AlbumBackdrop`, `CarRenderView`, `VehicleArtwork`;
- `ui`: `BlinkerAnimator`, `VehicleStatusChips`, `RangeFormatter`; `ui.climate`: `ClimateComposer`;
- `windowing`: `TaskGeometryResolver`;
- `vehicle`: `EventCenterBridge`;
- `system`: `DiagnosticsExporter`;
- тесты переезжают вместе со своими классами (`DriveSettingsTest` → `settings`, `VehicleArtworkTest`
  → `ui.art`, `TaskGeometryResolverTest` → `windowing`, `MediaSessionMapperTest` → `media`,
  `AppDrawerCatalogTest`/`AppCatalogSortTest` → `catalog` и т.д.).

**e) Документация:**
- `docs/ARCHITECTURE.md`: слои и потоки (CAN → coalescer → репозиторий/бортжурнал → рендер; shell/
  windowing; настройки/бэкап), правила качества сигналов и владения исключениями (blinker freshness,
  fuel freshness), где лежат чистые классы и их тесты, команды тестов/сборки/подписи, эмуляторный
  smoke-чек-лист, список «требует машины», результат Robolectric-спайка.
- Коммит канонических логов `docs/PROJECT_LOG_20261222.md`, `PROJECT_LOG_ANTIGRAVITY_20261222.md`,
  `PROJECT_LOG_CODEX_20261222.md`, `PROJECT_LOG_MERGED_20261222.md` (сейчас untracked).

**f) Финал:**
- `versionName = "5.24"` (versionCode остаётся 2);
- прогнать `clean testDebugUnitTest assembleDebug`, число тестов ≥ 173 + новые;
- собрать `E-Coupe-v5.24-foundation-platform.apk` скриптом, проверить подпись;
- эмулятор `C207_GT7HPro`: установка `adb -s emulator-5554 install -r`, холодный/тёплый запуск,
  `logcat` без FATAL/AndroidRuntime, скриншоты ключевых экранов (главный, «Автомобиль», «Сцены»,
  «Настройки» с новым порогом руля, «Бортжурнал»), проверка плашек/климата/запаса по возможности;
- краткий `docs/FOUNDATION_PHASE_RESULTS.md`: что сделано, тесты, APK (путь/размер/SHA-256),
  результаты эмулятора, что осталось машине.

## 6. Порядок работ и зависимости

1. Robolectric-спайк (влияет на тесты БД в 5.4/5.5).
2. 5.1 Coalescer → 5.2 BlinkerAnimator → 5.3 MediaWakePlanner (независимы, но идут первыми как
   самые «корневые» P1).
3. 5.4 Журнал (зависит от спайка для БД-теста) → 5.5 Запас хода (зависит от журнала: `learnedL100`).
4. 5.6 Климат, 5.7 Плашки, 5.8 Арт/порог, 5.9 Minor — независимы.
5. 5.10 b) скрипт сборки; c) мёртвый код; d) пакеты (после всех функциональных правок);
   e) документация/коммит логов; f) финальная сборка и эмуляторный smoke.

Каждая задача — отдельный коммит (или несколько атомарных), TDD-цикл, после задачи —
`gradle --offline testDebugUnitTest` зелёный.

## 7. Что оставлено исполнителю (plan)

- Точные сигнатуры/имена тестовых кейсов, пошаговая разбивка и команды — в implementation plan.
- Конкретные тексты шагов UI (кроме зафиксированных здесь подписей) может уточнить исполнитель по
  месту, не меняя смысла.
- Судьба Robolectric-зависимости решается результатом спайка (см. 5.10a).
- Если в ходе работ всплывёт ещё один дефект из тех же корней — фиксировать отдельной задачей, не
  расширяя текущую.

## 8. Проверка результата

- Все P1 (№5, 6, 7, 8, 9, 12, 13, 14, 15) и Minor (№1, 4) имеют красные-до-фикса тесты и зелёные
  после; суммарно тестов больше 173.
- `gradle --offline testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL; Robolectric-тесты (если
  спайк прошёл) покрывают v4→v5 миграцию, восстановление старого бэкапа, сид/ремонт истории.
- `tools/build-platform-apk.ps1` собирает подписанный APK, сертификат совпадает с эталоном ГУ.
- Эмулятор: приложение запускается, FATAL нет, ключевые экраны работают; скриншоты приложены.
- `docs/ARCHITECTURE.md` и логи закоммичены; дерево чистое.
- В финальном отчёте отдельно перечислено, что проверить на машине, когда появится туннель.
