# C207 Drive — решения по отложенным вопросам сессии 2026-12-23

Документ фиксирует обсуждения и принятые решения по пунктам, отложенным в v5.26
(`docs/CAR_SESSION_FIXES_RESULTS.md` §4). Код ещё не меняется до отдельной реализации.

## 1. FBE / `directBootAware` — РЕШЕНО: вариант 2 (`BootHomeActivity`)

**Контекст:** boot A 00:17 — три `SecurityException: Package com.c207.drive is not encryption
aware!` при попытке системы запустить HOME до `ACTION_USER_PRESENT`; успешный старт после
unlock. `MainActivity` и данные (`c207_drive_settings`, бортжурнал SQLite и др.) находятся в
credential-protected storage.

**Отвергнуто:**
- оставить как есть — грязный лог и лишние попытки системы;
- полный FBE (`directBootAware` на `MainActivity` + перенос `SharedPreferences`/SQLite в
  device-protected storage) — риск потери данных при миграции, ломка существующих сервисов,
  а основной выигрыш ~0 (Яндекс Музыка не `directBootAware` и до unlock не стартует).

**Принято:** отдельный лёгкий `BootHomeActivity` с `android:directBootAware="true"` и фильтром
`HOME` — единственный locked-boot компонент.
- Не трогает CE-хранилище (`DriveSettingsStore`, БД, контроллеры, музыку).
- Показывает брендовый/нейтральный экран загрузки.
- Проверяет `UserManager.isUserUnlocked`; если уже разблокировано — сразу передаёт управление
  `MainActivity` без задержки/мелькания.
- Иначе слушает `ACTION_USER_UNLOCKED`, затем один раз запускает `MainActivity` и завершается.
- `MainActivity` остаётся обычной (не directBootAware); данные и функциональность не меняются.
- Проверка: юнит/Robolectric на логику перехода (unlocked → сразу; locked → одно срабатывание
  broadcast), эмулятор и реальный холодный старт ГУ; убедиться, что HOME-резолвер не показывает
  chooser и после unlock нет лишнего экрана.

**Статус:** решение принято 2026-12-23, реализовать отдельной задачей (v5.27).

## 2. `C207_nav` VD OFF после `warm_launch` — РЕШЕНО: чинить по корню + инвариант

**Контекст:** во всех 4 загрузках `DisplayDeviceRepository: "C207_nav", OFF` через 2.1–2.8 с после
`C207AutoStart: warm_launch` (A 00:17:40.953, B 00:30:42.563, C 00:52:59.747, D 01:49:13.003);
ON возвращался только после действия пользователя (B 00:31:32/42, C 01:02:55, D 01:51:06).
`wm_on_stop_called` у C207 нет, крешей нет. Вызовы, способные погасить VD: `applyZones` (зона не в
`expected`), `closeZone`/`hideIfEmpty` (пустая зона), `setDisplayAwake("nav", false)` из
`applySystemPriority`/`onStop`, `releaseInactiveZones`/`release`. Точный вызывающий по логам пока
не определён.

**Решение (идеальный продукт):**
1. Инструментировать `VirtualDisplayZoneHost.invokeSetDisplayState` — логировать причину/стек
   (`applyZones:not-expected`, `closeZone:empty`, `closeZone:explicit`,
   `setDisplayAwake:priority`, `setDisplayAwake:onStop`, `release...`), `zoneId`, `displayId`,
   `expected` keys, `windowChangesSuspended`/`displayAwake`.
2. Воспроизвести cold boot + `warm_launch` на эмуляторе/машине и точно назвать виновника.
3. Исправить корень по одному из вариантов, не ломая сценарии:
   - `hideIfEmpty`: не закрывать сконфигурированную/активную `nav` во время стартового grace-
     периода, пока приложение зоны не успело показать задачу; гасить только по явному
     закрытию/удалению из сцены;
   - `applyZones`: не скрывать зону на промежуточных/временных шагах (`temporaryLayout`,
     `directZone`, rollback); гарантировать `nav` в `expected`, если сцена его содержит;
   - `setDisplayAwake`: не реагировать на ложный/начальный статус при `onCreate/onResume/
     warm_launch`; симметрично возвращать ON при resume.
4. Добавить инвариант-страховку: если зона входит в активную сцену, а её VD OFF — восстановить
   и записать предупреждение `C207.VD` с причиной (страховка не заменяет фикс корня).
5. Тесты: чистый тест на сохранение `nav` в `expected`/не-скрытие при временных операциях;
   эмуляторный/машинный smoke: после `warm_launch` `dumpsys display` показывает `C207_nav
   state ON`; на машине — проверить, что nav-зона обновляется после холодного старта.

**Статус:** решение принято 2026-12-23, реализовать отдельной задачей (v5.27).
