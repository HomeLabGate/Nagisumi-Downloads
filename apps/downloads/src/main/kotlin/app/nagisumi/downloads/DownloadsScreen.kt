// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.app.DownloadManager
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.nagisumi.core.design.theme.NgColors
import app.nagisumi.core.design.theme.NgRadius
import app.nagisumi.core.design.theme.NgSpace
import app.nagisumi.core.design.theme.NgType

@Composable
internal fun DownloadsScreen(
    input: String,
    onInput: (String) -> Unit,
    notice: Int?,
    entries: List<DownloadItem>?,
    queueReadFailed: Boolean,
    working: Boolean,
    onDownload: () -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onOpen: (Long) -> Unit,
    onShare: (Long) -> Unit,
    onChecksum: suspend (Long) -> String?,
) {
    var cancelling by rememberSaveable { mutableStateOf<Long?>(null) }
    var showingAbout by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(TransferFilter.ALL) }
    var category by rememberSaveable { mutableStateOf<DownloadCategory?>(null) }
    var sort by rememberSaveable { mutableStateOf(TransferSort.NEWEST) }
    var checksumId by rememberSaveable { mutableStateOf<Long?>(null) }
    val shown = DownloadLogic.browse(entries.orEmpty(), search, filter, category, sort)
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(NgColors.Background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(horizontal = NgSpace.screenH),
        verticalArrangement = Arrangement.spacedBy(NgSpace.l),
    ) {
        item {
            Column(
                Modifier.padding(top = NgSpace.xl),
                verticalArrangement = Arrangement.spacedBy(NgSpace.s),
            ) {
                Text(stringResource(R.string.downloads_title), style = NgType.title)
                Text(stringResource(R.string.destination_hint), color = NgColors.TextSecondary)
                OutlinedTextField(
                    value = input,
                    onValueChange = onInput,
                    label = { Text(stringResource(R.string.link_label)) },
                    minLines = 1,
                    maxLines = 5,
                    enabled = !working,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = NgRadius.Card,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.batch_hint), color = NgColors.TextSecondary)
                Button(enabled = !working && input.isNotBlank(), onClick = onDownload) {
                    Text(stringResource(R.string.download_action))
                }
                TextButton(onClick = { showingAbout = true }) {
                    Text(stringResource(R.string.about_downloads))
                }
                notice?.let { Text(stringResource(it), color = NgColors.Danger) }
            }
        }
        if (!entries.isNullOrEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(NgSpace.xs)) {
                    OutlinedTextField(
                        value = search, onValueChange = { search = it },
                        label = { Text(stringResource(R.string.search_placeholder)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        shape = NgRadius.Card,
                    )
                    DownloadFilterRow {
                        TransferFilter.entries.forEach { value ->
                            FilterChip(
                                selected = filter == value, onClick = { filter = value },
                                label = { Text(stringResource(value.labelRes())) },
                            )
                        }
                    }
                    DownloadFilterRow {
                        FilterChip(
                            selected = category == null, onClick = { category = null },
                            label = { Text(stringResource(R.string.category_all)) },
                        )
                        DownloadCategory.entries.forEach { value ->
                            FilterChip(
                                selected = category == value, onClick = { category = value },
                                label = { Text(stringResource(value.labelRes())) },
                            )
                        }
                    }
                    DownloadFilterRow {
                        TransferSort.entries.forEach { value ->
                            FilterChip(
                                selected = sort == value, onClick = { sort = value },
                                label = { Text(stringResource(value.labelRes())) },
                            )
                        }
                    }
                }
            }
        }
        if (queueReadFailed || shown.isEmpty()) {
            item {
                val label = when {
                    queueReadFailed -> R.string.queue_unavailable
                    entries == null -> R.string.queue_loading
                    entries.isEmpty() -> R.string.queue_empty
                    else -> R.string.queue_empty_filtered
                }
                Text(stringResource(label), color = NgColors.TextSecondary)
            }
        }
        items(shown, key = { it.id }) { entry ->
            DownloadCard(
                entry = entry,
                working = working,
                onCancel = { cancelling = entry.id },
                onRetry = { onRetry(entry.id) },
                onOpen = { onOpen(entry.id) },
                onShare = { onShare(entry.id) },
                onChecksum = { checksumId = entry.id },
            )
        }
    }
    checksumId?.let { id ->
        ChecksumDialog(id = id, onChecksum = onChecksum, onDismiss = { checksumId = null })
    }
    if (showingAbout) {
        AlertDialog(
            onDismissRequest = { showingAbout = false },
            title = { Text(stringResource(R.string.about_downloads)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                    Text(stringResource(R.string.about_standalone))
                    Text(stringResource(R.string.about_credit))
                    Text(stringResource(R.string.about_license))
                }
            },
            confirmButton = {
                TextButton(onClick = { showingAbout = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
    cancelling?.let { id ->
        AlertDialog(
            onDismissRequest = { cancelling = null },
            title = { Text(stringResource(R.string.cancel_prompt)) },
            text = { Text(stringResource(R.string.cancel_explainer)) },
            confirmButton = {
                TextButton(onClick = {
                    cancelling = null
                    onCancel(id)
                }) { Text(stringResource(R.string.cancel_download)) }
            },
            dismissButton = {
                TextButton(onClick = { cancelling = null }) {
                    Text(stringResource(R.string.keep_download))
                }
            },
        )
    }
}

@Composable
private fun DownloadCard(
    entry: DownloadItem,
    working: Boolean,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onChecksum: () -> Unit,
) {
    val context = LocalContext.current
    val state = when (entry.status) {
        DownloadManager.STATUS_FAILED -> when (entry.reason) {
            DownloadManager.ERROR_INSUFFICIENT_SPACE -> R.string.out_of_space
            DownloadManager.ERROR_FILE_ALREADY_EXISTS -> R.string.name_conflict
            DownloadManager.ERROR_TOO_MANY_REDIRECTS -> R.string.redirect_failed
            else -> R.string.status_failed
        }
        DownloadManager.STATUS_SUCCESSFUL -> R.string.status_done
        DownloadManager.STATUS_RUNNING -> R.string.status_running
        DownloadManager.STATUS_PAUSED -> when (entry.reason) {
            DownloadManager.PAUSED_WAITING_FOR_NETWORK -> R.string.waiting_for_network
            DownloadManager.PAUSED_QUEUED_FOR_WIFI -> R.string.waiting_for_wifi
            else -> R.string.status_paused
        }
        else -> R.string.status_queued
    }
    Column(
        Modifier.fillMaxWidth().background(NgColors.SurfaceHigh, NgRadius.Card).padding(NgSpace.l),
        verticalArrangement = Arrangement.spacedBy(NgSpace.xs),
    ) {
        Text(entry.fileName, style = NgType.body)
        Text(stringResource(state), color = NgColors.TextSecondary)
        Text(stringResource(DownloadLogic.classifyCategory(entry.fileName, entry.mimeType).labelRes()), color = NgColors.TextSecondary)
        if (entry.active && entry.totalBytes > 0) {
            LinearProgressIndicator(
                progress = {
                    (entry.downloadedBytes.toFloat() / entry.totalBytes).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(
                R.string.download_progress,
                Formatter.formatShortFileSize(context, entry.downloadedBytes.coerceAtLeast(0L)),
                Formatter.formatShortFileSize(context, entry.totalBytes),
            ), color = NgColors.TextSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(NgSpace.s)) {
            if (entry.active) {
                TextButton(enabled = !working, onClick = onCancel) {
                    Text(stringResource(R.string.cancel_download))
                }
            }
            if (entry.failed) {
                TextButton(enabled = !working, onClick = onRetry) {
                    Text(stringResource(R.string.retry_download))
                }
            }
            if (entry.complete) {
                TextButton(onClick = onOpen) { Text(stringResource(R.string.open_file)) }
                TextButton(onClick = onShare) { Text(stringResource(R.string.share_file)) }
            }
        }
        if (entry.complete) {
            TextButton(onClick = onChecksum) { Text(stringResource(R.string.checksum_action)) }
        }
    }
}

@Composable
private fun DownloadFilterRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(NgSpace.s),
    ) { content() }
}

private fun TransferFilter.labelRes(): Int = when (this) {
    TransferFilter.ALL -> R.string.filter_all
    TransferFilter.ACTIVE -> R.string.filter_active
    TransferFilter.COMPLETED -> R.string.filter_completed
    TransferFilter.FAILED -> R.string.filter_failed
}

private fun DownloadCategory.labelRes(): Int = when (this) {
    DownloadCategory.DOCUMENTS -> R.string.category_documents
    DownloadCategory.ARCHIVES -> R.string.category_archives
    DownloadCategory.MEDIA -> R.string.category_media
    DownloadCategory.PROGRAMS -> R.string.category_programs
    DownloadCategory.OTHER -> R.string.category_other
}

private fun TransferSort.labelRes(): Int = when (this) {
    TransferSort.NEWEST -> R.string.sort_newest
    TransferSort.NAME -> R.string.sort_name
    TransferSort.SIZE -> R.string.sort_size
}

@Composable
private fun ChecksumDialog(id: Long, onChecksum: suspend (Long) -> String?, onDismiss: () -> Unit) {
    // Re-read the finished file each opening; do not trust an earlier cached digest.
    var computed by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var loading by rememberSaveable(id) { mutableStateOf(true) }
    var expected by rememberSaveable(id) { mutableStateOf("") }
    LaunchedEffect(id) {
        loading = true
        computed = onChecksum(id)
        loading = false
    }
    val normalized = DownloadLogic.normalizeSha256(expected)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.checksum_action)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(NgSpace.s)) {
                when {
                    loading -> Text(stringResource(R.string.checksum_loading))
                    computed == null -> Text(stringResource(R.string.file_unavailable), color = NgColors.Danger)
                    else -> {
                        SelectionContainer { Text(computed.orEmpty()) }
                        OutlinedTextField(
                            value = expected,
                            onValueChange = { expected = it.take(128) },
                            label = { Text(stringResource(R.string.checksum_expected)) },
                            isError = expected.isNotBlank() && normalized == null,
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        if (expected.isNotBlank()) {
                            val result = when {
                                normalized == null -> R.string.invalid_checksum
                                normalized == computed -> R.string.checksum_match
                                else -> R.string.checksum_mismatch
                            }
                            Text(stringResource(result), color = if (normalized == computed) NgColors.TextPrimary else NgColors.Danger)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}
