# C207 Drive — исправления по итогам выездной сессии 2026-12-23 (v5.26)

**Дата:** 2026-12-23
**Ветка:** `v3-living-cockpit`
**База:** `7a00ee4` (v5.25 + фиксы whole-branch review; 54 suites / 317 tests)
**APK:** `E-Coupe-v5.26-car-fixes-platform.apk` — 38 574 672 Б,
SHA-256 `2181ad969f3fa0403a102fce8257ab8abe159bdaeda8f53073fe890d55ec2c9a`,
подпись platform `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`.
**План:** `docs/superpowers/plans/2026-12-23-car-session-fixes.md`.
**Логи сессии:** `D:\GT7\hu_logs_20261223_car\` (`session.log` 428 703 290 Б,
`session_remaining.log` 62 057 024 Б, `park_window.log` 24 545 913 Б, `marks.txt`,
`research_focus_20261223.md`, `research_fresh_20261223.md`).
**Скриншот эмулятора:** `D:\GT7\pass5_final\car_fixes_v526_screens\home_v526.png`.

## 1. Что проверено на машине и что показали логи

| Область | Наблюдение на машине | Вывод из логов |
|---|---|---|
| Автозапуск музыки | Холодные старты/рестарты: играет сама. Реальный cold boot — 3 раза (BOOT_COUNT 78→81). | `warm_launch→session_found→started` 10.8–12.1 с; на crank-старте 79 сессия появилась на 9.26 с, а `session_timeout_fallback` сработал на 9.20 с; `fallback_play` → реальный `PLAYING` через 8.7 с, а `fallback_timeout` был записан уже через 2.7 с. Окна 10 с/3 с малы. Targeted `ACTION_MEDIA_BUTTON` Яндекс Media3 кидает `UnsupportedOperationException: onPlaybackResumption` — fallback не нужен, пока сессия не появилась. |
| ACC off / ручная пауза | Ручная пауза + короткий ACC-сон → тишина; после полного обесточивания/ребута музыка заиграла сама. | `acc_sleep` в логах **0** (шина/питание уходят до доставки события); `EventService.mcuAccOff` сам инжектит `KEYCODE_MEDIA_PAUSE (127)` — наша обработка принимала его за пользовательскую паузу. Это опасно для короткого ACC-сна без ребута. |
| ОЖ / масло | Приборка: ОЖ 68→84→89→90→91→92, масло 70→79→80→82→83→89; наше ГУ показывало 88/90/96/98. | `0x105.b2` — константа `0x80/0x7F`, не ОЖ. Реальная ОЖ — `0x0231.b1` (°C, колебания 90–99 из-за «сырого» датчика). Масло — `0x0355.b2 − 40` (совпало на всей шкале 70→89). `0x0355.b0 − 40` — второй датчик ОЖ/ГБЦ (6→95 °C), fallback. Был одиночный глитч `0x0355.b2=0x84`. |
| Режимы E/S/A/M | Показывает только «E», остальные пропадают. | На CAN1 различается только E vs не-E (`0x0388.b2 & 0x04`: 0x07↔0x03). S/A/M между собой не различаются ни в одном из 147 CAN ID/MCU-кадров; `0x03FC.b0` — только импульс кнопки. S/A/M нет в доступном CAN1. |
| Климат | AUTO/A/C/вентилятор видны; обдув (стекло/лицо/ноги) не виден; шкала вентилятора 6 секций вместо 5. | `0x00BB.b0` меняется корректно (коды 1/3/5/6/8/9/C, FF=AUTO); `0x1C.b6` (mask+AUTO) декодируется верно. На домашней полосе zone3 airflow не выводился вообще, а `tvClimateStatus` в центре был `visibility="gone"`. Скорость вентилятора: `0x1C.b9/b10` low nibble = 2×скорость (02..0A = 1..5), `0x10` — AUTO; UI использовал raw 2..10 при `max=12`. |
| Плафон | Ручное вкл/выкл корректно; при открытой двери индикатор мигает. | `0x031F.b7` — уровень 0..0x1F; ручной плафон 0x0D..0x19, при открытой двери идут импульсы 0/1/2 и/или ramp до 0x1F. `b7!=0` ловит 1/2 → мигание. Спецкадр `00 00 FF FE FF FE 00 E0` в текущих логах отсутствует, но отфильтрован. |
| Тормоз / стоп-сигналы | Держишь — «Тормоз»; при быстром нажатии/отпускании проскакивают «Стоп-сигналы». | `0x041F.b5&0x80` (0.55 Гц) как равноправный источник перетирал быстрые `0x0001/0x0388` → 68 ложных пульсов; `0x0007.b2&2` опережает педаль на 15–90 мс → ещё 22 коротких пульса. |
| Парктроник | На реальном ГУ 2 слева/справа сзади — у нас пусто; на 4 уровне один общий «Парктр. 4» без стороны. | `0x02EE.b6`: 0x44 → RL=2, RR=2; 0x65 → RR=4, RL=3. UI брал `max()` и показывал только при `>=4` без стороны. На прокрутке был self-test `0x99` (все 4 = 7). |
| Замки / парковочные огни | Замки/двери проверены; парковочные огни — левый/правый. | Двери работают, не трогали. Парковочные: `0x004B.b0` `0x80` (обычный габарит) → `0x04` (левый) → `0x02` (правый). Замок: `0x012D.b2/b3` пульсы (`20/AA`/`50/55`), `0x0002.b0` биты 0x10/0x20; в UI пока не выводится — отложено. |
| Прочее | — | Fresh-eyes: FBE `Package com.c207.drive is not encryption aware` ×3 на cold boot (boot A); `0x2EE=0x99` на старте; `C207_nav` VD уходит в OFF через 2.1–2.8 с после `warm_launch` (причина не доказана); `tvClimateStatus` gone; аномалия Backcar 01:27:52; `LayerDrawable` один эпизод; MCU 0x27 путает ремень с «мало топлива» (не C207Drive). |

## 2. Что изменено в v5.26

- **ОЖ:** `RawCanC207Decoder` больше не берёт `0x105.b2`; добавлен `0x0231.b1` (`Reading.CoolantTemp`),
  в `VehicleStateRepository` — EMA τ=15 с и fallback `0x0355.b0−40`; `McuLogObserver.SUPPORTED_CAN_IDS`
  расширен (`0x231`, `0x355`, `0x04b`).
- **Масло:** `0x0355.b2−40` (`Reading.EngineTemperatures`), фильтрация `0xFF` и одиночных выбросов
  >2 °C (подтверждение 2 кадрами подряд). `VehicleState/Status.oilTempC`; в zone3 выводится
  `ОЖ / МАСЛО / УЛИЦА`.
- **Климат:** `FactoryClimate` — `fanLevel = low_nibble/2` (0..5; нечётные/вне 0..10 → null);
  `ClimateComposer.FAN_LEVEL_MAX = 5`; оба `ProgressBar` `max=5`. Airflow добавлен в
  `tvZone3ClimStatus`; `tvClimateStatus` в `overlay_vehicle_center.xml` теперь видим (стилизован).
- **Плафон:** `InteriorLight(on, level)`; фильтр спецкадра; порог `level>=0x08`; в репозитории
  удержание ON при открытой двери (doorDriver/doorPassenger) и hold 1 с после последнего
  свидетельства (ручной плафон/ramp). Убирает дребезг 0/1/2.
- **Тормоз/стоп-сигналы:** `0x041f` стал fallback (только если 2 с не было быстрых `0x0001/0x0388`);
  `brakeActive` принимает и `0x010C.b0&1`; добавлен `brakeLightsOnly` — чип «Стоп-сигналы» только
  после 250 мс устойчивого `brakeActive && !pedal && !hold`.
- **Парктроник:** фильтр self-test `b3==0x99 && b6==0x99`; чипы по углам
  (`Парктр. ПЛ/ПП/ЗЛ/ЗП N`) при уровне ≥1 вместо общего `max`.
- **Парковочные огни:** `Reading.ParkingLights` из `0x004B.b0`; `parkingLightLeft/Right`,
  чипы `Габарит Л/П` (только в боковом режиме).
- **Автозапуск музыки:** `sessionWaitMs 15_000`, `playWaitMs 12_000`; `WarmMusicDisplayHost`
  дефолт 586×756@300 и `setTargetSize()` по `VirtualDisplayZoneHost.zoneSurfaceSize("media")`;
  системная пауза `KEYCODE_MEDIA_PAUSE` при `oemGate.accSleeping() == true` трактуется как suspend
  (`musicAutostart.onAccSleepStarted()` + `mediaController.pauseForSuspend()`), не ставит
  `manualPause`.
- **Версия:** `versionName = "5.26"`, `versionCode = 2`, SDK 34.

## 3. Проверка

- **Unit/Robolectric:** `gradle --offline testDebugUnitTest --rerun-tasks` (в сборке APK — также
  clean-прогон) → **54 suites / 323 tests, 0 failures, 0 errors, 0 skipped**.
  Новые/обновлённые тесты: `RawCanC207DecoderTest` (реальные 0x231/0x355/0x04b, фильтр 0x99,
  спецкадр плафона, низкий уровень), `VehicleStateRepositoryTest` (EMA ОЖ, fallback, дебаунс масла,
  плафон+дверь, 250 мс стоп-сигналы, 041f-fallback, 0x010c brakeActive), `FactoryClimateTest`/`ClimateComposerTest`
  (5 скоростей), `VehicleStatusChipsTest` (покомпонентный парктроник, габариты, новый стоп-сигнал).
- **APK:** `E-Coupe-v5.26-car-fixes-platform.apk`, 38 574 672 Б, SHA-256
  `2181ad969f3fa0403a102fce8257ab8abe159bdaeda8f53073fe890d55ec2c9a`, cert
  `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8` (проверено скриптом и apksigner).
- **Эмулятор (`emulator-5554`):** установлен `install -r` Success; `versionName=5.26`,
  `versionCode=2`; запуск без крешей (crash-буфер пуст); session Яндекс на AVD неавторизована
  (`ERROR(7): Log in to manage music via Android Auto`), поэтому `C207AutoStart` показал
  `resume_existing → play_timeout` (12 с) — ожидаемо; скриншот `home_v526.png` сохранён.
  Реальное воспроизведение и машинные проверки — на следующем выезде.

## 4. Отложено / известные ограничения (не в этом фиксе)

- FBE/`directBootAware` (нужно корректное locked-boot хранилище; иначе риск падения до unlock);
- `C207_nav` VD уходит в OFF через 2.1–2.8 с после `warm_launch` (факт в логах, причина не доказана);
- индикация замков (`0x012D`/`0x0002`) в UI;
- short-drop стёкол при дверях (`0x010D/0x010E b1=0xa0`) — текущие окна могут кратко показываться;
- S/A/M режимы — отсутствуют в доступном CAN1 (нужен CAN2/другой источник);
- Backcar-аномалия 01:27:52, `LayerDrawable` в `MotionChoreographer.transitionIcon`, GC-нагрузка,
  ложное «мало топлива» от EventCenter/MCU 0x27 (не C207Drive).

> **Обновление v5.27 (2026-12-23):** пункты выше реализованы в v5.27 (см.
> `docs/V5_27_RESULTS.md`). Остаётся OEM-ограничение: EventService по MCU-кадру `0x27` ложно
> показывает «剩余油量不足» при пристёгнутом ремне (8/8 совпадений с битом ремня), а
> `subtype=25` всегда отдаёт `range=0/fuel=0`; в C207Drive это игнорируется (топливо/запас —
> из `0x010C` и `TripFuelTracker`, регрессия покрыта тестом). Сигналы `0x0339`, `0x000C`,
> `0x01E9`, `0x037B/0x03BB`, `0x062F` не декодируются (нужен DBC/валидация, текст BT или не режим).
