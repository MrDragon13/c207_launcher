package com.c207.drive.ui.controllers

import com.c207.drive.ui.compose.cockpit.CockpitQuickControlsSource
import com.c207.drive.ui.compose.cockpit.QuickControlsUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class QuickControlsStateHolder : CockpitQuickControlsSource {
    private val _state = MutableStateFlow(QuickControlsUiState())
    override val state: StateFlow<QuickControlsUiState> = _state

    fun update(transform: (QuickControlsUiState) -> QuickControlsUiState) {
        _state.value = transform(_state.value)
    }
}
