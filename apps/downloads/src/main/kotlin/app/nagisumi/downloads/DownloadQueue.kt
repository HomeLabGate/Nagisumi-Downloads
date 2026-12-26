// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import java.util.UUID

internal class DownloadItem(
    val id: Long,
    val fileName: String,
    val status: Int,
    val reason: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val mimeType: String? = null,
) {
    val active: Boolean
        get() = status == DownloadManager.STATUS_PENDING ||
            status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PAUSED

    val complete: Boolean get() = status == DownloadManager.STATUS_SUCCESSFUL
    val failed: Boolean get() = status == DownloadManager.STATUS_FAILED
}

internal class DownloadQueue(private val context: Context) {
    private val manager = context.getSystemService(DownloadManager::class.java)

    /** The framework persists its own per-app rows, including across process death. */
    fun items(): List<DownloadItem> = manager.query(DownloadManager.Query())?.use { cursor ->
        val id = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
        val title = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
        val status = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
        val reason = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
        val received = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
        val total = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
        val mime = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE)
        buildList {
            while (cursor.moveToNext()) {
                add(DownloadItem(
                    id = cursor.getLong(id),
                    fileName = cursor.getString(title).orEmpty(),
                    status = cursor.getInt(status),
                    reason = cursor.getInt(reason),
                    downloadedBytes = cursor.getLong(received),
                    totalBytes = cursor.getLong(total),
                    mimeType = cursor.getString(mime),
                ))
            }
        }.sortedByDescending { it.id }
    }.orEmpty()

    fun enqueue(link: DownloadLink): Boolean {
        // Shared Downloads can contain any user's file. Never request an overwrite.
        val filename = link.fileName(UUID.randomUUID().toString().take(12))
        val request = DownloadManager.Request(Uri.parse(link.url))
            .setTitle(filename)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        // Do not add headers, credentials, cookies or a Referer.
        return manager.enqueue(request) >= 0L
    }

    fun retry(id: Long): Boolean {
        val link = manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            if (status != DownloadManager.STATUS_FAILED) return@use null
            val url = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI))
            url?.let(DownloadLink::parse)
        } ?: return false
        if (!enqueue(link)) return false
        // Failed entry only. Successful files deliberately have no delete action.
        manager.remove(id)
        return true
    }

    fun cancel(id: Long): Boolean {
        val item = items().firstOrNull { it.id == id && it.active } ?: return false
        return manager.remove(item.id) == 1
    }

    fun checksum(id: Long): String? {
        val uri = completedFile(id)?.first ?: return null
        return context.contentResolver.openInputStream(uri)?.use(DownloadLogic::computeSha256)
    }

    fun completedFile(id: Long): Pair<Uri, String>? {
        val uri = manager.getUriForDownloadedFile(id)?.takeIf { it.scheme == "content" }
            ?: return null
        return uri to (manager.getMimeTypeForDownloadedFile(id) ?: "application/octet-stream")
    }
}
