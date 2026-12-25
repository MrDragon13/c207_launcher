package com.c207.drive.ui.compose.cockpit

import com.c207.drive.core.model.VehicleState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class CockpitVehicleStateHolder @Inject constructor() : CockpitVehicleStateSource {
    private val _state = MutableStateFlow(VehicleState())
    override val state: StateFlow<VehicleState> = _state.asStateFlow()

    fun update(value: VehicleState) {
        _state.value = value
    }
}
