package com.c207.drive.ui.compose.cockpit.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.c207.drive.ui.compose.cockpit.ECoupeUiModel

@Composable
fun ECoupeWidget(
    state: ECoupeUiModel,
    onToggleFuelUnit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val speed by rememberUpdatedState(state.speedKmh)
    val rpm by rememberUpdatedState(state.rpm)
    val rangeKm by rememberUpdatedState(state.rangeKm)
    val coolantC by rememberUpdatedState(state.coolantC)
    val oilTempC by rememberUpdatedState(state.oilTempC)
    val warningText by rememberUpdatedState(state.warningText)
    val limLabel by rememberUpdatedState(state.limLabel)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val warning = warningText
            if (!warning.isNullOrBlank()) {
                Text(
                    text = warning,
                    color = Color(0xFFE6AD58),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.testTag("ecoupe_warning")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = speed?.toString() ?: "--",
                        fontSize = 52.sp,
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "km/h",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Box(
                    modifier = Modifier
                        .size(140.dp)
                        .semantics { contentDescription = "rpm_gauge" },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val rpmValue = (rpm ?: 0).coerceIn(0, 7000)
                        val fraction = rpmValue / 7000f
                        val stroke = 10.dp.toPx()
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        val topLeft = Offset(stroke / 2f, stroke / 2f)
                        drawArc(
                            color = Color(0x33FFFFFF),
                            startAngle = 150f,
                            sweepAngle = 240f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = Color(0xFFC5A675),
                            startAngle = 150f,
                            sweepAngle = 240f * fraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = Color(0x99D46D66),
                            startAngle = 150f + 240f * (6000f / 7000f),
                            sweepAngle = 240f * (1000f / 7000f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = rpm?.toString() ?: "--",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "RPM",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val lim = limLabel
            if (lim.isNotBlank()) {
                Text(
                    text = lim,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("ecoupe_lim")
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricCell(
                    label = "FUEL",
                    value = state.fuelValueText,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fuel_toggle")
                        .clickable(onClick = onToggleFuelUnit)
                )
                MetricCell(
                    label = "RANGE",
                    value = rangeKm?.let { "$it km" } ?: "--",
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "COOLANT",
                    value = coolantC?.let { "$it C" } ?: "--",
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "OIL",
                    value = oilTempC?.let { "$it C" } ?: "--",
                    modifier = Modifier.weight(1f)
                )
            }

            // gearboxTempC intentionally not rendered (0x355.b1 is diagnostics-only)
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.Start) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
