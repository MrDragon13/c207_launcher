# Итоговый обзор parity: текущий HEAD против `main`

**Дата:** 2026-12-25
**Текущее состояние:** ветка `part5-exact-parity`, HEAD `b5289c7` (рабочее дерево чистое)
**База сравнения:** `main@8b17617` (merge-base main HEAD)
**Источник:** два независимых ревью с чистым контекстом (сессии `ses_d513fa5e0ffeHfUXzNaqsVDwoE` и `ses_d5113087effeGCEXlK4up527g4`), без опоры на прошлые отчёты.

**Вердикт:** parity **high but not exact** — архитектура/гигиена (модули, Hilt, DataStore, Room, Compose-shell) сильно продвинулись, но ряд несущего поведения main упрощён или потерян; на эмуляторе со свежими настройками и дефолтными приложениями это почти незаметно, на ГУ — критично.

---

## Critical

### 1. Rotary/DPAD focus engine не портирован
- **Суть:** `handleFactoryKnob`, `rotateFocus`, `moveWorkspaceFocus`, `claimDockKeyboard`, `touchKnobFocusTimer` отсутствуют; HEAD `CockpitInputRouter.onKnobAction` только `focusSearch(LEFT/RIGHT)` + media play/pause.
- **Impact:** hardware knob/DPAD navigation теряет wrap-around, focus claiming, SeekBar tilt.
- **Фикс:** портировать focus engine в `CockpitInputRouter`/`CockpitShellHost`.

### 2. Knob rotate больше не управляет media next/previous в main view
- **Суть:** main: rotary при неактивном main panel отправляет `KEYCODE_MEDIA_NEXT`/`KEYCODE_MEDIA_PREVIOUS`; HEAD никогда этого не делает.
- **Impact:** rotary media control потерян.
- **Фикс:** добавить условие main view и media key dispatch в `onKnobAction`.

---

## Important

### 3. Status-bar visibility policy differs
- **Суть:** main `applyStatusBarMode()` показывает status bars; HEAD `hideSystemBars()` прячет status+navigation bars.
- **Impact:** immersive/status-bar поведение отличается, может влиять на freeform child-task visibility.
- **Фикс:** выровнять с main (показывать status bar), если новый дизайн не меняет это намеренно.

### 4. Initial display-layout handling on post-resume absent
- **Суть:** main `onPostResume()` → `updateDisplayLayout(...)`; HEAD нет `onPostResume`/`updateDisplayLayout`.
- **Impact:** возможен first-resume layout race.
- **Фикс:** проверить, что `VdHostController` покрывает этот путь, или портировать callback.

### 5. Dock keyboard claiming/focus handoff absent
- **Суть:** `claimDockKeyboard` есть в main, в HEAD нигде не найден.
- **Impact:** focus handoff от touch/rotary к dock деградировал.
- **Фикс:** портировать `claimDockKeyboard` в shell host.

---

## Minor

### 6. Settings panel density changed
- **Суть:** `overlay_settings_v3.xml`: switch 72px→62px, button 82px→70px, margins 14px→10px.
- **Impact:** denser settings UI.
- **Фикс:** восстановить оригинальные размеры для exact visual parity.

### 7. Knob SeekBar tilt handling absent
- **Суть:** main dispatches DPAD left/right to `seekArtworkMotion` on tilt; HEAD нет.
- **Impact:** artwork motion slider нельзя регулировать knob tilt.
- **Фикс:** портировать SeekBar branch.

---

## Упрощения UI/дизайна (не баги сами по себе)

- Layout’ы не упрощены: все 20 файлов из main на месте; единственное изменение — settings «Автомобиль» page завёрнут в `ScrollView`, кнопки 82px→70px, 72px→62px, margins reduced (аргументируемо лучше).
- Boot veil + `Theme.C207Drive.Boot` и centered-clock alignment — добавки поверх main, не регрессии.

---

## Constraint-регрессий: не найдено

- `versionCode`/`sharedUserId`: нет — `versionCode = 2`, `versionName = "5.29"`, `android:sharedUserId="android.uid.system"` без изменений.
- CAN writes / фейковые данные: нет новых CAN-send путей; `Fake*` классы только в тестах.
- Debug endpoint: нет — по-прежнему `127.0.0.1:8765`, `debugHttpEnabled=false` по умолчанию.
- DB name/migration: нет destructive — по-прежнему `board_journal.db`, Room `version = 5`, нет `fallbackToDestructiveMigration`, identity bootstrap только на проверенной v5-схеме.
- Wi-Fi ADB через импорт бэкапа: нет — `BackupCodec` форсит `wifiAdbAutoStart = false` при импорте, тип ключа всё равно проверяется.
- Записи в OEM/system-партиции: новых нет; только pre-existing property sets из `WifiAdbAdapter`, перенесённые из main.

**Единственная потенциальная регрессия данных:** DB name change (`c207_journal.db` → `board_journal.db`) без legacy-data migration/copy.

---

## Приоритет фиксов

1. Port rotary/DPAD focus engine (`claimDockKeyboard`, `moveWorkspaceFocus`, `rotateFocus`, wrap-around).
2. Restore knob-driven media next/previous in the main view.
3. Align status-bar visibility with main.
4. Port `onPostResume` initial display-layout update.
5. Port dock keyboard claiming/focus handoff.
6. Restore knob SeekBar tilt handling.
7. Restore exact settings panel dimensions.
8. Verify `VdHostController` covers initial layout race.
9. Add parity tests for knob/focus behavior.
10. Re-run full unit-test + quality-gate suite after the above.

---

*Свежий ревьюер повторил выводы предыдущего обзора: между ним и текущим состоянием был всего 1 коммит (`d53129e fix(shell): resolve independent audit findings...`), и главные потери функционала он не закрыл.*