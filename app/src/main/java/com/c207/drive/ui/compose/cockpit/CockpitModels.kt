package com.c207.drive.ui.compose.cockpit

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
    val source: String
)

data class DiagnosticsUiState(
    val items: List<DiagnosticsItem> = emptyList()
)

data class CockpitUiState(
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val fuelLabel: String = "%",
    val fuelValueText: String = "--",
    val limLabel: String = "",
    val diagnostics: DiagnosticsUiState = DiagnosticsUiState(),
    val showFuelLiters: Boolean = false,
    val openPanel: CockpitPanel? = null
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
}
