package com.c207.drive.ui.compose.quickcontrols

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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.c207.drive.ui.compose.cockpit.CockpitIntent
import com.c207.drive.ui.compose.cockpit.QuickControlsUiState

@Composable
fun QuickControlsSheet(
    state: QuickControlsUiState,
    onIntent: (CockpitIntent) -> Unit
) {
    var brightness by remember(state.brightnessPercent) { mutableFloatStateOf(state.brightnessPercent.toFloat()) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sheet_quick_controls"),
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
                    text = "Быстрые настройки",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Button(onClick = { onIntent(CockpitIntent.ClosePanel) }) { Text("Закрыть") }
            }

            Text(
                text = "Яркость: ${brightness.toInt()}%",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = brightness,
                onValueChange = { brightness = it },
                onValueChangeFinished = {
                    onIntent(CockpitIntent.QuickActionSetBrightness(brightness.toInt().coerceIn(0, 100)))
                },
                valueRange = 0f..100f,
                modifier = Modifier.testTag("quick_brightness")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onIntent(CockpitIntent.QuickActionScreenOff) }) { Text("Экран выкл") }
                Button(onClick = { onIntent(CockpitIntent.QuickActionNightDrive) }) { Text("Ночная езда") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onIntent(CockpitIntent.QuickActionOpenHeadUnitSettings) }) { Text("Настройки ГУ") }
                Button(onClick = { onIntent(CockpitIntent.QuickActionOpenAllSettings) }) { Text("Все настройки") }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Wi-Fi ADB: ${if (state.wifiAdbEnabled) "ВКЛ" else "ВЫКЛ"}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onIntent(CockpitIntent.QuickActionToggleWifiAdb) }) {
                    Text(if (state.wifiAdbEnabled) "Выключить ADB" else "Wi-Fi ADB: 5555")
                }
                Button(onClick = { onIntent(CockpitIntent.QuickActionConnectPreferredWifi) }) {
                    Text("Wi-Fi")
                }
            }
            if (state.preferredWifiStatus.isNotBlank()) {
                Text(
                    text = state.preferredWifiStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
