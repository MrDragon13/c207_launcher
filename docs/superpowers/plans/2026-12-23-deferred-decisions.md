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
