# C207 Drive 2 — Adaptive Cockpit (`v2` Bundle README)

Этот архив содержит актуальное состояние проекта **C207 Drive 2** (`com.c207.drive`), собранное и проверенное на реальном головном устройстве **MEKEDE W207BP-685B-2K** (`GT7HPro-CAR`, Android 14 / API 34, `2400×896`, `300 dpi`, `55 Гц`) для автомобиля **Mercedes-Benz E-Class Coupé C207 (2013, COMAND NTG 4.5, Harman/Kardon, OEM 360°)**.

Файл составлен специально для анализа и продолжения разработки другой моделью / агентом без потери контекста.

---

## 1. Структура архива (что где лежит)

| Путь в архиве | Назначение |
|---|---|
| `README.md` | Этот файл: навигация по архиву, архитектура, факты устройства и правила безопасности |
| `C207Drive_v2_Report_and_Vision.md` | Полный отчёт о выполненной работе (Phase 0–2), текущий статус, продуктовое видение и дорожная карта (Phase 3–4) |
| `SCREENSHOTS_GLOSSARY.md` | Подробный глоссарий всех 17 скриншотов (что изображено, какой профиль, какие границы и режим верхнего бара) |
| `C207Drive-v2-alpha-platform.apk` | Собранный и подписанный AOSP `platform`-ключом APK (`android.uid.system`, UID `1000`), проверенный на ГУ |
| `screenshots/` | 17 реальных скриншотов `2400×896` с ГУ (`adb exec-out screencap -p`) + копия глоссария `GLOSSARY.md` |
| `source/` | Полный Gradle-проект (`build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `app/build.gradle.kts`, `app/src/main`, `app/src/test`) |
| `docs/` | Проектные спецификации и планы (`docs/superpowers/specs/...`, `docs/superpowers/plans/...`) |

---

## 2. Ключевые технические факты (проверено на реальном ГУ)

- **Экран и плотность:** `2400×896` landscape (`ROTATION_90`), override density `300 dpi` (`1 dp ≈ 1.875 px`), частота `55 Гц`, `mMinSizeOfResizeableTaskDp = 220` (`~412.5 px`).
- **Верхний бар ZXW:** `112 px` (`SystemUI`). На данной прошивке **успешно скрывается** через `WindowInsetsController.hide(WindowInsets.Type.statusBars())` + `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` (переключатель в «Быстрых настройках»); в штатном режиме визуально интегрирован градиентным козырьком `topVisorStrip`.
- **Нижний системный док:** постоянная панель `2400×104 px` (`Rect(0, 792, 2400, 896)`). Все приложения размещаются строго выше `y = 792` (с учётом `14 px` отступов: `bottom = 778`).
- **Управление окнами сторонних приложений:** используется **freeform** через reflection к `IActivityTaskManager.getService()` (`getTasks(20, false, false, 0)`, `setTaskWindowingMode(taskId, 5, false)`, `resizeTask(taskId, bounds, 1)`) с последующей проверкой фактических `WindowConfiguration.bounds` у `RunningTaskInfo`. Это **не** `TaskView` (`TaskViewNavigationHost` и `VirtualDisplayNavigationHost` — заглушки).
- **Скруглённые углы и защита от сдвига:**
  - `ZoneFrameOverlay` (`TYPE_APPLICATION_OVERLAY`) рисует неперехватывающую касания (`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`) маску скруглённых углов (`radius = 26 px`) и рамку `#38404A` поверх активных freeform-зон.
  - `C207DragGuard` (`FLAG_NOT_FOCUSABLE`, без `FLAG_NOT_TOUCHABLE`) блокирует перетаскивание за правую часть системного заголовка (`x >= +120 px`, `h = 46 px`, где `— □ ×`), не мешая кнопке `←` приложения.
  - `reconcileDriftedZones()` (раз в `1.2 сек`) возвращает сдвинутое окно на место.
- **Профили зон:** `Город 70/30` (`1651×652`), `Поездка 80/20` (`1886×652`), `Инфо 50/25/25` (`1172×652` + 25% Музыка + 25% Авто C207 Coupé) и `Свой профиль` (`50%..80%`). Поддерживается запуск полной `ru.yandex.music` в зоне 30% (`Rect(1680, 112 - 2400, 792)`), но при `384 dp` её интерфейс узок, поэтому по умолчанию используется `Mini Media` с кнопкой перехода.
- **Права и подпись:** `applicationId = "com.c207.drive"`, `android:sharedUserId="android.uid.system"`, `MANAGE_ACTIVITY_TASKS`, `SYSTEM_ALERT_WINDOW`, подпись AOSP `platform` (`SHA-256: c8a2e9bc...`).

---

## 3. Карта исходного кода (`source/app/src/main/java/com/c207/drive/`)

- `MainActivity.kt` — тонкий shell-хост: связывает док, оверлеи, инсеты, жизненный цикл и `snap-back`.
- `core/model/`:
  - `VehicleSignal.kt` — `VehicleSignal<T>` (`VALID`, `STALE`, `UNAVAILABLE`, `UNVERIFIED`) и `VehicleState`.
  - `WorkspaceModels.kt` — `WorkspaceProfile`, `ZoneSpec`, `ContentSpec`, `BuiltInProfiles`, `WorkspaceValidator`.
- `core/geometry/WorkspaceGeometryEngine.kt` — чистый расчёт координат зон с `outerPaddingPx = 14`, `zoneGapPx = 14`, `dockHeightPx = 104`.
- `windowing/`:
  - `AppTaskController.kt` — контракт `TaskPlacementResult`, `TaskSnapshot`, `AppTaskController`.
  - `FreeformTaskController.kt` — реализация freeform + проверка `observed bounds` + `adoptAndResizeIfRunning` + `reconcileDriftedZones` + `oemPriorityActive`.
  - `ZoneFrameOverlay.kt` — скругление углов (`C207ZoneFrame_*`) и блокировка перетаскивания заголовка (`C207DragGuard_*`).
- `vehicle/`:
  - `BroadcastSanitizer.kt` — allowlist `EventCenter` actions, валидация диапазонов и санация логов.
  - `VehicleStateRepository.kt` — TTL-модель сигналов; **скорость 0 / null никогда не означает `P`**, двери по умолчанию `UNAVAILABLE`.
  - `OemActionGate.kt` — безопасные вызовы COMAND, 360°, DSP, ZLink, Настроек ZXW.
- `shell/CockpitCoordinator.kt` — конечный автомат оверлеев (`NONE`, `START_MENU`, `VEHICLE_CENTER`, `QUICK_CONTROLS`, `WORKSPACE_STUDIO`), `Back` и приоритет камеры 360°.
- `EventCenterBridge.kt`, `MediaSessionController.kt`, `MusicNotificationListener.kt`, `TelemetryController.kt`, `AppDrawerCatalog.kt`, `DriveSettings.kt`.
- Юнит-тесты (`source/app/src/test/java/com/c207/drive/`): **11 test suites, 21 тест — все проходят** (`gradle testDebugUnitTest assembleDebug --no-daemon`).

---

## 4. Жёсткие ограничения и правила безопасности (для следующей модели)

1. **Не менять** `/system`, `/system_ext`, `/vendor`, `boot`, `super`, `vbmeta`, не отключать `verity` и не останавливать `SystemUI`, `EventCenter`, MCU или камеру 360°.
2. **Не регистрировать** глобальный `TaskOrganizer` в production без отдельного изолированного R&D.
3. **Не менять** `applicationId`, `sharedUserId` и AOSP `platform` подпись без плана миграции.
4. **Не назначать** `CATEGORY_HOME` / лаунчер по умолчанию без отдельного согласования (штатный `QuickstepLauncher` остаётся резервным откатом).
5. **Не отправлять** raw-команды в CAN и не додумывать значения CAN-сигналов (`UNKNOWN`/`UNVERIFIED` ≠ `false`/`0`/`P`).
6. При работе с `ru.yandex.music` учитывать, что её манифест запрашивает portrait: запускать только через freeform `launchBounds`, а не полноэкранным `monkey`, чтобы не переворачивать экран в `ROTATION_0`.

---

## 5. Что осталось сделать (следующие этапы)

- **Phase 3:** Подключить ГУ к живой CAN-шине C207, снять дампы в `CAN Lab` (двери FL/FR, багажник, капот, габариты, селектор `P`, ремень, топливо, климат), написать декодеры `MCU_CAR_CAN_INFO` с юнит-тестами, добавить интерактивную подсветку силуэта C207 Coupé и контекстные уведомления.
- **Phase 4:** Длительные дорожные тесты (ACC sleep/wake, 360°, COMAND, звонки BT), ночная тема по сигналу габаритов, оптимизация под `55 Гц`.
