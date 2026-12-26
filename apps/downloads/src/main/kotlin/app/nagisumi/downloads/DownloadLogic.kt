// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToLong

internal object DownloadLogic {
    const val MIN_SEGMENTED_BYTES: Long = 256L * 1024L // 256 KiB
    const val MAX_SEGMENTS: Int = 8
    const val MAX_BATCH_URLS: Int = 25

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
    private val invalidNameChars = Regex("[^A-Za-z0-9._-]+")
    private val safeSuffix = Regex("[A-Za-z0-9]{1,12}")
    private val cdFilenameStarRegex = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')?([^;\r\n]+)""")
    private val cdFilenameRegex = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)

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

    fun buildSegmentPlan(totalBytes: Long, requestedSegments: Int): List<SegmentProgress> {
        if (totalBytes <= 0L) return emptyList()
        val count = if (totalBytes < MIN_SEGMENTED_BYTES) {
            1
        } else {
            requestedSegments.coerceIn(1, MAX_SEGMENTS)
        }
        if (count == 1) {
            return listOf(SegmentProgress(index = 0, start = 0L, end = totalBytes - 1L, downloaded = 0L))
        }
        val chunkSize = ceil(totalBytes.toDouble() / count.toDouble()).toLong().coerceAtLeast(1L)
        val segments = ArrayList<SegmentProgress>(count)
        var start = 0L
        var index = 0
        while (start < totalBytes) {
            val end = (start + chunkSize - 1L).coerceAtMost(totalBytes - 1L)
            segments.add(SegmentProgress(index = index, start = start, end = end, downloaded = 0L))
            start = end + 1L
            index += 1
        }
        return segments
    }

    fun computeEtaSeconds(downloadedBytes: Long, totalBytes: Long, speedBps: Long): Long? {
        if (totalBytes <= 0L || speedBps <= 0L) return null
        val remaining = (totalBytes - downloadedBytes).coerceAtLeast(0L)
        if (remaining == 0L) return 0L
        return ceil(remaining.toDouble() / speedBps.toDouble()).toLong()
    }

    fun normalizeSha256(input: String): String? {
        val cleaned = input.trim().lowercase(Locale.ROOT)
        return cleaned.takeIf { sha256Regex.matches(it) }
    }

    fun parseContentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val raw = cdFilenameStarRegex.find(header)?.groupValues?.getOrNull(1)?.trim()
            ?.let { encoded -> runCatching { URLDecoder.decode(encoded, StandardCharsets.UTF_8.name()) }.getOrNull() }
            ?: cdFilenameRegex.find(header)?.groupValues?.getOrNull(1)?.trim()
            ?: return null
        // Strip any path separators so remote headers can never traverse directories.
        val leaf = raw.replace('\\', '/').substringAfterLast('/').trim()
        return leaf.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }

    fun sanitizeLeafFileName(rawName: String, nonCollidingSuffix: String): String {
        val cleaned = rawName.replace('\\', '/').substringAfterLast('/')
            .replace(invalidNameChars, "_")
            .trim('.', '_', '-')
        val rawSuffix = cleaned.substringAfterLast('.', "")
        val extension = rawSuffix.takeIf { safeSuffix.matches(it) }
        val stem = if (extension == null) cleaned else cleaned.substringBeforeLast('.')
        return buildString {
            append(stem.take(72).trimEnd('.', '_', '-').ifEmpty { "download" })
            append('-')
            append(nonCollidingSuffix)
            if (extension != null) {
                append('.')
                append(extension)
            }
        }
    }

    fun splitBatchInput(raw: String): List<String> =
        raw.lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toList()

    fun computeThrottleDelayMs(chunkBytes: Int, speedLimitKbps: Int): Long {
        if (speedLimitKbps <= 0 || chunkBytes <= 0) return 0L
        val limitBytesPerSec = speedLimitKbps.toDouble() * 1024.0
        return ((chunkBytes.toDouble() / limitBytesPerSec) * 1000.0).roundToLong().coerceAtLeast(0L)
    }

    fun formatShortBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String = "${formatShortBytes(bytesPerSec)}/s"

    fun formatEta(seconds: Long?): String {
        if (seconds == null || seconds < 0L) return "—"
        if (seconds < 60L) return "${seconds}s"
        val mins = seconds / 60L
        val remSec = seconds % 60L
        if (mins < 60L) return if (remSec > 0L) "${mins}m ${remSec}s" else "${mins}m"
        val hrs = mins / 60L
        val remMin = mins % 60L
        return if (remMin > 0L) "${hrs}h ${remMin}m" else "${hrs}h"
    }

    fun formatCategoryLabel(category: DownloadCategory): String = when (category) {
        DownloadCategory.DOCUMENTS -> "Documents"
        DownloadCategory.ARCHIVES -> "Archives"
        DownloadCategory.MEDIA -> "Media"
        DownloadCategory.PROGRAMS -> "Programs"
        DownloadCategory.OTHER -> "Other"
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
