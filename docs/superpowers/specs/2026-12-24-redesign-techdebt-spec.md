# C207Drive — redesign-спека исправления техдолга (по аудиту 2026-12-24)

**Дата:** 2026-12-24  
**Статус:** draft (на согласование)  
**Основание:** аудит «на лету» кодовой базы (`main`, 125 Kotlin файлов, тесты 403 PASS).

## 1. Intent / зачем

Проект вырос итеративно (быстрые правки после выездов), из-за чего поведение местами работает, но изменение одной части опасно для других. Цель redesign — сделать C207Drive предсказуемым для изменений: без crash-risk в критичных путях, с управляемым lifecycle, разделённой ответственностью и проверяемой семантикой сигналов.

## 2. Goals

- Убрать `[CRITICAL]/[HIGH]` риски: god-object Activity, небезопасный reflection/`!!`, неконтролируемые потоки/таймеры, скрытое singleton-состояние.
- Разделить UI / orchestration / domain / infra.
- Зафиксировать семантику CAN-сигналов как явный контракт (источник, качество, fallback, отображение).
- Сохранить текущее пользовательское поведение HUD (VD-only, сцены, журнал, музыка, диагностика) и совместимость с ГУ (`sharedUserId=android.uid.system`, `versionCode=2`).
- Сделать изменения проверяемыми (unit + replay + smoke на `emulator-5554`, затем приёмка на машине).

## 3. Non-goals

- Не переписывать продукт с нуля и не менять UX-концепцию.
- Не добавлять новые CAN-декодеры «по догадке».
- Не менять OEM/system partitions, не писать в CAN, не открывать debug наружу.
- Не менять визуальный стиль, кроме мест, где текущая метка вводит в заблуждение (АКПП/ОЖ/LIM).

## 4. Anti-goals (провал)

- Большой рефакторинг без тестов/приёмки, ломающий реальную машину.
- «Чистая архитектура» ценой скрытой регрессии HUD/VD/музыки.
- Новые абстракции без удаления старых точек ответственности.
- Хранение полного VIN/персональных данных в логах/фикстурах.

## 5. Constraints

- Android 14, APK platform-signed, `versionCode=2`.
- VD-only window host (freeform удалён).
- Debug HTTP только `127.0.0.1`, OFF по умолчанию.
- Эмулятор для smoke: `emulator-5554` (не `192.168.1.92:5555`).
- Проверка на реальной ГУ — только по туннелю/явному устройству, не по запретному адресу.

## 6. Approaches (рассмотренные)

### A. Стадированная спека (по риску) — не выбрано
Фазы: crash/lifecycle → MainActivity split → signal domain → cleanup. Плюс: низкий риск. Минус: долго живут две архитектуры.

### B. Один большой redesign-спек — ВЫБРАНО
Единый целевой дизайн и план миграции в рамках одного roadmap. Плюс: цельная картина, единые контракты. Минус: большой объём, нужен строгий порядок и тестовые ворота. Выбор пользователя: вариант B.

### C. Только локальные фиксы — не выбрано
Быстро закрыть CRITICAL. Минус: god-object и техдолг остаются.

## 7. Current state (проблемы, которые закрывает redesign)

### CRITICAL
- `MainActivity.kt` (304 KB, 125+ полей, UI+VD+media+CAN+journal+debug+settings+overlays).
- `VirtualDisplayZoneHost.kt` reflection/`!!` (`getService().invoke(null)!!`, `activeActivity!!`) — crash risk на OEM API.
- Ручные `Thread/Handler.postDelayed` по всему проекту (MainActivity, DebugHttpServer, McuLogObserver, BoardJournalService, Media/Overlay/VD) — гонки/утечки.

### HIGH
- Монолит `VehicleStateRepository.kt` (decode+merge+freshness+EMA+fallback+UI semantics).
- Глобальные `object`-состояния (`EventCenterBridge`, `WifiAdbController`, `SettingsBackup` и др.).
- Утечки lifecycle/окон/ресурсов (overlay/window/media/debug компоненты держатся Activity).

### MEDIUM
- Неиспользуемые параметры/предупреждения (`TemperatureStripFormatter._gearboxC`, warnings в MainActivity).
- Mojibake/кодировка строк в части исходников/тестов.
- Семантические долги сигналов: ОЖ primary/secondary, топливо %/L, LIM режим, неизвестная `0x355.b1`.

## 8. Target architecture

### 8.1 Слои

```
UI (Activity/Views/Overlays)
  -> Presentation (ViewModels/StateRenderers, pure mapping)
    -> Application (UseCases/Controllers: scene, media, debug, journal, vehicle)
      -> Domain (models, signal semantics, policies, reducers)
        -> Infra (CAN/log readers, ADB/HTTP/file/system adapters)
```

Правила:
- UI не знает о raw CAN/Thread/Socket/File details.
- Domain не знает об Android View/Intent.
- Infra возвращает domain-модели/результаты, не трогает UI.
- Side effects только в Application/Infra через интерфейсы.

### 8.2 Модули пакетов (внутри app, без Gradle-модульного взрыва)

- `app/.../ui/*` — только отрисовка/биндинг/анимация.
- `app/.../presentation/*` — `CockpitPresenter`, `VehiclePresenter`, `DebugPresenter`.
- `app/.../application/*` — use-cases/controllers.
- `app/.../domain/*` — `VehicleSignal`, `SceneState`, `SignalPolicy`, `Reducer`.
- `app/.../infra/*` — `can/`, `debug/`, `system/`, `storage/`, `windowing/`.

(Пакетная миграция допускается постепенная; важнее границы ответственности.)

## 9. Design by problem area

### 9.1 MainActivity decomposition (CRITICAL)

**Цель:** Activity < 800 строк, только lifecycle + wiring + top-level binding.

Выделить:
- `CockpitShellController` — сцены/панели/транзакции/restore.
- `ZoneWindowController` — VD host orchestration, focus/visibility/restore.
- `VehicleHudController` — подписка на vehicle state, рендер виджетов/E-Coupe.
- `MediaAutostartCoordinator` — уже есть ядро, оставить только wiring.
- `DebugToolsController` — HTTP/NDJSON/diag export.
- `QuickControlsController` / `SettingsController`.

Контракт:
```kotlin
interface LifecycleBound {
    fun start()
    fun stop()
    fun release()
}
```
Activity вызывает только `start/stop/release` у контроллеров.

### 9.2 Lifecycle & concurrency (CRITICAL/HIGH)

**Цель:** нет неконтролируемых Thread/Handler-утечек.

Решение:
- Ввести `AppDispatchers` и `ScopedExecutor` (корутины или единый executor abstraction).
- Все фоновые задачи получают `CoroutineScope(SupervisorJob()+Dispatchers.Default/IO)`.
- UI callbacks — `Dispatchers.Main.immediate`.
- `postDelayed` заменить на:
  - корутины `delay()` в scope, либо
  - `Handler` только через `LifecycleBound` scheduler с `cancel(token)`.

Переход:
- `DebugHttpServer.start()` — suspend/blocking в IO scope, состояние через StateFlow/atomic state machine.
- `McuLogObserver` — scope + cancellable reader.
- `BoardJournalService` — scope + structured cancellation.
- `MainActivity` таймеры — один `UiScheduler`.

Критерий: после `release()` нет живых потоков/повторных callback’ов (проверка по логам/тестам).

### 9.3 Null-safety / reflection / OEM adapters (CRITICAL)

**Цель:** ни один OEM/reflection путь не может уронить процесс.

`VirtualDisplayZoneHost.kt`:
- заменить `!!` на guarded calls:
```kotlin
val svc = runCatching { Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null) }.getOrNull() ?: return false
val activityName = holder.activeActivity ?: return
```
- обернуть reflection в `TaskDisplayMover`/adapter с `Result`.
- логировать код ошибки, не NPE.

`TripFuelTracker.kt`:
- убрать `!!` через локальные val/early return.

Политика: `!!` запрещён в `infra/windowing`, `vehicle`, `journal` (кроме тестов).

### 9.4 Vehicle signal domain (HIGH)

**Цель:** семантика сигналов централизована и тестируема.

Разделить `VehicleStateRepository.kt` на:
- `RawCanDecoder` (уже есть `RawCanC207Decoder`) — только байты -> typed readings.
- `SignalReducer` — readings -> VehicleState (pure).
- `FreshnessPolicy` — TTL/decay.
- `SourcePriorityPolicy` — приоритет источников (355 vs 231 и т.п.).
- `VehicleStateStore` — orchestration + публикация state.

Сигнальные решения (зафиксировать):

| Сигнал | Решение | Примечание |
|---|---|---|
| ОЖ primary | `0x355.b0-40` | совпало с Xentry лучше |
| ОЖ secondary | `0x231.b1` | сравнение/диагностика |
| Fuel | хранить `liters` и `percent` | UI toggle `% ↔ л`; формулу % пометить как требующую подтверждения |
| Outside temp | `0x019F` оставить | Xentry B14 — другой датчик |
| `0x355.b1` | unknown candidate | не “АКПП” в UI |
| LIM | режим LIM/TEMPO | не “активен” |
| Washer 76/77 | unknown | нужен time-mark capture |

### 9.5 UI semantics & state

- Температурная полоса: ОЖ/Масло/Улица (без АКПП).
- Сигналы: `Темп. 0x355.b1 (не КПП)`, `ОЖ (0x355.b0)`, `ОЖ (0x231.b1)`.
- Fuel toggle: единый UI-state (`showFuelLiters`) сохранять в settings? (решить при реализации; по умолчанию %).
- LIM chip: `Режим LIM` / `Режим TEMPO`.

### 9.6 Singleton/state cleanup (HIGH/MEDIUM)

- `EventCenterBridge`: убрать глобальную мутабельность где возможно; интерфейс `VehicleEventSource`.
- `WifiAdbController`, `SettingsBackup`: stateless utils или явный service.
- `SysVarProbe`: read-only adapter.
- Все stateful компоненты получают `Context`/deps явно, не через object-синглтон.

### 9.7 Code quality / hygiene

- Исправить mojibake-строки (UTF-8), запретить PowerShell Set-Content без UTF-8.
- Удалить неиспользуемые параметры/переменные (сборка без warning target’ов).
- Ввести лёгкий guard: тест/скрипт проверки UTF-8 для `strings.xml` и Kotlin UI-текстов.
- Документы: findings/spec/results в `docs/`.

## 10. Migration plan (big redesign, но безопасный порядок)

### Phase 0 — Safety net (без поведения)
- Зафиксировать текущие smoke сценарии.
- Добавить/актуализировать characterization tests для: coolant swap, fuel toggle, LIM mode label, VD restore.
- Включить предупреждения для `!!` в критичных пакетах (детект в CI/grep gate).

### Phase 1 — Critical runtime safety
- Убрать `!!`/unsafe reflection (VD, TripFuel).
- Ввести `LifecycleBound` и централизованный scheduler.
- Перевести DebugHttp/Recorder на управляемый lifecycle.

### Phase 2 — MainActivity split
- Выделить контроллеры по фичам (без изменения UX).
- MainActivity остаётся только wiring.

### Phase 3 — Vehicle domain split
- Разделить VehicleStateRepository на reducer/policy/store.
- Зафиксировать signal map контракт тестами/replay.

### Phase 4 — Singleton/state cleanup
- Убрать mutable globals, ввести явные зависимости.

### Phase 5 — Hygiene & docs
- UTF-8 нормализация, warnings, docs/architecture update.

## 11. Test & acceptance gates

### Automated
- `:app:testDebugUnitTest --offline` PASS (403+).
- Новые тесты:
  - coolant source priority (355 primary, 231 secondary/fallback).
  - fuel liters/percent mapping and toggle state.
  - LIM mode label semantics.
  - no-crash on reflection failure (VD adapter).
  - scheduler/callback cancellation (unit).

### Smoke (emulator-5554)
- Запуск, сцены, музыка, панель, переключение топлива, сигналы.
- Debug HTTP/record ON/OFF без утечек/краша.

### In-car acceptance
- По `docs/CAR_TEST_PLAN_2026-12-24.md`.
- Подтвердить ОЖ (приборка/Xentry), топливо (л/%), LIM режим/активация.

## 12. Risks and mitigations

- **Риск:** рефакторинг MainActivity сломает VD/gesture/focus.  
  **Митигация:** выносить по одному контроллеру, после каждого — smoke.
- **Риск:** смена потоковой модели даст дедлоки.  
  **Митигация:** structured concurrency, один owner на state.
- **Риск:** semantics сигналов изменятся неверно.  
  **Митигация:** replay fixtures + Xentry correlation + не менять без подтверждения.
- **Риск:** большой объём.  
  **Митигация:** phase gates, маленькие коммиты, откат по фазам.

## 13. Decisions (confirmed)

- ?????? ??????? **B: ???? ??????? redesign-????**.
- **??????? ???? (?????????, ???????????):** Kotlin + Compose UI (? SurfaceView/VD hosting ??? ?????) + Coroutines/Flow/StateFlow + MVI + Hilt + Room/DataStore + Media3 + multi-module Gradle. ?? ?????? ????? legacy-????????? ?? ???????? ? ??? ??????????? ?? ??????? ????.
- **Lifecycle ownership:** UI-??????????? ? lifecycle Activity/feature; debug HTTP/NDJSON ? app-level diagnostics owner (?????????? recreate, ????? start/stop); `BoardJournalService` ? lifecycle Android Service.
- **Baseline ????????? (Phase 0):** ??????? unit/replay ????? + `docs/CAR_TEST_PLAN_2026-12-24.md` + ???????????? smoke/checklist docs (VD ?????, ??????, ???????, debug toggles).
- **`0x355.b1`:** ?????? ???????????/?????????, ?? ???????????????? HUD.
- **Fuel toggle `%/?`:** ????????? ? `DriveSettings` (default `%`), ????????? ? backup/restore.
- ??: `0x355.b0` primary, `0x231.b1` secondary.
- Outside temp: ???????? ??????? ????????.
- `0x355.b1`: ?? ??????, unknown/candidate.
- LIM: ????? LIM/TEMPO.

## 14. Target stack (ideal, confirmed)

??????? ???? ??? ????? ?? ????????/??????:

- **?????????:** Kotlin, Android 14 system app, platform-signed, `min/target` ??? ROM.
- **UI:** Jetpack Compose + ????? ???? `AndroidView/SurfaceView` ?????? ??? VirtualDisplay/Surface hosting ? OEM-specific view ??????????.
- **?????????????:** Kotlin Coroutines + Flow/StateFlow, structured concurrency (??? raw Thread/Handler).
- **???????????:** Clean-ish + MVI (`UI -> Intent -> Reducer/ViewModel -> State`), ???????? use-cases ???????? ?? Android.
- **DI:** Hilt (????? ???? ????????????, ??? singleton-???????????? ?????????).
- **????????:** Room (??????/??????/???????/??????) + DataStore (?????????), ???????????????? ????????.
- **CAN/??????????:** `CanSource -> Decoder -> SignalReducer -> VehicleStateFlow`; ?????? ????????, ????????????? ????? ????????, replay-?????.
- **????????? ??????????:** AIDL/hidden API ?????? ? `infra-system`/`infra-windowing` ????????? ? ??????????? ? fake-????????????.
- **?????:** Media3/MediaSession client + use-case ???????????.
- **????/VD:** ????????? `infra-windowing` ?????? (VirtualDisplay/TaskDisplay API), ???????? + fake.
- **????/???????????:** ????????????????? NDJSON, loopback debug endpoint, ??????? ?????.
- **?????:** JUnit + Turbine + Robolectric/Compose UI tests + replay-?????? CAN ????? + smoke ?? ?????????.
- **??????:** Gradle Kotlin DSL, multi-module (`app`, `core-domain`, `core-ui`, `feature-cockpit`, `feature-vehicle`, `feature-media`, `feature-journal`, `infra-can`, `infra-windowing`, `infra-system`, `infra-storage`).

## 15. Open decisions (???????? ?? ??????????)

- ?????? ????? ???????? `showFuelLiters` ? `DriveSettings`/backup (??? ????/??????/????????).
- ????? ?????? ?????????? ??? ? ????? ??????/Gradle-?????? (? ?????? app ??? ????? multi-module).

## 16. Next step

????? ??????????? ???? ?????: ??????? `writing-plans` ? ????????? redesign ?? ??????????? ???? ? ??????, ??????? ? smoke-???????.
