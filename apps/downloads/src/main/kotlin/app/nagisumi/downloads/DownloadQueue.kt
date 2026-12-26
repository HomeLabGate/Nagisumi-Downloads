// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.StateFlow

/**
 * Facade over [DownloadEngine] exposing reactive queue state and transfer actions to UI components.
 */
internal class DownloadQueue(context: Context) {
    private val engine = DownloadEngine.getInstance(context)

    val snapshot: StateFlow<EngineSnapshot> get() = engine.snapshot

    suspend fun probe(link: DownloadLink): ProbeResult = engine.probe(link)

    fun enqueue(
        link: DownloadLink,
        categoryOverride: DownloadCategory? = null,
        requestedSegments: Int? = null,
        expectedSha256: String? = null,
        scheduledForEpochMs: Long? = null,
        fileNameHint: String? = null,
    ): DownloadEntry = engine.enqueue(
        link = link,
        categoryOverride = categoryOverride,
        requestedSegments = requestedSegments,
        expectedSha256 = expectedSha256,
        scheduledForEpochMs = scheduledForEpochMs,
        fileNameHint = fileNameHint,
    )

    fun enqueueBatch(
        links: List<DownloadLink>,
        categoryOverride: DownloadCategory? = null,
        requestedSegments: Int? = null,
        scheduledForEpochMs: Long? = null,
    ): List<DownloadEntry> = engine.enqueueBatch(
        links = links,
        categoryOverride = categoryOverride,
        requestedSegments = requestedSegments,
        scheduledForEpochMs = scheduledForEpochMs,
    )

    fun pause(id: Long): Boolean = engine.pause(id)
    fun resume(id: Long): Boolean = engine.resume(id)
    fun retry(id: Long): Boolean = engine.retry(id)
    fun cancel(id: Long): Boolean = engine.cancel(id)
    fun pauseAll(): Int = engine.pauseAll()
    fun resumeAll(): Int = engine.resumeAll()
    fun clearCompleted(): Int = engine.clearCompleted()
    fun updateSettings(settings: ManagerSettings): ManagerSettings = engine.updateSettings(settings)
    fun completedFile(id: Long): Pair<Uri, String>? = engine.completedFile(id)
    suspend fun verifyChecksum(id: Long, expectedSha256: String?): DownloadEntry? =
        engine.verifyChecksum(id, expectedSha256)
}
