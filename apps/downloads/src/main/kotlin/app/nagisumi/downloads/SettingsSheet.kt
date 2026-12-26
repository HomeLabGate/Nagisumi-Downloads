// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.nagisumi.core.design.components.GlassPill
import app.nagisumi.core.design.components.GlassSheet
import app.nagisumi.core.design.components.SegmentedToggle
import app.nagisumi.core.design.theme.NgColors
import app.nagisumi.core.design.theme.NgRadius
import app.nagisumi.core.design.theme.NgSpace
import kotlin.math.roundToInt

private val SpeedPresets = listOf(
    0 to "Unlimited",
    256 to "256 KB/s",
    1024 to "1 MB/s",
    5120 to "5 MB/s",
)

@Composable
internal fun SettingsSheet(
    settings: ManagerSettings,
    onSave: (ManagerSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    var maxConcurrent by remember(settings) { mutableIntStateOf(settings.maxConcurrent) }
    var defaultSegments by remember(settings) { mutableIntStateOf(settings.defaultSegments) }
    var speedLimitText by remember(settings) {
        mutableStateOf(if (settings.speedLimitKbps > 0) settings.speedLimitKbps.toString() else "")
    }

    val parsedLimit = speedLimitText.toIntOrNull()?.coerceAtLeast(0) ?: 0
    val segmentChoices = listOf(1, 2, 4, 8)

    GlassSheet(onDismiss = onDismiss) { close ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(NgSpace.l),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                color = NgColors.TextPrimary,
            )

            // Concurrency slider
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Max concurrent transfers",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NgColors.TextPrimary,
                    )
                    Text(
                        text = maxConcurrent.toString(),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = NgColors.Accent,
                    )
                }
                Slider(
                    value = maxConcurrent.toFloat(),
                    onValueChange = { maxConcurrent = it.roundToInt().coerceIn(1, 6) },
                    valueRange = 1f..6f,
                    steps = 4,
                    colors = SliderDefaults.colors(
                        thumbColor = NgColors.Accent,
                        activeTrackColor = NgColors.Accent,
                        inactiveTrackColor = NgColors.GlassFill,
                    ),
                )
            }

            // Default parallel segments
            Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                Text(
                    text = "Default segments per file",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NgColors.TextPrimary,
                )
                SegmentedToggle(
                    options = segmentChoices.map { "${it}×" },
                    selected = segmentChoices.indexOf(defaultSegments).coerceAtLeast(0),
                    onSelect = { defaultSegments = segmentChoices[it] },
                )
            }

            // Bandwidth throttle presets + custom KB/s
            Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                Text(
                    text = "Global bandwidth limit",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NgColors.TextPrimary,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
                ) {
                    SpeedPresets.forEach { (kbps, label) ->
                        GlassPill(
                            text = label,
                            selected = parsedLimit == kbps,
                            onClick = { speedLimitText = if (kbps == 0) "" else kbps.toString() },
                        )
                    }
                }
                OutlinedTextField(
                    value = speedLimitText,
                    onValueChange = { raw ->
                        speedLimitText = raw.filter(Char::isDigit).take(7)
                    },
                    label = { Text("Custom limit (KB/s, blank for unlimited)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = NgRadius.Small,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Button(
                onClick = {
                    onSave(
                        ManagerSettings(
                            maxConcurrent = maxConcurrent,
                            defaultSegments = defaultSegments,
                            speedLimitKbps = parsedLimit,
                        ).clamped(),
                    )
                    close()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = NgColors.Accent,
                    contentColor = NgColors.OnAccent,
                ),
                shape = NgRadius.Small,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text("Save settings")
            }
        }
    }
}
