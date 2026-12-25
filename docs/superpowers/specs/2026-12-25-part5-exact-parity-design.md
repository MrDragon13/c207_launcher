# Design Spec — Part 5 Exact 1:1 Parity on `redesign-techdebt`

Дата: 2026-12-25  
Целевая ветка: новая ветка от `redesign-techdebt` (`75e4aeb`) — `part5-exact-parity` (не модифицирует `main` и не мержит god-object из `restore-main-ui-on-redesign`)  
Визуальная и поведенческая база: [reference_gallery_and_audit.md](file:///C:/Users/Maksim/.gemini/antigravity/brain/77acfffe-293c-4abc-acd8-58a60e9ec533/reference_gallery_and_audit.md) (33 бинарных PNG + код-ревью)

---

## 1. Цель и критерии успеха

Восстановить **100% визуальный и поведенческий паритет** с рабочим релизом `main` (`8b17617`) прямо поверх чистой 11-модульной архитектуры `redesign-techdebt` (`75e4aeb`), **не возвращая** 5 683-строчный god-object `MainActivity.kt` и **не переделывая** уже завершённые части бэкенда (Hilt, Room `board_journal.db`, DataStore `DriveSettings`, `VehicleSignalReducer`/`VehicleStateStore`, `DebugDiagnosticsOwner`, `VirtualDisplayZoneHost`, `ZoneWindowController`).

Готово, когда:
1. `MainActivity.kt` остаётся тонким composition root (**≤ 280 LOC**): только Hilt injection, жизненный цикл, пересылка Intent/Key/MotionEvent.
2. Каждый из **20 экранов/оверлеев** и **все вкладки** (8 вкладок Бортжурнала, 6 вкладок Настроек V3, 5 сцен, каталог, студия сцен, действия зоны, выбор приложения, быстрое управление, ночная трасса, центр авто E Coupé, диагностика) совпадают с `main` по макету, отступам, текстурам стекла, акцентным бликам, шрифтам, анимациям, плавающим островам `✕`/поиска, динамической иконке `Сцена` и поведению нажатий.
3. Все приложения из каталога и карточек запускаются **внутри VD-зоны** (полноэкранно только по явному выбору); `E COUPÉ` открывает **Центр автомобиля**, а вертикальная кнопка `БОРТЖУРНАЛ` внутри него (и футер 3-й зоны в `Инфо 50/25/25`) открывает **8-вкладочный Бортжурнал**.
4. Устранены все 7 CRITICAL и 8 IMPORTANT дефектов из независимого код-ревью (`75e4aeb`).
5. Проходят все unit-тесты, расширенные quality gates и визуальная сверка **всех** экранов на `emulator-5554` (валидные бинарные PNG `89504E47`, бок-о-бок с эталонами из `reference_main_ui/`).

### Вне скоупа (Non-Goals)
- Не модифицировать `main` (`8b17617`) и `restore-main-ui-on-redesign` (`10b9205`).
- Не трогать реальное ГУ (`192.168.1.92:5555` / `127.0.0.1:5555`) — вся автоматическая приёмка идёт на `emulator-5554` (живая проверка в машине вынесена в ручной чеклист).
- Не изобретать новый дизайн — все визуальные параметры берутся строго из `main` (`8b17617`) и `reference_main_ui/*.png`.
- Не менять `versionCode=2`, `versionName="5.29"`, `sharedUserId="android.uid.system"`, имя БД `board_journal.db`.

---

## 2. Ключевое архитектурное решение

| Вариант | Суть | Вердикт |
|---|---|---|
| **Вариант 1: Pure Jetpack Compose rewrite** | Переписать с нуля все 20 экранов, `SportCockpitView`, `CarRenderView`, `CarTelemetryOverlayView`, `MiniCockpitWidgetView`, `BoardJournalChartView`, `BoardJournalOverlay` (1 308 LOC), `CockpitThemeEngine` (519 LOC) и `MotionChoreographer` (860 LOC) в Compose | Высокий риск дрейфа пикселей/анимаций/z-order `SurfaceView` поверх VD (мы уже видели 2 неудачных прохода). Многократное дублирование уже выверенных ресурсов и Canvas-вьюшек |
| **Вариант 2: Вернуть `main:MainActivity.kt` (5 683 LOC)** | Скопировать god-object через фасад | **Отклонено пользователем** — разрушает архитектуру |
| **Вариант 3 (РЕКОМЕНДУЕТСЯ): Layered Exact-Parity Shell поверх MVI + Hilt** | Восстановить точные 19 XML-макетов и чистый `strings.xml` из `main`; переиспользовать **все** уже лежащие в `redesign-techdebt` 52 drawables, 15 `drawable-nodpi` PNG и 14 Canvas/Theme/Motion классов; подключить их через **8 узких, однозадачных UI-контроллеров** (каждый ≤ 450 LOC, zero god object), питающихся строго от `StateFlow` / интентов `CockpitViewModel`, `VehicleStateStore`, `SettingsRepository`, `JournalStateHolder`, `QuickControlsStateHolder` и существующих инфраструктурных контроллеров | **Гарантированный 1:1 визуальный и анимационный паритет**, `MainActivity.kt ≤ 280 LOC`, 0 потерь функционала, чистая тестируемость, безопасный `SurfaceView` z-order. Compose-стек (`:feature-cockpit`) остаётся ядром MVI-состояния и получает исправленный `CockpitComposeTheme` (`DAY` light scheme, `MODERN` default) для будущей поэтапной миграции отдельных панелей с golden-тестами |

> [!IMPORTANT]
> Решение **Вариант 3 vs Вариант 1** выносится на явное подтверждение перед началом кода. Реализация по умолчанию в плане ниже рассчитана на **Вариант 3**.

---

## 3. Архитектура и границы компонентов

```mermaid
flowchart TB
  subgraph Activity["MainActivity (<= 280 LOC)"]
    MA["Lifecycle + Hilt + Intent/Key/Motion forwarding"]
  end

  subgraph UI["Тонкие UI-хосты / контроллеры (app/ui/shell/)"]
    CSH["CockpitShellHost\n(top bar, dockContextSlot, scrim,\nfloating X/search, Motion, ThemeEngine)"]
    WSC["WorkspaceStageController\n(VD zones 1/2/3, Frame/Veil,\nNavStandby, MediaCompanion, MiniCockpit)"]
    ACC["AppCatalogController\n(StartMenu, Drawer, Search, TargetPicker)"]
    SMC["SceneMenuController\n(ScenePicker, WorkspaceStudio, ZoneActions)"]
    VCC["VehicleCenterController\n(E Coupé Center, CarRender, SportCockpit, Climate)"]
    BJH["BoardJournalHost\n(wraps existing 8-tab BoardJournalOverlay)"]
    QSC["QuickControlsAndSettingsController\n(QuickControls, NightDrive, SettingsV3 6 tabs, Diagnostics)"]
    CIR["CockpitInputRouter\n(2/3-finger swipes, shade, clock tap, Rotary Knob)"]
  end

  subgraph State["Единый источник состояния (Hilt-scoped, переживает recreate)"]
    CVM["CockpitViewModel + CockpitReducer"]
    VSS["VehicleStateStore + VehicleSignalReducer"]
    SR["SettingsRepository (DataStore)"]
    JSH["JournalStateHolder + BoardJournalService (Room v5)"]
    QSH["QuickControlsStateHolder"]
  end

  subgraph Infra["Переиспользуемая инфраструктура (без изменений логики)"]
    VZH["VirtualDisplayZoneHost + ZoneWindowController + WarmMusicDisplayHost"]
    DBG["DebugDiagnosticsOwner + DebugHttpServer + DebugToolsController"]
    HW["McuLogObserver + EventCenterBridge + IEventServiceBridge\n+ MediaAutostartCoordinator + PreferredWifiController + NetworkTimeProbe"]
  end

  MA --> UI
  UI --> State
  UI --> Infra
  HW --> VSS
  HW --> JSH
```

### Ключевые правила ответственности
- Ни один UI-контроллер не вызывает CAN, DataStore, Room или reflection напрямую — только через `StateFlow`/методы State-слоя и Infra-контроллеров.
- Все `StateHolder`-ы (`CockpitVehicleStateHolder`, `QuickControlsStateHolder`, `JournalStateHolder`) пробрасываются через **Hilt `@ActivityRetainedScoped`/`@Singleton`**, чтобы `CockpitViewModel` не ссылался на уничтоженную Activity после recreate.
- `Window`/`Overlay` слой (scrim + панели + плавающие кнопки `✕`/поиска) живёт поверх контейнера VD — открытие любой панели **не сжимает и не двигает** VirtualDisplay-зоны!
- `WarmMusicDisplayHost` и `ZoneWindowController.expectedSceneWindows(profile, layout)` владеют геометрией (в т.ч. 3-зонным `Инфо 50/25/25`).

---

## 4. Точные визуальные и поведенческие контракты (из `main` + 33 PNG)

### 4.1 Геометрия и отступы (`2400×896`, `density=300`)
- Верхний командный бар: `top_command_bar_height = 112px` (`dock_button_width = 144px`, `dock_button_height = 84px`, `dock_icon_slot = 30px`; в `MODERN` `DockActionLayout`: `HORIZONTAL`, `width = 228px`, icon `34×34px`, `marginStart = 12px`, `12sp`, 1 строка).
- Внешние поля и зазор между зонами: `DEFAULT_OUTER_PADDING_PX = 14`, `DEFAULT_ZONE_GAP_PX = 14`.
  - Проверено на живом `ov_diagnostics.png`: `NavZone: Rect(14, 126 - 1665, 882)` (`1651×756` в `Город 70/30`).
- Ширина меню в теме `MODERN` (`CockpitThemeEngine.kt:171-179`):
  - `sceneMenu = 1400`, `quickMenu = 1320`, `studioMenu = 1680`, `settingsMenu = 1640`, `diagnosticsMenu = 1640`, `targetMenu = 760`, `zoneMenu = 750`, `menuSpacing = 8`, `dividerSpacing = 24`.

### 4.2 Палитры (`CockpitThemeEngine.kt:147-156`) и `colors.xml`
- `MODERN · NIGHT`: canvas `#090A0C`, surface `#171719`, raised `#2A2928`, panel `#141416`, primary `#F1EFEB`, secondary `#CBC7C0`, muted `#9A9690`, accent `#E0BD87` (Шампань), border `#48433C`.
- `MODERN · DAY`: canvas `#DBE0E2`, surface `#E4E8E8`, raised `#FFFFFF`, panel `#F0F2F1`, primary `#27303A`, secondary `#4F5B66`, muted `#626F79`, accent `#765B34`, border `#ADB6BE`.
- `CLASSIC / Material Flat`: `res/values/colors.xml` (`canvas #0D1116`, `surface_0 #171D24`, `surface_1 #202833`, `surface_glass #F0242D38`, `stroke_hairline #3B4652`, `accent_amber #C9A97B`, `accent_ice #8EAECF`, `positive #6FA38B`, `warning #D0A46E`, `critical #DA826E`) + вертикальные кнопки в топ-баре.
- Материалы/текстуры `drawable-nodpi` (все 15 уже есть в `75e4aeb`): `modern_graphite_floor`, `modern_material_atlas`, `modern_car_stage`, `modern_catalog_satin`, `modern_control_glass`, `modern_command_glass`, `modern_atlas_front_base`, `modern_atlas_side_base`, `modern_e_coupe_*`, `navigation_e_coupe`, `vehicle_c207_render`.
- Кромки и блики: `MediaGlassTrim(activeAccent, 24f, frame = true)`, `albumFace` rim `19f` + elevation `14f`.

### 4.3 Анимации (`MotionChoreographer` + `DockSelectionIndicator` + `BlinkerAnimator`)
- Кривые: `enter=(0.16,1,0.30,1)`, `exit=(0.40,0,1,1)`, `fastOutSlowIn=(0.2,0,0,1)`, `flipCurve=(0.45,0,0.55,1)`.
- Длительности: вход кокпита `260ms`/`120ms` (`stagger=45ms`), `showPanel` `260ms` modern / `230ms` classic / `100ms` reduced, `DockSelectionIndicator` `200ms` FULL / `100ms` REDUCED (`halfWidth = minOf(82f, width*0.37f)`), `transitionArtwork`, `flipIcon`, `switchPage`, `toggleNative`, `animateEditorPreview`.

### 4.4 Полная матрица поведения и маршрутизации кнопок
- **Топ-бар (`view_shell_dock.xml`)**:
  - `←` (dockBack): tap = Back, long-press = system recents.
  - `Приложения`: открывает `overlay_start_menu.xml` (`Часто` / `Недавние` / `Все приложения:` → `overlay_drawer.xml` с `Избранные`/`Частые`/`Последние`/`А–Я` и плавающими `✕` + поиском **справа снаружи**).
  - `Сцена`: динамическая иконка `SceneLayoutDrawable` (split 70/30, 50/50, 50/25/25, нота для Музыка 100%, карта для Навигация 100%); открывает `overlay_scene_picker.xml` (плавающий `✕` **справа**).
  - `dockContextSlot` (строго 1 из 3 активен): `dockIdleClockBar` (tap переключает часы/скорость, swipe-down открывает шторку), `dockMediaPill` (обложка, трек/артист, prev/play-pause/next, flip icon — активно в `Навигация 100%` и при свёрнутой музыке), `dockStatusCapsule` (тап открывает VehicleCenter/ScenePicker).
  - `COMAND`: OEM COMAND (`SysVar`/`EventCenter`).
  - `Управление`: открывает `overlay_quick_controls.xml` (плавающий `✕` **слева снаружи**): яркость, `Обычный`/`Ночная трасса` (полноэкранный `overlay_night_drive.xml` с часами+скоростью и восстановлением яркости!)/`Выключен`, `Wi-Fi` (`PreferredWifiController`), `Интерфейс` (Settings V3), `Система` (настройки ГУ).
  - `E COUPÉ`: открывает **Центр автомобиля** (`overlay_vehicle_center.xml`) — **НЕ** Бортжурнал напрямую!
  - `dockSystemShade`: индикатор сети (Wi-Fi/Cell/Ethernet), тап открывает шторку Android.
- **Центр автомобиля (`overlay_vehicle_center.xml`)**: `За бортом`, чипы режима/замка (`VehicleStatusChips`), бронзовый C207 (`CarRenderView` + `CarTelemetryOverlayView` + `BlinkerAnimator`), `SportCockpitView`, климат-бар, **вертикальная кнопка `БОРТЖУРНАЛ` слева** → открывает 8-вкладочный `BoardJournalOverlay`.
- **Бортжурнал (`BoardJournalOverlay.kt`)**: все 8 вкладок (`Обзор`, `Текущая` c `С запуска двигателя`/`Умная поездка`, `История`, `Заправки` c `BoardJournalChartView`, `Диагностика` c 3 графиками + рабочей кнопкой `Калибровать шины` и обратной связью, `0–100` c `setOnHighFreqWheelChanged`, `ТО и заметки` 8 строк, `Сигналы` 6 аккордеонов с `SignalsTabModel` + `CandidateSignals`).
- **Настройки V3 (`overlay_settings_v3.xml`)**: все 6 интерактивных вкладок (`Оформление` + живое `view_theme_preview.xml`, `Музыка` 5 свитчей + превью + слайдер `1400 мс`, `Запуск` режим старта/HOME/редактор/авто Wi-Fi, `Автомобиль` умные окна/скорость/ACC/ручной RTC/поворот колёс/порог руля/поворотники + фикс обрезки нижней подсказки в `Автомобиль` без смены стиля, `Система` настройки ГУ/локальное обновление APK/экспорт/импорт `SettingsBackupManager`, `Сервис` Диагностика/VD DPI/авто Wi-Fi ADB/интерактивный тумблер `Debug HTTP: OFF/ON`).
- **Диагностика (`overlay_diagnostics.xml`)**: все 8 кнопок (`Wi-Fi ADB: 5555`, `WireGuard`, `Снять лог`, `Поделиться`, `Наблюдать SysVar`, `Демо обложки` debuggable-only, `VD Lab`, `REC: OFF/ON`), скролл-карточка статуса + живой лог `EventCenter`.
- **Тексты (`strings.xml`)**: побайтово восстановлены из `8b17617` (UTF-8 без BOM), включая `E Coupé`, `E COUPÉ`, `Настройка сцены · %1$s`, `Мини-плеер`, `Все приложения…`, `Текущая зона`, `Открыть Яндекс Музыку`, `Настроить зону`.
- **Семантика сигналов (улучшения из `redesign-techdebt`, сохраняем!)**: бак `66 л` + переключатель `showFuelLiters` (дефолт `%`), `0x355.b1` строго диагностический кандидат (не КПП), `0x355.b0` primary / `0x231.b1` secondary ОЖ, формулировки **`Режим LIM` / `Режим TEMPO`** (исправить английское `"mode LIM"` в `CockpitReducer.kt`).

---

## 5. Обработка ошибок, жизненный цикл и безопасность

- **Recreate Activity**: все `StateHolder`-ы Hilt-scoped; `VdHostController` переподключает живые `SurfaceView` при новом контейнере вместо пустого `FrameLayout`.
- **Порядок `onStart()` vs `handleSceneIntent`**: явный флаг/координация намерения запуска, исключающий гонку восстановления сцены.
- **`VirtualDisplayZoneHost.restartZoneApp`**: восстановить fallback `getLaunchIntentForPackage(pkg)` если `activeActivity` пуст.
- **`IEventServiceBridge`**: пересоздавать single-thread executor при `start()` после `stop()`.
- **`DebugDiagnosticsOwner`**: сохранять `uiCallback` при `startHttpIfEnabled`/`stopHttp`, логировать исключения вместо пустого `catch (_: Throwable)`, постить на `UiScheduler`, привязать через Hilt.
- **`SettingsRepository`**: не перехватывать `CancellationException` в `runCatching`.
- **`BoardJournalDatabase`**: включить `exportSchema = true` + JSON схему, проверить реальные таблицы/колонки в `BoardJournalRoomBootstrap`, убрать `allowMainThreadQueries()` из prod (после проверки, что все DAO вызовы suspend/IO).
- **Encoding & Quality gates**: починить 5 файлов с `????`/mojibake; расширить `check-utf8.ps1` на `*.kt` в `src/main/kotlin` + детектор `??` (вне Kotlin elvis `?:`) и mojibake (`тАУ`); расширить `check-no-raw-thread.ps1` на `Executors.new*Executor`; расширить `check-no-double-bang.ps1` на все модули; добавить реальную проверку графа зависимостей модулей в `check-modules.ps1`.
- **Инварианты безопасности**: строго read-only CAN (0 `canWrite`), `DebugHttpServer` строго `127.0.0.1` и `OFF` по умолчанию, `wifiAdbAutoStart = false` при импорте, никаких ключей/VIN/улиц в логах и документации.

---

## 6. Стратегия верификации

1. **Unit-тесты (Robolectric / JUnit)**: все существующие 98 тестовых файлов + новые тесты на каждый из 8 UI-контроллеров, `VdHostController` (1/2/3 зоны, recreate, volatile gen), `CockpitComposeTheme` (`DAY` vs `NIGHT`), `CockpitReducer` (`Режим LIM/TEMPO`), `restartZoneApp` fallback, `IEventServiceBridge` stop→start, `SettingsRepository` cancellation, `BoardJournalRoomBootstrap` schema parity, `CockpitShellHost` button routing (`E COUPÉ` → Vehicle Center, app launch → VD zone).
2. **Quality Gates**: `check-utf8.ps1`, `check-no-raw-thread.ps1`, `check-no-double-bang.ps1`, `check-modules.ps1` — 0 ошибок по всем 11 модулям.
3. **Эмуляторная приёмка (`emulator-5554`, `2400×896`, `density=300`, platform-signed APK c `zipalign -p -f 4`)**:
   - Заменить повреждённые UTF-16LE скриншоты в `docs/acceptance/` валидными бинарными PNG (`89504E47`, через `BaseStream.CopyTo`).
   - Снять все ключевые экраны (5 сцен, каталог, выбор сцены, студия, действия зоны, быстрое управление, ночная трасса, центр авто, 8 вкладок Бортжурнала, 6 вкладок Настроек V3, Диагностика, Classic) и визуально сверить **бок-о-бок** с `reference_main_ui/*.png`.
   - Проверить интерактивно: запуск Yandex Navi **внутри VD-зоны**, переключение сцен и динамическую иконку, `E COUPÉ` → Центр авто → `БОРТЖУРНАЛ`, переключатель `%`/`л`, `Debug HTTP` ON/OFF, `Night Drive` вход и возврат яркости, `DAY` режим, recreate Activity (сохранение подписки `CockpitViewModel`).
4. **Отложенная ручная проверка на реальном ГУ** (не блокирует merge ветки, фиксируется чеклистом): реальная миграция `board_journal.db` v5, `LegacyPrefsMigration`, `IEventService` Binder, `SysVarProvider`, `WifiAdb`, live CAN `0x355`/`0x231`/`0x10C`, аппаратная шайба/мультитач.
