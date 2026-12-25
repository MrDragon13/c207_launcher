package com.c207.drive.ui.compose.cockpit

import com.c207.drive.journal.JournalSummarySnapshot
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.compose.mvi.UiIntent
import com.c207.drive.ui.compose.mvi.UiState

enum class CockpitPanel {
    NONE,
    QUICK_CONTROLS,
    SETTINGS,
    JOURNAL,
    DIAGNOSTICS
}

data class DiagnosticsItem(
    val label: String,
    val value: String,
    val source: String,
    val diagnosticOnly: Boolean = false
)

data class DiagnosticsUiState(
    val items: List<DiagnosticsItem> = emptyList()
)

data class SettingsUiState(
    val showFuelLiters: Boolean = false
)

data class QuickControlsUiState(
    val brightnessPercent: Int = 0,
    val wifiAdbEnabled: Boolean = false,
    val preferredWifiStatus: String = ""
)

data class JournalUiState(
    val visible: Boolean = false,
    val selectedTab: String = "OVERVIEW",
    val snapshot: JournalSummarySnapshot? = null
)

data class ECoupeUiModel(
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val fuelValueText: String = "--",
    val rangeKm: Int? = null,
    val rangeEstimated: Boolean = false,
    val coolantC: Int? = null,
    val oilTempC: Int? = null,
    val limLabel: String = "",
    val warningText: String? = null,
    val gearboxTempC: Int? = null // never sourced from 0x355.b1
)

data class CockpitUiState(
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val fuelLabel: String = "%",
    val fuelValueText: String = "--",
    val limLabel: String = "",
    val diagnostics: DiagnosticsUiState = DiagnosticsUiState(),
    val settings: SettingsUiState = SettingsUiState(),
    val driveSettings: DriveSettings = DriveSettings(),
    val quickControls: QuickControlsUiState = QuickControlsUiState(),
    val journal: JournalUiState = JournalUiState(),
    val showFuelLiters: Boolean = false,
    val openPanel: CockpitPanel? = null,
    val ecoupe: ECoupeUiModel = ECoupeUiModel()
) : UiState {
    val showQuickControls: Boolean get() = openPanel == CockpitPanel.QUICK_CONTROLS
    val showSettings: Boolean get() = openPanel == CockpitPanel.SETTINGS
    val showJournal: Boolean get() = openPanel == CockpitPanel.JOURNAL
    val showDiagnostics: Boolean get() = openPanel == CockpitPanel.DIAGNOSTICS
}

sealed interface CockpitIntent : UiIntent {
    data object ToggleFuelUnit : CockpitIntent
    data class OpenPanel(val panel: CockpitPanel) : CockpitIntent
    data object ClosePanel : CockpitIntent

    // Quick controls actions (dispatched by Compose; host/VM may handle)
    data object QuickActionScreenOff : CockpitIntent
    data object QuickActionOpenHeadUnitSettings : CockpitIntent
    data object QuickActionNightDrive : CockpitIntent
    data object QuickActionOpenAllSettings : CockpitIntent
    data object QuickActionToggleWifiAdb : CockpitIntent
    data object QuickActionConnectPreferredWifi : CockpitIntent
    data class QuickActionSetBrightness(val value: Int) : CockpitIntent

    // Journal actions
    data class JournalSelectTab(val tab: String) : CockpitIntent
    data class SwitchScene(val profileId: String) : CockpitIntent
    data object JournalAddMarker : CockpitIntent
    data object JournalResetSmartJourney : CockpitIntent
    data object JournalCalibrateTpms : CockpitIntent
    data object JournalRequestRefresh : CockpitIntent
}
