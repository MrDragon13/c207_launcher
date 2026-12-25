package com.c207.drive.ui.compose.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.c207.drive.ui.compose.cockpit.CockpitIntent
import com.c207.drive.ui.compose.cockpit.JournalUiState
import java.util.Locale

@Composable
fun JournalOverlay(
    state: JournalUiState,
    onIntent: (CockpitIntent) -> Unit
) {
    val snapshot = state.snapshot
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("overlay_journal"),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Бортжурнал",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onIntent(CockpitIntent.JournalAddMarker) }) { Text("Метка") }
                    Button(onClick = { onIntent(CockpitIntent.ClosePanel) }) { Text("Закрыть") }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tabs = listOf("OVERVIEW" to "Обзор", "CURRENT" to "Текущая", "TRIPS" to "Поездки")
                tabs.forEach { (id, label) ->
                    Button(onClick = { onIntent(CockpitIntent.JournalSelectTab(id)) }) {
                        Text(
                            text = if (state.selectedTab == id) "[$label]" else label,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            if (snapshot == null) {
                Text(
                    text = "Нет данных журнала",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                InfoRow("Одометр", snapshot.odometerKm?.let { String.format(Locale.US, "%.1f km", it) } ?: "—")
                InfoRow("Топливо", snapshot.fuelLiters?.let { "$it / 66 л" } ?: "—")
                InfoRow("Поездок", snapshot.tripCount.toString())
                InfoRow("Пробег в журнале", String.format(Locale.US, "%.1f km", snapshot.totalDistanceKm))
                InfoRow("Средний расход", snapshot.avgL100?.let { String.format(Locale.US, "~%.1f л/100", it) } ?: "—")

                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onIntent(CockpitIntent.JournalResetSmartJourney) }) {
                        Text("Сбросить умную поездку")
                    }
                    Button(onClick = { onIntent(CockpitIntent.JournalCalibrateTpms) }) {
                        Text("Калибровать шины")
                    }
                }
                Button(onClick = { onIntent(CockpitIntent.JournalRequestRefresh) }) {
                    Text("Обновить")
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
