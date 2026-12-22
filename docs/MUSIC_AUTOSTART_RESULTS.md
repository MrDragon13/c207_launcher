# C207 Drive — Автозапуск Яндекс Музыки (v5.25): итоги

**Дата:** 2026-12-22
**Ветка:** `v3-living-cockpit`
**База (до Task 1):** `1710e7f` (v5.24 foundation, 49 suites / 261 tests)
**Финал:** `HEAD` ветки после Task 7 — `docs: v5.25 music autostart architecture, results and signed build`
(этот файл входит в коммит)
**Спецификация:** `docs/superpowers/specs/2026-12-22-music-autostart-design.md`
**План:** `docs/superpowers/plans/2026-12-22-music-autostart.md`
**Архитектура:** `docs/ARCHITECTURE.md` (§8 «Автозапуск Яндекс Музыки»)
**Живой сценарий в машине:** `docs/CAR_LIVE_SESSION_SCRIPT_20261222.md` (телефонный формат) ·
`docs/CAR_SESSION_CHECKLIST_20261222.md` (подробный чек-лист)

---

## 1. Коммиты

| Коммит | Задача | Сообщение |
|---|---|---|
| `249580e` | spec | docs: music autostart design spec and implementation plan |
| `b59fe6b` | 1 | feat: add musicAutostart setting and switch on the Music tab |
| `76a4434` | 2 | feat: music autostart session policy and persisted store |
| `106959c` | 3 | feat: classify manual versus automatic media pauses in MediaSessionController |
| `246b8dc` | 4 | feat: hidden warm VirtualDisplay host for background music launch |
| `cc950f1` | 5 | feat: pure music autostart orchestration state machine with session policy |
| `7e3bb32` | 5 (fix round 1) | fix: make music autostart acc-sleep handling unconditional and re-arm on abort |
| `446b5a8` | 6 | feat: wire hidden Yandex Music autostart into launcher lifecycle |
| `168c113` | 6 (fix round 1) | fix: record acc sleep start only on observed false-to-true transition |
| `c7eef35` | car docs | docs: compact car session verification checklist for v5.24/v5.25 |
| `decbb67` | car docs | docs: account for cold-weather ECO Start/Stop unavailability in car checklist |
| `eeb3a84` | car docs | docs: interactive step-by-step live car session script |
| `6b2f64b` | car docs | docs: rewrite live car session script phone-friendly with merged check blocks |
| HEAD (Task 7) | 7 | docs: v5.25 music autostart architecture, results and signed build |

## 2. Что вошло

| Задача | Компоненты | Тесты |
|---|---|---|
| 1 | `DriveSettings.musicAutostart = true` (ключ `"musicAutostart"`), строгий импорт `SettingsBackup`, `Switch` `switchMusicAutostart` «Автозапуск Яндекс Музыки» на вкладке «Музыка», биндинг в `MainActivity` | `DriveSettingsTest` +1, `SettingsBackupTest` +1 |
| 2 | Чистая `MusicAutostartPolicy` (+`snapshot()`), `MusicAutostartStore` (SharedPreferences `c207_music_autostart` + `BOOT_COUNT`) | `MusicAutostartPolicyTest` 8, `MusicAutostartStoreTest` 4 |
| 3 | Чистый `PlaybackTransitionTracker`, хуки `MediaSessionController` (`onUserPaused`/`onPlaybackStarted`/`isPauseExempt`), `pauseForSuspend()`, `isPlaying()`, `isPlayingPackage()`, `requestBackgroundPlay()`; ACC-сон в `MainActivity` вызывает `pauseForSuspend()` | `PlaybackTransitionTrackerTest` 8 |
| 4 | `TaskDisplayMover` (вынесен из `VirtualDisplayZoneHost`), `WarmMusicDisplayHost` (скрытый `C207_music_warm`), делегирование в `VirtualDisplayZoneHost.launchOnDisplay` | — (Android/рефлексия-адаптеры; compile + эмулятор) |
| 5 | Чистый `MusicAutostartController` (порты `MusicSessionPort`, `WarmMusicPort`, `AutostartScheduler`); фикс `7e3bb32`: безусловный `onAccSleepStarted()`, `abort()` перевзводит попытку | `MusicAutostartControllerTest` 25 |
| 6 | Проводка `MainActivity`: `setupCoreControllers`, `onLauncherReady()` в `onCreate`/`onResume`/`recheckDisplayOwnership`/пробуждении ACC, edge-only `onAccSleepStarted()`, `moveTaskToDisplay` перед fullscreen, `onSettingChanged()` (тумблер и импорт), строка диагностики, `onDestroy` → `cancel()` + `release()`; фикс `168c113`: сон фиксируется только по наблюдённому фронту `false → true` | — (compile + эмулятор) |
| 7 | `versionName = "5.25"` (`versionCode = 2`), `docs/ARCHITECTURE.md` §8, этот отчёт, platform-APK `E-Coupe-v5.25-music-autostart-platform.apk`, эмуляторный smoke | итог 53 suites / 308 tests |

## 3. Тесты

Сборочный скрипт выполнил `gradle --offline clean testDebugUnitTest assembleDebug`:
**BUILD SUCCESSFUL in 47s** (42 actionable tasks: 42 executed). Новых предупреждений компилятора
нет; в выводе только давние (`SettingsBackup.kt:404` неиспользуемый `context`,
`EventCenterBridge.kt` — deprecation/лишние safe call).

| Метрика | База (v5.24) | Итог v5.25 |
|---|---|---|
| Suites | 49 | **53** |
| Tests | 261 | **308** |
| Failures / Errors / Skipped | 0 / 0 / 0 | **0 / 0 / 0** |

Прирост: +4 suites, +47 тестов. Итог получен суммированием
`app/build/test-results/testDebugUnitTest/TEST-*.xml` после чистого прогона скрипта; финальная
проверка `gradle --offline testDebugUnitTest` перед коммитом — **BUILD SUCCESSFUL** (1 с,
`UP-TO-DATE` после чистого прогона скрипта); принудительный полный перепрогон
`gradle --offline testDebugUnitTest --rerun-tasks` — **BUILD SUCCESSFUL in 40s** (26 actionable
tasks: 26 executed), те же 53 suites / 308 tests / 0 failures / 0 errors / 0 skipped.

| Suite | Тип | Тестов | Что покрывает |
|---|---|---|---|
| `media/MusicAutostartPolicyTest` | JVM | 8 | сброс по `bootCount`; порог 20 мин (`>=`): 19:59.999 не сбрасывает, ровно 20:00 сбрасывает; короткий сон сохраняет латч и чистит timestamp; `onPlaybackStarted` снимает латч; прерванный сон; `snapshot()` read-only; повторные переходы не перезаписывают store |
| `media/MusicAutostartStoreTest` | Robolectric | 4 | дефолты; round-trip через новый экземпляр; точные имя prefs/ключи/формат (`boot` строкой, `manualPause` `"1"`/`"0"`, `accSleepAt` Long); устойчивость к мусору; `currentBootCount()` из `Settings.Global.BOOT_COUNT` |
| `media/PlaybackTransitionTrackerTest` | JVM | 8 | `PLAYING→PAUSED` → `USER_PAUSED`; внутренняя пауза (`noteInternalPause`) и exempt-предикат; следующий ручной цикл снова срабатывает; `PAUSED→PLAYING` → `PLAYBACK_STARTED`; начальный `PAUSED` игнорируется; `STOPPED/NONE`; `reset()` |
| `media/MusicAutostartControllerTest` | JVM (фейки, ручной планировщик) | 25 | скрытый запуск → сессия → `play()` → `started`; `already_playing`; существующая paused-сессия (`resume_existing`); таймаут сессии → fallback → `started_fallback`/`fallback_timeout`; `play_timeout`; ручная пауза блокирует; границы 19:59/20:00; сброс по boot; одна попытка на активацию и дедуп `onLauncherReady`; отказ guard в `attempt()` не расходует активацию, `aborted` перевзводит; `no_listener`/`not_installed`/disabled; ACC-сон на старт-дилее/ожидании сессии/ожидании play/fallback отменяет таймеры, освобождает VD и исключает поздний `play()`; повторный сон после пропущенного пробуждения пишет новое время; `onUserPaused` отменяет пул; `cancel()`; `onSettingChanged()`; `DEFAULT_TARGET_PACKAGE` |
| `settings/DriveSettingsTest` | JVM | 18 (+1) | `musicAutostart` по умолчанию `true`, JSON round-trip `false`, отсутствие ключа → `true` |
| `system/SettingsBackupTest` | JVM | 5 (+1) | экспорт/строгий импорт `musicAutostart` (`false`) и отказ на неверном типе `"yes"` |

`WarmMusicDisplayHost`/`TaskDisplayMover` (Task 4) отдельных юнит-тестов не имеют — это
Android/рефлексия-адаптеры; проверены компиляцией и эмуляторным smoke (§5).

## 4. APK

Сборка (Windows PowerShell, `JAVA_HOME` = JDK 17, `ANDROID_HOME` = scratch SDK, `C207_GRADLE` =
Gradle 8.5, ключи = scratch `aosp_key`):

```
powershell -ExecutionPolicy Bypass -File tools\build-platform-apk.ps1 `
    -PlatformKeyDir "<внешняя папка aosp_key>" `
    -OutFile "E-Coupe-v5.25-music-autostart-platform.apk"
```

Скрипт напечатал `BUILD SUCCESSFUL in 47s` и `Platform APK ready.`, код возврата 0; подпись
подтверждена `apksigner verify --print-certs`.

| Параметр | Значение |
|---|---|
| Путь | `D:\GT7\C207Drive\E-Coupe-v5.25-music-autostart-platform.apk` (корень репозитория, gitignored `*.apk`) |
| Размер | **38 550 096 байт** |
| SHA-256 APK | `058a6bced404bb8255845a417414bbbe0fc7b653cccf0c7a3d22a3837b98db2e` |
| Сертификат подписанта SHA-256 | `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8` (совпадает с эталоном ГУ) |
| Сертификат DN | `EMAILADDRESS=android@android.com, CN=Android, OU=Android, O=Android, L=Mountain View, ST=California, C=US` |
| versionName / versionCode | `5.25` / `2` |
| minSdk / targetSdk / compileSdk | 34 / 34 / 34 |
| Доп. артефакт | `E-Coupe-v5.25-music-autostart-platform.apk.idsig` (309 061 байт, gitignored `*.idsig`) |

APK и `.idsig` в git не коммитились.

## 5. Эмуляторный smoke (`emulator-5554`, AVD `C207_GT7HPro`)

Все команды выполнялись только к `-s emulator-5554`; постороннее устройство `192.168.1.92:5555`
не затрагивалось. Эмулятор уже был запущен с предыдущих работ (`sys.boot_completed = 1`,
`BOOT_COUNT = 11`, экран 2400×896); повторный запуск AVD не потребовался.
Скриншоты и XML-дампы — в `D:\GT7\pass5_final\music_autostart_screens\` (вне репозитория).

### 5.1 Установка и первый запуск

| Шаг | Результат |
|---|---|
| `adb -s emulator-5554 install -r E-Coupe-v5.25-music-autostart-platform.apk` | `Performing Incremental Install` / `Performing Streamed Install` / **Success** (код 0) |
| `dumpsys package com.c207.drive` | `versionName=5.25`, `versionCode=2`, `minSdk=34`, `targetSdk=34`; `lastUpdateTime=2026-12-22 23:23:39` (обновление поверх v5.24 с сохранением данных) |
| `cmd notification allow_listener com.c207.drive/com.c207.drive.media.MusicNotificationListener` | код 0; `enabled_notification_listeners` содержит `com.c207.drive/com.c207.drive.media.MusicNotificationListener` |
| `logcat -c`; `am force-stop com.c207.drive`; `am start -W -n com.c207.drive/.MainActivity` | `Status: ok`, `LaunchState: WARM`, `TotalTime: 831 ms`; `pidof = 5877` (задача уже была в recents, процесс перезапущен) |
| `logcat -d -b crash` | **пусто**; `FATAL EXCEPTION|AndroidRuntime` в main — **пусто** |
| `logcat -d -s C207AutoStart` (после ~7 с) | `23:23:44.448 resume_existing` → `23:23:47.476 play_timeout` |
| `dumpsys media_session` (grep `ru.yandex.music`) | сессия Media3 `ru.yandex.music` уже была активна (процесс PID 1474 с прежних работ): `active=true`, `state=PlaybackState {state=ERROR(7), ..., error=Log in to manage music via Android Auto}` → `play()` не привёл к `PLAYING` за 3 с |
| `dumpsys display` (grep `C207_music_warm`) | **нет** (ветка `resume_existing` не создаёт тёплый VD; в дампе только main и `C207_nav`) |
| `dumpsys activity activities` | задачи `ru.yandex.music` нет; фокус — `com.c207.drive/.MainActivity t325` и `C207TopCommandBar` |
| Главный экран | `01_home_after_start.png` (валидный PNG 2400×896): лаунчер, верхняя панель `Приложения / Сцена / 23:24 / COMAND / Управление / E / E COUPÉ`; Yandex Music на main display не виден. Пиксельная разница с эталоном v5.24 `foundation_v524_screens/01_home.png`: 16 из 33 600 сэмплов (0,05% — часы), кадр Музыки отсутствует |

### 5.2 Настройки → «Музыка»: `switchMusicAutostart`

| Шаг | Результат |
|---|---|
| `Управление` (`dockQuickControls`) → `Интерфейс` (`btnOpenAllSettings`) → вкладка «Музыка» (`settingsTabMusic`, bounds `[679,258][932,322]`) | оверлей настроек, вкладка «Музыка»; 5 переключателей в левой колонке |
| Дамп вкладки | `android.widget.Switch` `id=com.c207.drive:id/switchMusicAutostart`, `text='Автозапуск Яндекс Музыки'`, `checked=true`, bounds `[416,676][1335,750]` (`03_settings_music_autostart_on.png`, `03_settings_music_on_dump.xml`) |
| Тап по переключателю (875, 713) | `checked=false` (`04_settings_music_autostart_off.png`, `04_settings_music_off_dump.xml`); `C207AutoStart: 23:24:44.138 disabled` |
| `force-stop` + `am start -W` с выключенной настройкой | `LaunchState: WARM`, `TotalTime: 923 ms`; за 5 с в `C207AutoStart` **ни одной записи** (попытка тихо пропущена); после повторного открытия настроек `switchMusicAutostart` — `checked=false` (`05_settings_music_off_after_relaunch.png`, `05_..._dump.xml`) — сохранение подтверждено |
| Тап ещё раз | `checked=true` (`06_settings_music_autostart_on_again.png`, `06_..._dump.xml`); после `force-stop` + `am start -W` (`LaunchState: WARM`, `TotalTime: 929 ms`, pid 6466) в `C207AutoStart`: `23:25:17.959 resume_existing` → `23:25:20.990 play_timeout` |
| Повторное открытие настроек после этого перезапуска | `switchMusicAutostart` — `checked=true` (`07_settings_music_autostart_on_after_relaunch.png`, `07_..._dump.xml`) — сохранение подтверждено. Тумблер оставлен **включённым** |

### 5.3 Ветка скрытого запуска (`C207_music_warm`) и fallback

После `am force-stop ru.yandex.music` (сессия и процесс Музыки исчезли), `logcat -c`,
`am force-stop com.c207.drive` и `am start -W -n com.c207.drive/.MainActivity`:
`Status: ok`, `LaunchState: WARM`, `TotalTime: 902 ms`, `pidof = 6617`.

| Момент | Наблюдение |
|---|---|
| t+4,5 с | `C207AutoStart: 23:25:40.767 warm_launch`; `dumpsys display` показывает `DisplayDeviceInfo{"C207_music_warm": ... 1280 x 576, density 240, state ON, owner com.c207.drive (uid 1000), type VIRTUAL, touch NONE, FLAG_OWN_CONTENT_ONLY, FLAG_DESTROY_CONTENT_ON_REMOVAL, FLAG_TRUSTED}` и `DisplayInfo{"C207_music_warm", displayId 10, FLAG_TRUSTED, real 1280 x 576, density 240, layerStack 10, refreshRateOverride 60.0}` |
| t+4,5 с | `dumpsys activity activities`: `Display #10 (activities from top to bottom): * Task{735e84e #333 type=standard A=10142:ru.yandex.music ... mode=fullscreen}`, `topResumedActivity=ru.yandex.music/.entry.EntryScreenActivity t333`; процесс `ru.yandex.music` PID 6691 (экран входа/онбординга) |
| t+10,5 с | сессия Яндекс Музыки не появилась за 10 с → `23:25:50.814 session_timeout_fallback`; `requestBackgroundPlay()` (существующий `MediaWakePlanner`: targeted PLAY → при таймауте global PLAY) |
| t+10,5 с | `23:25:51.017 fallback_play` — сессия появилась в paused/error-состоянии, выполнен один `play()`; `23:25:53.832 fallback_timeout` — `PLAYING` не наступил за 3 с |
| `dumpsys media_session` | `ru.yandex.music` (PID 6691), `active=true`, `state=PlaybackState {state=ERROR(7), ..., error=Log in to manage music via Android Auto}` — Яндекс Музыка на AVD не авторизована, поэтому реальное воспроизведение невозможно |
| Главный экран | `08_home_after_warm_launch_attempt.png` — чистый лаунчер: разница с чистым home 8/33 600 сэмплов (0,02%), с эталоном v5.24 — 17/33 600 (0,05%); кадр Музыки на main display не выводился |
| Дамп UI при живом тёплом VD | `uiautomator dump` в этот момент снял окно дисплея 10 (`package=ru.yandex.music`, «My Vibe with personal recommendations», bounds в пределах 1280×576), а не main display — особенность uiautomator на Android 14; `screencap` (display 0) подтверждает неизменённый лаунчер |
| `am force-stop com.c207.drive` | `dumpsys display`: вхождений `C207_music_warm` — **0**; задача `ru.yandex.music` на Display #10 исчезла (освобождение по смерти процесса-владельца; путь ACC-сна — car-only) |
| Следующий запуск (PID 7079) | сессия/процесс Музыки ещё живы → `23:26:32.395 resume_existing` → `23:26:35.415 play_timeout`; `C207_music_warm` не создавался |

Побочный эффект эмулятора: при попытке `play()` неавторизованная Яндекс Музыка (PID 6691) получила
`ActivityManager: ANR in ru.yandex.music`, причина — `Context.startForegroundService() did not then
call Service.startForeground(): ... Media3LibraryService`; системный диалог «Application Not
Responding: ru.yandex.music» затемнил лаунчер. Диалог снят командой
`am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS`. Это **не** сбой C207 Drive:
`logcat -d -b crash` пуст, `FATAL EXCEPTION` в `com.c207.drive` нет, ANR относится к
`ru.yandex.music`. После снятия диалога `11_final_home_clean.png` — чистый главный экран (разница с
эталоном v5.24 — 0,53% сэмплов, с чистым home — 0,52%: часы/мелкие детали). Итоговое состояние:
C207 Drive (PID 7079) на главном экране, тумблер включён, crash-буфер пуст.

### 5.4 Скриншоты и дампы

Папка **`D:\GT7\pass5_final\music_autostart_screens\`** (вне репозитория):

| Файл | Содержимое |
|---|---|
| `01_home_after_start.png`, `01_home_dump.xml` | Главный экран после установки v5.25 и первого запуска |
| `02_quick_controls.png`, `02_quick_controls_dump.xml` | Панель «Управление» |
| `03_settings_music_autostart_on.png`, `03_settings_music_on_dump.xml` | Настройки → «Музыка»: `switchMusicAutostart` включён |
| `04_settings_music_autostart_off.png`, `04_settings_music_off_dump.xml` | Переключатель выключен |
| `05_settings_music_off_after_relaunch.png`, `05_..._dump.xml` | После перезапуска: `checked=false` (сохранилось) |
| `06_settings_music_autostart_on_again.png`, `06_..._dump.xml` | Переключатель снова включён |
| `07_settings_music_autostart_on_after_relaunch.png`, `07_..._dump.xml` | После перезапуска: `checked=true` (сохранилось) |
| `08_home_after_warm_launch_attempt.png`, `08_..._dump.xml` | Главный экран при живом `C207_music_warm` (дамп — окно Музыки с display 10) |
| `09_home_dimmed_by_yandex_anr_dialog.png`, `09b_...png`, `09_home_dump_under_anr_dialog.xml`, `10_home_dimmed_after_back_dialog_still_open.png`, `10_window_dump_with_yandex_anr.txt` | Лаунчер, затемнённый системным ANR-диалогом Яндекс Музыки (подтверждение окна — в дампе window) |
| `11_final_home_clean.png` | Итоговый чистый главный экран после снятия ANR-диалога |

## 6. Отклонения и примечания

- **`MusicAutostartPolicy.snapshot()` добавлен** (Task 2) сверх списка интерфейсов брифа — read-only
  снимок состояния для `diagnosticsSummary()` и тестов; поведение политики не меняет.
- **`onAccSleepStarted()` безусловный + edge-guard в `MainActivity`.** В Task 5 (`7e3bb32`) из
  контроллера удалён флаг `accSleepActive`: `onAccSleepStarted()` всегда пишет время сна, отменяет
  таймеры, освобождает VD и перевзводит попытку (исправлен баг серии пропущенных ACC-циклов).
  Edge-детект перенесён в вызывающую сторону: `MainActivity.applySystemPriority` вызывает хук только
  при наблюдённом переходе `previous?.accSleeping == false → true` (`168c113`), чтобы пересоздание
  Activity уже во время сна не перезаписывало `accSleepAt` и не сдвигало 20-минутное окно.
- **`abort()` перевзводит попытку.** Отказ guard в `sessionTick`/`playTick`/`fallbackTick` логирует
  `aborted` и сбрасывает `attemptInFlightOrDone`, чтобы следующий `onLauncherReady()` повторил
  попытку; отказ guard в `attempt()` (до расхода активации) также не расходует активацию.
- **`onUserPaused()` расходует активацию до ACC-сна**, `onPlaybackStarted()` снимает латч политики,
  но не перевзводит активацию (повторный автозапуск — только после ACC-сна/нового boot).
- **Task 4 без юнит-тестов.** `WarmMusicDisplayHost`/`TaskDisplayMover` — тонкие Android/рефлексия-
  адаптеры; `VirtualDisplayZoneHost.tryMoveExistingTaskToDisplay` заменён делегированием в
  `TaskDisplayMover` без изменения поведения. Флаги `DESTROY_CONTENT_ON_REMOVAL`/`TRUSTED` записаны
  как `1 shl 8`/`1 shl 10`, т. к. отсутствуют в публичных стабах SDK 34; слушатель `ImageReader`
  обёрнут в `runCatching`, чтобы гонка с `release()` не роняла main looper.
- **`applyImportedSettings`:** `musicAutostart.onSettingChanged()` вызывается только в ветке без
  смены режима окон; при смене режима `recreate()` → `onDestroy` → `cancel()` + `release()`.
- **`pauseForSuspend()` в ACC-сне** появился ещё в Task 3 (`106959c`); `handleHardwareMedia` для
  кнопки паузы по-прежнему вызывает `pause()` (пользовательская пауза).
- **Расширенные логи/диагностика контроллера:** кроме исходов брифа логируются `warm_launch`,
  `resume_existing`, `session_found`, `fallback_play`, `aborted`, `user_paused`, `acc_sleep`,
  `disabled`, `cancelled`; `diagnosticsSummary()` дополнен `pending=<kind>` и состоянием
  `in_flight`. Только состояния/исходы — без названий треков и VIN.
- **Порядок и семантика Task 1:** обновлён устаревший комментарий в `overlay_settings_v3.xml`
  («4» → «5» переключателей); live-превью вкладки «Музыка» по-прежнему описывает только оформление.
- **Эмулятор:** Яндекс Музыка установлена (`ru.yandex.music`), но не авторизована — её
  MediaSession отдаёт `ERROR(7)` «Log in to manage music via Android Auto»; поэтому проверены
  переключатель и его сохранение, скрытый `C207_music_warm` (1280×576@240, displayId 10), задача
  `ru.yandex.music` на Display #10, таймаут сессии → fallback → `fallback_timeout`, отсутствие
  кадров Музыки на main display, освобождение VD при смерти процесса. Реальное воспроизведение,
  ручная пауза через MediaSession, ACC-сон и перенос задачи в зону/fullscreen — **car-only** (§7).
- **ANR Яндекс Музыки на эмуляторе** (см. §5.3) — следствие `play()` к неавторизованной Музыке
  (`startForegroundService` без `startForeground`), не дефект C207 Drive; crash-буфер пуст.
- **Запуск на эмуляторе всегда `LaunchState: WARM`** после `am force-stop` (задача остаётся в
  recents, процесс перезапускается с новым PID); `onCreate` и `onResume` при этом выполняются,
  `C207AutoStart` пишет попытку.
- **Унаследованные ограничения v5.24:** `versionCode = 2` сохранён; откат на v5.23 после обновления
  БД журнала до v5 ломает журнал (`onDowngrade`) — не откатываться; системные разделы не менялись.
- **Открытых блокеров нет:** сборка, подпись, 53/308 тестов, установка и smoke прошли; замечания
  выше — ограничения среды и вынесенные на машину проверки.

## 7. Ручной чек-лист на машине (car-only)

Живой пошаговый сценарий для телефона — `docs/CAR_LIVE_SESSION_SCRIPT_20261222.md`; подробный
чек-лист — `docs/CAR_SESSION_CHECKLIST_20261222.md`. ADB только к ГУ (`172.16.6.2:5555`),
`192.168.1.92:5555` не трогать.

Предусловие: `adb -s 172.16.6.2:5555 install -r E-Coupe-v5.25-music-autostart-platform.apk`,
`cmd notification allow_listener com.c207.drive/com.c207.drive.media.MusicNotificationListener`,
`logcat -c`; Яндекс Музыка авторизована на ГУ.

- [ ] **Холодный старт → играет сама.** После загрузки ГУ (не трогая экран) в течение ~2–13 с
      музыка играет без видимого окна/мелькания. В `C207AutoStart`: `warm_launch` (или
      `resume_existing`) → `started` (либо `already_playing`); в `dumpsys display` есть
      `C207_music_warm` 1280×576; задача `ru.yandex.music` — на тёплом дисплее; на главном экране
      кадров Музыки нет.
- [ ] **Ручная пауза → короткий ACC-сон → тишина.** Пауза с дока/виджета/кнопки руля/в приложении
      (в `C207AutoStart` `user_paused`, в политике `manualPause=true`); ACC OFF → 10–20 с → ACC ON →
      через 6–8 с музыка молчит, в логе `manual_pause` (или попытки нет), `C207_music_warm`
      освобождён на ACC-сне.
- [ ] **≥20 минут ACC-сна → играет сама.** После ручной паузы оставить машину в ACC-сне ≥ 20 минут;
      после ACC ON латч сброшен (`IDLE_RESET_MS = 1_200_000L`, граница `>=`), музыка запускается сама.
      (В коротком выезде не ждать — порог покрыт `MusicAutostartPolicyTest`/`MusicAutostartControllerTest`.)
- [ ] **Полный ребут → играет сама.** Даже после ручной паузы: `BOOT_COUNT` изменился → состояние
      сброшено → холодный старт запускает музыку.
- [ ] **Play/пауза из всех источников.** Пауза с дока, виджета, кнопок руля, из приложения ставит
      латч (`user_paused`); любой Play (док/виджет/руль/приложение) снимает латч
      (`PLAYBACK_STARTED`), и следующий ACC-цикл снова играет; ACC-пауза (`pauseForSuspend`) латч не
      ставит.
- [ ] **Телефонный звонок не ставит латч.** Во время звонка (`systemCallActive`) пауза не считается
      ручной; после звонка/ACC-цикла автозапуск не заблокирован.
- [ ] **Медиа-зона подхватывает тёплый таск.** Открыть Яндекс Музыку в медиа-зоне: существующий
      таск переносится на VD зоны (второго экземпляра/перезапуска трека нет); закрытие зоны не
      глушит музыку.
- [ ] **Fullscreen подхватывает тёплый таск.** Открыть Яндекс Музыку на весь экран: тёплый таск
      переносится на display 0 (`TaskDisplayMover`), второй экземпляр не создаётся, трек не
      начинается заново.
- [ ] **ACC-сон освобождает скрытый дисплей.** ACC OFF: `pauseForSuspend()` (пауза, не ручная),
      `C207_music_warm` исчезает из `dumpsys display`, задача с тёплого дисплея снята; после ACC ON —
      новая попытка по правилам сессии.
- [ ] **Выключенный тумблер.** Настройки → «Музыка» → выключить «Автозапуск Яндекс Музыки» → ACC-цикл:
      музыка сама не стартует, тихо; после включения обратно автозапуск работает со следующего
      ready/ACC-цикла (не мгновенно от тапа).
- [ ] **Нет прав/пакета.** Без `allow_listener` — `no_listener`; без пакета — `not_installed`; без
      диалогов, крашей и влияния на старт лаунчера.
- [ ] **Freeform-режим хоста окон.** Автозапуск не выполняется (тихий no-op).
- [ ] **Диагностика.** В панели диагностики есть строка «Автозапуск музыки: …» с `on/off`,
      `attempt`, `pending`, `last`, `manualPause`, `accSleepRecorded`, `bootCount`; названий треков и
      VIN нет; VIN — только маской `WDD…237426`.
- [ ] **Финиш.** `logcat -d -b crash` пуст, `FATAL EXCEPTION` нет; сохранить лог сессии в
      `D:\GT7\hu_logs_<дата>_car\`; сверить `C207AutoStart`, `media_session`, `display`, задачи
      `ru.yandex.music`.
