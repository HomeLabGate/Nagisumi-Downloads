// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nagisumi.core.design.components.EmptyState
import app.nagisumi.core.design.components.GlassIconButton
import app.nagisumi.core.design.components.GlassPill
import app.nagisumi.core.design.components.GlassScreen
import app.nagisumi.core.design.components.LargeTitle
import app.nagisumi.core.design.components.LicenseText
import app.nagisumi.core.design.components.LocalHazeState
import app.nagisumi.core.design.components.OpenSourceLicensesScreen
import app.nagisumi.core.design.components.collapsedState
import app.nagisumi.core.design.components.glass
import app.nagisumi.core.design.components.pressScale
import app.nagisumi.core.design.components.rememberHaptics
import app.nagisumi.core.design.theme.NgColors
import app.nagisumi.core.design.theme.NgRadius
import app.nagisumi.core.design.theme.NgSpace
import java.text.DateFormat
import java.util.Date

private val AmberColor = Color(0xFFFF9F0A)
private val VerifiedColor = Color(0xFF30D158)

@Composable
internal fun DownloadsScreen(
    input: String,
    onInput: (String) -> Unit,
    notice: Int?,
    snapshot: EngineSnapshot,
    working: Boolean,
    onQuickDownload: () -> Unit,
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
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onClearCompleted: () -> Unit,
    onUpdateSettings: (ManagerSettings) -> Unit,
    onVerifyChecksum: suspend (Long, String?) -> Unit,
    onOpen: (Long) -> Unit,
    onShare: (Long) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val listState = rememberLazyListState()
    val collapsed by listState.collapsedState()

    var statusFilter by rememberSaveable { mutableStateOf(StatusFilter.ALL) }
    var categoryFilter by rememberSaveable { mutableStateOf<DownloadCategory?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortBy by rememberSaveable { mutableStateOf(TransferSort.NEWEST) }

    var composerModeBatch by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var inspectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var cancellingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showingSettings by rememberSaveable { mutableStateOf(false) }
    var showingAbout by rememberSaveable { mutableStateOf(false) }
    var showingLicenses by rememberSaveable { mutableStateOf(false) }

    if (showingLicenses) {
        val texts = remember(context) { loadBundledLicenses(context) }
        OpenSourceLicensesScreen(
            title = stringResource(R.string.open_source_licenses),
            intro = stringResource(R.string.about_license),
            texts = texts,
            onBack = { showingLicenses = false },
        )
        return
    }

    val entries = snapshot.items
    val filteredEntries = remember(entries, statusFilter, categoryFilter, searchQuery, sortBy) {
        val q = searchQuery.trim().lowercase()
        val matched = entries.filter { item ->
            if (categoryFilter != null && item.category != categoryFilter) return@filter false
            val statusOk = when (statusFilter) {
                StatusFilter.ALL -> true
                StatusFilter.ACTIVE -> item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.QUEUED
                StatusFilter.PAUSED -> item.isPaused
                StatusFilter.SCHEDULED -> item.status == DownloadStatus.SCHEDULED
                StatusFilter.COMPLETED -> item.isComplete
                StatusFilter.FAILED -> item.isFailed
            }
            if (!statusOk) return@filter false
            if (q.isNotEmpty() && !item.fileName.lowercase().contains(q)) return@filter false
            true
        }
        when (sortBy) {
            TransferSort.NEWEST -> matched.sortedByDescending { it.id }
            TransferSort.NAME -> matched.sortedBy { it.fileName.lowercase() }
            TransferSort.SIZE -> matched.sortedByDescending { it.totalBytes }
        }
    }

    val activeOrScheduledCount = entries.count { it.isActive }
    val pausedCount = entries.count { it.isPaused }
    val completedCount = entries.count { it.isComplete }
    val inspectedEntry = entries.firstOrNull { it.id == inspectedId }
    val cancellingEntry = entries.firstOrNull { it.id == cancellingId }
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    GlassScreen(
        title = stringResource(R.string.app_name),
        collapsed = collapsed,
        actions = {
            val haze = LocalHazeState.current
            GlassIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = stringResource(R.string.settings_title),
                onClick = { showingSettings = true },
                size = 40.dp,
                hazeState = haze,
            )
            GlassIconButton(
                icon = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.about_downloads),
                onClick = { showingAbout = true },
                size = 40.dp,
                hazeState = haze,
            )
            GlassIconButton(
                icon = Icons.Outlined.Add,
                contentDescription = stringResource(R.string.new_download),
                onClick = { composerModeBatch = false },
                size = 40.dp,
                tint = NgColors.Accent,
                hazeState = haze,
            )
        },
    ) { contentModifier ->
        LazyColumn(
            modifier = contentModifier.imePadding(),
            state = listState,
            contentPadding = PaddingValues(bottom = bottomInset + NgSpace.xxl),
            verticalArrangement = Arrangement.spacedBy(NgSpace.m),
        ) {
            item(key = "header") {
                LargeTitle(
                    title = stringResource(R.string.downloads_title),
                    subtitle = stringResource(R.string.destination_hint),
                )
            }

            // Live throughput glass strip + sparkline
            item(key = "telemetry") {
                ThroughputCard(
                    snapshot = snapshot,
                    modifier = Modifier.padding(horizontal = NgSpace.screenH),
                )
            }

            // Quick HTTPS download card
            item(key = "quick_composer") {
                QuickComposerCard(
                    input = input,
                    onInput = onInput,
                    notice = notice,
                    working = working,
                    settings = snapshot.settings,
                    onDownload = {
                        haptics.tick()
                        onQuickDownload()
                    },
                    onOpenBatch = { composerModeBatch = true },
                    modifier = Modifier.padding(horizontal = NgSpace.screenH),
                )
            }

            // Search + status & category filters + bulk actions
            item(key = "controls") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = NgSpace.screenH),
                    verticalArrangement = Arrangement.spacedBy(NgSpace.s),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.search_placeholder)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = NgColors.TextTertiary,
                            )
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = NgRadius.Small,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // Status filter tabs
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
                    ) {
                        StatusFilter.entries.forEach { tab ->
                            val count = when (tab) {
                                StatusFilter.ALL -> entries.size
                                StatusFilter.ACTIVE -> entries.count {
                                    it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED
                                }
                                StatusFilter.PAUSED -> pausedCount
                                StatusFilter.SCHEDULED -> entries.count { it.status == DownloadStatus.SCHEDULED }
                                StatusFilter.COMPLETED -> completedCount
                                StatusFilter.FAILED -> entries.count { it.isFailed }
                            }
                            val base = when (tab) {
                                StatusFilter.ALL -> "All"
                                StatusFilter.ACTIVE -> "Active"
                                StatusFilter.PAUSED -> "Paused"
                                StatusFilter.SCHEDULED -> "Scheduled"
                                StatusFilter.COMPLETED -> "Completed"
                                StatusFilter.FAILED -> "Failed"
                            }
                            GlassPill(
                                text = if (count > 0) "$base $count" else base,
                                selected = statusFilter == tab && categoryFilter == null,
                                onClick = {
                                    statusFilter = tab
                                    categoryFilter = null
                                },
                            )
                        }
                    }

                    // Category filter strip
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
                    ) {
                        DownloadCategory.entries.forEach { cat ->
                            val count = entries.count { it.category == cat }
                            val label = DownloadLogic.formatCategoryLabel(cat)
                            GlassPill(
                                text = if (count > 0) "$label $count" else label,
                                selected = categoryFilter == cat,
                                onClick = {
                                    categoryFilter = if (categoryFilter == cat) null else cat
                                    statusFilter = StatusFilter.ALL
                                },
                            )
                        }
                    }

                    // Sort + bulk toolbar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val sortLabel = when (sortBy) {
                            TransferSort.NEWEST -> "Sort: Newest"
                            TransferSort.NAME -> "Sort: Name"
                            TransferSort.SIZE -> "Sort: Size"
                        }
                        OutlinedButton(
                            onClick = {
                                sortBy = when (sortBy) {
                                    TransferSort.NEWEST -> TransferSort.NAME
                                    TransferSort.NAME -> TransferSort.SIZE
                                    TransferSort.SIZE -> TransferSort.NEWEST
                                }
                            },
                            shape = NgRadius.Small,
                        ) {
                            Text(sortLabel, style = MaterialTheme.typography.labelMedium)
                        }

                        if (activeOrScheduledCount > 0) {
                            OutlinedButton(onClick = onPauseAll, shape = NgRadius.Small) {
                                Icon(Icons.Outlined.Pause, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.pause_all), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        if (pausedCount > 0) {
                            OutlinedButton(onClick = onResumeAll, shape = NgRadius.Small) {
                                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.resume_all), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        if (completedCount > 0) {
                            OutlinedButton(onClick = onClearCompleted, shape = NgRadius.Small) {
                                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.clear_completed), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            if (filteredEntries.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Outlined.Inbox,
                        title = stringResource(
                            if (entries.isEmpty()) R.string.queue_empty else R.string.queue_empty_filtered,
                        ),
                        body = if (entries.isEmpty()) {
                            stringResource(R.string.queue_empty_hint)
                        } else {
                            "Clear your search or switch filters to see all transfers."
                        },
                        action = if (entries.isEmpty()) {
                            {
                                OutlinedButton(
                                    onClick = { composerModeBatch = false },
                                    shape = NgRadius.Small,
                                ) {
                                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.new_download))
                                }
                            }
                        } else null,
                    )
                }
            } else {
                items(filteredEntries, key = { it.id }) { entry ->
                    TransferRowCard(
                        entry = entry,
                        working = working,
                        onInspect = { inspectedId = entry.id },
                        onPause = { onPause(entry.id) },
                        onResume = { onResume(entry.id) },
                        onCancel = { cancellingId = entry.id },
                        onRetry = { onRetry(entry.id) },
                        onOpen = { onOpen(entry.id) },
                        onShare = { onShare(entry.id) },
                        modifier = Modifier.padding(horizontal = NgSpace.screenH),
                    )
                }
            }
        }
    }

    composerModeBatch?.let { isBatch ->
        ComposerSheet(
            initialUrl = input,
            initialBatchMode = isBatch,
            defaultSegments = snapshot.settings.defaultSegments,
            onProbe = onProbe,
            onEnqueueSingle = { link, cat, segs, sha, sched, hint ->
                onEnqueueSingle(link, cat, segs, sha, sched, hint)
                onInput("")
            },
            onEnqueueBatch = { links, cat, segs, sched ->
                onEnqueueBatch(links, cat, segs, sched)
                onInput("")
            },
            onDismiss = { composerModeBatch = null },
        )
    }

    inspectedEntry?.let { entry ->
        InspectorSheet(
            entry = entry,
            onPause = { onPause(entry.id) },
            onResume = { onResume(entry.id) },
            onCancel = { cancellingId = entry.id },
            onRetry = { onRetry(entry.id) },
            onOpen = { onOpen(entry.id) },
            onShare = { onShare(entry.id) },
            onVerifyChecksum = { expected -> onVerifyChecksum(entry.id, expected) },
            onDismiss = { inspectedId = null },
        )
    }

    if (showingSettings) {
        SettingsSheet(
            settings = snapshot.settings,
            onSave = onUpdateSettings,
            onDismiss = { showingSettings = false },
        )
    }

    if (showingAbout) {
        AlertDialog(
            onDismissRequest = { showingAbout = false },
            containerColor = NgColors.SurfaceHigh,
            title = { Text(stringResource(R.string.about_downloads)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                    Text(stringResource(R.string.about_standalone))
                    Text(stringResource(R.string.about_credit), color = NgColors.TextSecondary)
                    Text(stringResource(R.string.about_license), color = NgColors.TextSecondary)
                    TextButton(
                        onClick = {
                            showingAbout = false
                            showingLicenses = true
                        },
                    ) {
                        Text(stringResource(R.string.open_source_licenses))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showingAbout = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }

    cancellingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { cancellingId = null },
            containerColor = NgColors.SurfaceHigh,
            title = { Text(stringResource(R.string.cancel_prompt)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(NgSpace.xs)) {
                    Text(entry.fileName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.cancel_explainer),
                        color = NgColors.TextSecondary,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = entry.id
                        cancellingId = null
                        if (inspectedId == id) inspectedId = null
                        onCancel(id)
                    },
                ) {
                    Text(stringResource(R.string.cancel_download), color = NgColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { cancellingId = null }) {
                    Text(stringResource(R.string.keep_download))
                }
            },
        )
    }
}

@Composable
private fun ThroughputCard(
    snapshot: EngineSnapshot,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .glass(shape = NgRadius.Card, elevation = 6.dp)
            .padding(NgSpace.l),
        verticalArrangement = Arrangement.spacedBy(NgSpace.s),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Throughput",
                style = MaterialTheme.typography.labelMedium,
                color = NgColors.TextSecondary,
            )
            Text(
                text = DownloadLogic.formatSpeed(snapshot.globalSpeedBps),
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                color = NgColors.TextPrimary,
            )
        }
        SpeedSparkline(
            samples = snapshot.speedHistory,
            currentSpeedBps = snapshot.globalSpeedBps,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val cap = if (snapshot.settings.speedLimitKbps > 0) {
                "${snapshot.settings.speedLimitKbps} KB/s cap"
            } else {
                "Speed cap: Unlimited"
            }
            Text(
                text = cap,
                style = MaterialTheme.typography.bodySmall,
                color = NgColors.TextSecondary,
            )
            Text(
                text = "${snapshot.settings.defaultSegments}× · max ${snapshot.settings.maxConcurrent} active",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = NgColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun QuickComposerCard(
    input: String,
    onInput: (String) -> Unit,
    notice: Int?,
    working: Boolean,
    settings: ManagerSettings,
    onDownload: () -> Unit,
    onOpenBatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .glass(shape = NgRadius.Card, elevation = 8.dp)
            .padding(NgSpace.l),
        verticalArrangement = Arrangement.spacedBy(NgSpace.m),
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = onInput,
            label = { Text(stringResource(R.string.link_label)) },
            placeholder = { Text("https://example.com/archive.tar.gz") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = NgRadius.Small,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
        ) {
            Button(
                enabled = !working && input.isNotBlank(),
                onClick = onDownload,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NgColors.Accent,
                    contentColor = NgColors.OnAccent,
                ),
                shape = NgRadius.Small,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.download_action))
            }
            OutlinedButton(
                onClick = onOpenBatch,
                shape = NgRadius.Small,
                modifier = Modifier.height(48.dp),
            ) {
                Icon(Icons.Outlined.Layers, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.batch_and_options))
            }
        }
        notice?.let {
            Text(
                text = stringResource(it),
                style = MaterialTheme.typography.bodySmall,
                color = NgColors.Danger,
            )
        }
        Text(
            text = "${stringResource(R.string.privacy_note)} (${settings.defaultSegments}× segments)",
            style = MaterialTheme.typography.bodySmall,
            color = NgColors.TextTertiary,
        )
    }
}

@Composable
private fun TransferRowCard(
    entry: DownloadEntry,
    working: Boolean,
    onInspect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .clip(NgRadius.Card)
            .background(NgColors.Surface)
            .border(1.dp, NgColors.Divider, NgRadius.Card)
            .clickable(interactionSource = interaction, indication = null, onClick = onInspect)
            .padding(NgSpace.l),
        verticalArrangement = Arrangement.spacedBy(NgSpace.s),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NgSpace.m),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(NgRadius.Small)
                    .background(NgColors.SurfaceHigh)
                    .border(1.dp, NgColors.Divider, NgRadius.Small),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = categoryIcon(entry.category),
                    contentDescription = null,
                    tint = NgColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = NgColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val statusTint = when (entry.status) {
                        DownloadStatus.FAILED -> NgColors.Danger
                        DownloadStatus.SCHEDULED -> AmberColor
                        DownloadStatus.COMPLETED -> NgColors.TextPrimary
                        else -> NgColors.TextSecondary
                    }
                    if (entry.status == DownloadStatus.COMPLETED) {
                        Icon(Icons.Outlined.CheckCircle, null, tint = NgColors.Accent, modifier = Modifier.size(14.dp))
                    } else if (entry.status == DownloadStatus.FAILED) {
                        Icon(Icons.Outlined.ErrorOutline, null, tint = NgColors.Danger, modifier = Modifier.size(14.dp))
                    } else if (entry.status == DownloadStatus.SCHEDULED) {
                        Icon(Icons.Outlined.Schedule, null, tint = AmberColor, modifier = Modifier.size(14.dp))
                    }
                    val meta = buildString {
                        append(entryStatusText(entry))
                        append(" · ")
                        append(DownloadLogic.formatCategoryLabel(entry.category))
                        if (entry.isComplete && entry.totalBytes >= 0L) {
                            append(" · ")
                            append(DownloadLogic.formatShortBytes(entry.totalBytes))
                        }
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onInspect,
                modifier = Modifier.semantics { contentDescription = "Inspect ${entry.fileName}" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = NgColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Segmented or linear progress bar
        if (entry.isInProgressOrPaused && entry.status != DownloadStatus.SCHEDULED) {
            if (entry.segments.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    entry.segments.forEach { seg ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(NgRadius.Pill)
                                .background(NgColors.GlassFill),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(seg.fraction)
                                    .height(5.dp)
                                    .clip(NgRadius.Pill)
                                    .background(if (entry.isPaused) NgColors.TextTertiary else NgColors.Accent),
                            )
                        }
                    }
                }
            } else {
                val frac = entry.progressFraction
                if (frac != null) {
                    LinearProgressIndicator(
                        progress = { frac },
                        color = if (entry.isPaused) NgColors.TextTertiary else NgColors.Accent,
                        trackColor = NgColors.GlassFill,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(NgRadius.Pill),
                    )
                } else if (entry.status == DownloadStatus.RUNNING) {
                    LinearProgressIndicator(
                        color = NgColors.Accent,
                        trackColor = NgColors.GlassFill,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(NgRadius.Pill),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val progressText = if (entry.totalBytes > 0L) {
                    "${DownloadLogic.formatShortBytes(entry.downloadedBytes)} / ${DownloadLogic.formatShortBytes(entry.totalBytes)}"
                } else {
                    DownloadLogic.formatShortBytes(entry.downloadedBytes)
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = NgColors.TextSecondary,
                )
                if (entry.status == DownloadStatus.RUNNING) {
                    Text(
                        text = "${DownloadLogic.formatSpeed(entry.speedBps)} · ${DownloadLogic.formatEta(entry.etaSeconds)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = NgColors.TextPrimary,
                    )
                }
            }
        }

        if (entry.checksumStatus == ChecksumStatus.VERIFIED || entry.checksumStatus == ChecksumStatus.MISMATCH) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val verified = entry.checksumStatus == ChecksumStatus.VERIFIED
                Icon(
                    imageVector = Icons.Outlined.VerifiedUser,
                    contentDescription = null,
                    tint = if (verified) VerifiedColor else NgColors.Danger,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (verified) "SHA-256 verified" else "SHA-256 mismatch",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (verified) VerifiedColor else NgColors.Danger,
                )
            }
        }

        HorizontalDivider(color = NgColors.Divider)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
        ) {
            when {
                entry.isComplete -> {
                    TextButton(onClick = onOpen) {
                        Icon(Icons.Outlined.OpenInNew, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.open_file))
                    }
                    TextButton(onClick = onShare) {
                        Icon(Icons.Outlined.Share, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.share_file))
                    }
                }
                entry.isInProgressOrPaused -> {
                    if (entry.status == DownloadStatus.PAUSED || entry.status == DownloadStatus.SCHEDULED) {
                        TextButton(enabled = !working, onClick = onResume) {
                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (entry.status == DownloadStatus.SCHEDULED) {
                                    stringResource(R.string.start_now)
                                } else {
                                    stringResource(R.string.resume_download)
                                },
                            )
                        }
                    } else {
                        TextButton(enabled = !working, onClick = onPause) {
                            Icon(Icons.Outlined.Pause, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.pause_download))
                        }
                    }
                    TextButton(enabled = !working, onClick = onCancel) {
                        Text(stringResource(R.string.cancel_download), color = NgColors.Danger)
                    }
                }
                entry.isFailed -> {
                    TextButton(enabled = !working, onClick = onRetry) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.retry_download))
                    }
                }
            }
        }
    }
}

internal fun entryStatusText(entry: DownloadEntry): String = when (entry.status) {
    DownloadStatus.QUEUED -> "Queued"
    DownloadStatus.RUNNING -> if (entry.segments.size > 1) {
        "Downloading (${entry.segments.size}×)"
    } else {
        "Downloading"
    }
    DownloadStatus.PAUSED -> "Paused"
    DownloadStatus.SCHEDULED -> {
        val ts = entry.scheduledForEpochMs
        if (ts != null) {
            val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            "Scheduled · ${fmt.format(Date(ts))}"
        } else {
            "Scheduled"
        }
    }
    DownloadStatus.COMPLETED -> "Saved to Downloads"
    DownloadStatus.FAILED -> entry.errorReason?.let { "Failed ($it)" } ?: "Download failed"
}

private fun categoryIcon(category: DownloadCategory): ImageVector = when (category) {
    DownloadCategory.DOCUMENTS -> Icons.Outlined.Description
    DownloadCategory.ARCHIVES -> Icons.Outlined.Archive
    DownloadCategory.MEDIA -> Icons.Outlined.Movie
    DownloadCategory.PROGRAMS -> Icons.Outlined.Memory
    DownloadCategory.OTHER -> Icons.Outlined.Folder
}

private fun loadBundledLicenses(context: Context): List<LicenseText> {
    fun readAsset(path: String): String = runCatching {
        context.assets.open(path).bufferedReader().use { it.readText() }
    }.getOrDefault("License text unavailable.")

    return listOf(
        LicenseText(
            title = "GNU General Public License v3",
            summary = "Copyleft source license for Nagisumi Downloads",
            text = readAsset("licenses/LICENSE"),
        ),
        LicenseText(
            title = "Project Notice",
            summary = "Upstream attribution and copyright notice",
            text = readAsset("licenses/NOTICE"),
        ),
        LicenseText(
            title = "Third-Party Notices",
            summary = "Open-source libraries included in this build",
            text = readAsset("licenses/THIRD_PARTY_NOTICES.md"),
        ),
    )
}
