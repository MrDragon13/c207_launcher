package com.c207.drive.ui.compose.cockpit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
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

@HiltViewModel
class CockpitViewModel @Inject constructor(
    private val vehicleStateStore: CockpitVehicleStateSource,
    private val settingsRepository: CockpitSettingsSource
) : ViewModel() {

    private val selectedPanelState = MutableStateFlow<CockpitPanel?>(null)

    val uiState: StateFlow<CockpitUiState> = combine(
        vehicleStateStore.state,
        settingsRepository.settings,
        selectedPanelState
    ) { vehicle, settings, panel ->
        CockpitReducer.reduce(vehicle, settings, panel)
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
        }
    }
}


