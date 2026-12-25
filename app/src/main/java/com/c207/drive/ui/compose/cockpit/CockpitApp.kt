package com.c207.drive.ui.compose.cockpit

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.compose.cockpit.components.ECoupeWidget
import com.c207.drive.ui.compose.interop.VdZoneHostView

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
                horizontalArrangement = Arrangement.End
            ) {
                Button(onClick = { onIntent(CockpitIntent.OpenPanel(CockpitPanel.DIAGNOSTICS)) }) {
                    Text("Диагностика")
                }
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

            DiagnosticsPanel(
                state = state.diagnostics,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("panel_diagnostics")
            )
        }
    }
}

@Composable
private fun DiagnosticsPanel(
    state: DiagnosticsUiState,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "Диагностика",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(state.items) { item ->
                    Text(
                        text = "${item.label}: ${item.value} (${item.source})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

