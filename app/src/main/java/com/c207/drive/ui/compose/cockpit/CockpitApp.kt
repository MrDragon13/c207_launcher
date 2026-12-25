package com.c207.drive.ui.compose.cockpit

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.compose.cockpit.components.ECoupeWidget
import com.c207.drive.ui.compose.diagnostics.DiagnosticsScreen
import com.c207.drive.ui.compose.interop.VdZoneHostView
import com.c207.drive.ui.compose.journal.JournalOverlay
import com.c207.drive.ui.compose.quickcontrols.QuickControlsSheet
import com.c207.drive.ui.compose.settings.SettingsScreen

fun previewState(): CockpitUiState = CockpitReducer.reduce(
    vehicle = VehicleState(),
    settings = DriveSettings(),
    panel = CockpitPanel.DIAGNOSTICS
)

@Composable
fun CockpitApp(
    viewModel: CockpitViewModel,
    vdHostFactory: (Context) -> View,
    onIntent: (CockpitIntent) -> Unit = viewModel::onIntent
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CockpitApp(
        state = state,
        vdHostFactory = vdHostFactory,
        onIntent = onIntent
    )
}

@Composable
fun CockpitApp(
    state: CockpitUiState,
    onIntent: (CockpitIntent) -> Unit,
    vdHostFactory: ((Context) -> View)? = null
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ECoupeWidget(
                state = state.ecoupe,
                onToggleFuelUnit = { onIntent(CockpitIntent.ToggleFuelUnit) }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Spacer(modifier = Modifier.weight(1f))
                Button(onClick = { onIntent(CockpitIntent.OpenPanel(CockpitPanel.QUICK_CONTROLS)) }) {
                    Text("Быстро")
                }
                Button(onClick = { onIntent(CockpitIntent.OpenPanel(CockpitPanel.SETTINGS)) }) {
                    Text("Настройки")
                }
                Button(onClick = { onIntent(CockpitIntent.OpenPanel(CockpitPanel.JOURNAL)) }) {
                    Text("Журнал")
                }
                Button(onClick = { onIntent(CockpitIntent.OpenPanel(CockpitPanel.DIAGNOSTICS)) }) {
                    Text("Диагностика")
                }
            }

            when (state.openPanel) {
                CockpitPanel.DIAGNOSTICS -> DiagnosticsScreen(
                    state = state.diagnostics,
                    onClose = { onIntent(CockpitIntent.ClosePanel) }
                )

                CockpitPanel.SETTINGS -> SettingsScreen(
                    settings = state.driveSettings,
                    onIntent = onIntent,
                    onClose = { onIntent(CockpitIntent.ClosePanel) }
                )

                CockpitPanel.QUICK_CONTROLS -> QuickControlsSheet(
                    state = state.quickControls,
                    onIntent = onIntent
                )

                CockpitPanel.JOURNAL -> JournalOverlay(
                    state = state.journal,
                    onIntent = onIntent
                )

                null, CockpitPanel.NONE -> Unit
            }

            if (vdHostFactory != null) {
                VdZoneHostView(
                    factory = vdHostFactory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = true)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f, fill = true))
            }
        }
    }
}

