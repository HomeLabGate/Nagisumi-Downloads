// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.nagisumi.core.design.components.GlassSheet
import app.nagisumi.core.design.theme.NgColors
import app.nagisumi.core.design.theme.NgRadius
import app.nagisumi.core.design.theme.NgSpace
import kotlinx.coroutines.launch

private val VerifiedGreen = Color(0xFF30D158)

@Composable
internal fun InspectorSheet(
    entry: DownloadEntry,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onVerifyChecksum: suspend (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expectedInput by remember(entry.id, entry.expectedSha256) {
        mutableStateOf(entry.expectedSha256.orEmpty())
    }
    var verifying by remember { mutableStateOf(false) }
    var verifyError by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    val invalidHashMsg = stringResource(R.string.invalid_checksum)

    GlassSheet(onDismiss = onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NgSpace.l),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Inspector",
                    style = MaterialTheme.typography.labelMedium,
                    color = NgColors.TextSecondary,
                )
                Text(
                    text = entry.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    color = NgColors.TextPrimary,
                )
            }

            // Key metadata 2x3 grid
            Column(verticalArrangement = Arrangement.spacedBy(NgSpace.m)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NgSpace.l)) {
                    MetaCell(
                        label = "Status",
                        value = entryStatusText(entry),
                        modifier = Modifier.weight(1f),
                    )
                    MetaCell(
                        label = "Category",
                        value = DownloadLogic.formatCategoryLabel(entry.category),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NgSpace.l)) {
                    val transferred = if (entry.totalBytes >= 0L) {
                        "${DownloadLogic.formatShortBytes(entry.downloadedBytes)} / ${DownloadLogic.formatShortBytes(entry.totalBytes)}"
                    } else {
                        DownloadLogic.formatShortBytes(entry.downloadedBytes)
                    }
                    MetaCell(
                        label = "Transferred",
                        value = transferred,
                        mono = true,
                        modifier = Modifier.weight(1f),
                    )
                    MetaCell(
                        label = "Resume support",
                        value = if (entry.resumable) "HTTP Range" else "Single-stream",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NgSpace.l)) {
                    MetaCell(
                        label = "MIME type",
                        value = entry.mimeType,
                        mono = true,
                        modifier = Modifier.weight(1f),
                    )
                    MetaCell(
                        label = "Speed / ETA",
                        value = if (entry.status == DownloadStatus.RUNNING) {
                            "${DownloadLogic.formatSpeed(entry.speedBps)} · ${DownloadLogic.formatEta(entry.etaSeconds)}"
                        } else {
                            "—"
                        },
                        mono = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Per-chunk segment map
            if (entry.segments.isNotEmpty()) {
                HorizontalDivider(color = NgColors.Divider)
                Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Segment map",
                            style = MaterialTheme.typography.labelLarge,
                            color = NgColors.TextPrimary,
                        )
                        Text(
                            text = "${entry.segments.size} chunks",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = NgColors.TextSecondary,
                        )
                    }
                    entry.segments.forEach { seg ->
                        val pct = (seg.fraction * 100f).toInt().coerceIn(0, 100)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Chunk ${seg.index + 1}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = NgColors.TextSecondary,
                                )
                                Text(
                                    text = "${DownloadLogic.formatShortBytes(seg.downloaded)} / ${DownloadLogic.formatShortBytes(seg.length)} ($pct%)",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = NgColors.TextSecondary,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(NgRadius.Pill)
                                    .background(NgColors.GlassFill),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(seg.fraction)
                                        .height(5.dp)
                                        .clip(NgRadius.Pill)
                                        .background(NgColors.Accent),
                                )
                            }
                        }
                    }
                }
            }

            // SHA-256 verification for completed files
            if (entry.isComplete) {
                HorizontalDivider(color = NgColors.Divider)
                Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "SHA-256 Integrity",
                            style = MaterialTheme.typography.labelLarge,
                            color = NgColors.TextPrimary,
                        )
                        when (entry.checksumStatus) {
                            ChecksumStatus.VERIFIED -> Text(
                                text = "Verified match",
                                style = MaterialTheme.typography.labelMedium,
                                color = VerifiedGreen,
                            )
                            ChecksumStatus.MISMATCH -> Text(
                                text = "Mismatch",
                                style = MaterialTheme.typography.labelMedium,
                                color = NgColors.Danger,
                            )
                            else -> Unit
                        }
                    }

                    entry.sha256?.let { digest ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(NgRadius.Small)
                                .background(NgColors.Background.copy(alpha = 0.65f))
                                .border(1.dp, NgColors.Divider, NgRadius.Small)
                                .padding(horizontal = NgSpace.m, vertical = NgSpace.s),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = digest,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = NgColors.TextSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    cm?.setPrimaryClip(ClipData.newPlainText("SHA-256", digest))
                                    copied = true
                                },
                            ) {
                                Icon(
                                    imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                    contentDescription = "Copy SHA-256",
                                    tint = if (copied) VerifiedGreen else NgColors.TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = expectedInput,
                        onValueChange = {
                            expectedInput = it
                            verifyError = null
                        },
                        label = { Text("Compare against expected SHA-256 (optional)") },
                        placeholder = { Text("Paste 64-char hex digest") },
                        singleLine = true,
                        shape = NgRadius.Small,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    verifyError?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = NgColors.Danger)
                    }
                    OutlinedButton(
                        enabled = !verifying,
                        onClick = {
                            val trimmed = expectedInput.trim()
                            if (trimmed.isNotEmpty() && DownloadLogic.normalizeSha256(trimmed) == null) {
                                verifyError = invalidHashMsg
                                return@OutlinedButton
                            }
                            verifyError = null
                            verifying = true
                            scope.launch {
                                runCatching { onVerifyChecksum(trimmed.ifEmpty { null }) }
                                    .onFailure { verifyError = "Could not compute SHA-256 digest." }
                                verifying = false
                            }
                        },
                        shape = NgRadius.Small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (verifying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = NgColors.Accent,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(Modifier.width(NgSpace.s))
                        Text(
                            when {
                                verifying -> "Computing…"
                                expectedInput.isNotBlank() -> "Verify SHA-256"
                                else -> "Compute SHA-256"
                            },
                        )
                    }
                }
            }

            HorizontalDivider(color = NgColors.Divider)

            // Quick actions footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
            ) {
                when {
                    entry.isComplete -> {
                        Button(
                            onClick = {
                                close()
                                onOpen()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NgColors.Accent,
                                contentColor = NgColors.OnAccent,
                            ),
                            shape = NgRadius.Small,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.open_file))
                        }
                        OutlinedButton(
                            onClick = {
                                close()
                                onShare()
                            },
                            shape = NgRadius.Small,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Share, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.share_file))
                        }
                    }
                    entry.isInProgressOrPaused -> {
                        if (entry.status == DownloadStatus.PAUSED || entry.status == DownloadStatus.SCHEDULED) {
                            Button(
                                onClick = onResume,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NgColors.Accent,
                                    contentColor = NgColors.OnAccent,
                                ),
                                shape = NgRadius.Small,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (entry.status == DownloadStatus.SCHEDULED) {
                                        stringResource(R.string.start_now)
                                    } else {
                                        stringResource(R.string.resume_download)
                                    },
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = onPause,
                                shape = NgRadius.Small,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.Pause, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.pause_download))
                            }
                        }
                        TextButton(
                            onClick = {
                                close()
                                onCancel()
                            },
                        ) {
                            Text(
                                text = stringResource(R.string.cancel_download),
                                color = NgColors.Danger,
                            )
                        }
                    }
                    entry.isFailed -> {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NgColors.Accent,
                                contentColor = NgColors.OnAccent,
                            ),
                            shape = NgRadius.Small,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.retry_download))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = NgColors.TextTertiary,
        )
        Text(
            text = value,
            style = if (mono) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = NgColors.TextPrimary,
        )
    }
}
