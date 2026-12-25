# Findings 2026-12-24 (Xentry photos + HU logs)

## Sources (local)
- Xentry photos: `D:\GT7\фото 241226\` (14 files, 2026-12-24 01:25:22–01:56:04 by filename; Xentry screen time ~01:26–01:57). Report `xentry_screens_report.md` exists but is mojibake-encoded; numbers salvaged.
- HU full log: `D:\GT7\car_logs_20261224\extracted\c207_full_20261224_012709.log` (397 MB, 12-24 01:05:52–02:10:54). Contains 559k `SerialPortData` lines in 01:4x–01:5x window.
- NDJSON: 3 files in same extracted folder (uptime-ms based).
- Live CAN snapshot: `D:\GT7\c207_live.tar.gz` / extracted `c207_live.log` (02:17:46–02:22:49).

## Xentry facts (salvaged)
- Vehicle/ECU context: VIN masked as WDD207... (not stored here), `E (207) 207.355`, engine `M276 276.957`, gearbox `722.906`. Modules seen: SAM, MED177 (M276 ME), VGS, climate/other.
- Battery/charging: 14.6–14.8V across photos.
- MED177 01:39:32: RPM 619 1/min, coolant 95.25 C, batt 14.8V.
- MED177 01:40:43: RPM 619, coolant 92.25 C, batt 14.7V.
- VGS 01:42:57: selector P, gearbox oil 42 C, turbine 586 1/min, output 0.
- 01:50:10: B14 ambient 10.50 C, speed 0, A/C pressure 9.20 bar, A9 0.46A, coolant 94.00 C, RPM 617.
- 01:50:54: exhaust temps 34.6/42.2/32.6/42.5 C.
- 01:51:36: pressure 6.00 bar, evap 3.00 C, B14 10.00 C, ambient 2.50 C, fuel sensor temps 26.5/25.3 C, coolant 96.00 C, RPM 630.
- MED177 01:56:03/04: intake 60.00 C, inlet 12.75 C, batt 14.8/14.7V, fuel temp 77.25 C, coolant 95.25 C, coolant-at-start 15.00 C, setpoint 90.00 C, TCU 74.25 C, fuel 55L, ambient pressure 1010 hPa.

## Raw CAN correlation (±15s around photo times)
(IDs from SerialPortData 1D frames)

| Photo | Xentry | 0x231.b1 | 0x355.b0-40 | 0x355.b1-40 | 0x355.b2-40 | 0x205.b1 (V) | 0x10C.b1 | 0x019F.b2*0.5-40 |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 01:39:32 | OJ 95.25C batt 14.8V | 96C | 96C | 48C | 89C | 14.8 | 55 | 4.0C |
| 01:40:43 | OJ 92.25C batt 14.7V | 96C | 92C | 49C | 89C | 14.7 | 55 | 4.0C |
| 01:42:57 | OJ - KPP oil 42C | 97C | 96C | 51C | 89C | 14.8 | 55 | 4.0C |
| 01:50:10 | OJ 94C B14 10.5C | 98C | 93C | 55C | 89C | 14.7 | 55 | 4.0C |
| 01:50:54 | exhaust only | 98C | 95C | 55C | 89C | 14.8 | 55 | 4.0C |
| 01:51:36 | OJ 96C ambient 2.5C B14 10C | 98C | 96C | 55C | 89C | 14.7 | 55 | 4.0C |
| 01:56:03 | OJ 95.25C fuel 55L batt 14.8V TCU 74.25C | 100C | 96C | 57C | 89C | 14.8 | 55 | 4.0C |

## What we learned

1. **Battery voltage**: `0x205.b1` (scaled as /10 => 14.7/14.8V) matches Xentry exactly.
2. **Coolant truth candidate**: `0x355.b0-40` matches Xentry coolant much better (96/92/96/93/95/96/96 vs 95.25/92.25/94/96/95.25). Current `0x231.b1` is consistently higher in these windows (96..100). Treat `0x231.b1` as unconfirmed/secondary; promote `0x355.b0` to primary candidate after one more controlled confirmation.
3. **Fuel**: Xentry shows 55L at 01:56:03 while raw `0x010C.b1` is 55 in all windows. Current app shows 85% from same ID. Interpretation likely wrong (liters or different scale, not percent-as-is). Needs formula fix + validation.
4. **Outside temp**: `0x019F.b2*0.5-40` gives 4.0C constantly; Xentry B14 is 10.0-10.5C and ambient 2.5C. Not the same sensor as B14. Keep as provisional/unknown semantics.
5. **Gearbox/oil temps**: `0x355.b1` gives 51C when Xentry VGS shows gearbox oil 42C (close but not exact); `0x355.b2` gives 89C stable (does not match Xentry fuel temp 77.25C / TCU 74.25C). Current labels are not proven.
6. **8902**: only 17 broadcasts in whole session; range/fuel/cons always 0. Not a reliable source.
7. **LIM/CRUISE**: user observation + capture: LIM indicator behaved as mode selection (LIM vs CRUISE), not "system active". No C207 lim/cruise state change captured in live log. Current signal is likely mode, not activation.
8. **Washer level 76/77**: not present in decoded state/candidates/NDJSON. Raw CAN `0x00FE` pos17 oscillated 75-79 in live snapshot, but no time correlation with dashboard indication; unconfirmed.

## How to account for this in project

- Docs: keep this file as source-of-truth session finding; update signal map / V5_29_RESULTS with "confirmed/candidate/rejected" status.
- Decoder: do not silently flip coolant source without replay + one more in-car confirmation; add regression test fixtures from these windows.
- Fuel: add TODO/investigation for `0x010C` scaling (55 raw vs 55L vs 85%). Do not present as trusted percent until formula confirmed.
- Signals tab: mark OJ source as candidate conflict (`0x355.b0` vs `0x231.b1`), mark LIM as "mode indicator", keep washer unknown.
- Next capture: record time markers when toggling LIM/CRUISE and when washer value changes on cluster/Xentry.
