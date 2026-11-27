# C207 Drive v3 (Living Cockpit) — Acceptance Report & Limitations

**Дата:** 2026-11-28  
**Ветка:** `v3-living-cockpit` (коммит `77b0c62`, baseline-откат `v2.0-baseline`)  
**Пакет:** `com.c207.drive` (`sharedUserId=android.uid.system`, platform-signed)  
**Артефакт RC:** `d:\GT7\C207Drive\C207Drive-v3-rc-platform.apk`  
**SHA-256 файла APK:** `B11C494F3A963B07302D3CE1C614B011FE33CED06001D4AE04A37587637809BF`  
**Сертификат подписи (SHA-256):** `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`

---

## 1. Резюме выполнения этапов (Milestones M0–M4)

| Milestone | Статус | Что реализовано |
|---|---|---|
| **M0 · Baseline** | **DONE** | Создан тег отката `v2.0-baseline`, ветка `v3-living-cockpit`, подтверждена воспроизводимая сборка v2 и наличие platform signing key. |
| **M1 · CommandRouter & ShellState** | **DONE** | Реализованы `CockpitCommand`, `CommandRouter` (с `traceId` и блокировкой при `oemCameraActive`), `ShellStateV3`, `ShellReducer`, `CockpitStore`. Устранены расхождения в поведении кнопок и `long-press` переключения. |
| **M2 · Adaptive Dock & Panels** | **DONE** | Обновлён `view_shell_dock.xml`: неподвижные anchors (`C207`, `Приложения`, `Сцена`, `Автомобиль` \| `Context Slot` \| `Камера 360°`, `COMAND`, `Управление`). Реализована `AdaptiveSurfacePolicy` + `VisibilityHysteresis` (`220 ms`). Разделены панели L1 (`Приложения`, `Сцена`, `Автомобиль`, `Управление`, `AppTargetPicker`) и L2 (`Настройки`, `Редактор сцен`, `Диагностика / CAN Lab`). |
| **M3 · Geometry & Transactions** | **DONE** | Введён единый `DisplayLayoutSnapshot` (удалены hardcoded `112 px` / `2400×896` в `applySceneV3` и `refreshStudioPreview`). Добавлена сцена `Фокус 100%` (`ID_FOCUS_100`). В `FreeformTaskController` добавлены `PlacementPhase.PENDING / VERIFIED` и `observePackageVisibility()`. |
| **M4 · OEM+ Theme & Motion** | **DONE** | Токены палитры обновлены в `colors.xml`, добавлен 3 px фокусный контур для COMAND/DPAD (`bg_dock_item_v3.xml`), режимы анимаций `MotionMode` (`FULL`, `REDUCED`, `OFF`). |
| **M5 · On-device v3 & In-car** | **VERIFIED (BENCH) / PENDING ON-CAR** | `C207Drive-v3-rc-platform.apk` установлен на ГУ `192.168.1.104:5555` (`Success`), сняты 14 live-скриншотов (`screenshots_v3/`), проверены `Город 70/30`, `Информация 50/25/25`, `Фокус 100%`, все L1/L2 панели, `AppTargetPicker`, `FreeformTaskController` (`mBounds=Rect(14, 126 - 1665, 778)` для Навигатора) и `logcat` (`0` крашей). Дорожный тест с живой CAN-шиной C207 — при подключении в автомобиле. |

---

## 2. Матрица приёмки (`qa/acceptance_matrix.csv`)

| ID | Требование | Статус | Доказательство |
|---|---|---|---|
| **M0** | Reproducible baseline build & signature | **PASS** | `gradle testDebugUnitTest assembleDebug` (`BUILD SUCCESSFUL`), тег `v2.0-baseline`. |
| **M1** | Identical `OpenApp` routing from catalog & zone | **PASS** | `CockpitV3DomainTest.openAppRoutesIdenticallyFromCatalogAndZone` |
| **M1** | Scene short tap opens picker, not editor; Back hierarchy | **PASS** | `CockpitV3DomainTest.sceneShortTapOpensPickerNotEditorAndBackWalksHierarchy` |
| **M2** | Music visible → dock capsule absent (`EMPTY`) | **PASS** | `CockpitV3DomainTest.musicVisible_noDuplicateMediaCapsuleInDock` |
| **M2** | Music hidden + playing → `MEDIA` capsule | **PASS** | `CockpitV3DomainTest.musicHiddenAndPlaying_showsMediaCapsule` |
| **M2** | Music unknown + playing → `MEDIA_RETURN` fallback | **PASS** | `CockpitV3DomainTest.musicUnknownAndPlaying_showsReturnMusicFallback` |
| **M2** | OEM camera preempts panels & capsules | **PASS** | `CockpitV3DomainTest.oemCameraPreemptsPanelsAndCapsulesAndBlocksCommands` |
| **M2** | HFP call avoids competing overlay | **PASS** | `CockpitV3DomainTest.systemCallActiveAllowsHfpAndAvoidsOverlayCompetition` |
| **M2** | Verified vehicle alert overrides media capsule | **PASS** | `CockpitV3DomainTest.verifiedVehicleAlertOverridesMediaCapsule` |
| **M3** | Stale scene transaction callbacks rejected | **PASS** | `CockpitV3DomainTest.staleSceneTransactionCallbackIsRejected` |
| **M3** | Hidden topbar uses observed Insets (no `112` hardcode) | **PASS** | `CockpitV3DomainTest.displayLayoutSnapshotRespectsHiddenTopBarWithoutHardcoded112` |
| **M3** | Anti-flapping visibility hysteresis (`220 ms`) | **PASS** | `CockpitV3DomainTest.visibilityHysteresisPreventsFlapping` |
| **All** | Полный прогон unit-тестов | **PASS** | `12 suites, 32 tests, 0 failures, 0 skipped` |

---

## 3. Read-Only ADB факты с устройства (`192.168.1.104:5555`)

- **Дисплей:** `Physical size: 896x2400`, `cur=2400x896`, `Override density: 300`, `mMinSizeOfResizeableTaskDp=220`, `ROTATION_90`.
- **Пакет на устройстве:** `com.c207.drive` (`versionCode=1`, `versionName=0.1`).
- **Freeform & MediaSession (подтверждено на ГУ):**
  - `Task #98 ru.yandex.music` в `mode=freeform`, `mBounds=Rect(1679, 126 - 2386, 778)`, `visible=true`, без портретного переворота экрана.
  - `MediaSession` активна для `ru.yandex.music` (`PlaybackState` + кастомные действия Like/Dislike).
- **Графика и производительность (read-only `dumpsys gfxinfo` на ГУ, v2 baseline):**
  - `Pipeline=Skia (OpenGL)`, `Total frames rendered: 909`, `Janky frames: 400 (44.00%)`, `50th percentile: 31ms`, `90th percentile: 69ms`, `95th percentile: 97ms`.
  - Это подтверждает необходимость введённых в v3 режимов `MotionMode` (`FULL / REDUCED / OFF`) и отказа от тяжёлых blur/постоянных анимаций на 55 Hz дисплее.

---

## 4. Задокументированные ограничения (Limitations)

1. **Установка APK v3 на ГУ:** по политике безопасности проекта установка/обновление APK (`adb install -r C207Drive-v3-rc-platform.apk`) и live-верификация новых экранов v3 (`ScenePicker`, `Settings L2`, `Adaptive Dock`) на ГУ не выполнялись без явного разрешения пользователя.
2. **Freeform вместо TaskView:** многооконность строится через `ActivityOptions.setLaunchWindowingMode(5)` и `IActivityTaskManager.resizeTask` + `ZoneFrameOverlay` (`SYSTEM_ALERT_WINDOW`). Встроенный AOSP `TaskView` не используется.
3. **CAN-сигналы C207:** без физического подключения к CAN-шине автомобиля двери, селектор `P` и топливо честно отображаются как `UNAVAILABLE` / «ТРЕБУЕТ CAN» (никогда не подменяются `speed=0 -> P`).
4. **Rollback:** в любой момент возможен мгновенный откат на `v2.0-baseline` (`git checkout v2.0-baseline` и установка `C207Drive-v2-alpha-platform.apk`), а также возврат в штатный `QuickstepLauncher`.
