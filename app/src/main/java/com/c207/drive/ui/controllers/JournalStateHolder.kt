package com.c207.drive.ui.controllers

import com.c207.drive.journal.BoardJournalService
import com.c207.drive.journal.JournalSummarySnapshot
import com.c207.drive.ui.compose.cockpit.CockpitJournalSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class JournalStateHolder(private val service: BoardJournalService) : CockpitJournalSource {
    private val _state = MutableStateFlow(service.currentSnapshot())
    override val state: StateFlow<JournalSummarySnapshot> = _state
    private val listener: (JournalSummarySnapshot) -> Unit = { _state.value = it }

    fun start() {
        service.addListener(listener)
        _state.value = service.currentSnapshot()
        service.requestRefresh()
    }

    fun stop() {
        service.removeListener(listener)
    }
}
