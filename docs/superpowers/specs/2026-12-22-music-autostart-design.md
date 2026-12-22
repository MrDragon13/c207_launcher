# C207 Drive — Автозапуск Яндекс Музыки (скрытый старт + сразу play) — Design

**Дата:** 2026-12-22
**База:** ветка `v3-living-cockpit`, HEAD `1710e7f` (v5.24 foundation), 49 suites / 261 tests.
**Статус:** короткий design; решение владельца по поведению подтверждено в чате 22.12.2026.

---

## 1. Зачем

После посадки в машину музыка должна заиграть сама, без открытия приложения: лаунчер загрузился
(холодный старт или выход из ACC-сна) → Яндекс Музыка запускается в скрытом виде и сразу играет.
Ручная пауза уважается в пределах сессии; холодный старт или долгий простой сбрасывают это состояние.
Заодно снимается основная боль P1 #7 (холодный фоновый запуск): сессия Яндекс Музыки уже существует,
`MediaWakePlanner` остаётся запасным путём.

## 2. Поведение (утверждено владельцем)

- **Сессия** = период от холодного старта ГУ до следующего холодного старта. Сбрасывается:
  - сменой `Settings.Global.BOOT_COUNT` (полный ребут);
  - простоем/ACC-сном **≥ 20 минут** (`IDLE_RESET_MS = 20 * 60_000L`) — замер от старта ACC-сна до
    следующего появления лаунчера.
- **Триггер:** один раз при появлении лаунчера после холодного старта и после выхода из ACC-сна.
  Попытка выполняется через ~2 с после готовности (не блокируя первый кадр), только если лаунчер
  активен: `cockpitStarted && !accSleeping && !windowChangesSuspended && !waitingForDisplayReturn`.
  Возврат в лаунчер из другого приложения в ту же сессию повторный запуск не инициирует.
- **Автозапуск включён** (`DriveSettings.musicAutostart = true` по умолчанию), Яндекс Музыка
  установлена, `allow_listener` выдан, в этой сессии нет ручной паузы:
  - если трек уже играет — ничего не делаем;
  - если сессия Яндекс Музыки уже есть (paused) — `play()` без перезапуска;
  - иначе — скрытый запуск Яндекс Музыки (закадровый VirtualDisplay, без вывода на экран) →
    ждём появления её `MediaSession` (до ~10 с) → `transportControls.play()` → подтверждение
    `PLAYING` (до ~3 с). Если сессия не появилась — один запасной путь
    `MediaWakePlanner`-типа (`requestBackgroundPlay()`: targeted media key → global по таймауту),
    затем ещё до ~3 с ждём `PLAYING`. Не вышло — тихо сдаёмся, пишем в лог/диагностику.
- **Ручная пауза:** переход `PLAYING → PAUSED`, не вызванный нашим `pauseForSuspend()` (ACC-сон) и
  не при активном системном звонке (`systemCallActive`/`accSleeping`), считается ручной паузой →
  `manualPause = true` до конца сессии (сохраняется в SharedPreferences и переживает смерть
  процесса, но не сброс сессии). Любой переход в `PLAYING` (в т.ч. нажатие Play в доке/виджете/
  клавишами/в Яндекс Музыке) снимает `manualPause`.
- **Автопаузы не ставят латч:** наш `pauseForSuspend()` при ACC-сне; пауза при звонке/`systemCallActive`;
  пауза от приоритетных режимов. (Пауза из-за перехвата фокуса другим приложением трактуется как
  ручная — безопасный дефолт: не перебивать другое приложение на следующем ACC.)
- **Открытие Яндекс Музыки пользователем:** существующий скрытый таск переносится на нужный дисплей
  (медиа-зона VD или default display для fullscreen), второй экземпляр/дубль сессии не создаётся.
  После закрытия медиа-зоны играющая Музыка продолжает работать (как сейчас).
- **ACC-сон:** `pauseForSuspend()` (не ручная пауза), политика фиксирует время старта сна, скрытый
  дисплей освобождается. После ACC ON — новая попытка по правилам сессии.
- **Freeform-режим хоста окон:** автозапуск не выполняется (только VD-режим по умолчанию); тихо
  пропускаем и пишем в лог.
- **Выключенная настройка / нет пакета / нет allow_listener / ошибка:** тихо пропускаем, без
  диалогов и без влияния на старт лаунчера; статус виден в `C207AutoStart`-логе и строке диагностики.

## 3. Как устроено

- **Настройка:** `DriveSettings.musicAutostart: Boolean = true`; `DriveSettingsCodec` (ключ
  `"musicAutostart"`), строгий импорт `SettingsBackup.importStrictFromJson` читает ключ с фолбэком;
  экспорт идёт через `DriveSettingsCodec` автоматически. UI: `Switch` `switchMusicAutostart`
  «Автозапуск Яндекс Музыки» на вкладке «Музыка» (`settingsPageMusic`, рядом с 4 существующими).
- **Чистая политика:** `media/MusicAutostartPolicy.kt` — `MusicAutostartState(bootCount, manualPause,
  accSleepStartedAtMs)`, `MusicAutostartStateStore` (интерфейс load/save), правила
  `onLauncherReady(bootCount): Boolean`, `onAccSleepStarted()`, `onUserPaused()`,
  `onPlaybackStarted()`, `IDLE_RESET_MS = 1_200_000L`; время — через инъектируемые часы.
  Хранилище: `media/MusicAutostartStore.kt` (SharedPreferences `c207_music_autostart`, плюс
  `currentBootCount()` из `Settings.Global.BOOT_COUNT`).
- **Детектор переходов:** `media/PlaybackTransitionTracker.kt` (чистый): `onState(isPlaying, isPaused)`
  + `noteInternalPause()` + `isPauseExempt` → `PLAYBACK_STARTED` / `USER_PAUSED` / `null`.
  `MediaSessionController` получает колбэки `onUserPaused`, `onPlaybackStarted`, предикат
  `isPauseExempt`; добавляет `pauseForSuspend()`, `isPlaying()`, `isPlayingPackage(pkg)`,
  `requestBackgroundPlay()` (вызывает существующий wake-planner). Остальные методы и поведение
  (`play`, `pause`, `togglePlayPause`, `next/prev/like/seek`, `MediaWakePlanner`) не меняются.
- **Скрытый дисплей:** `windowing/WarmMusicDisplayHost.kt` — `ImageReader` (1280×576, RGBA_8888,
  maxImages=2, слушатель сразу закрывает images) как surface для `VirtualDisplay` `C207_music_warm`
  (flags: PUBLIC | OWN_CONTENT_ONLY | DESTROY_CONTENT_ON_REMOVAL | TRUSTED), запуск
  `getLaunchIntentForPackage("ru.yandex.music")` с `launchDisplayId` и fullscreen-режимом
  (`setLaunchWindowingMode(1)`); освобождение (`release`) на ACC-сне/`onDestroy`. Рефлексия-логика
  переноса существующих задач выносится из `VirtualDisplayZoneHost` в общий
  `windowing/TaskDisplayMover.kt` (`moveExistingTaskToDisplay(packageName, targetDisplayId,
  fromDisplayId? = null)`); `VirtualDisplayZoneHost.tryMoveExistingTaskToDisplay` делегирует туда
  без изменения поведения. При fullscreen-запуске из лаунчера скрытый таск переносится на display 0
  до `freeformTasks.openFullscreen`.
- **Оркестратор (чистый, без `android.*`):** `media/MusicAutostartController.kt` с портами
  `MusicSessionPort { activePackage, isPlayingPackage, isListenerGranted, isPackageInstalled, play,
  requestBackgroundPlay }`, `WarmMusicPort { ensureLaunched, release }`, `AutostartScheduler
  { schedule(delayMs, task), cancelAll }`; колбэки-предикаты `settingsEnabled`, `canAttempt`,
  `bootCount`; константы `startDelayMs = 2000`, `pollMs = 200`, `sessionWaitMs = 10000`,
  `playWaitMs = 3000`. Состояния попытки: ожидание → запуск/возобновление → ожидание сессии →
  `play()` → ожидание `PLAYING` (fallback `requestBackgroundPlay()` при таймауте сессии → ожидание
  `PLAYING`). Один запуск на активацию (`attemptInFlightOrDone`), сброс флага в `onAccSleepStarted`;
  при отмене/недоступности guard — тихий выход. `diagnosticsSummary()` для панели диагностики.
- **Проводка `MainActivity`:** создание `WarmMusicDisplayHost` и `MusicAutostartController` в
  `setupCoreControllers` после `mediaController`; колбэки `MediaSessionController` → controller;
  `onLauncherReady()` в конце `onCreate` (через `decorView.post`), в `onResume()`, в
  `recheckDisplayOwnership()` после снятия `waitingForDisplayReturn`, в `applySystemPriority` при
  `accSleeping true→false`; `onAccSleepStarted()` при `false→true` (до `mediaController.pauseForSuspend()`);
  `mediaController.pauseForSuspend()` вместо `pause()` в ACC-сне; `onSettingChanged()` из слушателя
  переключателя и `applyImportedSettings`; `warmMusicHost.moveTaskToDisplay(...)` перед
  fullscreen-запуском; `onDestroy` → `musicAutostart.cancel()`, `warmMusicHost.release()`;
  строка статуса в `updateDiagnosticsView`.
- **Freeform-режим:** `canAttempt` включает `useVirtualDisplay`; при Freeform — no-op.

## 4. Не-цели

- Автозапуск других плееров (только `ru.yandex.music`); автоплей после звонка/в середине поездки
  без ACC-цикла; управление громкостью; распознавание «ручной паузы» от перехвата фокуса другим
  приложением (считается ручной); изменение существующего `MediaWakePlanner`-алгоритма.
- Изменения декодера CAN/логов (отдельный этап), верстка/темы, окна/сцены.
- Проверка на ГУ в рамках кодирования — только эмулятор; живой сценарий — на машине после сборки.

## 5. Проверка

- **Юнит (JVM):** `MusicAutostartPolicyTest` (сброс по boot count, порог 20 мин `>=`, ручная пауза,
  play снимает, ACC-сон), `PlaybackTransitionTrackerTest` (PLAYING→PAUSED, internal/exempt,
  PAUSED→PLAYING, начальные состояния), `MusicAutostartControllerTest` на фейках/ручном планировщике
  (запуск скрытого + play при появлении сессии; уже играет; существующая paused-сессия; таймаут
  сессии → fallback; таймаут play; ручная пауза блокирует; сброс после ≥20 мин/нового boot;
  один запуск на активацию; отмена на ACC-сне с `release`; guard false; disabled; нет пакета/прав).
- **Robolectric:** `MusicAutostartStoreTest` (SharedPreferences round-trip), `DriveSettingsTest`
  (default true, JSON round-trip false), `SettingsBackupTest` (строгий импорт поля и отказ на
  неверном типе).
- **Эмулятор:** установка APK, переключатель в настройках, холодный старт: скрытый VD/task/сессия
  (по логам `C207AutoStart`, `dumpsys display`/`media_session`), отсутствие визуального мелькания и
  крашей; повторный запуск не создаёт дубль; поведение при отсутствии сессии/логина не ломает лаунчер.
- **Машина (после сборки):** холодный пуск → играет сама; ручная пауза → ACC-сон <20 мин → при
  возврате тишина; ACC-сон ≥20 мин → играет; полный ребут → играет; Play/пауза с дока/виджета/кнопок
  и из приложения; звонок не ставит ручную паузу; открытие медиа-зоны/полноэкранно подхватывает
  существующую задачу без второго экземпляра; закрытие зоны не глушит музыку.
