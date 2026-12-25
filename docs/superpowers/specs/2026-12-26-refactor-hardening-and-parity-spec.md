# Спецификация: укрепление рефакторинга и полное допортирование C207 Drive (Zero-Regression)

- **Дата:** 2026-12-26
- **Базовая ветка / коммит:** `part5-exact-parity` @ `368ac69`
- **Эталон поведения и UI:** `main` @ `8b17617` (не изменять)
- **Связанный отчёт приёмки:** `docs/acceptance/2026-12-25-emulator-5554/REPORT.md`
- **Принцип:** **нулевой регресс**. Ни одна рабочая функция, анимация, жест, отступ или защитный инвариант не могут быть потеряны при рефакторинге. Если в ходе реализации обнаруживается пробел относительно `8b17617` или скрытый баг — он фиксируется и **компенсируется в той же фазе** вместе с тестом.

---

## 1. Ненарушимые инварианты и утверждённые решения

### 1.1 Жёсткие технические инварианты
| Инвариант | Требуемое значение | Проверка |
|---|---|---|
| Идентификатор / версия | `versionCode = 2`, `versionName = "5.29"`, `android:sharedUserId = "android.uid.system"` | `app/build.gradle.kts`, `AndroidManifest.xml` |
| БД бортжурнала | `board_journal.db`, Room `version = 5`, **0** `fallbackToDestructiveMigration*` | `BoardJournalDatabase.kt`, `BoardJournalRoomMigrationTest` |
| Безопасность CAN | **0** `canWrite` / команд записи на шину; `0x355.b1` только диагностика | `git grep` по main-исходникам |
| Топливо / индикация | Бак `66 л`, отображение по умолчанию в `%`, тап переключает `% ↔ л`; подписи `Режим LIM` / `Режим TEMPO` | Unit-тесты + визуальная проверка |
| Debug HTTP | `127.0.0.1:8765`, `debugHttpEnabled = false` по умолчанию; запускается только по настройке или ADB `com.c207.drive.action.DEBUG` | `DebugHttpServer`, `DriveSettings`, `DebugToolsControllerTest` |
| Импорт бэкапа | `wifiAdbAutoStart = false` при импорте (при сохранении проверки типа ключа) | `SettingsBackup.kt` + тесты |
| Гигиена кода | UTF-8 без BOM, **0** `!!` в main-исходниках, **0** raw `Thread`/`HandlerThread` | `tools/quality/*.ps1` |
| Читаемость `MainActivity.kt` | `≤ 280 LOC` **без** сжатия в однострочники (максимальная длина строки `≤ 160` символов) | `tools/quality/` + ревью diff |
| Подпись APK | `zipalign -p -f 4` → `apksigner --v4-signing-enabled false` (AOSP platform key) | Скрипт установки на `emulator-5554` |
| Тестовый таргет | Только **`emulator-5554`** (`192.168.1.92:5555` и `127.0.0.1:5555` не трогать) | `adb -s emulator-5554` |

### 1.2 Утверждённые пользовательские решения (не считать регрессиями)
1. **Кнопка Wi-Fi в топ-баре (`dockSystemShade`)** намеренно скрыта (`View.GONE`) — заменена свайпом вниз от верхнего бара (в том числе по цифрам часов).
2. **Кнопка `←` во временной Яндекс Музыке** (открытой двойным тапом по обложке) намеренно отправляет честный системный `KEYCODE_BACK` везде; пустой VD после явного `Back` закрывается через `ZoneAwakePolicy.canAutoCloseEmpty(..., afterUserBack = true)` после 2 подряд проверок.
3. **Обычный каталог приложений (`openApplicationsOverlay`)**: `assignMode = false` → обычный тап открывает приложение в fullscreen, долгий тап открывает target picker (`Левая` / `Правая` / `Fullscreen`). Режим выбора приложения для зоны (`pendingAppAssignZoneId != null`) включает `assignMode = true` → тап назначает приложение в выбранную зону; закрытие оверлея сбрасывает оба флага.
4. **Верхний бар и старт**: плавающие отступы `14px`, строго центрированные часы / Media Pill, `Theme.C207Drive.Boot` + бесшовный `bootVeil` до применения темы и сцены.
5. **Вкладка «Автомобиль» в настройках**: `ScrollView` с компактными высотами и необрезанной подсказкой.
6. **Статус `Wi-Fi ADB`**: честный `probeStatus(checkSocket = true)` (без захардкоженного `5555`).

---

## 2. Зафиксированная исходная точка (`368ac69`)

По факту замера кодовой базы:
- `MainActivity.kt` формально `253 LOC`, но содержит 27 строк длиннее 200 символов (максимум: `L168` = **1386 символов**, `L167` = **699**, `L162` = **445**).
- `CockpitShellBinder.kt` вырос до **1033 LOC** (новый мини-монолит).
- Прочие крупные файлы в `app`: `BoardJournalOverlay.kt` (1308 LOC), `BoardJournalService.kt` (1050 LOC), `JournalRepository.kt` (804 LOC), `QuickControlsAndSettingsController.kt` (644 LOC), `WorkspaceStageController.kt` (597 LOC).
- Три раздельных владельца `VehicleState`: Hilt-синглтон в `AppBindingsModule.kt`, приватный `VehicleStateStore` в `VehicleStateRepository.kt:51` (создаётся внутри `TelemetryController.kt:30`) и `CockpitVehicleStateHolder` в `MainActivity.kt`.
- Неиспользуемые в прод-коде файлы `feature-cockpit`: `CockpitStore` (46), `CommandRouter` (255), `Commands` (72), `CockpitViewModel` (98), `CockpitReducer` (72), `CockpitModels` (98), `CockpitComposeTheme` (102), а также `ShellOverlayWindowHost` (359 — требует решения под HU).
- Невызываемые контракты:
  - `ZoneWindowController`: `applySceneTransition`, `reconcileSceneGeometry`, `awaitSceneWindows`, `zonesToRefocus`.
  - `MediaAutostartCoordinator`: `onSceneApplied`, `onMusicVisibilityChanged`.
  - `AdaptiveSurfacePolicy` / `VisibilityHysteresis`: `VERIFIED_VEHICLE_ALERT`, `SCENE_RECOVERY`, `SCENE_TRANSITION`.
- 4 неблокирующих предупреждения `Executors.newSingleThreadExecutor()`: `ActivityMediaAndPriorityHelper.kt:37`, `TelemetryController.kt:29`, `DebugToolsController.kt:72`, `IEventServiceBridge.kt:218`.
- `CockpitShellHost.kt:141,189`: `dockIdleClockBar.setOnClickListener` перекрыт `setOnTouchListener`.
- 10 предупреждений компилятора в `WorkspaceStageController.kt:342–431` и 1 в `ZoneAwakePolicy.kt:6`.
- Тесты на `368ac69`: `:app` **487/487**, `:infra-windowing` **5/5**, 4/4 гейта зелёные, `AndroidRuntime:E` пуст.

---

## 3. Протокол компенсации пробелов (обязателен в каждой фазе)

1. Если во время работы в любой фазе обнаружено расхождение с `8b17617`, race condition, неполная очистка ресурсов, мёртвая ветка или отсутствие проверки ошибок — **не обходить молча**.
2. Классифицировать находку:
   - **Blocker / Functional gap** → исправляется в текущей фазе + добавляется unit-тест (или живая проверка на `emulator-5554` с фиксацией скрина/лога).
   - **HU-only gap** (зависит от аппаратных шин/сервисов C207) → вносится в чеклист Фазы 6 с точным критерием проверки и кодовым якорем.
   - **Out-of-scope structural cleanup** → вносится в отдельный пункт бэклога без смешивания с текущей фазой.
3. Изменение поведения, отличное от `8b17617`, допустимо только по явному подтверждению пользователя.

---

## 4. План работ по фазам

### Фаза 0 — Фиксация базовой линии (Baseline & Repo Hygiene)
**Цель:** обеспечить объективный эталон для сравнения «до/после» на всех следующих фазах.
- Снять и сохранить контрольный набор скринов `emulator-5554` на `368ac69`: главный экран (часы и скорость), `focus_100` (Media Pill), каталог compact 3×3 / expanded 4-col, Studio, Zone Actions, Settings (6 вкладок), Diagnostics, Vehicle Center, Board Journal, Night Drive, выход `←` из временной Яндекс Музыки.
- Подтвердить зелёный прогон 4 гейтов, `:app:testDebugUnitTest` (487/487), `:infra-windowing:testDebugUnitTest` (5/5).
- Решить судьбу untracked `docs/REVIEW_BUGS_CURRENT_VS_MAIN_2.md`, `_3.md`, `_4.md`: перенести в `docs/archive/` (или удалить по согласованию с пользователем), чтобы убрать устаревший шум.
- **DoD:** чистый baseline-набор скринов и зелёные проверки зафиксированы.

### Фаза 1 — Честная декомпозиция `CockpitShellBinder.kt` и разгрузка `MainActivity.kt`
**Цель:** убрать скрытое раздувание файлов без единого изменения поведения.
- Выделить из `CockpitShellBinder.kt` (1033 LOC) три сфокусированных класса в `app/src/main/java/com/c207/drive/ui/shell/`:
  1. **`KnobFocusController`** (≈140–180 LOC): `workspaceFocusTargets`, `claimDockKeyboard`, `moveWorkspaceFocus`, `rotateFocus`, `collectFocusableViews`, `touchKnobFocusTimer`, `clearKnobFocusVisuals`, `dockKeysActive`, 15s таймер.
  2. **`ZoneSceneCoordinator`** (≈180–240 LOC): `resolveVdProfile`, `buildProfile`, `applyActiveProfile`, `launchAppInZone`, `onZoneTouched`, `onZoneClosed`, `handleNavigationGesture`, `openPreferredMedia`, `openZoneActions`, `ensureInitialLayout`, `temporaryMusicSceneId`, `maximizedZoneId`, `customLeftPercentOverride`.
  3. **`ShellPlatformCoordinator`** (≈140–180 LOC): `runNtpSync`, `runExportBackup`, `runRestoreBackup`, `expandSystemShade`, `expandSystemRecents`, `buildDiagnosticsSummary`, `refreshDiagnosticsPanel`, `refreshDiagnosticEventsIfVisible`, `resolveAppLabel`, `resolveCurrentHomeLabel`.
- Оставшийся `CockpitShellBinder.kt` становится тонким связывателем (`≤ 400 LOC`).
- Перенести фабричную сборку `EventCenterBridge`-колбэков, `McuLogObserver`-колбэков и `CockpitShellBinder`-wiring в `MainRuntimeFactory.kt` (или выделенный `MainShellFactory.kt`).
- **Переформатировать `MainActivity.kt`** в нормальный многострочный Kotlin (`≤ 160` символов на строку, **`≤ 280 LOC` честно**).
- Добавить проверку максимальной длины строки в `tools/quality/` (предупреждение для `MainActivity.kt > 160` символов).
- **DoD:** поведение 1:1 с `368ac69`, `CockpitShellBinder ≤ 400 LOC`, `MainActivity ≤ 280 LOC` и читаемая, 4/4 гейта, все тесты зелёные, визуальное совпадение скринов с Фазой 0.

### Фаза 2 — Тестовая страховка на свежепортированные механизмы
**Цель:** закрыть слепые зоны unit-тестами перед поведенческими правками и удалением мёртвого кода.
Добавить целевые unit-тесты (Robolectric / JUnit, без новых зависимостей):
1. **`KnobFocusControllerTest`**:
   - в main view `ROTATE_RIGHT`/`LEFT` делегируется в media next/prev, а не в фокус;
   - наклон при `dockKeysActive = false` двигает фокус по взвешенной дистанции `along + across * 3f`;
   - `claimDockKeyboard` активирует док, `ENTER` после первичного claim не делает двойной клик;
   - wrap-around в доке и оверлее;
   - `SeekBar` с `id = R.id.seekArtworkMotion` получает `DPAD_LEFT`/`DPAD_RIGHT`;
   - 15s таймер вызывает `clearKnobFocusVisuals` без сброса `dockKeysActive`.
2. **`AppCatalogControllerTest`** (расширение):
   - `assignMode = false`: тап по карточке и compact-плитке вызывает `onLaunchFullscreen`;
   - `assignMode = true`: тап вызывает `onLaunchInZone(pkg, null)`;
   - закрытие оверлея сбрасывает `assignMode` и `pendingAppAssignZoneId`.
3. **`ZoneSceneCoordinatorTest`**:
   - `resolveVdProfile(id)` учитывает `maximizedZoneId` и `customLeftPercentOverride`;
   - `launchAppInZone` сохраняет `navAppLabel` (не сбрасывает на `"Yandex Navi"`) и сохраняет соседние активные зоны;
   - `onZoneClosed("media")` очищает `temporaryMusicSceneId` и возвращает нативный виджет.
4. **`SceneMenuControllerTest`** (расширение):
   - `btnStudioReset` сбрасывает `draftProfileId = ID_CITY_70_30`, `draftLeftPercent = 70`, `draftNavPackage = "ru.yandex.yandexnavi"`, `draftMediaPackage = null`.
5. **Diagnostics / Debug / ADB / ACC tests**:
   - `toggleWifiAdb` блокирует кнопку (`isEnabled = false`) на время IO и вызывает refresh строго после завершения;
   - `DebugToolsController.start()` не стартует HTTP-сервер, а `onSettingsChanged()` / `syncHttp()` стартует/останавливает его по `debugHttpEnabled`;
   - `AccSleepSessionGate` при `sync(true)` + `onOemAccSleepState(true)` не запускает новый `onAccSleepStarted()`, а только на реальном переходе `false → true`;
   - `PlatformActionsController` шлёт `ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM` при `applyBrightness` и `applyNightDriveDim`/`restoreNightDriveBrightness`;
   - `onAccPrepare` сохраняет настройки через `saveConfirmed` и уведомляет журнал.
- **DoD:** все новые и существующие тесты зелёные (`0` failures / errors / skipped).

### Фаза 3 — Допортирование оставшихся контрактов из `8b17617`
**Цель:** закрыть последние реальные поведенческие расхождения, найденные при сравнении с `main@8b17617`.
1. **Транзакционные переходы VD (`ZoneWindowController`)**:
   - Встроить в `ZoneSceneCoordinator` существующие методы `applySceneTransition`, `reconcileSceneGeometry`, `awaitSceneWindows`, `zonesToRefocus`.
   - Прокинуть `generation` и `rollbackActivities`: при частичном сбое запуска двух зон откатывать к `previousVisible` с корректной индикацией `SCENE_RECOVERY`.
   - Вызывать `reconcileSceneGeometry` при возврате на передний план / смене конфигурации дисплея.
2. **Гистерезис автозапуска музыки (`MediaAutostartCoordinator` + `VisibilityHysteresis`)**:
   - Вызывать `mediaAutostartCoordinator.onSceneApplied(profileId)` из `ZoneSceneCoordinator.applyActiveProfile`.
   - Вызывать `mediaAutostartCoordinator.onMusicVisibilityChanged(visible)` через `VisibilityHysteresis(holdMs = 220L)` при изменении видимости зоны `media`.
   - Покрыть unit-тестами защиту от флаппинга (переключение `< 220 мс` не триггерит ложный автозапуск).
3. **Арбитраж `STATUS_CAPSULE` через `AdaptiveSurfacePolicy`**:
   - Подключить `VERIFIED_VEHICLE_ALERT`, `SCENE_RECOVERY` (кликабельный chevron → `Zone Actions` / повтор применения), `SCENE_TRANSITION`.
   - Сохранить строгий приоритет: `OEM_SUSPENDED` > `systemCallActive` > `VERIFIED_VEHICLE_ALERT` > `USER_PANEL` > `SCENE_TRANSITION` > `SCENE_RECOVERY` > `VOLUME` > `MEDIA`/`MEDIA_RETURN` > `CLOCK`.
   - Тап по капсуле `VERIFIED_VEHICLE_ALERT` открывает Vehicle Center; тап по `SCENE_RECOVERY` — `Zone Actions` / повтор.
   - Покрыть unit-тестами порядок приоритетов и клики.
4. **Доступность и чистота клика по часам (`CockpitShellHost.kt:141,189`)**:
   - Убрать конфликт `setOnClickListener` + `setOnTouchListener` на `dockIdleClockBar`.
   - Реализовать единый обработчик с корректным вызовом `view.performClick()` на `onSingleTapConfirmed` (для TalkBack/accessibility), сохранив свайп вниз в системную шторку.
- **DoD:** все 4 контракта подключены, покрыты unit-тестами и проверены на `emulator-5554` (включая откат/восстановление зоны, свайп шторки с цифр часов, тап часов `HH:mm ↔ скорость`).

### Фаза 4 — Единый источник `VehicleState` и безопасная чистка мёртвого кода
**Цель:** убрать тройное владение состоянием и путающие неиспользуемые стеки.
1. **Единый `VehicleStateStore`**:
   - Устранить создание приватного `VehicleStateStore` внутри `VehicleStateRepository.kt:51`.
   - Инжектировать Hilt-синглтон `VehicleStateStore` (или единую фабрику в `AppBindingsModule`) в `TelemetryController` / `VehicleStateRepository` с сохранением удобных тестовых параметров (`clockMs`, `lockLatch`, `bootCount`).
   - Проверить, что все подписчики (`VehicleStateSource`, `CockpitVehicleStateHolder`, `BoardJournalService`, `DebugToolsController`, UI) читают один поток данных.
   - Написать тест, подтверждающий доставку CAN-обновления от `TelemetryController` в `VehicleStateSource` Hilt-синглтон.
2. **Безопасное удаление мёртвого кода `feature-cockpit`**:
   - Перед удалением каждого файла выполнить проверку **0 ссылок** в `app/`, `feature-*/`, `infra-*/`, `core-*/`, XML layouts, Manifest, reflection-строках и тестах.
   - Кандидаты на удаление: `CockpitStore.kt`, `CommandRouter.kt`, `Commands.kt`, `CockpitViewModel.kt`, `CockpitReducer.kt`, `CockpitModels.kt`, `CockpitComposeTheme.kt` (плюс их мёртвые тесты).
   - **Сохранить живое ядро**: `MotionChoreographer`, `NativeLayoutMotion`, `ArtworkTransition`, `SceneLayoutDrawable`, `AppDrawerCatalog`, `ShellStateV3`, `AdaptiveSurfacePolicy`, `VisibilityHysteresis`, `CockpitVehicleStateHolder`.
   - **Исключение — `ShellOverlayWindowHost.kt` (359 LOC)**: **НЕ удалять** до проверки `TYPE_NAVIGATION_BAR_PANEL` на живом C207 HU; пометить точным KDoc-статусом `HU-pending`.
- **DoD:** 1 владелец `VehicleState` подтверждён тестом, мёртвый код удалён, `check-modules.ps1` и все тесты зелёные, сборка без регрессий.

### Фаза 5 — Гигиена потоков, предупреждений и подготовка выноса Бортжурнала
**Цель:** устранить технический долг по concurrency и предупреждениям компилятора.
1. **Замена 4 ad-hoc `Executors.newSingleThreadExecutor()`**:
   - `ActivityMediaAndPriorityHelper.kt:37`
   - `TelemetryController.kt:29`
   - `DebugToolsController.kt:72`
   - `IEventServiceBridge.kt:218`
   - Перевести на корутинные `SupervisorJob` + `Dispatchers.IO.limitedParallelism(1)` (с инжектируемым `CoroutineDispatcher` для тестов) и гарантированным `cancel()` в `release()`/`onDestroy()`.
   - Убедиться, что порядок задач (FIFO) сохраняется строго 1:1 (критично для IEventService, CAN-телеметрии и записи debug-логов).
2. **Чистка warning'ов компилятора**:
   - Устранить 10 предупреждений `Condition 'previous == null' is always 'false'` и лишние safe calls в `WorkspaceStageController.kt:342–431`.
   - Почистить unused parameter `zoneId` в `ZoneAwakePolicy.kt:6` (или задокументировать/согласовать с тестами).
3. **Подготовка декомпозиции Бортжурнала** (отдельная серия PR, не смешивать с Фазами 1–4):
   - Зафиксировать границы переноса из `app`: `BoardJournalOverlay.kt` (1308 LOC), `BoardJournalService.kt` (1050 LOC), `JournalRepository.kt` (804 LOC) → `feature-journal` / `infra-storage`.
   - Условие: `board_journal.db`, Room v5, формат бэкапа и все 8 вкладок остаются **100% обратно совместимыми** (`BoardJournalRoomMigrationTest` + `BoardJournalServiceLifecycleTest`).
- **DoD:** `WARN: ad-hoc Executors` = 0 для перечисленных 4 файлов, 0 новых warning'ов компилятора, FIFO-порядок и `release()` покрыты тестами.

### Фаза 6 — Итоговая приёмка (`emulator-5554` + чеклист живой HU C207)

#### 6.1 Автоматическая и визуальная приёмка на `emulator-5554`
- 4/4 гейта (`check-modules`, `check-no-double-bang`, `check-no-raw-thread`, `check-utf8`) + проверка длины строк `MainActivity.kt`.
- `:app:testDebugUnitTest --offline` и `:infra-windowing:testDebugUnitTest --offline` — 0 failures / errors / skipped.
- Установка AOSP platform-signed APK на `emulator-5554`, `AndroidRuntime:E` пуст.
- Сквозной визуальный прогон и сравнение с baseline из Фазы 0:
  - Старт через `bootVeil` → главный экран (нет дёрганий), центрированные часы `HH:mm ↔ скорость`.
  - Все сцены (`CITY_70_30`, `FOCUS_100`, `CUSTOM`, `DRIVING_7030` при `startupMode`).
  - 2-finger swipe (максимизация карты + возврат, синхронно с VD), 3-finger swipe down по зоне.
  - Двойной тап по обложке Яндекс Музыки → Поиск → `←` (клавиатура) → `←` (`My Vibe`) → `←` (чистый возврат на виджет, без чёрного экрана).
  - Кнопки музыки после `onStop() → onStart()`, лайк/дизлайк, `flipIcon`.
  - Обычный каталог (тап = fullscreen, долгий тап = target picker) vs `Zone Actions` / `Studio` (`assignMode = true` + `btnStudioReset`).
  - Diagnostics (`onCanLogEvent` живое обновление, `Wi-Fi ADB` busy + реальный статус, Debug HTTP по `DEBUG` intent и после рестарта при `debugHttpEnabled=true`, экспорт/шаринг отчёта с `summaryText`).
  - `STATUS_CAPSULE` (`VERIFIED_VEHICLE_ALERT`, `SCENE_RECOVERY`, `SCENE_TRANSITION`), свайп-шторка с цифр часов.
  - `Night Drive` (плавный fade-out, восстановление яркости в `onStop`/`onDestroy`, отсутствие двойной записи яркости).
  - `Vehicle Center` (поворотники с `stopBlinker()` в `onPause()` / закрытии, `E`-чип, климат) и все 8 вкладок Бортжурнала.
  - Долгий тап на `←` открывает системный Recents; аппаратный долгий `KEYCODE_BACK` открывает каталог.

#### 6.2 Чеклист для живой магнитолы C207 (Android 14 HU)
- [ ] `ShellOverlayWindowHost` (`TYPE_NAVIGATION_BAR_PANEL` поверх системного статус-бара).
- [ ] `statusBars()` с freeform child tasks и поведение при `hideStatusBar`.
- [ ] `IEventService` reconnect + `readGearType()` snapshot-on-connect + живой поток `CAN1` в `BoardJournalService`.
- [ ] `onAccPrepare` (flush настроек + журнала), `AccSleepSessionGate` (отсутствие сброса 20-минутного окна при пересоздании Activity во сне ACC), `autoRestoreAfterAcc`.
- [ ] Камера `360°` (`com.ivicar.avm`, выход из Night Drive, `autoRestoreAfter360`), `COMAND` (`com.szchoiceway.customerui`), входящий звонок BT.
- [ ] Шайба (`rotate` треки в main, `tilt` фокус, `claimDockKeyboard`, `seekArtworkMotion`, wrap-around, 15s таймер) и отсутствие двойных срабатываний (`100ms` dedupe).
- [ ] Аппаратная подсветка по `ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM`.
- [ ] `OpenDocument`-пикеры (обновление APK `≤ 256 MB` через `FileProvider`, восстановление бэкапа журнала через confirm dialog).
- [ ] WireGuard VPN и `PreferredWifiController`.
- [ ] Аппаратные поворотники в `Vehicle Center` и GPS-телеметрия в движении.

---

## 5. Стратегия коммитов и отката

- **Один коммит = одна фаза** (или логическая подфаза внутри Фазы 1/5) на ветке `part5-exact-parity` (или новой ветке от `368ac69` — по выбору пользователя).
- Запрещено переходить к следующей фазе, пока текущая не прошла: гейты, unit-тесты, сборку и проверку на `emulator-5554`.
- При любой регрессии: немедленный `fix-forward` в той же фазе или `git revert` коммита фазы.
- Запрещено добавлять новые сторонние библиотеки/плагины без проверки offline-сборки (`--offline`) и явного обоснования.
- Обновлять `docs/acceptance/2026-12-25-emulator-5554/REPORT.md` (или новый файл приёмки) после каждой значимой фазы с новым `SHA-256` APK и точным числом тестов.
