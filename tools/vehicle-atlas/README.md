# Vehicle artwork atlas

The supplied Gemini contact sheets are 2560×1600 (front and left profile), with a 4×5 grid and true RGBA. A1 of each sheet is the authoritative neutral state. Registration estimates translation from fixed grille/wheel anchors; processing resamples to 1280×640 with modest edge-safe sharpening. No image regeneration is involved.

Windows PowerShell 5.1 invocation:

    powershell.exe -File tools/vehicle-atlas/Build-Atlas.ps1 -FrontAtlas front.png -SideAtlas side.png -OutputDirectory extracted

Copy front/base.png and side/base.png to the corresponding drawable-nodpi modern_atlas_*_base resources. Copy each patches.csv and patch PNG (except base and combined-preview) into app/src/main/assets/vehicle_artwork/{front,side}. The first PNG half is the target image fragment; the second half is the coverage mask. Coordinates in patches.csv are relative to the 1280×640 base. The runtime blends in premultiplied space, including alpha removal, so no complete-car overlay is required.

Independent regions: front passenger door extracted from C3 (C2 was wrong), trunk isolated from erroneous active indicators, near and far turn indicators isolated from compatible frames, near mirror with the driver door open extracted from C2, steering patches E1–E4. Front rear lamp patches are suppressed while hidden by the open driver door. The side profile correctly omits a far-side door/turn indication visually when physically hidden; the status badge remains. Rear lights, cabin and folded mirrors have retained local artwork for future sources. Folded mirrors and some steering frames are subtle; validate the real road-wheel direction and thresholds with the car. A steering artwork preference defaults on and can be disabled. The numeric steering display continues independently.

MCU 0x12 driver/passenger bits 0x10/0x20 were physically verified. The OEM EventService.onCmdKSW0x00_0xA1_0x12Event sets doorFront from 0x08 and doorBack from 0x04 (decompiled access$4502/access$4602). The repository uses provisional hood/trunk observations pending capture on the actual C207. Other optional visual states must be driven by a verified source before showing them as live data.
