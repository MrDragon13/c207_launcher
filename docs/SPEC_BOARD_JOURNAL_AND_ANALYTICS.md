# Спецификация: Бортовой журнал, предиктивная аналитика и замер 0–100 для E Coupé (C207)

**Проект:** `C207 Drive` (`com.c207.drive`) · **Автомобиль:** Mercedes-Benz E 300 Coupé (`207.355`, M276 3.5L V6, бак 66 л, задний привод)  
**Версия документа:** `1.0` · **Дата:** `2026-12-21` · **Статус:** утверждение концепции перед реализацией  
**Философия:** `Dark Luxury Automotive Cockpit / Champagne Glass`, 100% локально на ГУ (без облаков, подписок и отправки телеметрии), строго **read-only** работа с CAN.

---

## 1. Цели и границы системы

Построить единый локальный модуль **«Бортовой журнал и аналитика»**, который:
1. Пассивно агрегирует все **уже подтверждённые** живые сигналы `CAN1` + MCU + GPS во время каждой поездки.
2. Не пишет сырой поток 100 Гц в постоянную память — в `SQLite` сохраняются только агрегаты, события и короткие профили.
3. Предоставляет спокойный интерфейс в эстетике `E Coupé` с входом через **компактную вертикальную кнопку-ярлык вдоль левого края** экрана автомобиля.
4. Включает отдельный **высокоточный режим замера динамики (`0–60`, `0–100`, `80–120`, `100–0`)** на базе скоростей 4 колёс `0x203` + фоновый автозамер.
5. Честно помечает все расчётные значения как `PROVISIONAL` / `ESTIMATED` и не выдумывает данные, которых нет на `CAN1` (ошибки ECU, температуру/давление масла, температуру АКПП, абсолютные BAR/PSI, режимы `C/E/S/S+/M`, педаль тормоза/`HOLD`).

---

## 2. Источники данных (строго подтверждённые)

| Источник | Сигнал | Точность / особенности |
|---|---|---|
| `CAN1 0x19f.b5..b7` | Одометр (`BE24 × 0.1 км`) | `0.1 км`, подтверждено `120 699.1 → 120 701.8 км` |
| `CAN1 0x19f.b2` | Температура за бортом | `0.5 °C` |
| `CAN1 0x10c.b1` | Уровень топлива | `1 л` (`0..66 л`, `0xFF` игнорируется) |
| `CAN1 0x105` | `RPM`, `ОЖ`, `gasPedalRaw`, `combinedGas`, `loadRaw` | до 10 Гц в наблюдателе (внутренний поток быстрее) |
| `CAN1 0x203` | Скорости колёс `FL / FR / RL / RR` | `0.0375 mph/bit` (~`0.06035 км/ч` шаг!) |
| `CAN1 0x205` | Напряжение АКБ (`b1 × 0.1 В`) и зарядка (`b4`) | `0.1 В`, подтверждена просадка стартера `11.1 В` |
| `CAN1 0x001` | Зажигание (`OFF / ACC / CRANK / ON`) | `0xCF / 0xC2 / 0xC4,0xC5,0x07 / 0xCC` |
| `CAN1 0x003` | Угол руля (`0.5°`) и угловая скорость (`0.5°/с`) | 12-bit signed Motorola |
| `CAN1 0x006 / 0x069 / 0x045` | Ближний, дальний, ПТФ, ЗПТФ, поворотники, ручник | Используются для наработки света и контекста |
| `MCU 0x10 / 0x12 / 0x19 / 0x1c` | Передача, ремень водителя, двери (капот/багажник — после проверки), климат | Передача/двери/климат — `VALID` |
| `CAN1 0x02f` | Пассажирская дверь | `b5 bit 1` |
| `CAN1 0x375` | Ремень водителя (пассажир — после проверки датчика присутствия) | `b2 bit 0 / bit 2` |
| `Android GPS` | Координаты, высота, скорость, точность | Только локально на устройстве, без интернета |

> **Правило качества:** для `0–100` и косвенного iTPMS (`0x203`) требуется отдельный высокочастотный хук в `McuLogObserver` (без 100 мс троттлинга только на время активного замера `0x203`!), чтобы сохранять реальный шаг кадров.

---

## 3. Функциональные модули (полный охват)

### 3.1. Поездки и маршруты
1. **Автоматическая нарезка поездок:**
   - Старт: `rpm > 150` или `speed > 1 км/ч`.
   - Финиш: `OFF` или отсутствие `rpm > 150` дольше `300 с` (склейка коротких пауз `< 5 мин`: заправка, магазин).
   - Персистенция текущей открытой поездки каждые `60 с`, чтобы внезапное выключение ГУ не теряло данные.
2. **Агрегаты поездки:**
   - `startedAt`, `endedAt`, `startOdoKm`, `endOdoKm`, `distanceKm`, `durationSec`, `movingSec`, `idleSec` (`speed == 0 && rpm > 0`), `idleShare`.
   - `avgSpeedKmh`, `maxSpeedKmh`, `avgRpm`, `maxRpm`, `maxCoolantC`, `minBatteryV`, `avgBatteryV`.
   - `fuelStartL`, `fuelEndL`, `fuelUsedL`, `avgL100Km` (если `distanceKm >= 10 && fuelUsedL >= 1`).
   - `outsideTempStartC`, `outsideTempAvgC`, `acActiveShare`, `meanGasPct`, `heavyGasShare` (`gas > 50%`), `highRpmShare` (`rpm > 4000`), `coastShare` (`speed > 20 && gas == 0`), `coldDriveSec` / `coldDriveKm` (`coolant < 70 °C`).
   - `isShortColdTrip` (`distanceKm < 5 && maxCoolantC < 80`), `isWeekend` (будни vs выходные), `dayOfWeek`.
   - `elevationGainM`, `elevationLossM` (по GPS при точности `< 25 м`).
   - Сводные показатели периода: **общее время в дороге за месяц/год**, **средняя длина поездки**, **доля коротких vs дальних поездок**.
3. **Распределение по диапазонам скорости** (в секундах и %):
   - `0` · `1–30` · `30–60` · `60–90` · `90–120` · `120+ км/ч`.
4. **Кластеризация повторяющихся маршрутов (локально):**
   - Старт и финиш кластеризуются по радиусу `350 м` (Haversine).
   - Для частых маршрутов (`n >= 3`): среднее/лучшее время, средний расход, доля пробок, сравнение *зима (`t ≤ 5 °C`) vs лето (`t ≥ 15 °C`)*.
5. **Сравнение поездок и рекорды:**
   - Сравнение текущей/выбранной поездки с медианой пользователя и с прошлой поездкой того же маршрута.
   - Автоматические рекорды: самый экономный отрезок `≥ 20 км`, самая длинная поездка, самый холодный запуск, самый быстрый прогрев, сезонные итоги (Зима/Весна/Лето/Осень).

### 3.2. Топливо, экономика и прогнозы
6. **Автодетект заправок (`Δfuel >= +3 л`):**
   - Запись в неизменяемую таблицу `refuels`: `timestamp`, `odometerKm`, `litersBefore`, `litersAfter`, `litersAdded`, `distanceSinceLastRefuelKm`, `tankConsumptionL100`.
   - Опциональный ввод пользователем: `pricePerLiter` или `totalCost` (и/или дефолтная цена из настроек).
   - Расчёт: **стоимость 1 км (`₽/км`)**, траты за **неделю / месяц / год**.
7. **Многофакторная регрессия расхода (`ConsumptionRegressionEngine`):**
   - Модель (OLS / Ridge с лёгкой регуляризацией `λ = 0.1` для устойчивости):
     $$\text{L/100} \approx \beta_0 + \beta_1 \cdot \text{idleShare} + \beta_2 \cdot T_{\text{out}} + \beta_3 \cdot \bar{v} + \beta_4 \cdot \text{acShare} + \beta_5 \cdot \overline{\text{gas}}$$
   - Запускается при `n >= 10` валидных отрезков (`≥ 10 км`, `≥ 1 л`).
   - До набора выборки используется простое скользящее среднее (`TripFuelTracker`).
   - Выдаёт понятную декомпозицию: *«на этой неделе +1.4 л к базе из-за холода и пробок»*.
8. **Раздельный запас хода и прогноз до заправки:**
   - Городской запас хода (`avgSpeed ~ 25 км/ч, idleShare ~ 0.30`).
   - Трассовый запас хода (`avgSpeed ~ 95 км/ч, idleShare ~ 0.02`).
   - Прогноз в днях: `estimatedRangeKm / avgKmPerDay_30d` (например, *«хватит до пятницы»*).
9. **Влияние климата на расход и предпочтения комфорта:**
   - Сравнение расхода при `acShare >= 0.5` vs `acShare < 0.2`.
   - Сводка `leftTempC ~ outsideTempC` (любимые уставки салона по сезонам).

### 3.3. Двигатель, АКБ и предиктивная диагностика
10. **Журнал запусков и здоровье АКБ (`crank_events`):**
    - На каждом цикле `OFF/ACC → CRANK → ON/RPM>400`:
      - `restVoltageV` (до прокрутки),
      - `minCrankVoltageV` (минимум во время `CRANK`),
      - `crankDurationMs`,
      - `outsideTempC`, `coolantTempAtStartC`,
      - `altRecoveryMs` (время от запуска до устойчивых `>= 14.0 В`),
      - `idleLoadMinVoltageV` (минимум на холостых под фарами/A/C).
    - **Тренд деградации АКБ:** линейная регрессия `minCrankV ~ α + β₁·outsideTempC + β₂·days` (`n >= 12` запусков).
    - Уведомление при падении расчётного `minCrankV(0 °C)` ниже `10.5 В` или резком отклонении от собственной нормы `> 0.6 В`.
11. **Поиск паразитной утечки тока на стоянке (`parking_sessions`):**
    - Сравнение `voltageAtPark` (через 2 мин после `OFF`, если доступно) и `voltageAtNextWake`, `durationHours`, `outsideTempC`.
    - Скорость саморазряда `mV/час`. Флаг предупреждения: `< 11.8 В` на пробуждении или систематический спад `> 15 мВ/час` при простое `> 12 ч`.
12. **Здоровье термостата и тепловой паспорт (`warmup_events`):**
    - Старт при `coolantTempStartC < 50 °C` → фиксируется время и дистанция до `70 °C` и `85 °C`, а также медиана рабочей `ОЖ` после прогрева.
    - **Регрессия прогрева:** `warmupSec ~ f(85 - startCoolantC, outsideTempC, avgSpeed)`.
    - Флаг деградации термостата: медиана прогретой `ОЖ < 80 °C` в 3+ последовательных поездках или аномальный рост времени прогрева `> +35%`.
13. **Журнал аномалий и событий ухода:**
    - `COOLANT_HIGH` (`> 100 °C`), `CRANK_LOW` (`< 10.5 В`), `PARK_LOW` (`< 11.8 В`), `LONG_IDLE` (`> 15 мин` на месте), `LONG_PARK` (`> 7 дней`), `TANK_FUEL_SPIKE` (расход по баку `> +25%` к базе), `LIGHTS_LEFT_ON` (заглушён + `lowBeam == true`), `OPEN_CONTOUR_PARK` (дверь/капот/багажник при уходе).
    - **История открытий контуров:** фиксация времени и одометра последнего открытия водительской/пассажирской двери, капота и багажника (после подтверждения битов `0x12`).

### 3.4. Шины, шасси и стиль вождения (`0x203` + `0x003`)
14. **Косвенный контроль давления в шинах (iTPMS):**
    - Сбор сэмплов **только** на прямой и в спокойном режиме:
      - `|steeringAngleDeg| < 3°`,
      - `speed >= 40 км/ч`,
      - `|accelerationG| < 0.08 g`,
      - `|rearAvg - frontAvg| < 0.6 км/ч` (нет пробуксовки).
    - Хранятся относительные коэффициенты `r_i = wheel_i / mean(wheels)` для `FL / FR / RL / RR`.
    - Кнопка **«Калибровать (давление в норме)»** фиксирует базовые `r0_i` и привязку к одометру.
    - Предупреждение: устойчивый дрейф любого колеса `> +0.6%` от `r0_i` на протяжении `>= 500` валидных сэмплов (примерно 1–2 км ровной езды).
15. **Долгосрочный износ / разница осей:** тренд `frontAvg / rearAvg` за каждые `1 000 км`.
16. **Автокалибровка скорости по GPS:** на прямой при `GPS accuracy < 10 м` и `speed > 60 км/ч` считается средний множитель `gpsSpeed / wheelSpeed` (показывает реальную погрешность после смены резины).
17. **Детектор пробуксовки задней оси (RWD):** событие при `(rearAvg - frontAvg) > 2.5 км/ч` и `gas > 20%` (актуально зимой на `E 300 Coupé`).
18. **Плавность езды и накат:**
    - Продольное ускорение `a = Δv / Δt` (`g`): счётчик резких разгонов (`> +0.35 g`) и резких торможений (`< -0.40 g`) на 100 км.
    - Примерная боковая перегрузка в поворотах (`v² / R`, оценочно из `speed` и `steeringAngleDeg`).
    - Доля наката / торможения двигателем (`speed > 20 && gas == 0`).

### 3.5. ТО, моточасы, светотехника и экспорт
19. **Учёт обслуживания:** интервалы по `км` (`0x19f`), **моточасам** (`сумма времени rpm > 150`) и **дате**: масло, масляный/воздушный/салонный фильтры, свечи, тормозная жидкость, АКБ, шины, страховка/ОСАГО.
20. **Умный интервал замены масла (логика Mercedes ASSYST PLUS):**
    $$\text{effectiveKm} = \text{km} \cdot \left(1 + 0.15 \cdot \text{shortColdTripShare} + 0.10 \cdot \text{idleShare} + 0.08 \cdot \text{highRpmShare}\right)$$
    Показывается рядом с обычным пробегом: *«по одометру: 4 200 км · с учётом города/прогревов: 3 100 км»*.
21. **Наработка светотехники:** счётчики часов для `ближнего`, `дальнего`, `ПТФ` (`0x069` / `0x006`).
22. **Ручные записи бортжурнала:** заметка + категория + сумма (`₽`) + автоподстановка даты и одометра.
23. **Зимний режим (`outsideTempC <= +3 °C`):** тихий бейдж/напоминание про температуру, АКБ при запуске и давление в шинах.
24. **Экспорт «Досье автомобиля»:** `CSV`, `JSON`, автономный `HTML` и печатный `PDF` (встроенный Android `PdfDocument`, без сторонних библиотек) — пробег, история заправок, сезонный график расхода, графики `minCrankV` / рабочей ОЖ, выполненные ТО, таблица замеров `0–100`.

---

## 4. Спецификация функции замера `0–100` (и `0–60`, `80–120`, `100–0`)

### 4.1. Режимы работы
- **Ручной режим («Замер» во вкладке `0–100`):**
  1. Пользователь нажимает **«Подготовить замер»** → статус `ГОТОВ` (при `speed == 0`) или `ОСТАНОВИТЕСЬ`.
  2. На время активного замера `McuLogObserver` снимает `100 мс` троттлинг **только для `0x203`**.
  3. Как только скорость пересекает старт — запускается живой секундомер на экране.
  4. По достижении `100 км/ч` (или отмене/сбросе газа с переходом на тормоз) замер фиксируется, отображается карточка результата + дельта к личному рекорду, и троттлинг `0x203` возвращается в обычный режим.
- **Фоновый автозамер (переключатель в настройках, по умолчанию вкл.):**
  - Автоматически ловит чистые разгоны `0–60`, `0–100`, эластичность `80–120` и торможения `100–0` без отвлечения водителя и сохраняет их в таблицу `accel_runs`.

### 4.2. Источник скорости и точность
- **Основной источник:** `frontAvg = (FL + FR) / 2` из `0x203` (**ведущие колёса — задние**, поэтому **передняя ось не подвержена пробуксовке при старте!** — критически важное преимущество для заднеприводного C207!).
- **Перекрёстная проверка:** если доступен точный GPS (`accuracy < 8 м`), сохраняется `gpsSpeedAtFinish` и `elevationDeltaM` (уклон `%`).
- **Линейная интерполяция момента пересечения целевой скорости:**
  $$t_{\text{target}} = t_{n-1} + (t_n - t_{n-1}) \cdot \frac{v_{\text{target}} - v_{n-1}}{v_n - v_{n-1}}$$
  Это снижает погрешность между редкими кадрами `0x203` до нескольких сотых секунды.

### 4.3. Правила старта, отсечек и валидности
- **Старт `0–100` / `0–60`:**
  - Машина стояла (`frontAvg <= 0.2 км/ч`) минимум `0.8 с`.
  - Триггер `t0`: переход `frontAvg` через `0.5 км/ч` (с экстраполяцией назад до `0`).
  - Отсечки (splits): `0–30`, `0–60`, `0–80`, `0–100 км/ч` + `0–100 м` / `402 м` (опционально, интеграл `∫v dt`).
- **Эластичность `80–120`:** пересечение `80 км/ч` при `gas >= 70%` → время до `120 км/ч`.
- **Торможение `100–0`:** переход с `>= 100 км/ч` до `<= 0.5 км/ч` с устойчивым отрицательным ускорением `< -0.25 g` → время и расчётный тормозной путь `∫v dt`.
- **Проверка валидности (`isValid`):**
  - Монотонный рост (для разгона допускается микропровал `<= 1.0 км/ч` при переключении передачи).
  - Нет разрыва данных `CAN1` (`maxGapMs <= 350 мс`).
  - Нет сильного спуска/подъёма — флаг `slopeWarning` при `|slopePct| > 2.5%`.
  - Фиксируется флаг `wheelSlipDetected` если `(rearAvg - frontAvg) > 3.0 км/ч`.
  - **Контекст, сохраняемый к каждому замеру:** `outsideTempC`, `coolantTempC`, `fuelLiters`, `maxRpm`, `avgGasPct`, `peakG`, `acOn`, `slopePct`, `sampleCount`.

---

## 5. Схема базы данных (`SQLite`, `c207_journal.db`, v1)

```sql
CREATE TABLE trips (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  started_at_ms INTEGER NOT NULL,
  ended_at_ms INTEGER,
  start_odo_km REAL,
  end_odo_km REAL,
  distance_km REAL DEFAULT 0,
  duration_sec INTEGER DEFAULT 0,
  moving_sec INTEGER DEFAULT 0,
  idle_sec INTEGER DEFAULT 0,
  avg_speed_kmh REAL,
  max_speed_kmh REAL,
  avg_rpm REAL,
  max_rpm INTEGER,
  max_coolant_c INTEGER,
  min_battery_v REAL,
  fuel_start_l INTEGER,
  fuel_end_l INTEGER,
  fuel_used_l REAL DEFAULT 0,
  avg_l100 REAL,
  outside_temp_avg_c REAL,
  ac_share REAL DEFAULT 0,
  mean_gas_pct REAL DEFAULT 0,
  heavy_gas_share REAL DEFAULT 0,
  high_rpm_share REAL DEFAULT 0,
  coast_share REAL DEFAULT 0,
  cold_drive_km REAL DEFAULT 0,
  is_short_cold INTEGER DEFAULT 0,
  is_weekend INTEGER DEFAULT 0,
  hard_accel_count INTEGER DEFAULT 0,
  hard_brake_count INTEGER DEFAULT 0,
  wheel_slip_count INTEGER DEFAULT 0,
  lat_g_max REAL,
  speed_bins_json TEXT,        -- {b0, b1_30, b30_60, b60_90, b90_120, b120p}
  elev_gain_m REAL,
  elev_loss_m REAL,
  start_lat REAL, start_lon REAL,
  end_lat REAL, end_lon REAL,
  route_cluster_id INTEGER
);

CREATE TABLE refuels (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  timestamp_ms INTEGER NOT NULL,
  odometer_km REAL NOT NULL,
  liters_before INTEGER NOT NULL,
  liters_after INTEGER NOT NULL,
  liters_added INTEGER NOT NULL,
  distance_since_prev_km REAL,
  tank_l100 REAL,
  price_per_liter REAL,
  total_cost REAL,
  note TEXT
);

CREATE TABLE crank_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  timestamp_ms INTEGER NOT NULL,
  rest_voltage_v REAL,
  min_crank_voltage_v REAL,
  crank_duration_ms INTEGER,
  alt_recovery_ms INTEGER,
  idle_load_min_v REAL,
  outside_temp_c REAL,
  coolant_start_c INTEGER
);

CREATE TABLE parking_sessions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  parked_at_ms INTEGER NOT NULL,
  woke_at_ms INTEGER,
  voltage_park_v REAL,
  voltage_wake_v REAL,
  duration_hours REAL,
  drain_mv_per_hour REAL,
  outside_temp_c REAL
);

CREATE TABLE warmup_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  timestamp_ms INTEGER NOT NULL,
  start_coolant_c INTEGER,
  outside_temp_c REAL,
  sec_to_70c INTEGER,
  sec_to_85c INTEGER,
  km_to_85c REAL,
  steady_coolant_median_c REAL
);

CREATE TABLE accel_runs (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  run_type TEXT NOT NULL,      -- '0_60' | '0_100' | '80_120' | '100_0'
  timestamp_ms INTEGER NOT NULL,
  manual INTEGER NOT NULL,
  duration_ms INTEGER NOT NULL,
  split_30_ms INTEGER,
  split_60_ms INTEGER,
  split_80_ms INTEGER,
  distance_m REAL,
  peak_g REAL,
  outside_temp_c REAL,
  coolant_c INTEGER,
  fuel_l INTEGER,
  max_rpm INTEGER,
  avg_gas_pct REAL,
  ac_on INTEGER,
  slope_pct REAL,
  wheel_slip INTEGER DEFAULT 0,
  is_valid INTEGER DEFAULT 1
);

CREATE TABLE service_items (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  category TEXT NOT NULL,      -- oil | filter | brake | tires | insurance | other
  last_date_ms INTEGER,
  last_odo_km REAL,
  last_engine_hours REAL,
  interval_km REAL,
  interval_hours REAL,
  interval_days INTEGER,
  use_assyst INTEGER DEFAULT 0
);

CREATE TABLE journal_entries (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  timestamp_ms INTEGER NOT NULL,
  odometer_km REAL,
  category TEXT NOT NULL,      -- service | anomaly | note | cost | contour
  code TEXT,
  title TEXT NOT NULL,
  details TEXT,
  cost REAL
);

CREATE TABLE route_clusters (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  label TEXT,                  -- напр. "Дом ↔ Работа" (переименовывается пользователем)
  start_lat REAL NOT NULL,
  start_lon REAL NOT NULL,
  end_lat REAL NOT NULL,
  end_lon REAL NOT NULL,
  trip_count INTEGER DEFAULT 0,
  avg_duration_sec REAL,
  best_duration_sec INTEGER,
  avg_l100 REAL,
  winter_l100 REAL,
  summer_l100 REAL
);

CREATE TABLE wheel_ratio_history (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  timestamp_ms INTEGER NOT NULL,
  odometer_km REAL NOT NULL,
  is_calibration INTEGER DEFAULT 0,
  ratio_fl REAL NOT NULL,
  ratio_fr REAL NOT NULL,
  ratio_rl REAL NOT NULL,
  ratio_rr REAL NOT NULL,
  front_rear_ratio REAL NOT NULL,
  gps_speed_ratio REAL,
  sample_count INTEGER NOT NULL
);

CREATE TABLE contour_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  timestamp_ms INTEGER NOT NULL,
  odometer_km REAL,
  contour TEXT NOT NULL,       -- driver_door | passenger_door | hood | trunk
  is_open INTEGER NOT NULL
);

CREATE TABLE kv_state (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL
); -- engine_hours, light_hours_low/high/fog, default_fuel_price, last_contour_open_*
```

**Индексы:** `trips(started_at_ms)`, `trips(route_cluster_id)`, `refuels(timestamp_ms)`, `accel_runs(run_type, is_valid, duration_ms)`, `wheel_ratio_history(odometer_km)`, `contour_events(contour, timestamp_ms)`, `journal_entries(timestamp_ms)`.

---

## 6. Архитектура кода (чистый Kotlin, тестируемый на JVM)

Новый пакет `com.c207.drive.journal`:
- `BoardJournalDb.kt` — `SQLiteOpenHelper` + безопасные миграции.
- `BoardJournalService.kt` — единый координатор, получает тики от `TelemetryController` / `McuLogObserver`, пишет в БД **строго на фоновом однопоточном `Executor`**.
- `TripAggregator.kt` — нарезка поездок, диапазоны скоростей, холостые/накат/холодный пробег, `elevGain/Loss`.
- `RefuelDetector.kt` — автодетект заправок и расчёт расхода по баку.
- `BatteryAndThermalTracker.kt` — `crank_events`, `parking_sessions`, `warmup_events`, детектор деградации АКБ и термостата.
- `WheelDiagnosticsEngine.kt` — косвенный iTPMS по `0x203`, износ осей, пробуксовка RWD, автокалибровка GPS.
- `AccelerationTimerEngine.kt` — чистый конечный автомат для `0–60`, `0–100`, `80–120`, `100–0` с линейной интерполяцией и проверкой валидности.
- `ConsumptionRegressionEngine.kt` — многофакторная регрессия расхода (`L/100`), раздельный запас хода город/трасса, прогноз в днях.
- `AssystOilEstimator.kt` — взвешенный интервал замены масла.
- `RouteClusterer.kt` — локальная кластеризация маршрутов по Haversine.
- `JournalExporter.kt` — экспорт в `CSV`, `JSON` и автономный `HTML` («Досье автомобиля»).

---

## 7. Интерфейс (UX в стиле `E Coupé / Champagne Glass`)

- **Точка входа:** компактная **вертикальная стеклянная кнопка-ярлык** вдоль левого края экрана `E Coupé` (тонкая иконка графика, не мешает машине и не спорит с композицией).
- **Панель «Бортовой журнал»** (полный экран внутри окна `E Coupé`, крестик `×` и поддержка кнопки `Назад` / шайбы COMAND):
  1. **`Обзор`** — текущий пробег, моточасы, прогноз «до заправки», средний расход (город / трасса / общий), статус АКБ и ОЖ, статус шин (`iTPMS`), ближайшие ТО, рекорды.
  2. **`Поездки`** — список поездок с фильтрами (сегодня / неделя / маршруты), детальная карточка (разбивка скоростей, холостые, прогрев, сравнение с базой).
  3. **`Заправки`** — журнал заправок, ввод цены литра/суммы в 1 тап, стоимость `₽/км`, график расхода по сезонам.
  4. **`Диагностика`** — графики `minCrankV` vs `t°`, утечка на стоянке `мВ/ч`, прогрев ОЖ, косвенный `iTPMS` с кнопкой **«Калибровать шины»**, наработка света, журнал аномалий.
  5. **`0–100`** — крупный чистый спидометр/таймер, живой индикатор продольного `g`, кнопка **«Подготовить замер»**, сплиты `0–30 / 0–60 / 0–80 / 0–100` (и `0–100 м` / `402 м`), `80–120`, `100–0`, личные рекорды и история с контекстом (`t°`, `ОЖ`, уклон, пробуксовка).
  6. **`ТО и заметки`** — карточки обслуживания (с `ASSYST`-прогрессом для масла), быстрое добавление заметки/расхода, кнопка **«Экспорт досье»**.

---

## 8. Приватность, производительность и безопасность

- **CPU/RAM:** вся агрегация идёт в примитивах на фоне; никаких `RecyclerView` перерисовок на частоте CAN — UI обновляется не чаще `1–2 Гц` (кроме активного секундомера `0–100` — `30–60 Гц`).
- **eMMC:** запись в `SQLite` только по событиям (конец поездки, заправка, запуск, замер) и checkpoint раз в `60 с`. Оценка роста: `~1–5 МБ` за 5 лет эксплуатации.
- **Приватность:** GPS-координаты хранятся **только** локально в `c207_journal.db`, никуда не передаются; экспорт — только по явному действию пользователя.
- **Безопасность вождения:** во время движения (`speed > 5 км/ч`) ручной ввод заметок и цены топлива не требуется/не блокирует экран; кнопка старта `0–100` крупная и понятная в один взгляд.
- **CAN:** строго `read-only` — никаких новых команд на шину.

---

## 9. План реализации и критерии приёмки

| Этап | Содержание | Критерий готовности |
|---|---|---|
| **1. Фундамент и сборщик** | `BoardJournalDb`, `TripAggregator`, `RefuelDetector`, `BatteryAndThermalTracker`, `WheelDiagnosticsEngine`, `AssystOilEstimator`, `Unit`-тесты | Все движки покрыты JVM-тестами; фоновая запись без задержек UI |
| **2. Замер `0–100`** | `AccelerationTimerEngine` + временное снятие троттлинга `0x203` + UI-вкладка `0–100` | Тесты интерполяции, монотонности, `wheelSlip`, `80–120`, `100–0`; проверка на эмуляторе |
| **3. UI «Бортовой журнал»** | Левый ярлык + 6 вкладок в стиле `Champagne Glass` + экспорт `CSV/JSON/HTML` | Проверка тёмной и светлой темы на `emulator-5554` (`2400×896`) |
| **4. Аналитика и регрессии** | `ConsumptionRegressionEngine`, тренд АКБ/термостата, `RouteClusterer` | Корректные результаты на синтетических наборах и честная работа при недостатке выборки |
| **5. Проверка на C207** | Реальная поездка + заправка + запуск + 1 тестовый замер `0–100` | Сверка `minCrankV`, `0x10c`, `0x19f`, `iTPMS` и `0–100` с фактом |
