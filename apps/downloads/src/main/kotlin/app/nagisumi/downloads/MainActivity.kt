// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.nagisumi.core.design.theme.NagisumiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val queue by lazy { DownloadQueue(applicationContext) }
    private var input by mutableStateOf("")
    private var notice by mutableStateOf<Int?>(null)
    private var working by mutableStateOf(false)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // Foreground download continues even if the user declines notification display.
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) intent?.let(::acceptShare)
        enableEdgeToEdge()
        setContent {
            NagisumiTheme {
                val snapshot by queue.snapshot.collectAsState()
                DownloadsScreen(
                    input = input,
                    onInput = {
                        input = it
                        notice = null
                    },
                    notice = notice,
                    snapshot = snapshot,
                    working = working,
                    onQuickDownload = ::quickDownload,
                    onProbe = { link -> queue.probe(link) },
                    onEnqueueSingle = { link, cat, segs, sha, sched, hint ->
                        requestNotificationsIfNeeded()
                        runQueueOp(R.string.enqueue_failed) {
                            queue.enqueue(
                                link = link,
                                categoryOverride = cat,
                                requestedSegments = segs,
                                expectedSha256 = sha,
                                scheduledForEpochMs = sched,
                                fileNameHint = hint,
                            )
                            true
                        }
                    },
                    onEnqueueBatch = { links, cat, segs, sched ->
                        requestNotificationsIfNeeded()
                        runQueueOp(R.string.enqueue_failed) {
                            queue.enqueueBatch(
                                links = links,
                                categoryOverride = cat,
                                requestedSegments = segs,
                                scheduledForEpochMs = sched,
                            ).isNotEmpty()
                        }
                    },
                    onPause = { id -> runQueueOp(R.string.pause_failed) { queue.pause(id) } },
                    onResume = { id ->
                        requestNotificationsIfNeeded()
                        runQueueOp(R.string.resume_failed) { queue.resume(id) }
                    },
                    onCancel = { id -> runQueueOp(R.string.cancel_failed) { queue.cancel(id) } },
                    onRetry = { id ->
                        requestNotificationsIfNeeded()
                        runQueueOp(R.string.retry_failed) { queue.retry(id) }
                    },
                    onPauseAll = { runQueueOp(R.string.pause_failed) { queue.pauseAll() >= 0 } },
                    onResumeAll = {
                        requestNotificationsIfNeeded()
                        runQueueOp(R.string.resume_failed) { queue.resumeAll() >= 0 }
                    },
                    onClearCompleted = { runQueueOp(R.string.cancel_failed) { queue.clearCompleted() >= 0 } },
                    onUpdateSettings = { updated -> queue.updateSettings(updated) },
                    onVerifyChecksum = { id, expected -> queue.verifyChecksum(id, expected) },
                    onOpen = { openOrShareFile(it, share = false) },
                    onShare = { openOrShareFile(it, share = true) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptShare(intent)
    }

    private fun acceptShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val text = runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }
            .getOrNull()
        val link = text?.let(DownloadLink::parse)
        if (link != null) {
            // A share pre-fills the form. It never starts a network request automatically.
            input = link.url
            notice = null
        } else {
            notice = R.string.invalid_link
        }
    }

    private fun quickDownload() {
        val link = DownloadLink.parse(input)
        if (link == null) {
            notice = R.string.invalid_link
            return
        }
        requestNotificationsIfNeeded()
        val confirmed = input
        runQueueOp(
            failureNotice = R.string.enqueue_failed,
            onSuccess = { if (input == confirmed) input = "" },
        ) {
            queue.enqueue(link)
            true
        }
    }

    private fun runQueueOp(
        failureNotice: Int,
        onSuccess: () -> Unit = {},
        operation: () -> Boolean,
    ) {
        if (working) return
        working = true
        notice = null
        lifecycleScope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    runCatching(operation).getOrDefault(false)
                }
                if (ok) onSuccess() else notice = failureNotice
            } finally {
                working = false
            }
        }
    }

    private fun openOrShareFile(id: Long, share: Boolean) {
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { queue.completedFile(id) }.getOrNull()
            }
            if (file == null) {
                notice = R.string.file_unavailable
                return@launch
            }
            val (uri, mime) = file
            val action = if (share) {
                Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                }
            } else {
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            }
            action.clipData = ClipData.newRawUri(getString(R.string.saved_file), uri)
            action.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { startActivity(Intent.createChooser(action, null)) }
                .onFailure { notice = R.string.file_unavailable }
        }
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
