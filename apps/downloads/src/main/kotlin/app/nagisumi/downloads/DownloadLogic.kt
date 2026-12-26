// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

internal enum class DownloadCategory { DOCUMENTS, ARCHIVES, MEDIA, PROGRAMS, OTHER }
internal enum class TransferFilter { ALL, ACTIVE, COMPLETED, FAILED }
internal enum class TransferSort { NEWEST, NAME, SIZE }
internal object DownloadLogic {
    const val MAX_BATCH_URLS = 25

    private val documentExts = setOf(
        "pdf", "doc", "docx", "txt", "md", "rtf", "odt", "epub", "csv",
        "xls", "xlsx", "ppt", "pptx", "json", "xml", "html", "htm", "yaml", "yml",
    )
    private val archiveExts = setOf(
        "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "zst", "lz4", "iso", "img",
    )
    private val mediaExts = setOf(
        "mp4", "mkv", "webm", "mov", "avi", "mp3", "flac", "wav", "ogg", "opus",
        "m4a", "aac", "png", "jpg", "jpeg", "webp", "gif", "svg", "avif", "heic",
    )
    private val programExts = setOf(
        "apk", "apks", "aab", "xapk", "exe", "msi", "dmg", "pkg", "deb", "rpm",
        "appimage", "sh", "bin", "jar", "wasm",
    )

    private val sha256Regex = Regex("^[0-9a-f]{64}$")
    fun classifyCategory(fileName: String, mimeType: String? = null): DownloadCategory {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        when {
            ext in documentExts -> return DownloadCategory.DOCUMENTS
            ext in archiveExts -> return DownloadCategory.ARCHIVES
            ext in mediaExts -> return DownloadCategory.MEDIA
            ext in programExts -> return DownloadCategory.PROGRAMS
        }
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("video/") ->
                DownloadCategory.MEDIA
            mime.startsWith("text/") || mime == "application/pdf" || mime == "application/json" ||
                mime == "application/xml" || mime == "application/epub+zip" ->
                DownloadCategory.DOCUMENTS
            mime.contains("zip") || mime.contains("tar") || mime.contains("gzip") ||
                mime.contains("7z") || mime.contains("rar") || mime.contains("compressed") ||
                mime.contains("x-xz") || mime.contains("bzip") ->
                DownloadCategory.ARCHIVES
            mime == "application/vnd.android.package-archive" ||
                mime == "application/x-msdownload" || mime == "application/x-debian-package" ||
                mime == "application/java-archive" || mime == "application/wasm" ->
                DownloadCategory.PROGRAMS
            else -> DownloadCategory.OTHER
        }
    }

    fun normalizeSha256(input: String): String? {
        val cleaned = input.trim().lowercase(Locale.ROOT)
        return cleaned.takeIf { sha256Regex.matches(it) }
    }

    fun splitBatchInput(raw: String): List<String> =
        raw.lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toList()

    fun parseBatch(raw: String): List<DownloadLink>? {
        if (raw.length > MAX_BATCH_URLS * 4096 + MAX_BATCH_URLS * 2) return null
        val lines = splitBatchInput(raw)
        if (lines.isEmpty() || lines.size > MAX_BATCH_URLS) return null
        return lines.map { DownloadLink.parse(it) ?: return null }.distinctBy { it.url }
    }

    fun browse(
        entries: List<DownloadItem>,
        query: String,
        filter: TransferFilter,
        category: DownloadCategory?,
        sort: TransferSort,
    ): List<DownloadItem> {
        val filtered = entries.filter { entry ->
            entry.fileName.contains(query.trim(), ignoreCase = true) &&
                (category == null || classifyCategory(entry.fileName, entry.mimeType) == category) &&
                when (filter) {
                    TransferFilter.ALL -> true
                    TransferFilter.ACTIVE -> entry.active
                    TransferFilter.COMPLETED -> entry.complete
                    TransferFilter.FAILED -> entry.failed
                }
        }
        return when (sort) {
            TransferSort.NEWEST -> filtered.sortedByDescending { it.id }
            TransferSort.NAME -> filtered.sortedWith(compareBy<DownloadItem> { it.fileName.lowercase(Locale.ROOT) }.thenByDescending { it.id })
            TransferSort.SIZE -> filtered.sortedWith(compareByDescending<DownloadItem> { it.totalBytes }.thenByDescending { it.id })
        }
    }

    fun computeSha256(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}
