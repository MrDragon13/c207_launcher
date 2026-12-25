package com.c207.drive.ui.compose.cockpit

import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings

object CockpitReducer {
    fun reduce(vehicle: VehicleState, settings: DriveSettings, panel: CockpitPanel?, journalTab: String = "OVERVIEW", quickControls: QuickControlsUiState = QuickControlsUiState(), journalSnapshot: com.c207.drive.journal.JournalSummarySnapshot = com.c207.drive.journal.JournalSummarySnapshot()): CockpitUiState {
        val showLiters = settings.showFuelLiters
        val fuelLabel = if (showLiters) "л" else "%"
        val fuelValueText = if (showLiters) {
            vehicle.fuelLiters.value?.let { "$it л" } ?: "--"
        } else {
            vehicle.fuelPercent.value?.let { "$it%" } ?: "--"
        }

        val limLabel = when {
            !vehicle.limActive.isUsable() -> ""
            vehicle.limActive.value == true -> "Режим LIM"
            else -> "Режим TEMPO"
        }

        val diagnostics = DiagnosticsUiState(
            items = listOf(
                DiagnosticsItem(
                    label = "ОЖ (0x355.b0)",
                    value = vehicle.coolantTempC.value?.toString() ?: "--",
                    source = vehicle.coolantTempC.source
                ),
                DiagnosticsItem(
                    label = "ОЖ (0x231.b1)",
                    value = vehicle.coolantSecondaryC.value?.toString() ?: "--",
                    source = vehicle.coolantSecondaryC.source
                ),
                DiagnosticsItem(
                    label = "Темп. 0x355.b1 (не КПП)",
                    value = vehicle.temp355B1C.value?.toString() ?: "--",
                    source = "0x355.b1",
                    diagnosticOnly = true
                )
            )
        )

        val ecoupe = ECoupeUiModel(
            speedKmh = vehicle.speedKmh.value,
            rpm = vehicle.rpm.value,
            fuelValueText = fuelValueText,
            rangeKm = vehicle.rangeKm.value,
            rangeEstimated = false,
            coolantC = vehicle.coolantTempC.value,
            oilTempC = vehicle.oilTempC.value,
            limLabel = limLabel,
            warningText = null,
            gearboxTempC = null // 0x355.b1 is diagnostics-only; never mapped as gearbox
        )

        return CockpitUiState(
            speedKmh = vehicle.speedKmh.value,
            rpm = vehicle.rpm.value,
            fuelLabel = fuelLabel,
            fuelValueText = fuelValueText,
            limLabel = limLabel,
            diagnostics = diagnostics,
            settings = SettingsUiState(showFuelLiters = showLiters),
            driveSettings = settings,
            quickControls = quickControls,
            journal = JournalUiState(visible = panel == CockpitPanel.JOURNAL, selectedTab = journalTab, snapshot = journalSnapshot),
            showFuelLiters = showLiters,
            openPanel = panel,
            ecoupe = ecoupe
        )
    }
}
