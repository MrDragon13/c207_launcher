# C207 Drive — v5.27: итоги

**Дата:** 2026-12-23
**Ветка:** `v3-living-cockpit`
**База:** `c64f0c7` (план v5.27) поверх v5.26 (`a80301b`)
**План:** `docs/superpowers/plans/2026-12-23-v5.27-all-confirmed.md`
**Решения:** `docs/superpowers/plans/2026-12-23-deferred-decisions.md`
**APK:** `E-Coupe-v5.27-platform.apk` — 38 615 711 Б,
SHA-256 `4d150984eef21ddac634f7606dc2a5531d9c6877502dc7a84a60b008aa0c90fe`,
подпись platform `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`.

## Что реализовано

- **FBE/HOME:** `BootHomeActivity` (`directBootAware`, без CE-хранилища) → один переход в
  `MainActivity` после unlock; `MainActivity` HOME-приоритет 1.
- **`C207_nav` VD:** инструментирование `C207.VD` (причина/expected на каждый `setDisplayState`),
  `ZoneAwakePolicy` (expected-зона, ни разу не презентовавшаяся, не авто-закрывается),
  `reconcileExpectedZonesAwake` после warm launch и в `reconcileSceneGeometry`.
- **Замки:** импульсы `0x012D`/`0x0002` latch в `centralLock` (старт/сброс ACC — `UNLOCKED`),
  чипы `Замок: отперт/заперт`, лог `C207Lock`.
- **Окна:** позиции всех четырёх стёкол (`0x0002/0x0004/0x010D/0x010E`, `0x8F` игнорируется),
  настройка `windowSmartLogic` (по умолчанию вкл; ON — порог `0x50`, OFF — legacy-поведение),
  `0x03D1` — только зеркала.
- **Режимы коробки:** `driveMode` E/S/A/M по фронту `0x03FC`, ресинхронизация по E-биту
  `0x0388.b2`, гонка 500 мс, `UNKNOWN` при потере импульса, чип режима, лог `C207Mode`.
- **Новые декодеры:** двери `0x002F.b5/b6` + `doorAnyOpen` из `0x0002.b0&2` (плафон);
  вентилятор CAN1 `0x00BB` (`fanAuto=b1&0x80`, `fanLevel=b3>>4` 1..5) как fallback к `0x1C`;
  температура АКПП `0x0355.b1−40` в UI (`ОЖ / МАСЛО / АКПП / УЛИЦА`).
- **Иконки/GC:** `SceneLayoutDrawable.constantState` + безопасный `cloneDrawable`;
  allocation-free `McuLogLineParser` и `FactoryMcuFrame.isValid` (без `Regex`/`drop().sumOf`).
- **OEM-ограничение:** ложное «мало топлива» EventService (`0x27`) и нули `subtype=25`
  игнорируются UI; `0x0339`, `0x000C`, `0x01E9`, `0x037B/0x03BB`, `0x062F` не декодируются.

Backcar 01:27:52 — не баг: штатный выход из OEM-камеры по кнопке Back (подтверждено владельцем).

## Проверка

- **Unit/Robolectric:** `gradle --offline testDebugUnitTest --rerun-tasks` →
  **62 suites / 355 tests, 0 failures, 0 errors, 0 skipped** (было 54/323 в v5.26).
- **APK:** собран `tools/build-platform-apk.ps1` один раз; размер/хеш/сертификат выше.
- **Эмулятор (`emulator-5554`):** `install -r` Success; `versionName=5.27`, `versionCode=2`;
  `BootHomeActivity` передал управление в `MainActivity` (top resumed — `MainActivity`);
  crash-буфер пуст; скриншот `D:\GT7\pass5_final\v527\home_v527.png`.
  Устройство `192.168.1.92:5555` не трогалось.

## Что проверить на следующем выезде ( prioritized )

1. Холодный старт: нет `SecurityException: not encryption aware`, `BootHomeActivity` → `MainActivity`.
2. После `warm_launch`: в `dumpsys display` / `C207.VD` логе `C207_nav` остаётся ON, nav-зона обновляется.
3. Замки: полярность `0x012D` (`20/AA`=lock) и авто-запирание >20 км/ч (приходит ли импульс).
4. Окна: short-drop игнорируется в smart-режиме; приоткрытие < `0x50` считается закрытым —
   при необходимости подстроить порог; OFF-режим не сломан.
5. Двери `0x002F` (водительская/пассажирская), вентилятор `0x00BB` (AUTO + скорость 1–5),
   температура АКПП `0x0355.b1` против приборки; если АКПП не совпадает — убрать/переименовать.
6. Режимы E→S→A→M→E кнопкой с сверкой приборки/UI; E после холодного пуска.
7. GC: сравнить `NativeAlloc` события `com.c207.drive` с базой 2026-12-23
   (14–20 МБ каждые 4–7 с).
