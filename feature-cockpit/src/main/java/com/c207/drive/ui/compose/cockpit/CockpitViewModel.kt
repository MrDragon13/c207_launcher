package com.c207.drive.ui.compose.cockpit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

interface CockpitVehicleStateSource {
    val state: StateFlow<VehicleState>
}

interface CockpitSettingsSource {
    val settings: Flow<DriveSettings>
    suspend fun update(transform: (DriveSettings) -> DriveSettings)
}

interface CockpitQuickControlsSource {
    val state: StateFlow<QuickControlsUiState>
}

interface CockpitJournalSource {
    val state: StateFlow<com.c207.drive.journal.JournalSummarySnapshot>
}

class CockpitViewModel(
    private val vehicleStateStore: CockpitVehicleStateSource,
    private val settingsRepository: CockpitSettingsSource,
    private val quickControlsSource: CockpitQuickControlsSource = object : CockpitQuickControlsSource {
        override val state: StateFlow<QuickControlsUiState> = MutableStateFlow(QuickControlsUiState())
    },
    private val journalSource: CockpitJournalSource = object : CockpitJournalSource {
        override val state: StateFlow<com.c207.drive.journal.JournalSummarySnapshot> = MutableStateFlow(com.c207.drive.journal.JournalSummarySnapshot())
    }
) : ViewModel() {

    private val selectedPanelState = MutableStateFlow<CockpitPanel?>(null)
    private val journalTabState = MutableStateFlow("OVERVIEW")

    val uiState: StateFlow<CockpitUiState> = combine(
        vehicleStateStore.state,
        settingsRepository.settings,
        selectedPanelState,
        journalTabState,
        quickControlsSource.state,
        journalSource.state
    ) { values ->
        val vehicle = values[0] as com.c207.drive.core.model.VehicleState
        val settings = values[1] as DriveSettings
        val panel = values[2] as CockpitPanel?
        val journalTab = values[3] as String
        val quickControls = values[4] as QuickControlsUiState
        val journal = values[5] as com.c207.drive.journal.JournalSummarySnapshot
        CockpitReducer.reduce(vehicle, settings, panel, journalTab, quickControls, journal)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CockpitReducer.reduce(VehicleState(), DriveSettings(), null)
    )

    fun onIntent(intent: CockpitIntent) {
        when (intent) {
            CockpitIntent.ToggleFuelUnit -> {
                viewModelScope.launch {
                    settingsRepository.update { it.copy(showFuelLiters = !it.showFuelLiters) }
                }
            }

            is CockpitIntent.OpenPanel -> selectedPanelState.value = intent.panel
            CockpitIntent.ClosePanel -> selectedPanelState.value = null

            // Quick controls / journal actions are dispatched by Compose screens.
            // Platform-side effects are wired by the host; VM accepts them to keep
            // the intent contract stable (no direct XML inflation in UI layer).
            CockpitIntent.QuickActionScreenOff,
            CockpitIntent.QuickActionOpenHeadUnitSettings,
            CockpitIntent.QuickActionNightDrive,
            CockpitIntent.QuickActionOpenAllSettings,
            CockpitIntent.QuickActionToggleWifiAdb,
            CockpitIntent.QuickActionConnectPreferredWifi,
            is CockpitIntent.QuickActionSetBrightness,
            CockpitIntent.JournalAddMarker,
            CockpitIntent.JournalResetSmartJourney,
            CockpitIntent.JournalCalibrateTpms,
            CockpitIntent.JournalRequestRefresh -> Unit
            is CockpitIntent.JournalSelectTab -> journalTabState.value = intent.tab
            is CockpitIntent.SwitchScene -> Unit
        }
    }
}


