# Архитектура C207 Drive

**Пакет:** `com.c207.drive` · `minSdk/targetSdk/compileSdk = 34` · `versionCode = 2` · `versionName = "5.29"`  
**Ветка:** `redesign-techdebt` (многомодульный редизайн поверх v5.29)

Документ описывает фактическую модульную структуру репозитория, правила владения/жизненного цикла и правила безопасности (CAN / debug endpoint). Исторические детали сигналов и поведения v5.x сохранены в `docs/FOUNDATION_PHASE_RESULTS.md`, `docs/V5_29_RESULTS.md` и логах в `docs/`.

---

## 1. Модули

В репозитории 11 Gradle-модулей (включая `:app`):

| Модуль | Тип | Назначение |
|---|---|---|
| `:app` | Android app | Точка входа, `MainActivity`, platform/system wiring, Hilt composition root, манифест, ресурсы, интеграционные тесты. |
| `:core-domain` | Kotlin/JVM | Чистые модели и контракты без `android.*`: состояние автомобиля, команды, настройки, контракты журналирования/диагностики. |
| `:core-ui` | Android library | Общие UI-примитивы/тема/Compose-утилиты, зависящие от Android UI, но не от фич. |
| `:feature-cockpit` | Android library | Оркестрация кокпита/экрана: shell state/reducer/store, command routing, overlay/composition сцен, координатор UI. |
| `:feature-vehicle` | Android library | Декодирование/нормализация CAN/MCU-сигналов, репозиторий состояния автомобиля, телеметрия, производные статусы. |
| `:feature-media` | Android library | MediaSession/автозапуск музыки, политики пробуждения/паузы, маппинг медиасостояния. |
| `:feature-journal` | Android library | Бортжурнал/поездки/агрегаты/экспорт, Room/SQLite-сущности и движки журналирования. |
| `:infra-can` | Android library | Низкоуровневый CAN/MCU парсинг и коалесинг кадров (без записи в CAN). |
| `:infra-windowing` | Android library | Управление задачами/зонами/VirtualDisplay/перемещением окон (ZXW/ATMS адаптеры). |
| `:infra-system` | Android library | Системные адаптеры: debug HTTP/NDJSON диагностика, Wi-Fi/ADB probe, сетевое/системное окружение. |
| `:infra-storage` | Android library | Хранилище настроек/бэкапов (DataStore/SharedPreferences/файлы), кодеки настроек. |

---

## 2. Граф зависимостей модулей

Направление: зависимость `A -> B` означает, что `A` может использовать API `B`.

```text
                         :app
                          |
        +-----------------+------------------+-------------------+-------------------+
        |                 |                  |                   |                   |
 :feature-cockpit  :feature-vehicle   :feature-media     :feature-journal   (infra/* direct)
        |                 |                  |                   |
        +--------+--------+--------+---------+---------+---------+
                 |                 |                   |
            :core-ui          :infra-can         :infra-storage
                 |                 |                   |
                 +--------+--------+-------------------+
                          |
                      :core-domain

Дополнительно:
- :feature-cockpit -> :feature-vehicle, :feature-media, :feature-journal,
                      :infra-can, :infra-windowing, :infra-system, :infra-storage,
                      :core-ui, :core-domain
- :feature-vehicle  -> :core-ui, :infra-can, :infra-storage, :core-domain
- :feature-journal  -> :core-ui, :infra-can, :infra-storage, :core-domain
- :feature-media    -> :core-domain
- :core-ui          -> :core-domain
- :infra-can        -> :core-domain
- :infra-windowing   -> :core-domain
- :infra-system     -> :core-domain
- :infra-storage    -> :core-domain
- :app              -> все модули выше (composition root)
```

Правило направленности: `core-domain` не зависит от Android/фич/infra; `infra-*` не зависит от `feature-*`; `feature-*` не зависит от `:app`; `:app` — единственный composition root.

---

## 3. Владение и жизненный цикл

- **UI / feature state** — владелец `Activity`/feature-scope. UI-компоненты и feature-координаторы не должны переживать уничтожение `Activity` как одиночные глобальные состояния.
- **Debug HTTP/NDJSON** — владелец `app` diagnostics owner (`DebugDiagnosticsOwner` в app-слое), который управляет `DebugHttpServer` (`infra-system`). Эндпоинт поднимается только по явному включению настройки и привязан к loopback.
- **`BoardJournalService`** — обычный Kotlin-класс (не Android `Service`, нет записи в `AndroidManifest.xml`), принадлежащий app/process-level injected owner. Он переживает пересоздание `Activity`, но не является системным сервисом и не регистрируется в манифесте.

Практический смысл: пересоздание `MainActivity` не должно терять процессный журнал/диагностический владелец, но и не должно переносить UI-состояние в process-singleton.

---

## 4. Правила безопасности

### 4.1 CAN: только чтение

- В коде нет пути записи в CAN: `infra-can` и остальной код читают/парсят кадры, но не отправляют команды в шину.
- Никаких CAN-write адаптеров, сокетов записи, команд управления ECU/шиной.
- Любая новая интеграция с CAN должна оставаться read-only; запись в CAN запрещена.

### 4.2 Debug endpoint: loopback-only и выключен по умолчанию

- `debugHttpEnabled` / `debugNdjsonEnabled` по умолчанию `false` (`DriveSettings`).
- `DebugHttpServer` привязывается к `127.0.0.1` (`BIND_HOST`), не к внешнему интерфейсу.
- NDJSON/HTTP диагностика предназначена только для локальной отладки (ADB port-forward / loopback); не включать по умолчанию и не открывать наружу.
- Никакого включения Wi-Fi ADB через импорт бэкапа.

### 4.3 Платформенные ограничения

- `versionCode` остаётся `2` (rollback-совместимость с Pass 4).
- `android:sharedUserId="android.uid.system"` и package `com.c207.drive` не меняются.
- OEM/system partition writes запрещены.
- Эмуляторный smoke — только `emulator-5554` (никогда `192.168.1.92:5555`).

---

## 5. Где искать детали

- Сигналы/поведение CAN и HUD: `docs/V5_29_RESULTS.md`, `docs/FOUNDATION_PHASE_RESULTS.md`, `docs/CAR_SESSION_FIXES_RESULTS.md`.
- План редизайна: `docs/superpowers/plans/2026-12-24-redesign-master-plan.md`.
- Чеклист релиза: `docs/RELEASE_CHECKLIST.md`.
- Финальные результаты редизайна: `docs/REDESIGN_FINAL_RESULTS.md`.


## 6. P6T4 reconciliation (cycle-bound exceptions)

The module skeleton/infra split is in place, but a few brief-named moves remain in `app` due to real dependency cycles / offline constraints (kept with same packages):
- `app` keeps `FactoryMcuFrame`, `McuLogObserver`, `McuLogLineParser`, `EventCenterBridge`, `IEventServiceBridge` (CAN/vehicle coupling to app types such as `CanReading` / factory/dashboard model).
- `app` keeps `SettingsRepository`, debug snapshot/export/backup helpers, and boot activity wiring where Hilt/app graph/cycle constraints required.
- Contracts were wired: `VirtualDisplayZoneHost` implements `ZoneWindowHost`; `DebugHttpServer`/`DebugDiagnosticsOwner` implement `DebugEndpoint`.

These are explicit, reviewed exceptions; no CAN write path, no debug default-on, and no loopback relaxation were introduced.
