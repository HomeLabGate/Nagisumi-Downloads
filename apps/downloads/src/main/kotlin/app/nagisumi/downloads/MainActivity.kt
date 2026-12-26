// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.nagisumi.core.design.theme.NagisumiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val queue by lazy { DownloadQueue(applicationContext) }
    private var input by mutableStateOf("")
    private var notice by mutableStateOf<Int?>(null)
    private var entries by mutableStateOf<List<DownloadItem>?>(null)
    private var queueReadFailed by mutableStateOf(false)
    private var working by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) intent?.let(::acceptShare)
        enableEdgeToEdge()
        setContent {
            NagisumiTheme {
                DownloadsScreen(
                    input = input,
                    onInput = { input = it; notice = null },
                    notice = notice,
                    entries = entries,
                    queueReadFailed = queueReadFailed,
                    working = working,
                    onDownload = ::download,
                    onCancel = { id -> changeQueue(R.string.cancel_failed) { queue.cancel(id) } },
                    onRetry = { id -> changeQueue(R.string.retry_failed) { queue.retry(id) } },
                    onOpen = { showFile(it, share = false) },
                    onShare = { showFile(it, share = true) },
                    onChecksum = { id -> withContext(Dispatchers.IO) { runCatching { queue.checksum(id) }.getOrNull() } },
                )
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    refresh()
                    delay(if (entries.orEmpty().any(DownloadItem::active)) 750L else 2_500L)
                }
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
            // A share pre-fills the form. It never starts a network request.
            input = link.url
            notice = null
        } else {
            notice = R.string.invalid_link
        }
    }

    private suspend fun refresh() {
        val updated = withContext(Dispatchers.IO) { runCatching(queue::items).getOrNull() }
        if (updated != null) entries = updated
        queueReadFailed = updated == null
    }

    private fun download() {
        if (working) return
        val links = DownloadLogic.parseBatch(input)
        if (links == null) {
            notice = R.string.invalid_link
            return
        }
        val confirmedInput = input
        working = true
        notice = null
        lifecycleScope.launch {
            try {
                // Validate every line first. Keep successful system queue rows and only
                // retain the unqueued remainder if one enqueue fails.
                val queued = withContext(Dispatchers.IO) {
                    links.takeWhile { link -> runCatching { queue.enqueue(link) }.getOrDefault(false) }.size
                }
                if (input == confirmedInput) input = links.drop(queued).joinToString("\n") { it.url }
                if (queued < links.size) {
                    notice = if (queued == 0) R.string.enqueue_failed else R.string.batch_partial
                }
                refresh()
            } finally {
                working = false
            }
        }
    }

    private fun changeQueue(
        failure: Int,
        onSuccess: () -> Unit = {},
        operation: () -> Boolean,
    ) {
        if (working) return
        working = true
        notice = null
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    runCatching(operation).getOrDefault(false)
                }
                if (result) onSuccess() else notice = failure
                refresh()
            } finally {
                working = false
            }
        }
    }

    private fun showFile(id: Long, share: Boolean) {
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { queue.completedFile(id) }.getOrNull()
            }
            if (file == null) {
                notice = R.string.file_unavailable
                return@launch
            }
            val (uri, mime) = file
            val action = if (share) Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
            } else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            action.clipData = ClipData.newRawUri(getString(R.string.saved_file), uri)
            action.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { startActivity(Intent.createChooser(action, null)) }
                .onFailure { notice = R.string.file_unavailable }
        }
    }
}
