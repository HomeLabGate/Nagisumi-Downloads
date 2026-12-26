// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

internal enum class DownloadStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    SCHEDULED,
    COMPLETED,
    FAILED,
}

internal enum class DownloadCategory {
    DOCUMENTS,
    ARCHIVES,
    MEDIA,
    PROGRAMS,
    OTHER,
}

internal enum class ChecksumStatus {
    NONE,
    COMPUTED,
    VERIFIED,
    MISMATCH,
}

internal enum class StatusFilter {
    ALL,
    ACTIVE,
    PAUSED,
    SCHEDULED,
    COMPLETED,
    FAILED,
}

internal enum class TransferSort {
    NEWEST,
    NAME,
    SIZE,
}

internal data class SegmentProgress(
    val index: Int,
    val start: Long,
    val end: Long,
    val downloaded: Long,
) {
    val length: Long get() = (end - start + 1L).coerceAtLeast(1L)
    val fraction: Float get() = (downloaded.toFloat() / length.toFloat()).coerceIn(0f, 1f)
}

internal data class ManagerSettings(
    val maxConcurrent: Int = 3,
    val defaultSegments: Int = 4,
    val speedLimitKbps: Int = 0,
) {
    fun clamped(): ManagerSettings = copy(
        maxConcurrent = maxConcurrent.coerceIn(1, 6),
        defaultSegments = defaultSegments.coerceIn(1, 8),
        speedLimitKbps = speedLimitKbps.coerceIn(0, 1_000_000),
    )
}

internal data class ProbeResult(
    val suggestedName: String,
    val totalBytes: Long,
    val mimeType: String,
    val acceptRanges: Boolean,
    val category: DownloadCategory,
)

/**
 * UI-safe snapshot of a download row.
 * Signed URLs are intentionally omitted so logs, compose diagnostics, and toString()
 * never leak query tokens.
 */
internal data class DownloadEntry(
    val id: Long,
    val fileName: String,
    val status: DownloadStatus,
    val category: DownloadCategory,
    val mimeType: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBps: Long,
    val etaSeconds: Long?,
    val resumable: Boolean,
    val segmentCount: Int,
    val segments: List<SegmentProgress>,
    val errorReason: String?,
    val scheduledForEpochMs: Long?,
    val createdAtEpochMs: Long,
    val sha256: String?,
    val expectedSha256: String?,
    val checksumStatus: ChecksumStatus,
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED ||
            status == DownloadStatus.RUNNING ||
            status == DownloadStatus.SCHEDULED

    val isInProgressOrPaused: Boolean
        get() = isActive || status == DownloadStatus.PAUSED

    val isComplete: Boolean get() = status == DownloadStatus.COMPLETED
    val isFailed: Boolean get() = status == DownloadStatus.FAILED
    val isPaused: Boolean get() = status == DownloadStatus.PAUSED

    val progressFraction: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

internal data class EngineSnapshot(
    val items: List<DownloadEntry> = emptyList(),
    val settings: ManagerSettings = ManagerSettings(),
    val globalSpeedBps: Long = 0L,
    val speedHistory: List<Long> = List(24) { 0L },
)
