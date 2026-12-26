// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.launch
import java.util.Calendar

private enum class SchedulePreset(val label: String) {
    NOW("Now"),
    IN_15M("+15m"),
    IN_1H("+1h"),
    IN_6H("+6h"),
    TONIGHT("23:00"),
}

@Composable
internal fun ComposerSheet(
    initialUrl: String,
    initialBatchMode: Boolean,
    defaultSegments: Int,
    onProbe: suspend (DownloadLink) -> ProbeResult,
    onEnqueueSingle: (
        link: DownloadLink,
        category: DownloadCategory?,
        segments: Int,
        expectedSha256: String?,
        scheduledFor: Long?,
        fileNameHint: String?,
    ) -> Unit,
    onEnqueueBatch: (
        links: List<DownloadLink>,
        category: DownloadCategory?,
        segments: Int,
        scheduledFor: Long?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var modeIndex by remember { mutableIntStateOf(if (initialBatchMode) 1 else 0) }
    var singleUrl by remember { mutableStateOf(initialUrl) }
    var batchText by remember { mutableStateOf(initialUrl) }
    var selectedCategory by remember { mutableStateOf<DownloadCategory?>(null) }
    var segments by remember { mutableIntStateOf(defaultSegments.coerceIn(1, 8)) }
    var schedulePreset by remember { mutableStateOf(SchedulePreset.NOW) }
    var expectedSha by remember { mutableStateOf("") }
    var probing by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<ProbeResult?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val invalidLinkMsg = stringResource(R.string.invalid_link)
    val invalidHashMsg = stringResource(R.string.invalid_checksum)

    val batchParsed = remember(batchText) {
        val lines = DownloadLogic.splitBatchInput(batchText)
        val valid = lines.mapNotNull(DownloadLink::parse)
        valid to (lines.size - valid.size)
    }

    GlassSheet(onDismiss = onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NgSpace.l),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.new_download),
                    style = MaterialTheme.typography.titleLarge,
                    color = NgColors.TextPrimary,
                )
                SegmentedToggle(
                    options = listOf("Single", "Batch"),
                    selected = modeIndex,
                    onSelect = {
                        modeIndex = it
                        errorMessage = null
                    },
                )
            }

            if (modeIndex == 0) {
                Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                    OutlinedTextField(
                        value = singleUrl,
                        onValueChange = {
                            singleUrl = it
                            probeResult = null
                            errorMessage = null
                        },
                        label = { Text(stringResource(R.string.link_label)) },
                        placeholder = { Text("https://example.com/archive.tar.gz") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        shape = NgRadius.Small,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedButton(
                        enabled = !probing && singleUrl.isNotBlank(),
                        onClick = {
                            val link = DownloadLink.parse(singleUrl)
                            if (link == null) {
                                errorMessage = invalidLinkMsg
                                return@OutlinedButton
                            }
                            errorMessage = null
                            probing = true
                            scope.launch {
                                runCatching { onProbe(link) }
                                    .onSuccess { result ->
                                        probeResult = result
                                        if (selectedCategory == null) {
                                            selectedCategory = result.category
                                        }
                                        if (!result.acceptRanges) {
                                            segments = 1
                                        }
                                    }
                                    .onFailure { err ->
                                        probeResult = null
                                        errorMessage = err.message ?: "Could not inspect link."
                                    }
                                probing = false
                            }
                        },
                        shape = NgRadius.Small,
                    ) {
                        if (probing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = NgColors.Accent,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(Modifier.width(NgSpace.s))
                        Text(if (probing) "Inspecting…" else stringResource(R.string.inspect_link))
                    }

                    probeResult?.let { info ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(NgRadius.Small)
                                .background(NgColors.Background.copy(alpha = 0.65f))
                                .border(1.dp, NgColors.Divider, NgRadius.Small)
                                .padding(NgSpace.m),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = NgColors.Accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = info.suggestedName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = NgColors.TextPrimary,
                                )
                            }
                            val sizeLabel = if (info.totalBytes >= 0L) {
                                DownloadLogic.formatShortBytes(info.totalBytes)
                            } else {
                                "Size unknown"
                            }
                            val rangeLabel = if (info.acceptRanges) "Resumable" else "Single-stream"
                            Text(
                                text = "$sizeLabel · ${info.mimeType} · $rangeLabel",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = NgColors.TextSecondary,
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                    OutlinedTextField(
                        value = batchText,
                        onValueChange = {
                            batchText = it
                            errorMessage = null
                        },
                        label = { Text("HTTPS links (one per line)") },
                        placeholder = {
                            Text("https://example.com/file-1.pdf\nhttps://example.com/file-2.zip")
                        },
                        minLines = 4,
                        maxLines = 6,
                        shape = NgRadius.Small,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val (validLinks, skipped) = batchParsed
                    Text(
                        text = buildString {
                            append(validLinks.size)
                            append(if (validLinks.size == 1) " valid HTTPS link" else " valid HTTPS links")
                            if (skipped > 0) append(" · $skipped skipped")
                            append(" (max ${DownloadLogic.MAX_BATCH_URLS})")
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = NgColors.TextSecondary,
                    )
                }
            }

            // Category picker
            Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelMedium,
                    color = NgColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
                ) {
                    GlassPill(
                        text = "Auto",
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                    )
                    DownloadCategory.entries.forEach { cat ->
                        GlassPill(
                            text = DownloadLogic.formatCategoryLabel(cat),
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                        )
                    }
                }
            }

            // Parallel segments
            Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                Text(
                    text = "Parallel connections",
                    style = MaterialTheme.typography.labelMedium,
                    color = NgColors.TextSecondary,
                )
                val segOptions = listOf(1, 2, 4, 8)
                SegmentedToggle(
                    options = segOptions.map { "${it}×" },
                    selected = segOptions.indexOf(segments).coerceAtLeast(0),
                    onSelect = { segments = segOptions[it] },
                )
            }

            // Schedule preset
            Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                Text(
                    text = "Schedule start",
                    style = MaterialTheme.typography.labelMedium,
                    color = NgColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
                ) {
                    SchedulePreset.entries.forEach { preset ->
                        GlassPill(
                            text = preset.label,
                            selected = schedulePreset == preset,
                            onClick = { schedulePreset = preset },
                        )
                    }
                }
            }

            // Optional SHA-256 (single link only)
            if (modeIndex == 0) {
                OutlinedTextField(
                    value = expectedSha,
                    onValueChange = {
                        expectedSha = it
                        errorMessage = null
                    },
                    label = { Text("Expected SHA-256 (optional)") },
                    placeholder = { Text("64-char hex digest") },
                    singleLine = true,
                    shape = NgRadius.Small,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = NgColors.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = NgColors.TextSecondary,
                )
            }

            errorMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = NgColors.Danger,
                )
            }

            Button(
                onClick = {
                    val scheduledAt = computeScheduledEpochMs(schedulePreset)
                    if (modeIndex == 0) {
                        val link = DownloadLink.parse(singleUrl)
                        if (link == null) {
                            errorMessage = invalidLinkMsg
                            return@Button
                        }
                        val trimmedSha = expectedSha.trim()
                        if (trimmedSha.isNotEmpty() && DownloadLogic.normalizeSha256(trimmedSha) == null) {
                            errorMessage = invalidHashMsg
                            return@Button
                        }
                        onEnqueueSingle(
                            link,
                            selectedCategory,
                            segments,
                            trimmedSha.ifEmpty { null },
                            scheduledAt,
                            probeResult?.suggestedName,
                        )
                        close()
                    } else {
                        val validLinks = batchParsed.first
                        if (validLinks.isEmpty()) {
                            errorMessage = "Enter at least one valid HTTPS link."
                            return@Button
                        }
                        onEnqueueBatch(validLinks, selectedCategory, segments, scheduledAt)
                        close()
                    }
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
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(NgSpace.s))
                val cta = when {
                    schedulePreset != SchedulePreset.NOW -> "Schedule transfer"
                    modeIndex == 1 -> "Queue ${batchParsed.first.size} links"
                    else -> stringResource(R.string.download_action)
                }
                Text(cta)
            }
        }
    }
}

private fun computeScheduledEpochMs(preset: SchedulePreset): Long? {
    val now = System.currentTimeMillis()
    return when (preset) {
        SchedulePreset.NOW -> null
        SchedulePreset.IN_15M -> now + 15L * 60_000L
        SchedulePreset.IN_1H -> now + 60L * 60_000L
        SchedulePreset.IN_6H -> now + 6L * 60L * 60_000L
        SchedulePreset.TONIGHT -> {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
            }
            cal.timeInMillis
        }
    }
}
