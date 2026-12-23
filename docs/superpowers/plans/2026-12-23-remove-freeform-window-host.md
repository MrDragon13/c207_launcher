# Remove Freeform Window Host Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove the legacy Freeform window-host path and make VirtualDisplay the only window host.

**Architecture:** Delete `FreeformTaskController` and the `WindowHostMode` setting, then collapse `MainActivity` to the VD-only path. Keep `VirtualDisplayZoneHost`/`TaskDisplayMover` behavior unchanged; remove dead settings/UI/tests.

**Tech Stack:** Kotlin, Android SDK 34, JUnit 4/Robolectric, Gradle offline.

**Spec:** `docs/superpowers/specs/2026-12-23-v5.29-no-car-foundation-design.md` (constraints apply) + product decision from 2026-12-23: freeform is a passed stage; VD is the only supported path.

## Global Constraints

- `versionCode` stays `2`; do not bump version in this cleanup unless bundled with a release task.
- No behavior change to VD path.
- No OEM/system partitions, no CAN write.
- Emulator smoke only on `emulator-5554`; never `192.168.1.92:5555`.
- Every task: failing test (or compile-proof where UI removal), verify, commit.

## Review Focus

1. No remaining runtime reference to `FreeformTaskController`/`WindowHostMode`.
2. Old persisted settings containing `windowHostMode` still load with defaults.
3. VD launch/restore/reconcile/focus flows still compile and behave as before.
4. No dead settings control remains visible.

---

### Task 1: Remove window-host setting and persistence

**Files:**
- Modify: `app/src/main/java/com/c207/drive/settings/DriveSettings.kt`
- Modify: `app/src/main/java/com/c207/drive/system/SettingsBackup.kt`
- Test: `app/src/test/java/com/c207/drive/settings/DriveSettingsTest.kt`
- Test: `app/src/test/java/com/c207/drive/system/SettingsBackupTest.kt`

- [ ] **Step 1: Write failing tests** proving `DriveSettings` has no `windowHostMode` default and backup import ignores/accepts old JSON containing `windowHostMode` without failing.
- [ ] **Step 2: Run** targeted settings/backup tests → FAIL.
- [ ] **Step 3: Implement** removal of `WindowHostMode` enum/field and backup parsing; keep backward-compatible import (unknown/legacy key ignored).
- [ ] **Step 4: Run** targeted tests → PASS.
- [ ] **Step 5: Commit** `git add ...; git commit -m "refactor(settings): remove freeform window host mode"`

### Task 2: Delete FreeformTaskController and collapse MainActivity to VD-only

**Files:**
- Delete: `app/src/main/java/com/c207/drive/windowing/FreeformTaskController.kt`
- Modify: `app/src/main/java/com/c207/drive/MainActivity.kt`
- Modify: `app/src/main/res/layout/overlay_settings_v3.xml` (remove window-host button/label)
- Modify: any string/layout refs found by `rg WindowHostMode|FreeformTaskController|useVirtualDisplay`

- [ ] **Step 1: Add/adjust compile-level tests only where practical** (no new UI framework). Use `rg` as proof there are no remaining references after change.
- [ ] **Step 2: Remove `useVirtualDisplay`, `FreeformTaskController` field/creation, and all `if (useVirtualDisplay)` branches keeping VD path; remove freeform-only demote/cancel/bring-to-front paths.**
- [ ] **Step 3: Delete `FreeformTaskController.kt` and settings UI control.**
- [ ] **Step 4: Run** `:app:compileDebugKotlin` and targeted unit tests → PASS.
- [ ] **Step 5: Commit** `git add -A app/src/main/java/com/c207/drive app/src/main/res/layout/overlay_settings_v3.xml; git commit -m "refactor(windowing): remove freeform host, keep VirtualDisplay only"`

### Task 3: Verify, smoke, and document

**Files:**
- Modify: `docs/ARCHITECTURE.md` (windowing section)
- Modify: `docs/V5_29_RESULTS.md` or next results doc note (if created in this phase)

- [ ] **Step 1: Run** `testDebugUnitTest --offline` → PASS.
- [ ] **Step 2: Build/install smoke on `emulator-5554`**; confirm app launches, zones open, no freeform toggle.
- [ ] **Step 3: Update docs** to state VD is the only host; freeform removed (not fallback).
- [ ] **Step 4: Commit** `git add docs/ARCHITECTURE.md docs/V5_29_RESULTS.md; git commit -m "docs: record VD-only window host"`