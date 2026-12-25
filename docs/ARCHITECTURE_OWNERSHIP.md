# Architecture Ownership Map (S6)

Date: 2026-12-25
Branch: `redesign-techdebt`

## Current vs Target Ownership

| Area / Class | Current Module | Target Module | Notes |
|---|---|---|---|
| `MainActivity` | `:app` | `:app` (composition root) | Slim (~212 lines), Compose-hosted, zero `runBlocking` after S1 |
| `MainRuntimeFactory` | `:app` | `:app` | Constructs runtime controllers from injected dependencies |
| `VdHostController`, `ZoneWindowController` | `:app` | `:infra-windowing` (future slice) | Single VD scene apply/verify/release path via `ZoneWindowController` |
| `PlatformActionsController`, `QuickControlsStateHolder` | `:app` | `:feature-cockpit` (future slice) | Keep `:app` as adapter boundary while OEM actions depend on Activity |
| `JournalStateHolder` | `:app` | `:feature-journal` (future slice) | Moves together with `BoardJournalService` once cycle-free |
| `BoardJournalService`, `JournalRepository`, `BoardJournalOwner` | `:app` | `:feature-journal` (future slice) | Pending extraction slice to avoid split ownership |
| `BoardJournalDatabase` (`board_journal.db`), `JournalDao`, `JournalEntities` | `:app` | `:infra-storage` / `:feature-journal` | **Constraint:** filename must stay `board_journal.db`, no destructive migration |
| `BoardJournalOverlay`, `BoardJournalChartView` | `:app` | `:feature-journal` (UI) | Legacy overlay; scheduled for Compose replacement |
| `DebugHttpServer` | `:infra-system` | `:infra-system` | Loopback-only (`127.0.0.1`), OFF by default, active client sockets closed on `stop()` |
| `SettingsRepository` | `:app` | `:infra-storage` (future slice) | Suspend DataStore API; single reactive `settingsFlow()` + `update { }` path |

## Intentional Exceptions in `:app`
- Composition root wiring (`MainActivity`, Hilt modules, `C207DriveApp`).
- Cycle-bound items documented in commit `6a8a97f` until an interface in `:core-domain` cleanly breaks the dependency without package splitting.
- Platform-specific OEM/Activity bindings (`OemActionGate`, `PlatformActionsController`).

## Extraction Rule
Move one cohesive slice per commit; keep `:app:testDebugUnitTest`, `:app:processDebugResources`, and all `tools/quality/*.ps1` gates green after each slice.
