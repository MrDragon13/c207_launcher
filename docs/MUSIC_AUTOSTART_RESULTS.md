# C207 Drive — Автозапуск Яндекс Музыки (v5.25): итоги

**Дата:** 2026-12-22
**Ветка:** `v3-living-cockpit`
**База (до Task 1):** `1710e7f` (v5.24 foundation, 49 suites / 261 tests)
**Task 7:** `20aa0a2` — docs: v5.25 music autostart architecture, results and signed build
**Фикс-волна после whole-branch review:** `b2cdb52` (код + тесты) + этот docs-коммит;
итог — 54 suites / 317 tests, пересобранный подписанный APK и повторный эмуляторный smoke
**Спецификация:** `docs/superpowers/specs/2026-12-22-music-autostart-design.md`
**План:** `docs/superpowers/plans/2026-12-22-music-autostart.md`
**Архитектура:** `docs/ARCHITECTURE.md` (§8 «Автозапуск Яндекс Музыки»)
**Живой сценарий в машине:** `docs/CAR_LIVE_SESSION_SCRIPT_20261222.md` (телефонный формат) ·
`docs/CAR_SESSION_CHECKLIST_20261222.md` (подробный чек-лист)

> **Обновление v5.26 (2026-12-23):** по итогам реальной сессии тайминги изменены на
> `sessionWaitMs = 15 000`, `playWaitMs = 12 000`; тёплый VD стартует в размере media-зоны
> виджета (дефолт 586×756@300, `setTargetSize`); системная пауза при ACC off не ставит
> `manualPause`. Актуальные детали — `docs/CAR_SESSION_FIXES_RESULTS.md` и §13
> `docs/ARCHITECTURE.md`; цифры 10 с/3 с и 1280×576 ниже — исторические для v5.25.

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
| `d01502b` | car docs | docs: note continuous full-session log capture and auto-resume in live car script (Task 7 reviewer minor) |
| `20aa0a2` | 7 | docs: v5.25 music autostart architecture, results and signed build |
| `b2cdb52` | review fix wave (code + tests) | fix: record ACC sleep start only from observed OEM broadcast edge |
| HEAD (этот файл) | review fix wave (docs) | docs: update v5.25 results for whole-branch review fixes |

## 2. Что вошло

| Задача | Компоненты | Тесты |
|---|---|---|
| 1 | `DriveSettings.musicAutostart = true` (ключ `"musicAutostart"`), строгий импорт `SettingsBackup`, `Switch` `switchMusicAutostart` «Автозапуск Яндекс Музыки» на вкладке «Музыка», биндинг в `MainActivity` | `DriveSettingsTest` +1, `SettingsBackupTest` +1 |
| 2 | Чистая `MusicAutostartPolicy` (+`snapshot()`), `MusicAutostartStore` (SharedPreferences `c207_music_autostart` + `BOOT_COUNT`) | `MusicAutostartPolicyTest` 8, `MusicAutostartStoreTest` 4 |
| 3 | Чистый `PlaybackTransitionTracker`, хуки `MediaSessionController` (`onUserPaused`/`onPlaybackStarted`/`isPauseExempt`), `pauseForSuspend()`, `isPlaying()`, `isPlayingPackage()`, `requestBackgroundPlay()`; ACC-сон в `MainActivity` вызывает `pauseForSuspend()` | `PlaybackTransitionTrackerTest` 8 |
| 4 | `TaskDisplayMover` (вынесен из `VirtualDisplayZoneHost`), `WarmMusicDisplayHost` (скрытый `C207_music_warm`), делегирование в `VirtualDisplayZoneHost.launchOnDisplay` | — (Android/рефлексия-адаптеры; compile + эмулятор) |
| 5 | Чистый `MusicAutostartController` (порты `MusicSessionPort`, `WarmMusicPort`, `AutostartScheduler`); фикс `7e3bb32`: безусловный `onAccSleepStarted()`, `abort()` перевзводит попытку | `MusicAutostartControllerTest` 25 |
| 6 | Проводка `MainActivity`: `setupCoreControllers`, `onLauncherReady()` в `onCreate`/`onResume`/`recheckDisplayOwnership`/пробуждении ACC, edge-only `onAccSleepStarted()`, `moveTaskToDisplay` перед fullscreen, `onSettingChanged()` (тумблер и импорт), строка диагностики, `onDestroy` → `cancel()` + `release()`; фикс `168c113`: сон фиксируется только по наблюдённому фронту `false → true` | — (compile + эмулятор) |
| 7 | `versionName = "5.25"` (`versionCode = 2`), `docs/ARCHITECTURE.md` §8, этот отчёт, platform-APK `E-Coupe-v5.25-music-autostart-platform.apk`, эмуляторный smoke | итог Task 7: 53 suites / 308 tests |
| Review fix wave (`b2cdb52`) | Чистый `AccSleepSessionGate` + проводка в `MainActivity`: старт ACC-сна только по наблюдённому OEM-вещанию (`syncOemAccSleeping()`/`sync()` при старте не запускают сон, `applySystemPriority` только `onLauncherReady()` на пробуждении); `isPauseExempt` → `windowChangesSuspended`; guard `bootCount < 0` в `MusicAutostartPolicy`; регрессионный тест ACC-сна на fallback | `AccSleepSessionGateTest` 6, `MusicAutostartPolicyTest` 10 (+2), `MusicAutostartControllerTest` 26 (+1); итог 54 suites / 317 tests |

## 3. Тесты

Финальный прогон фикс-волны: `gradle --offline testDebugUnitTest --rerun-tasks` — **BUILD SUCCESSFUL in 41s**
(26 actionable tasks: 26 executed). Сборочный скрипт выполнил
`gradle --offline clean testDebugUnitTest assembleDebug` — **BUILD SUCCESSFUL in 43s**
(42 actionable tasks: 42 executed), затем `Platform APK ready.`; новых предупреждений компилятора
нет (в выводе только давние: `SettingsBackup.kt:404` неиспользуемый `context`,
`EventCenterBridge.kt` — deprecation/лишние safe call).

| Метрика | База (v5.24) | Task 7 | Фикс-волна (итог) |
|---|---|---|---|
| Suites | 49 | 53 | **54** |
| Tests | 261 | 308 | **317** |
| Failures / Errors / Skipped | 0 / 0 / 0 | 0 / 0 / 0 | **0 / 0 / 0** |

Прирост фикс-волны: +1 suite (`AccSleepSessionGateTest`, 6 тестов), +2 теста в
`MusicAutostartPolicyTest` (сбой чтения `bootCount < 0`), +1 тест в `MusicAutostartControllerTest`
(ACC-сон на fallback). Итог получен суммированием
`app/build/test-results/testDebugUnitTest/TEST-*.xml` после чистого прогона скрипта
(54 файла, 317 тестов, 0 failures / 0 errors / 0 skipped).

| Suite | Тип | Тестов | Что покрывает |
|---|---|---|---|
| `media/AccSleepSessionGateTest` | JVM | 6 | наблюдённый фронт `awake → sleeping` → `true`; повторное `sleeping` → `false`; `sleeping → awake` → `false`, следующий `awake → sleeping` → `true`; `sync(true)` (пересоздание/перезапуск во время сна) не даёт старта и подавляет повторное `sleeping`; `sync(true)` → `sync(false)` → наблюдённый сон → `true`; начальное состояние/`sync(false)` старта не дают |
| `media/MusicAutostartPolicyTest` | JVM | 10 (+2) | сброс по `bootCount`; сбой чтения `bootCount = -1` сохраняет латч ручной паузы (возврат `false`, `manualPause=true`, `bootCount=7`, без лишней записи) и на свежем состоянии оставляет `-1` без сброса; порог 20 мин (`>=`): 19:59.999 не сбрасывает, ровно 20:00 сбрасывает; короткий сон сохраняет латч и чистит timestamp; `onPlaybackStarted` снимает латч; прерванный сон; `snapshot()` read-only; повторные переходы не перезаписывают store |
| `media/MusicAutostartStoreTest` | Robolectric | 4 | дефолты; round-trip через новый экземпляр; точные имя prefs/ключи/формат (`boot` строкой, `manualPause` `"1"`/`"0"`, `accSleepAt` Long); устойчивость к мусору; `currentBootCount()` из `Settings.Global.BOOT_COUNT` |
| `media/PlaybackTransitionTrackerTest` | JVM | 8 | `PLAYING→PAUSED` → `USER_PAUSED`; внутренняя пауза (`noteInternalPause`) и exempt-предикат; следующий ручной цикл снова срабатывает; `PAUSED→PLAYING` → `PLAYBACK_STARTED`; начальный `PAUSED` игнорируется; `STOPPED/NONE`; `reset()` |
| `media/MusicAutostartControllerTest` | JVM (фейки, ручной планировщик) | 26 (+1) | скрытый запуск → сессия → `play()` → `started`; `already_playing`; существующая paused-сессия (`resume_existing`); таймаут сессии → fallback → `started_fallback`/`fallback_timeout`; `play_timeout`; ручная пауза блокирует; границы 19:59/20:00; сброс по boot; одна попытка на активацию и дедуп `onLauncherReady`; отказ guard в `attempt()` не расходует активацию, `aborted` перевзводит; `no_listener`/`not_installed`/disabled; ACC-сон на старт-дилее/ожидании сессии/ожидании play/fallback (включая новый тест: после `session_timeout_fallback` с запланированным fallback-тиком `onAccSleepStarted()` освобождает VD, снимает pending, исключает поздний `play()` и повторный fallback-тик) отменяет таймеры, освобождает VD и исключает поздний `play()`; повторный сон после пропущенного пробуждения пишет новое время; `onUserPaused` отменяет пул; `cancel()`; `onSettingChanged()`; `DEFAULT_TARGET_PACKAGE` |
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

Скрипт (после фикс-волны `b2cdb52`) напечатал `BUILD SUCCESSFUL in 43s` и `Platform APK ready.`, код
возврата 0; подпись подтверждена `apksigner verify --print-certs` (ожидаемый сертификат платформы).

| Параметр | Значение |
|---|---|
| Путь | `D:\GT7\C207Drive\E-Coupe-v5.25-music-autostart-platform.apk` (корень репозитория, gitignored `*.apk`) |
| Размер | **38 554 192 байт** (было 38 550 096 до фикс-волны) |
| SHA-256 APK | `90826f677569b158948948054bf134fc108e965fb473eedc71255d8e519087c9` (было `058a6bce…8db2e` до фикс-волны) |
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
| `12_home_after_review_fix.png` | Главный экран после повторного smoke фикс-волны (`b2cdb52`): чистый лаунчер, 2400×896 |

### 5.5 Повторный smoke после фикс-волны (review fix wave, `b2cdb52`)

Все команды снова выполнялись только к `-s emulator-5554`; `192.168.1.92:5555` не затрагивался.
Эмулятор уже работал (`BOOT_COUNT = 11`, экран 2400×896); AVD не перезапускался.

| Шаг | Результат |
|---|---|
| `adb -s emulator-5554 install -r E-Coupe-v5.25-music-autostart-platform.apk` | `Performing Incremental Install` / `Performing Streamed Install` / **Success** (код 0) |
| `dumpsys package com.c207.drive` | `versionName=5.25`, `versionCode=2`, `minSdk=34`, `targetSdk=34`, `lastUpdateTime=2026-12-22 23:45:46` |
| `cmd notification allow_listener com.c207.drive/com.c207.drive.media.MusicNotificationListener` | код 0; `enabled_notification_listeners` = `com.c207.drive/com.c207.drive.media.MusicNotificationListener` |
| `logcat -c`; `am force-stop com.c207.drive`; `am start -W -n com.c207.drive/.MainActivity` | `Status: ok`, `LaunchState: WARM`, `TotalTime: 874 ms`, `WaitTime: 875 ms`; `pidof = 7677` |
| `logcat -d -s C207AutoStart` (после ~15 с) | `23:45:56.393 warm_launch` → `23:46:06.444 session_timeout_fallback` → `23:46:06.648 fallback_play` → `23:46:09.463 fallback_timeout` (ветка скрытого запуска и fallback; Яндекс Музыка на AVD не авторизована) |
| `dumpsys display` (grep `C207_music_warm`) | дисплей присутствует: `C207_music_warm`, `displayId 13`, 1280×576, density 240, `state ON`, `owner com.c207.drive (uid 1000)`, `type VIRTUAL`, `FLAG_OWN_CONTENT_ONLY`, `FLAG_DESTROY_CONTENT_ON_REMOVAL`, `FLAG_TRUSTED` |
| `dumpsys activity activities` | `Display #13`: `Task{331a8ae #338 ... ru.yandex.music ... mode=fullscreen}`, `topResumedActivity=ru.yandex.music/.entry.EntryScreenActivity t338`; процесс `ru.yandex.music` PID 7771; лаунчер — `com.c207.drive/.MainActivity t336` на main display |
| `dumpsys media_session` | `ru.yandex.music` (PID 7771) `active=true`, `state=PlaybackState {state=ERROR(7), ..., error=Log in to manage music via Android Auto}` — воспроизведение на AVD невозможно; `fallback_play` выполнен один раз |
| `logcat -d -b crash` | единственная запись — падение самой Яндекс Музыки: `FATAL EXCEPTION: main`, `Process: ru.yandex.music:passport, PID: 6776`, `ForegroundServiceDidNotStartInTimeException ... Media3LibraryService` (23:45:56.586); записей `com.c207.drive`/C207 нет, `FATAL EXCEPTION` в `com.c207.drive` нет |
| Главный экран | `12_home_after_review_fix.png` — валидный PNG 2400×896 (1 495 760 байт): чистый лаунчер, часы `23:46`, кадров Яндекс Музыки на main display нет, ANR-диалога на экране нет |
| ACC-сон / пересоздание Activity во сне | на эмуляторе не воспроизводится (нет OEM-свойства `zxw.sys.data.acc_state` и ACC-вещаний); покрыто `AccSleepSessionGateTest`, `MusicAutostartPolicyTest`, `MusicAutostartControllerTest`; живая проверка — car-only (§7) |

Поведение `dumpsys display`/`dumpsys activity`/`C207AutoStart` совпадает с smoke Task 7 (§5.3):
`C207_music_warm` 1280×576, задача Музыки на тёплом дисплее, `session_timeout_fallback` через ~10 с,
`fallback_play` и `fallback_timeout` через ~3 с; отличия только в `displayId` (13 вместо 10),
PID и времени.

## 6. Отклонения и примечания

- **`MusicAutostartPolicy.snapshot()` добавлен** (Task 2) сверх списка интерфейсов брифа — read-only
  снимок состояния для `diagnosticsSummary()` и тестов; поведение политики не меняет.
- **`onAccSleepStarted()` безусловный + edge-guard в `MainActivity`.** В Task 5 (`7e3bb32`) из
  контроллера удалён флаг `accSleepActive`: `onAccSleepStarted()` всегда пишет время сна, отменяет
  таймеры, освобождает VD и перевзводит попытку (исправлен баг серии пропущенных ACC-циклов).
  Edge-детект перенесён в вызывающую сторону. В Task 6 (`168c113`) это был `previous?.accSleeping == false`
  в `applySystemPriority`; whole-branch review нашёл, что при пересоздании Activity/перезапуске
  процесса во время сна синхронный `oemGate.accSleeping()` в `onCreate`/`onStart` создаёт
  синтетический переход `false → true` и перезаписывает `accSleepAt`. В фикс-волне (`b2cdb52`)
  введён чистый `AccSleepSessionGate`: baseline синхронизируется системным свойством
  (`accSleepStartGate.sync(oemGate.accSleeping() == true)` сразу после создания `oemGate`, до
  приёмников), `syncOemAccSleeping()` в `onCreate`/`onStart` только синхронизирует gate и диспатчит
  `AccSleepChanged` без старта сна; `EventCenterBridge.onAccSleepChanged` вызывает
  `accSleepStartGate.onOemAccSleepState(sleeping)`, и только наблюдённый фронт `awake → sleeping`
  запускает `musicAutostart.onAccSleepStarted()`. `applySystemPriority` сон не запускает — только
  `onLauncherReady()` при `accSleeping == false`. Пересоздание/перезапуск во сне больше не
  перезаписывает `accSleepAt` и не сдвигает 20-минутное окно (покрыто `AccSleepSessionGateTest`).
- **`isPauseExempt` = `windowChangesSuspended`** (фикс-волна `b2cdb52`): вместо
  `systemCallActive || accSleeping` предикат использует `ShellStateV3.windowChangesSuspended`, который
  уже покрывает ACC-сон, звонок, OEM-приоритеты (камера 360, COMAND) и погашенный экран — паузы не по
  воле пользователя не ставят `manualPause` (требование спецификации).
- **Guard `bootCount < 0`** (фикс-волна `b2cdb52`): `MusicAutostartStore.currentBootCount()` при
  сбое чтения `Settings.Global.BOOT_COUNT` возвращает -1; `MusicAutostartPolicy.onLauncherReady`
  игнорирует отрицательный аргумент и использует сохранённый `cur.bootCount`, поэтому транзиентный
  сбой чтения не выглядит новым boot и не сбрасывает латч ручной паузы. Покрыто тестами
  `MusicAutostartPolicyTest`.
- **Fallback-ветка ACC-сна покрыта тестом** (фикс-волна `b2cdb52`): после
  `session_timeout_fallback` с запланированным fallback-тиком `onAccSleepStarted()` освобождает
  тёплый дисплей, снимает pending-задачу и исключает поздний `play()`/повторный fallback-тик.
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
  переключатель и его сохранение, скрытый `C207_music_warm` (1280×576@240, displayId 10, после
  фикс-волны — displayId 13), задача `ru.yandex.music` на Display #10/#13, таймаут сессии → fallback
  → `fallback_timeout`, отсутствие кадров Музыки на main display, освобождение VD при смерти
  процесса. Реальное воспроизведение, ручная пауза через MediaSession, ACC-сон и перенос задачи в
  зону/fullscreen — **car-only** (§7). Повторный smoke после фикс-волны (§5.5) дал тот же профиль
  `warm_launch → session_timeout_fallback → fallback_play → fallback_timeout`; ACC-сон/пересоздание
  во сне на AVD не воспроизводятся и покрыты юнит-тестами.
- **ANR/краш Яндекс Музыки на эмуляторе** (см. §5.3) — следствие `play()` к неавторизованной Музыке
  (`startForegroundService` без `startForeground`), не дефект C207 Drive. В smoke Task 7 crash-буфер
  был пуст; в повторном smoke §5.5 там только падение процесса `ru.yandex.music:passport` (та же
  причина), записей `com.c207.drive`/C207 нет.
- **Запуск на эмуляторе всегда `LaunchState: WARM`** после `am force-stop` (задача остаётся в
  recents, процесс перезапускается с новым PID); `onCreate` и `onResume` при этом выполняются,
  `C207AutoStart` пишет попытку.
- **Унаследованные ограничения v5.24:** `versionCode = 2` сохранён; откат на v5.23 после обновления
  БД журнала до v5 ломает журнал (`onDowngrade`) — не откатываться; системные разделы не менялись.
- **Открытых блокеров нет:** сборка, подпись, 54/317 тестов, установка и smoke (включая повторный
  smoke после фикс-волны) прошли; замечания выше — ограничения среды и вынесенные на машину проверки.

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
