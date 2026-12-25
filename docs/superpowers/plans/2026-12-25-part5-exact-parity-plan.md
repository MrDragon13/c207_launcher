# Part 5 Exact 1:1 Parity — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use `subagent-driven-development` (recommended) or `executing-plans` to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Довести `redesign-techdebt` (`75e4aeb`) до **100% визуального и поведенческого паритета** с рабочим релизом `main` (`8b17617`) (33 эталонных PNG), исправив все CRITICAL/IMPORTANT дефекты код-ревью и сохранив тонкий `MainActivity.kt` (`≤ 280 LOC`) поверх 11-модульной архитектуры.

**Architecture:** Layered Exact-Parity Shell — точные 19 XML-макетов + чистый `strings.xml` из `main`, все 52 drawables / 15 `drawable-nodpi` PNG / 14 Canvas-Theme-Motion классов, управляемые **8 узкими UI-контроллерами** (каждый `≤ 450 LOC`), питающимися от Hilt-scoped `StateFlow` (`CockpitViewModel`, `VehicleStateStore`, `SettingsRepository`, `JournalStateHolder`, `QuickControlsStateHolder`) и переиспользуемых контроллеров `redesign-techdebt`.

**Tech Stack:** Kotlin `1.9.22`, AGP `8.2.2`, Gradle offline (`--offline`), Android 14 (`API 34`, `2400×896`, `density=300`, `sharedUserId="android.uid.system"`), Hilt `2.51.1`, KSP `1.9.22-1.0.17`, Room (`board_journal.db` v5), DataStore, Compose BOM `2024.02.01` (единая версия, для `:feature-cockpit` и будущих миграций), JUnit4 + Robolectric.

**Spec:** [2026-12-25-part5-exact-parity-design.md](file:///C:/Users/Maksim/.gemini/antigravity/brain/77acfffe-293c-4abc-acd8-58a60e9ec533/2026-12-25-part5-exact-parity-design.md)  
**Visual Oracle & Review:** [reference_gallery_and_audit.md](file:///C:/Users/Maksim/.gemini/antigravity/brain/77acfffe-293c-4abc-acd8-58a60e9ec533/reference_gallery_and_audit.md)

**Global Constraints:**
- Работа ведётся в новой ветке **`part5-exact-parity`** от **`redesign-techdebt` (`75e4aeb`)**. НЕ трогать `main` (`8b17617`) и НЕ мержить god-object `MainActivity.kt` из `restore-main-ui-on-redesign` (`10b9205`).
- ADB-таргет: **только `emulator-5554`** (`192.168.1.92:5555` и `127.0.0.1:5555` не трогать!).
- Инварианты: `versionCode = 2`, `versionName = "5.29"`, `sharedUserId="android.uid.system"`, `DB_NAME = "board_journal.db"` (без `fallbackToDestructiveMigration`), строго read-only CAN (`0` `canWrite`), `0x355.b1` только диагностика (не КПП), `0x355.b0` primary / `0x231.b1` secondary ОЖ, бак `66 л` + `showFuelLiters = false` по умолчанию, `DebugHttpServer` строго `127.0.0.1` и `OFF` по умолчанию, `wifiAdbAutoStart = false` при импорте, UTF-8 без BOM (`0` `U+FFFD`), `0` raw `Thread`, `0` `!!`.
- Скриншоты писать **только** через `System.Diagnostics.Process` + `StandardOutput.BaseStream.CopyTo(FileStream)` и проверять сигнатуру `89504E47` + визуально через `read_file`.
- Android 14 упаковка: `zipalign -p -f 4` перед `apksigner --v4-signing-enabled false`.
- **Никаких** названий улиц из живого ГУ, полных VIN, WireGuard-ключей или callback-URL в коде, коммитах и отчётах.

**Review Focus:**
1. Отсутствие возврата god-object логики в `MainActivity.kt` (жёсткий бюджет `≤ 280 LOC`).
2. `CockpitViewModel` не держит ссылки на уничтоженную Activity после recreate.
3. Все 3 зоны в `Инфо 50/25/25`, открытие приложений строго внутри VD-зоны, плавающие острова `✕`/поиска, динамическая иконка `Сцена`, `E COUPÉ` → Центр авто → `БОРТЖУРНАЛ`.
4. Чистый UTF-8 без `????`/mojibake во всех модулях и `strings.xml`.

**Toolchain (Windows PowerShell 5.1):**
```powershell
$t = 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools'
$env:JAVA_HOME = "$t\jdk"
$env:ANDROID_HOME = "$t\android-sdk"
$gradle = "$t\gradle\bin\gradle.bat"
$adb = 'D:\TCL\platform-tools\adb.exe'
```

---

## Структура новых/меняемых файлов

| Модуль / путь | Роль |
|---|---|
| `app/src/main/res/values/strings.xml` | Побайтовое восстановление из `8b17617` (UTF-8 без BOM) |
| `app/src/main/res/layout/*.xml` (19 файлов) | Восстановление точных XML-макетов из `8b17617` |
| `app/src/main/java/com/c207/drive/MainActivity.kt` | Тонкий composition root (`≤ 280 LOC`) |
| `app/src/main/java/com/c207/drive/di/CockpitShellModule.kt` | Hilt-биндинг Activity-retained `StateHolder`-ов и `DebugDiagnosticsOwner` |
| `app/src/main/java/com/c207/drive/ui/shell/CockpitShellHost.kt` | Топ-бар, `DockSelectionIndicator`, `SceneLayoutDrawable`, `dockContextSlot`, `dockSystemShade`, scrim, плавающие `✕`/поиск, `MotionChoreographer`, `CockpitThemeEngine` |
| `app/src/main/java/com/c207/drive/ui/shell/WorkspaceStageController.kt` | Интеграция `VdHostController` + `NavigationStandbyLayout` + `MediaCompanionView`/`AlbumBackdrop`/`GrandTouringMedia` + `MiniCockpitWidgetView` + `WarmMusicDisplayHost` |
| `app/src/main/java/com/c207/drive/ui/shell/AppCatalogController.kt` | `overlay_start_menu.xml`, `overlay_drawer.xml`, `CatalogPresentation`, поиск, пины, `overlay_app_target_picker.xml` (запуск в VD-зоне) |
| `app/src/main/java/com/c207/drive/ui/shell/SceneMenuController.kt` | `overlay_scene_picker.xml`, `overlay_workspace_studio.xml`, `overlay_zone_actions.xml` |
| `app/src/main/java/com/c207/drive/ui/shell/VehicleCenterController.kt` | `overlay_vehicle_center.xml`, `CarRenderView`, `CarTelemetryOverlayView`, `SportCockpitView`, `VehicleStatusChips`, `BlinkerAnimator`, климат-бар |
| `app/src/main/java/com/c207/drive/ui/shell/BoardJournalHost.kt` | Обёртка над существующим `BoardJournalOverlay.kt` (8 вкладок, TPMS-коллбек, `0–100` `setOnHighFreqWheelChanged`) |
| `app/src/main/java/com/c207/drive/ui/shell/QuickControlsAndSettingsController.kt` | `overlay_quick_controls.xml`, `overlay_night_drive.xml`, `overlay_settings_v3.xml` (6 вкладок + `view_theme_preview.xml`), `overlay_diagnostics.xml` (8 действий + `EventCenter`) |
| `app/src/main/java/com/c207/drive/ui/shell/CockpitInputRouter.kt` | `TwoFingerSwipeDetector`, `ThreeFingerSwipeDownDetector`, shade-swipe, clock-tap, long-presses, rotary `KnobAction` / `KeyEvent` |
| `app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt` | Починка геометрии (1/2/3 зоны), `ZoneFrameOverlay`/`ZoneTransitionVeilOverlay`, recreate, volatile gen, `onStart` race |
| `tools/quality/*.ps1` | Расширение охвата UTF-8/mojibake, executors, `!!`, графа зависимостей модулей |

*(Все пути для reference-файлов читаются из `8b17617` через `git show 8b17617:<path>` — копирование без слепого overwrite уже исправленных контроллеров `75e4aeb`!)*

---

## Задачи

### Task 0: Создать ветку `part5-exact-parity` и перенести спеку/план
**Files:**
- Create: `docs/superpowers/specs/2026-12-25-part5-exact-parity-design.md`
- Create: `docs/superpowers/plans/2026-12-25-part5-exact-parity-plan.md`

- [ ] **Step 1:** Проверить чистоту working tree (`git status --short`), создать ветку: `git checkout -b part5-exact-parity redesign-techdebt`.
- [ ] **Step 2:** Скопировать оба артефакта (`2026-12-25-part5-exact-parity-design.md`, `2026-12-25-part5-exact-parity-plan.md`) в `D:\GT7\C207Drive\docs\superpowers\...`.
- [ ] **Step 3:** Зафиксировать коммит: `git add docs/superpowers && git commit -m "docs: add Part 5 exact-parity spec and plan"`.
- [ ] **Step 4:** Проверить базовую offline-сборку: `& $gradle testDebugUnitTest --offline` (ожидается `BUILD SUCCESSFUL`).

---

### Task 1: Починить порчу кодировки и усилить quality gates
**Files:**
- Modify: `app/src/main/java/com/c207/drive/vehicle/CandidateSignals.kt` (lines 26, 34)
- Modify: `app/src/main/java/com/c207/drive/vehicle/IEventServiceBridge.kt` (lines 70, 113, 377 — также пересоздание executor на `start()`)
- Modify: `feature-journal/src/main/java/com/c207/drive/journal/SignalsTabModel.kt` (line 115)
- Modify: `app/src/main/java/com/c207/drive/journal/BoardJournalService.kt` (lines 27, 389 + убрать неиспользуемые импорты/`ioDispatcher` + убрать unsafe fallback на многопоточный `defaultDispatcher`)
- Modify: `app/src/main/java/com/c207/drive/vehicle/McuLogObserver.kt` (line 135)
- Modify: `tools/quality/check-utf8.ps1`, `check-no-raw-thread.ps1`, `check-no-double-bang.ps1`, `check-modules.ps1`
- Test: `app/src/test/java/com/c207/drive/vehicle/IEventServiceBridgeLifecycleTest.kt`

- [ ] **Step 1 (RED):** Написать тест `IEventServiceBridgeLifecycleTest`: `start() -> stop() -> start()` не бросает `RejectedExecutionException`; проверить в `check-utf8.ps1` сканирование `src/main/kotlin` + поиск `??` вне кода/строковых шаблонов и `0тАУ`/`\?{3,}` (скрипт должен упасть на текущих 5 файлах).
- [ ] **Step 2:** Сверкой с `git show 8b17617:<path>` восстановить точный русский текст в `CandidateSignals.kt`, `IEventServiceBridge.kt`, `SignalsTabModel.kt`, `BoardJournalService.kt`, `McuLogObserver.kt`.
- [ ] **Step 3:** В `IEventServiceBridge.kt` сделать `private var worker: ExecutorService? = null` (или перейти на `AppScope` / serial `CoroutineDispatcher` без `Executors.newSingleThreadExecutor()`), создающийся в `start()` и сбрасываемый в `stop()`.
- [ ] **Step 4:** Обновить `tools/quality/`:
  - `check-utf8.ps1`: все `src/main/{java,kotlin}` + `res/values/*.xml` на UTF-8 без BOM, 0 `U+FFFD`, 0 `\?{3,}`, 0 `тАУ`.
  - `check-no-raw-thread.ps1`: все `src/main/{java,kotlin}` + предупреждение/запрет новых `Executors.new(Single|Fixed|Cached)ThreadExecutor`.
  - `check-no-double-bang.ps1`: все 11 модулей (включая `ui/controllers`, `ui/shell`, `settings`, `system`, `di`, `core-domain`, `core-ui`, `feature-*`, `infra-*`).
  - `check-modules.ps1`: проверка `build.gradle.kts` всех модулей на запрет обратных зависимостей (`core-*` не зависят от `feature-*`/`infra-*`/`app`; `feature-*` не зависят от `app`).
- [ ] **Step 5:** Запустить `& $gradle :app:testDebugUnitTest :feature-journal:testDebugUnitTest --offline` и все 4 скрипта `tools/quality/*.ps1` (ожидается PASS).
- [ ] **Step 6:** Commit: `git commit -m "fix: restore corrupted UTF-8 strings and harden quality gates"`.

---

### Task 2: Закрыть non-UI баги `redesign-techdebt` и восстановить `strings.xml`
**Files:**
- Modify: `app/src/main/res/values/strings.xml` (binary-safe restore из `8b17617`)
- Modify: `app/build.gradle.kts` (выровнять `androidTestImplementation` Compose BOM до `2024.02.01`)
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/theme/CockpitComposeTheme.kt` (`lightColorScheme` для `DAY`, дефолт `MODERN`, переопределение `surfaceContainerLow`)
- Modify: `feature-cockpit/src/main/java/com/c207/drive/ui/compose/cockpit/CockpitReducer.kt` (`"mode LIM"` → `"Режим LIM"`, `"mode TEMPO"` → `"Режим TEMPO"`)
- Modify: `app/src/main/java/com/c207/drive/di/CockpitShellModule.kt` (или `CockpitModule.kt`) — вынести `CockpitVehicleStateHolder`, `QuickControlsStateHolder`, `JournalStateHolder`, `DebugDiagnosticsOwner` в `@Singleton` / `@ActivityRetainedScoped`
- Modify: `app/src/main/java/com/c207/drive/C207DriveApp.kt` (инжектировать `DebugDiagnosticsOwner` через Hilt)
- Modify: `app/src/main/java/com/c207/drive/settings/SettingsRepository.kt` (перебрасывать `CancellationException`, убрать неиспользуемый `context`)
- Modify: `app/src/main/java/com/c207/drive/journal/db/BoardJournalDatabase.kt` (`exportSchema = true`, проверка таблиц/колонок в `BoardJournalRoomBootstrap`, убрать `allowMainThreadQueries()`) + `app/schemas/` JSON
- Modify: `infra-system/src/main/java/com/c207/drive/system/DebugDiagnosticsOwner.kt` (не затирать `uiCallback`, логировать ошибки вместо пустого `catch (_: Throwable)`, `UiScheduler` вместо raw `Handler`)
- Modify: `infra-windowing/src/main/java/com/c207/drive/windowing/VirtualDisplayZoneHost.kt` (вернуть fallback `getLaunchIntentForPackage(pkg)` в `restartZoneApp`)
- Modify: `infra-can/src/main/java/com/c207/drive/vehicle/RawCanC207Decoder.kt:66` (актуализировать KDoc для `0x355.b1`)
- Modify: `app/src/main/java/com/c207/drive/ui/controllers/PlatformActionsController.kt` (проверка `!activity.isDestroyed` перед Toast, реальный вызов `PreferredWifiController`)
- Test: обновить/добавить тесты для `CockpitComposeTheme`, `CockpitReducer`, `SettingsRepository`, `BoardJournalRoomBootstrap`, `VirtualDisplayZoneHost.restartZoneApp`, `DebugDiagnosticsOwner`.

- [ ] **Step 1 (RED):** Написать/обновить падающие тесты:
  - `CockpitComposeThemeTest`: `DAY` использует light scheme (светлый `background`/`surface`), `NIGHT` — dark; дефолт `MODERN`; `surfaceContainerLow` переопределён.
  - `CockpitReducerTest`: утверждает `"Режим LIM"` / `"Режим TEMPO"` и `0x355.b1` не маппится в `gearboxTempC`.
  - `VirtualDisplayZoneHostRestartTest`: при `activeActivity == null` вызывает fallback `getLaunchIntentForPackage(pkg)` и возвращает `true`.
  - `SettingsRepositoryCancellationTest`: `CancellationException` не проглатывается `saveConfirmed`.
  - `DebugDiagnosticsOwnerTest`: `startHttpIfEnabled(cb)` не стирает ранее зарегистрированный `attachUi(uiCb)`.
  - `BoardJournalRoomBootstrapTest`: отсутствующие колонки/таблицы не получают фейковый `ROOM_IDENTITY_HASH`.
- [ ] **Step 2:** Выполнить все правки минимальными чистыми патчами; восстановить `strings.xml` через бинарную выгрузку `git show 8b17617:app/src/main/res/values/strings.xml` (без BOM). Проверить, что `aapt2` компилирует ресурсы (`:app:processDebugResources --offline`).
- [ ] **Step 3:** Запустить `& $gradle testDebugUnitTest --offline` (ожидается PASS всех модулей).
- [ ] **Step 4:** Commit: `git commit -m "fix: resolve redesign-techdebt review defects and restore strings.xml"`.

---

### Task 3: Восстановить 19 XML-макетов из `main` и починить `VdHostController`
**Files:**
- Restore (из `8b17617`): все 19 XML в `app/src/main/res/layout/` (`activity_main.xml`, `item_catalog_card.xml`, `overlay_app_target_picker.xml`, `overlay_diagnostics.xml`, `overlay_drawer.xml`, `overlay_night_drive.xml`, `overlay_quick_controls.xml`, `overlay_scene_picker.xml`, `overlay_settings.xml`, `overlay_settings_v3.xml`, `overlay_start_menu.xml`, `overlay_vehicle_center.xml`, `overlay_workspace_studio.xml`, `overlay_zone_actions.xml`, `row_app_catalog.xml`, `view_media_companion.xml`, `view_navigation_standby.xml`, `view_shell_dock.xml`, `view_theme_preview.xml`).
  - Небольшая правка в `overlay_settings_v3.xml` только если нижняя подсказка вкладки `Автомобиль` обрезается (из `ov_settings_04_vehicle.png`) — добавить скролл/отступ без изменения визуальной иерархии!
- Modify: `app/src/main/java/com/c207/drive/ui/controllers/VdHostController.kt`
- Test: `app/src/test/java/com/c207/drive/ui/controllers/VdHostControllerTest.kt`

- [ ] **Step 1 (RED):** Написать `VdHostControllerTest`:
  - `expectedSceneWindows` для `city_70_30` (2 зоны с inset `112` и полями `14`), `split_50_50`, `focus_100`, `media_100`, `info_50_25_25` (**3 зоны!**).
  - Пересоздание контейнера (`onCreateContainer` второй раз при живом `vdHost`) переаттачивает существующий `vdHost`, а не возвращает пустой `FrameLayout`.
  - `sceneGeneration` — `@Volatile` / `AtomicLong`.
  - `onZoneClosed` эмитит коллбек в оболочку.
  - `onStart(pendingIntentProfileId)` не перезаписывает явно запрошенную сцену из `handleSceneIntent`.
  - Создаёт и биндит `ZoneFrameOverlay` и `ZoneTransitionVeilOverlay` в `zoneWindowController.bind(...)`.
- [ ] **Step 2:** Восстановить 19 XML-макетов бинарно через `git show 8b17617:...`, проверить `:app:processDebugResources --offline`.
- [ ] **Step 3:** Доработать `VdHostController.kt` под все кейсы Step 1 (брать пакеты из `profile.zones[i]` и `settings.defaultNavPackage`/`defaultMediaPackage`, без хардкода).
- [ ] **Step 4:** Прогнать тесты и `:app:processDebugResources --offline`.
- [ ] **Step 5:** Commit: `git commit -m "feat(ui): restore main XML layouts and fix VdHostController multi-zone/recreate"`.

---

### Task 4: `CockpitShellHost` (топ-бар, плавающие острова, тема, анимации)
**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/shell/CockpitShellHost.kt` (≤ 420 LOC)
- Test: `app/src/test/java/com/c207/drive/ui/shell/CockpitShellHostTest.kt`

- [ ] **Step 1 (RED):** Написать тесты на:
  - Переключение `dockContextSlot` (строго 1 из 3: `dockIdleClockBar` / `dockMediaPill` / `dockStatusCapsule`).
  - `dockSceneIcon` обновляется через `SceneLayoutDrawable` при каждой смене профиля (`music`/`nav`/`split`/`city`/`info`).
  - Позиционирование `btnPanelFloatingClose` (`fromLeft = true` для QuickControls, `false` для ScenePicker/SettingsV3) и `btnCatalogFloatingClose` + `btnCatalogSearchToggle`.
  - Клик `dockVehicle` (`E COUPÉ`) вызывает коллбек **Vehicle Center** (а не BoardJournal).
  - Клик по `overlayScrim` закрывает активный оверлей и возвращает фокус.
  - `CockpitThemeEngine.apply(theme, appearance, accent)` обновляет `MODERN`/`CLASSIC` × `NIGHT`/`DAY`/`AUTO` × акцент.
- [ ] **Step 2:** Реализовать `CockpitShellHost.kt`, переиспользуя `DockSelectionIndicator`, `SceneLayoutDrawable`, `MotionChoreographer`, `CockpitThemeEngine`, `ShellOverlayWindowHost`. Взять точную логику позиционирования/иконок из `git show 8b17617:app/src/main/java/com/c207/drive/MainActivity.kt` (только нужные функции, чистым кодом!).
- [ ] **Step 3:** Проверить компиляцию и `CockpitShellHostTest`.
- [ ] **Step 4:** Commit: `git commit -m "feat(ui): add CockpitShellHost with exact top bar, floating close islands, and theme/motion"`.

---

### Task 5: `WorkspaceStageController` (Navigation Standby, Media Companion, MiniCockpit, WarmMusic)
**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/shell/WorkspaceStageController.kt` (≤ 420 LOC)
- Test: `app/src/test/java/com/c207/drive/ui/shell/WorkspaceStageControllerTest.kt`

- [ ] **Step 1 (RED):** Тесты на:
  - Отображение `NavigationStandbyLayout` при пустой навигационной зоне (`Открыть <nav>` запускает **в левой VD-зоне**, `Настроить зону` открывает ZoneActions).
  - `MediaCompanionView` (`AlbumBackdrop`, `ivModernAlbum`, `GrandTouringMedia`, `seekTrack`, like/dislike tint, тап по обложке открывает Яндекс Музыку).
  - `MiniCockpitWidgetView` в зоне 3 (`Инфо 50/25/25`): скорость, обороты, передача, C207, `showFuelLiters` (`%`/`л`), клик по `tvZone3TripFooter` (`БОРТЖУРНАЛ ▸`) открывает вкладку `CURRENT` Бортжурнала.
  - Подключение `MediaAutostartCoordinator` + `MediaSessionController` + `WarmMusicDisplayHost` (включая `AccSleepSessionGate` и user-pause suppression).
- [ ] **Step 2:** Реализовать `WorkspaceStageController.kt`.
- [ ] **Step 3:** Прогнать тесты.
- [ ] **Step 4:** Commit: `git commit -m "feat(ui): add WorkspaceStageController with media companion, standby, and mini-cockpit"`.

---

### Task 6: `AppCatalogController` и `SceneMenuController`
**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/shell/AppCatalogController.kt` (≤ 400 LOC)
- Create: `app/src/main/java/com/c207/drive/ui/shell/SceneMenuController.kt` (≤ 420 LOC)
- Test: `app/src/test/java/com/c207/drive/ui/shell/AppCatalogControllerTest.kt`
- Test: `app/src/test/java/com/c207/drive/ui/shell/SceneMenuControllerTest.kt`

- [ ] **Step 1 (RED):** Тесты на:
  - `AppCatalogController`: табы `Часто` / `Недавние` → `Все приложения…` (`Избранные`/`Частые`/`Последние`/`А–Я`), поиск, звёздочка избранного, тап запускает приложение **в текущей VD-зоне** (`launchInZone`), `Разместить…` открывает `overlay_app_target_picker.xml` (Левая/Правая/На весь экран).
  - `SceneMenuController`: 5 пресетов + `Настройки` (Workspace Studio) + `sceneRecoveryActions` (`Повторить`/`Восстановить`); в Studio — 6 пресетов, `-5%`/`SeekBar`/`+5%`, валидация минимальной ширины зоны, долгое нажатие открывает `overlay_zone_actions.xml` (Развернуть/Вернуть, Выбрать приложение, Перезапустить, Поменять местами), пикеры Навигации/Медиа.
- [ ] **Step 2:** Реализовать оба контроллера, переиспользуя `AppDrawerCatalog`, `CatalogPresentation`, `ScenePickerLayout`, `ZoneWindowController`.
- [ ] **Step 3:** Прогнать тесты.
- [ ] **Step 4:** Commit: `git commit -m "feat(ui): add AppCatalogController and SceneMenuController"`.

---

### Task 7: `VehicleCenterController` и `BoardJournalHost`
**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/shell/VehicleCenterController.kt` (≤ 380 LOC)
- Create: `app/src/main/java/com/c207/drive/ui/shell/BoardJournalHost.kt` (≤ 260 LOC)
- Test: `app/src/test/java/com/c207/drive/ui/shell/VehicleCenterAndJournalTest.kt`

- [ ] **Step 1 (RED):** Тесты на:
  - `VehicleCenterController`: обновление `CarRenderView` + `CarTelemetryOverlayView` (двери, багажник, капот, фары, поворотники `BlinkerAnimator`, угол руля), `SportCockpitView`, `VehicleStatusChips` (`За бортом`, режим E/S/M, `Режим LIM/TEMPO`, замок), климат-бар, `showFuelLiters` `%`/`л`, `0x355.b1` только диагностический кандидат, клик по вертикальной кнопке `БОРТЖУРНАЛ` открывает `BoardJournalHost`.
  - `BoardJournalHost`: подключает **существующий** `BoardJournalOverlay.kt` (все 8 вкладок), связывает `calibrateTpms` с реальным вызовом + UI-подтверждением, связывает `boardJournalService.setOnHighFreqWheelChanged` с `mcuLogObserver.setHighRateWheelEnabled`.
- [ ] **Step 2:** Реализовать `VehicleCenterController.kt` и `BoardJournalHost.kt`.
- [ ] **Step 3:** Прогнать тесты.
- [ ] **Step 4:** Commit: `git commit -m "feat(ui): add VehicleCenterController and wire 8-tab BoardJournalHost"`.

---

### Task 8: `QuickControlsAndSettingsController` (+ Night Drive, Settings V3, Diagnostics)
**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/shell/QuickControlsAndSettingsController.kt` (≤ 450 LOC — при превышении вынести `SettingsV3Binder.kt` и `DiagnosticsOverlayBinder.kt`)
- Test: `app/src/test/java/com/c207/drive/ui/shell/QuickControlsAndSettingsTest.kt`

- [ ] **Step 1 (RED):** Тесты на:
  - `QuickControls`: слайдер яркости (`IEventServiceBridge`), `Обычный`/`Ночная трасса`/`Выключен` (`overlay_night_drive.xml` с часами + скоростью и **сохранением/восстановлением** прежней яркости при выходе!), `Wi-Fi` (`PreferredWifiController`), `Интерфейс` → Settings V3, `Система` → настройки ГУ.
  - `Settings V3` (все 6 вкладок):
    - `Оформление`: живой `view_theme_preview.xml`, смена темы/режима/анимаций/акцента, `Применить` сохраняет в `SettingsRepository`.
    - `Музыка`: 5 свитчей + превью + слайдер `Анимация смены обложки`.
    - `Запуск`: startup mode, HOME picker, переход в Редактор сцен, авто Wi-Fi.
    - `Автомобиль`: smart windows, speed source, ACC restore, ручная синхронизация RTC, поворот колёс, порог руля, поворотники.
    - `Система`: Android settings, `SettingsBackupManager` экспорт/импорт, локальная проверка/установка APK (инварианты подписи/версии).
    - `Сервис`: кнопка Диагностики, VD DPI, авто Wi-Fi ADB, интерактивный тумблер `Debug HTTP: OFF/ON` (вызывает `debugToolsController.syncHttp()`).
  - `Diagnostics`: все 8 кнопок (`Wi-Fi ADB: 5555`, `WireGuard`, `Снять лог`, `Поделиться`, `Наблюдать SysVar`, `Демо обложки` только debuggable, `VD Lab`, `REC: OFF/ON`), живые события `EventCenter` (не пустой `{ "" }`).
- [ ] **Step 2:** Реализовать `QuickControlsAndSettingsController.kt` (при росте > 450 LOC сразу разделить на `SettingsV3Binder.kt` и `DiagnosticsOverlayBinder.kt`).
- [ ] **Step 3:** Прогнать тесты.
- [ ] **Step 4:** Commit: `git commit -m "feat(ui): wire QuickControls, NightDrive, 6-tab SettingsV3, and Diagnostics"`.

---

### Task 9: `CockpitInputRouter` + подключение железа + тонкий `MainActivity.kt` (≤ 280 LOC)
**Files:**
- Create: `app/src/main/java/com/c207/drive/ui/shell/CockpitInputRouter.kt` (≤ 260 LOC)
- Modify: `app/src/main/java/com/c207/drive/app/MainRuntimeFactory.kt` (добавить недостающие контроллеры: `McuLogObserver`, `EventCenterBridge`, `IEventServiceBridge`, `PreferredWifiController`, `NetworkTimeProbe`, `WarmMusicDisplayHost`, `MediaAutostartCoordinator`)
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt` (**строго ≤ 280 LOC**)
- Test: `app/src/test/java/com/c207/drive/MainActivityWiringTest.kt` (обновить под новый состав) + `app/src/test/java/com/c207/drive/ui/shell/CockpitInputRouterTest.kt`

- [ ] **Step 1 (RED):** Тесты на:
  - `TwoFingerSwipeDetector` (180px), `ThreeFingerSwipeDownDetector` (140px закрытие 1 зоны), `shadeSwipeDetector` (>30px), `clockTapDetector`, `dockBack` long-press, `wifi` long-press, `KnobAction` rotary + `KEYCODE_TAB/DPAD/MEDIA_NEXT/PREV`.
  - `MainActivityWiringTest`: после `onCreate -> onStart -> recreate -> onStart`, `CockpitViewModel` и UI-контроллеры наблюдают **один и тот же** Hilt-scoped `StateHolder`; `IEventServiceBridge.start()`/`stop()` вызываются симметрично; `McuLogObserver`, `EventCenterBridge`, `MediaAutostartCoordinator`, `PreferredWifiController`, `NetworkTimeProbe` стартуют и чисто останавливаются.
- [ ] **Step 2:** Реализовать `CockpitInputRouter.kt`, расширить `MainRuntimeFactory.kt`, собрать `MainActivity.kt` (проверить `((Get-Content app/src/main/java/com/c207/drive/MainActivity.kt).Count) -le 280`).
- [ ] **Step 3:** Прогнать `:app:testDebugUnitTest --offline` и все `tools/quality/*.ps1`.
- [ ] **Step 4:** Commit: `git commit -m "feat(app): wire CockpitInputRouter, hardware pipelines, and thin MainActivity"`.

---

### Task 10: Зачистка мёртвых заглушек + полная визуальная приёмка на `emulator-5554`
**Files:**
- Modify/Cleanup: убрать `FakeReflectionGateway` из `infra-windowing/src/main` → `src/test`; убрать пустые маркер-интерфейсы `CockpitController.kt` / `VehicleHudController.kt` (если 0 ссылок); убрать мёртвый `DebugToolsController.bindViews` / no-op `if` / нечитаемое `lastDiagReport`; удалить временные Compose-заглушки экранов (оставив чистый MVI core `CockpitModels`/`CockpitReducer`/`CockpitViewModel`/`CockpitComposeTheme` в `:feature-cockpit`).
- Replace: бинарные PNG приёмки в `docs/acceptance/2026-12-25-emulator-5554/` (убрав повреждённые UTF-16LE файлы!).

- [ ] **Step 1:** Зачистить перечисленные остатки из раздела 2.3/MINOR код-ревью; убедиться, что не осталось `0`-caller мёртвых файлов в `src/main` (кроме осознанно сохранённого `:feature-cockpit` Compose MVI ядра).
- [ ] **Step 2:** Собрать debug APK, подписать AOSP platform key (с `zipalign -p -f 4` перед `apksigner --v4-signing-enabled false`), установить на **`emulator-5554`** (`adb -s emulator-5554 install -r`), запустить `com.c207.drive/.MainActivity`.
- [ ] **Step 3:** Проверить интерактивный чеклист и снять **валидные бинарные PNG (`89504E47`)**:
  - Все 5 сцен (через UI Scene Picker: `Город 70/30` standby + live Yandex Navi **внутри VD-зоны**, `Музыка 100%`, `Навигация 100%` с медиа-пилюлей в топ-баре, `Баланс 50/50`, `Инфо 50/25/25` с 3 зонами и `MiniCockpitWidgetView`).
  - Каталог (`Часто`, `Недавние`, `Все приложения` с плавающими `✕` и поиском справа).
  - `Scene Picker`, `Workspace Studio`, `App Target Picker`, `Zone Actions`.
  - `Quick Controls` (плавающий `✕` слева), `Night Drive` (вход + выход с восстановлением яркости).
  - `E COUPÉ` → **Центр автомобиля** (вертикальный `БОРТЖУРНАЛ` слева) → **все 8 вкладок Бортжурнала**.
  - **Все 6 вкладок Настроек V3** + `DAY` режим (`lightColorScheme` / `#DBE0E2`!) + `CLASSIC` тема + интерактивный `Debug HTTP` ON/OFF (проверка `127.0.0.1:8765`, затем выключить обратно!).
  - `Diagnostics` (8 кнопок, живые строки, без `????`).
  - Проверка recreate (`adb -s emulator-5554 shell am crash` / поворот или config change — держатели состояния синхронны).
- [ ] **Step 4:** Визуально сверить снятые PNG **бок-о-бок** с эталонами из `reference_main_ui/` через `read_file`! Исправить любые заметные расхождения отступов/цветов/текстов/динамических иконок до `0` дефектов.
- [ ] **Step 5:** Финальный прогон: `& $gradle testDebugUnitTest --offline` + все 4 `tools/quality/*.ps1` + проверка `MainActivity.kt ≤ 280 LOC` + проверка `strings.xml` и бинарных PNG (`89504E47`).
- [ ] **Step 6:** Commit: `git commit -m "chore: clean dead stubs and record verified emulator-5554 parity screenshots"`.

---

## Self-Review
- **Покрытие спеки:** все 7 CRITICAL, все 8 IMPORTANT, все MINOR, все 20 экранов/оверлеев, 8 вкладок Бортжурнала, 6 вкладок Настроек V3, 5 сцен, 3-зонный VD, анимации, жесты, rotary knob, `strings.xml`, бинарные PNG — покрыты Tasks 0–10.
- **Плейсхолдеры:** 0 (`TBD`/`TODO`/пустых коллбеков).
- **Инварианты:** сохранены и явно проверены.
- **Риск:** проверять размер каждого нового контроллера (`≤ 450 LOC`) при реализации Task 4–9, чтобы не создать новый мини-монолит.
