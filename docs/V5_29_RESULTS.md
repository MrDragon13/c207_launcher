# v5.29 Results (Task 8 perf pass)

## Scope
- Target: redundant renders in Signals tab / state render path (`MainActivity`, `BoardJournalOverlay`).
- Constraint: emulator `emulator-5554` only (no `192.168.1.92:5555`), no car / no live CAN stream.
- Method: `adb -s emulator-5554 shell dumpsys gfxinfo com.c207.drive` (no invented numbers).

## Baseline (v5.28 build already installed on emulator, pid 20223)
Captured after opening Board Journal overlay and tapping Signals tab (static/no-car session).

From `dumpsys gfxinfo` (cumulative stats window reported by gfxinfo):
- Total frames rendered: 354
- Janky frames: 151 (42.66%) / legacy 193 (54.52%)
- 50th percentile: 20ms
- 90th percentile: 32ms
- 95th percentile: 46ms
- 99th percentile: 500ms
- Missed Vsync: 13
- Slow UI thread: 25
- Slow issue draw commands: 134
- Frame deadline missed: 151 (legacy 32)

After `gfxinfo reset` + 5s idle on Signals tab (no live CAN updates): 0 frames rendered in the reset window (static screen), so no live before/after jank delta could be reproduced on emulator without car data.

## Change (measured-by-code, structural)
- Extracted pure Signals render-decision/signature logic into `SignalsTabModel.signature(...)` and `SignalsTabModel.needsSignalsRender(...)` (unit-tested).
- `BoardJournalOverlay.updateLiveState(...)` now builds Signals groups once per eligible update, computes signature once, skips when unchanged, and reuses cached groups for render (removes duplicate model build on rerender path).
- Cache is invalidated when state updates while Signals tab is not visible, so next Signals open recomputes from latest state (no stale-data regression).

## After
- No emulator live-CAN reproduction available (no car), so no honest before/after gfxinfo jank percentage delta is claimed.
- Structural outcome: redundant Signals model rebuild on unchanged-signature updates is eliminated by signature guard + single-build reuse; behavior unchanged.
- Focused/unit regression evidence: `SignalsTabModelTest` and full `testDebugUnitTest` pass (see task report).

## Notes
- Real perf target from task context (~46% jank in long car session) requires live car data; this pass only applies a safe, evidence-backed reduction in redundant Signals render work.
