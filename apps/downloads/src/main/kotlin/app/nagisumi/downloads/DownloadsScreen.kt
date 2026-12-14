// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.app.DownloadManager
import android.text.format.Formatter
import androidx.compose.foundation.background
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
) {
    var cancelling by rememberSaveable { mutableStateOf<Long?>(null) }
    var showingAbout by rememberSaveable { mutableStateOf(false) }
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
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = NgRadius.Card,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(enabled = !working && input.isNotBlank(), onClick = onDownload) {
                    Text(stringResource(R.string.download_action))
                }
                TextButton(onClick = { showingAbout = true }) {
                    Text(stringResource(R.string.about_downloads))
                }
                notice?.let { Text(stringResource(it), color = NgColors.Danger) }
            }
        }
        if (queueReadFailed || entries.isNullOrEmpty()) {
            item {
                val label = when {
                    queueReadFailed -> R.string.queue_unavailable
                    entries == null -> R.string.queue_loading
                    else -> R.string.queue_empty
                }
                Text(stringResource(label), color = NgColors.TextSecondary)
            }
        }
        items(entries.orEmpty(), key = { it.id }) { entry ->
            DownloadCard(
                entry = entry,
                working = working,
                onCancel = { cancelling = entry.id },
                onRetry = { onRetry(entry.id) },
                onOpen = { onOpen(entry.id) },
                onShare = { onShare(entry.id) },
            )
        }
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
    }
}
