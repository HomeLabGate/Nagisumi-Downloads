// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection

private const val MAX_REDIRECTS = 5
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000
private const val BUFFER_BYTES = 16 * 1024

private class RangeUnsupportedException(message: String) : IOException(message)

internal class DownloadEngine private constructor(private val appContext: Context) {

    private class InternalRecord(
        val id: Long,
        val url: String,
        var fileName: String,
        var status: DownloadStatus,
        var category: DownloadCategory,
        var mimeType: String,
        var downloadedBytes: Long,
        var totalBytes: Long,
        var speedBps: Long,
        var etaSeconds: Long?,
        var resumable: Boolean,
        var segmentCount: Int,
        var segments: MutableList<SegmentProgress>,
        var errorReason: String?,
        var scheduledForEpochMs: Long?,
        val createdAtEpochMs: Long,
        var validator: String?,
        var stagingFileName: String,
        var contentUri: String?,
        var sha256: String?,
        var expectedSha256: String?,
        var checksumStatus: ChecksumStatus,
    ) {
        fun toEntry(): DownloadEntry = DownloadEntry(
            id = id,
            fileName = fileName,
            status = status,
            category = category,
            mimeType = mimeType,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            speedBps = speedBps,
            etaSeconds = etaSeconds,
            resumable = resumable,
            segmentCount = segmentCount,
            segments = segments.toList(),
            errorReason = errorReason,
            scheduledForEpochMs = scheduledForEpochMs,
            createdAtEpochMs = createdAtEpochMs,
            sha256 = sha256,
            expectedSha256 = expectedSha256,
            checksumStatus = checksumStatus,
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()
    private val throttleMutex = Mutex()

    private val stagingDir = File(appContext.filesDir, "staging").apply { mkdirs() }
    private val fallbackCompletedDir = File(appContext.filesDir, "completed").apply { mkdirs() }
    private val stateFile = File(appContext.filesDir, "state.json")

    private val records = LinkedHashMap<Long, InternalRecord>()
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val nextId = AtomicLong(1L)

    private var settings = ManagerSettings()
    private var speedHistory = MutableList(24) { 0L }
    private var lastThrottleTickMs = System.currentTimeMillis()
    private var throttleTokensBytes = 0.0

    private val _snapshot = MutableStateFlow(EngineSnapshot())
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    init {
        loadState()
        emitSnapshot()
        startSchedulerAndTelemetryLoop()
        pumpQueue()
    }

    suspend fun probe(link: DownloadLink): ProbeResult = withContext(Dispatchers.IO) {
        val conn = openSafeConnection(link.url, method = "HEAD")
        try {
            val code = conn.responseCode
            if (code !in 200..299 && code != 405) {
                throw IOException("HTTP $code")
            }
            val cdName = DownloadLogic.parseContentDispositionFileName(
                conn.getHeaderField("Content-Disposition"),
            )
            val suggested = cdName ?: link.fileName(shortSuffix()).substringBeforeLast('-')
            val total = conn.contentLengthLong.takeIf { it >= 0L } ?: -1L
            val mime = conn.contentType?.substringBefore(';')?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "application/octet-stream"
            val acceptRanges = conn.getHeaderField("Accept-Ranges")
                ?.equals("bytes", ignoreCase = true) == true && total > 0L
            ProbeResult(
                suggestedName = suggested,
                totalBytes = total,
                mimeType = mime,
                acceptRanges = acceptRanges,
                category = DownloadLogic.classifyCategory(suggested, mime),
            )
        } finally {
            conn.disconnect()
        }
    }

    fun enqueue(
        link: DownloadLink,
        categoryOverride: DownloadCategory? = null,
        requestedSegments: Int? = null,
        expectedSha256: String? = null,
        scheduledForEpochMs: Long? = null,
        fileNameHint: String? = null,
    ): DownloadEntry {
        val normalizedExpected = expectedSha256?.takeIf { it.isNotBlank() }?.let {
            DownloadLogic.normalizeSha256(it) ?: throw IllegalArgumentException("invalid_checksum")
        }
        val suffix = shortSuffix()
        val fileName = if (!fileNameHint.isNullOrBlank()) {
            DownloadLogic.sanitizeLeafFileName(fileNameHint, suffix)
        } else {
            link.fileName(suffix)
        }
        val now = System.currentTimeMillis()
        val scheduleTime = scheduledForEpochMs?.takeIf { it > now }
        val status = if (scheduleTime != null) DownloadStatus.SCHEDULED else DownloadStatus.QUEUED

        val entry = synchronized(stateLock) {
            val id = nextId.getAndIncrement()
            val segs = (requestedSegments ?: settings.defaultSegments)
                .coerceIn(1, DownloadLogic.MAX_SEGMENTS)
            val record = InternalRecord(
                id = id,
                url = link.url,
                fileName = fileName,
                status = status,
                category = categoryOverride ?: DownloadLogic.classifyCategory(fileName),
                mimeType = "application/octet-stream",
                downloadedBytes = 0L,
                totalBytes = -1L,
                speedBps = 0L,
                etaSeconds = null,
                resumable = false,
                segmentCount = segs,
                segments = mutableListOf(),
                errorReason = null,
                scheduledForEpochMs = scheduleTime,
                createdAtEpochMs = now,
                validator = null,
                stagingFileName = "dl-$id.part",
                contentUri = null,
                sha256 = null,
                expectedSha256 = normalizedExpected,
                checksumStatus = ChecksumStatus.NONE,
            )
            records[id] = record
            persistStateLocked()
            record.toEntry()
        }
        emitSnapshot()
        pumpQueue()
        return entry
    }

    fun enqueueBatch(
        links: List<DownloadLink>,
        categoryOverride: DownloadCategory? = null,
        requestedSegments: Int? = null,
        scheduledForEpochMs: Long? = null,
    ): List<DownloadEntry> = links.take(DownloadLogic.MAX_BATCH_URLS).map { link ->
        enqueue(
            link = link,
            categoryOverride = categoryOverride,
            requestedSegments = requestedSegments,
            scheduledForEpochMs = scheduledForEpochMs,
        )
    }

    fun pause(id: Long): Boolean {
        val changed = synchronized(stateLock) {
            val rec = records[id] ?: return false
            if (!rec.status.isPausable()) return false
            rec.status = DownloadStatus.PAUSED
            rec.speedBps = 0L
            rec.etaSeconds = null
            rec.scheduledForEpochMs = null
            persistStateLocked()
            true
        }
        if (changed) {
            activeJobs.remove(id)?.cancel()
            emitSnapshot()
            pumpQueue()
        }
        return changed
    }

    fun resume(id: Long): Boolean {
        val changed = synchronized(stateLock) {
            val rec = records[id] ?: return false
            if (rec.status != DownloadStatus.PAUSED && rec.status != DownloadStatus.SCHEDULED) {
                return false
            }
            rec.status = DownloadStatus.QUEUED
            rec.scheduledForEpochMs = null
            rec.errorReason = null
            persistStateLocked()
            true
        }
        if (changed) {
            emitSnapshot()
            pumpQueue()
        }
        return changed
    }

    fun retry(id: Long): Boolean {
        val changed = synchronized(stateLock) {
            val rec = records[id] ?: return false
            if (rec.status != DownloadStatus.FAILED) return false
            File(stagingDir, rec.stagingFileName).delete()
            rec.status = DownloadStatus.QUEUED
            rec.downloadedBytes = 0L
            rec.totalBytes = -1L
            rec.speedBps = 0L
            rec.etaSeconds = null
            rec.segments.clear()
            rec.errorReason = null
            rec.validator = null
            rec.sha256 = null
            rec.checksumStatus = ChecksumStatus.NONE
            persistStateLocked()
            true
        }
        if (changed) {
            emitSnapshot()
            pumpQueue()
        }
        return changed
    }

    fun cancel(id: Long): Boolean {
        activeJobs.remove(id)?.cancel()
        val removed = synchronized(stateLock) {
            val rec = records[id] ?: return false
            if (rec.status == DownloadStatus.COMPLETED) return false
            records.remove(id)
            File(stagingDir, rec.stagingFileName).delete()
            persistStateLocked()
            true
        }
        if (removed) {
            emitSnapshot()
            pumpQueue()
        }
        return removed
    }

    fun pauseAll(): Int {
        val idsToStop = mutableListOf<Long>()
        synchronized(stateLock) {
            records.values.forEach { rec ->
                if (rec.status.isPausable()) {
                    rec.status = DownloadStatus.PAUSED
                    rec.speedBps = 0L
                    rec.etaSeconds = null
                    rec.scheduledForEpochMs = null
                    idsToStop.add(rec.id)
                }
            }
            if (idsToStop.isNotEmpty()) persistStateLocked()
        }
        idsToStop.forEach { activeJobs.remove(it)?.cancel() }
        if (idsToStop.isNotEmpty()) emitSnapshot()
        return idsToStop.size
    }

    fun resumeAll(): Int {
        var count = 0
        synchronized(stateLock) {
            records.values.forEach { rec ->
                if (rec.status == DownloadStatus.PAUSED) {
                    rec.status = DownloadStatus.QUEUED
                    rec.errorReason = null
                    count += 1
                }
            }
            if (count > 0) persistStateLocked()
        }
        if (count > 0) {
            emitSnapshot()
            pumpQueue()
        }
        return count
    }

    fun clearCompleted(): Int {
        var removed = 0
        synchronized(stateLock) {
            val iter = records.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.value.status == DownloadStatus.COMPLETED) {
                    // Only removes rows from the queue list; published files stay in Downloads.
                    iter.remove()
                    removed += 1
                }
            }
            if (removed > 0) persistStateLocked()
        }
        if (removed > 0) emitSnapshot()
        return removed
    }

    fun updateSettings(newSettings: ManagerSettings): ManagerSettings {
        val clamped = newSettings.clamped()
        synchronized(stateLock) {
            settings = clamped
            persistStateLocked()
        }
        emitSnapshot()
        pumpQueue()
        return clamped
    }

    fun completedFile(id: Long): Pair<Uri, String>? = synchronized(stateLock) {
        val rec = records[id] ?: return null
        if (rec.status != DownloadStatus.COMPLETED) return null
        val uriString = rec.contentUri ?: return null
        val uri = Uri.parse(uriString)
        if (uri.scheme != "content") return null
        uri to rec.mimeType
    }

    suspend fun verifyChecksum(id: Long, expectedInput: String?): DownloadEntry? =
        withContext(Dispatchers.IO) {
            val normalizedExpected = expectedInput?.takeIf { it.isNotBlank() }?.let {
                DownloadLogic.normalizeSha256(it)
                    ?: throw IllegalArgumentException("invalid_checksum")
            }
            val (uri, cachedSha) = synchronized(stateLock) {
                val rec = records[id] ?: return@withContext null
                if (rec.status != DownloadStatus.COMPLETED) return@withContext null
                val u = rec.contentUri?.let(Uri::parse) ?: return@withContext null
                u to rec.sha256
            }
            val computed = cachedSha ?: appContext.contentResolver.openInputStream(uri)?.use {
                DownloadLogic.computeSha256(it)
            } ?: return@withContext null

            val updated = synchronized(stateLock) {
                val rec = records[id] ?: return@withContext null
                rec.sha256 = computed
                val target = normalizedExpected ?: rec.expectedSha256
                rec.expectedSha256 = target
                rec.checksumStatus = when {
                    target == null -> ChecksumStatus.COMPUTED
                    target == computed -> ChecksumStatus.VERIFIED
                    else -> ChecksumStatus.MISMATCH
                }
                persistStateLocked()
                rec.toEntry()
            }
            emitSnapshot()
            updated
        }

    private fun DownloadStatus.isPausable(): Boolean =
        this == DownloadStatus.RUNNING ||
            this == DownloadStatus.QUEUED ||
            this == DownloadStatus.SCHEDULED

    private fun startSchedulerAndTelemetryLoop() {
        scope.launch {
            while (isActive) {
                delay(1_000L)
                var promoted = false
                val now = System.currentTimeMillis()
                synchronized(stateLock) {
                    records.values.forEach { rec ->
                        val due = rec.scheduledForEpochMs
                        if (rec.status == DownloadStatus.SCHEDULED && due != null && due <= now) {
                            rec.status = DownloadStatus.QUEUED
                            rec.scheduledForEpochMs = null
                            promoted = true
                        }
                    }
                    if (promoted) persistStateLocked()
                    val aggregate = records.values
                        .filter { it.status == DownloadStatus.RUNNING }
                        .sumOf { it.speedBps }
                    speedHistory.add(aggregate)
                    if (speedHistory.size > 24) {
                        speedHistory.removeAt(0)
                    }
                }
                emitSnapshot()
                if (promoted) pumpQueue()
            }
        }
    }

    private fun pumpQueue() {
        val toLaunch = mutableListOf<Long>()
        synchronized(stateLock) {
            val runningCount = records.values.count { it.status == DownloadStatus.RUNNING }
            val slots = (settings.maxConcurrent - runningCount).coerceAtLeast(0)
            if (slots > 0) {
                val queued = records.values
                    .filter { it.status == DownloadStatus.QUEUED }
                    .sortedBy { it.createdAtEpochMs }
                    .take(slots)
                for (rec in queued) {
                    rec.status = DownloadStatus.RUNNING
                    rec.errorReason = null
                    toLaunch.add(rec.id)
                }
                if (toLaunch.isNotEmpty()) persistStateLocked()
            }
        }
        if (toLaunch.isNotEmpty()) {
            emitSnapshot()
            DownloadForegroundService.start(appContext)
            toLaunch.forEach { id ->
                val job = scope.launch { executeTransfer(id) }
                activeJobs[id] = job
            }
        }
    }

    private suspend fun executeTransfer(id: Long) {
        try {
            val initial = synchronized(stateLock) {
                val rec = records[id] ?: return
                Triple(rec.url, rec.stagingFileName, rec.segments.toList())
            }
            val url = initial.first
            val stagingFile = File(stagingDir, initial.second)

            // Probe metadata when fresh or missing total size.
            val needsProbe = synchronized(stateLock) {
                val rec = records[id] ?: return
                rec.totalBytes <= 0L || rec.segments.isEmpty()
            }
            if (needsProbe) {
                val headConn = runCatching { openSafeConnection(url, method = "HEAD") }.getOrNull()
                if (headConn != null) {
                    try {
                        val code = headConn.responseCode
                        if (code in 200..299) {
                            val total = headConn.contentLengthLong.takeIf { it >= 0L } ?: -1L
                            val mime = headConn.contentType?.substringBefore(';')?.trim()
                                ?.takeIf { it.isNotEmpty() } ?: "application/octet-stream"
                            val acceptRanges = headConn.getHeaderField("Accept-Ranges")
                                ?.equals("bytes", ignoreCase = true) == true && total > 0L
                            val validator = headConn.getHeaderField("ETag")
                                ?: headConn.getHeaderField("Last-Modified")
                            val cdName = DownloadLogic.parseContentDispositionFileName(
                                headConn.getHeaderField("Content-Disposition"),
                            )
                            synchronized(stateLock) {
                                val rec = records[id] ?: return
                                rec.totalBytes = total
                                rec.mimeType = mime
                                rec.resumable = acceptRanges
                                rec.validator = validator
                                if (!cdName.isNullOrBlank()) {
                                    rec.fileName = DownloadLogic.sanitizeLeafFileName(
                                        cdName,
                                        shortSuffix(),
                                    )
                                }
                                if (rec.category == DownloadCategory.OTHER) {
                                    rec.category = DownloadLogic.classifyCategory(rec.fileName, mime)
                                }
                                if (acceptRanges && total >= DownloadLogic.MIN_SEGMENTED_BYTES) {
                                    rec.segments = DownloadLogic
                                        .buildSegmentPlan(total, rec.segmentCount)
                                        .toMutableList()
                                } else {
                                    rec.segments.clear()
                                }
                                persistStateLocked()
                            }
                            emitSnapshot()
                        } else if (code in 400..599 && code != 405) {
                            throw IOException("HTTP $code")
                        }
                    } finally {
                        headConn.disconnect()
                    }
                }
            }

            val useSegmented = synchronized(stateLock) {
                val rec = records[id] ?: return
                rec.resumable && rec.totalBytes >= DownloadLogic.MIN_SEGMENTED_BYTES &&
                    rec.segments.size > 1
            }

            if (useSegmented) {
                try {
                    downloadSegmented(id, url, stagingFile)
                } catch (_: RangeUnsupportedException) {
                    synchronized(stateLock) {
                        val rec = records[id]
                        if (rec != null) {
                            rec.resumable = false
                            rec.segments.clear()
                            rec.downloadedBytes = 0L
                        }
                    }
                    stagingFile.delete()
                    downloadSingleStream(id, url, stagingFile)
                }
            } else {
                downloadSingleStream(id, url, stagingFile)
            }

            // Publish finished staging file to public Downloads folder.
            val (fileName, mimeType, expectedHash) = synchronized(stateLock) {
                val rec = records[id] ?: return
                Triple(rec.fileName, rec.mimeType, rec.expectedSha256)
            }
            val publishedUri = publishCompletedFile(stagingFile, fileName, mimeType)
            val computedSha = if (expectedHash != null) {
                appContext.contentResolver.openInputStream(publishedUri)?.use {
                    DownloadLogic.computeSha256(it)
                }
            } else {
                null
            }
            stagingFile.delete()

            synchronized(stateLock) {
                val rec = records[id] ?: return
                if (rec.status != DownloadStatus.RUNNING) return
                rec.status = DownloadStatus.COMPLETED
                rec.contentUri = publishedUri.toString()
                rec.speedBps = 0L
                rec.etaSeconds = 0L
                if (rec.totalBytes < 0L) rec.totalBytes = rec.downloadedBytes
                rec.sha256 = computedSha
                rec.checksumStatus = when {
                    computedSha == null -> ChecksumStatus.NONE
                    expectedHash == null -> ChecksumStatus.COMPUTED
                    computedSha == expectedHash -> ChecksumStatus.VERIFIED
                    else -> ChecksumStatus.MISMATCH
                }
                persistStateLocked()
            }
            emitSnapshot()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            synchronized(stateLock) {
                val rec = records[id]
                if (rec != null && rec.status == DownloadStatus.RUNNING) {
                    rec.status = DownloadStatus.FAILED
                    rec.speedBps = 0L
                    rec.etaSeconds = null
                    rec.errorReason = err.message?.take(120) ?: "Transfer failed"
                    persistStateLocked()
                }
            }
            emitSnapshot()
        } finally {
            activeJobs.remove(id)
            pumpQueue()
        }
    }

    private suspend fun downloadSegmented(id: Long, url: String, stagingFile: File) {
        val (totalBytes, validator, initialSegments) = synchronized(stateLock) {
            val rec = records[id] ?: return
            Triple(rec.totalBytes, rec.validator, rec.segments.toList())
        }
        val raf = RandomAccessFile(stagingFile, "rw")
        try {
            if (raf.length() != totalBytes) {
                raf.setLength(totalBytes)
            }
            val channel = raf.channel
            val windowBytes = AtomicLong(0L)
            var lastMeterMs = System.currentTimeMillis()
            val meterJob = scope.launch {
                while (isActive) {
                    delay(450L)
                    val now = System.currentTimeMillis()
                    val elapsedMs = (now - lastMeterMs).coerceAtLeast(1L)
                    val delta = windowBytes.getAndSet(0L)
                    val speed = (delta * 1000L) / elapsedMs
                    lastMeterMs = now
                    synchronized(stateLock) {
                        val rec = records[id] ?: return@launch
                        if (rec.status != DownloadStatus.RUNNING) return@launch
                        rec.speedBps = speed
                        rec.etaSeconds = DownloadLogic.computeEtaSeconds(
                            rec.downloadedBytes,
                            rec.totalBytes,
                            speed,
                        )
                    }
                    emitSnapshot()
                }
            }
            try {
                coroutineScope {
                    initialSegments.map { seg ->
                        async(Dispatchers.IO) {
                            var downloaded = seg.downloaded
                            val segLength = seg.length
                            if (downloaded >= segLength) return@async
                            val rangeStart = seg.start + downloaded
                            val headers = buildMap {
                                put("Range", "bytes=$rangeStart-${seg.end}")
                                if (downloaded > 0L && !validator.isNullOrBlank()) {
                                    put("If-Range", validator)
                                }
                            }
                            val conn = openSafeConnection(url, method = "GET", headers = headers)
                            try {
                                val code = conn.responseCode
                                if (code == HttpURLConnection.HTTP_OK) {
                                    throw RangeUnsupportedException("Server ignored Range header")
                                }
                                if (code != HttpURLConnection.HTTP_PARTIAL) {
                                    throw IOException("Range request failed (HTTP $code)")
                                }
                                val buf = ByteArray(BUFFER_BYTES)
                                conn.inputStream.use { input ->
                                    while (isActive && downloaded < segLength) {
                                        val maxRead = (segLength - downloaded)
                                            .coerceAtMost(buf.size.toLong()).toInt()
                                        val read = input.read(buf, 0, maxRead)
                                        if (read <= 0) break
                                        val writePos = seg.start + downloaded
                                        val bb = ByteBuffer.wrap(buf, 0, read)
                                        while (bb.hasRemaining()) {
                                            channel.write(bb, writePos + (read - bb.remaining()))
                                        }
                                        downloaded += read.toLong()
                                        windowBytes.addAndGet(read.toLong())
                                        synchronized(stateLock) {
                                            val rec = records[id]
                                            if (rec != null && seg.index < rec.segments.size) {
                                                rec.segments[seg.index] =
                                                    rec.segments[seg.index].copy(downloaded = downloaded)
                                                rec.downloadedBytes = rec.segments.sumOf { it.downloaded }
                                            }
                                        }
                                        consumeBandwidth(read)
                                    }
                                }
                            } finally {
                                conn.disconnect()
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                meterJob.cancel()
            }
        } finally {
            raf.close()
        }
    }

    private suspend fun downloadSingleStream(id: Long, url: String, stagingFile: File) {
        val (existingBytes, resumable, validator) = synchronized(stateLock) {
            val rec = records[id] ?: return
            val existing = if (stagingFile.exists()) stagingFile.length() else 0L
            Triple(existing, rec.resumable, rec.validator)
        }
        val headers = buildMap {
            if (resumable && existingBytes > 0L) {
                put("Range", "bytes=$existingBytes-")
                if (!validator.isNullOrBlank()) put("If-Range", validator)
            }
        }
        val conn = openSafeConnection(url, method = "GET", headers = headers)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val append = code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
            val contentLen = conn.contentLengthLong
            val mime = conn.contentType?.substringBefore(';')?.trim()
                ?.takeIf { it.isNotEmpty() }
            synchronized(stateLock) {
                val rec = records[id] ?: return
                if (mime != null) rec.mimeType = mime
                if (contentLen >= 0L) {
                    rec.totalBytes = if (append) existingBytes + contentLen else contentLen
                }
                if (!append) rec.downloadedBytes = 0L
                if (rec.category == DownloadCategory.OTHER) {
                    rec.category = DownloadLogic.classifyCategory(rec.fileName, rec.mimeType)
                }
            }
            emitSnapshot()

            RandomAccessFile(stagingFile, "rw").use { raf ->
                if (append) {
                    raf.seek(existingBytes)
                } else {
                    raf.setLength(0L)
                    raf.seek(0L)
                }
                var downloaded = if (append) existingBytes else 0L
                var windowBytes = 0L
                var lastTickMs = System.currentTimeMillis()
                val buf = ByteArray(BUFFER_BYTES)
                conn.inputStream.use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        raf.write(buf, 0, read)
                        downloaded += read.toLong()
                        windowBytes += read.toLong()
                        val now = System.currentTimeMillis()
                        if (now - lastTickMs >= 400L) {
                            val elapsed = (now - lastTickMs).coerceAtLeast(1L)
                            val speed = (windowBytes * 1000L) / elapsed
                            windowBytes = 0L
                            lastTickMs = now
                            synchronized(stateLock) {
                                val rec = records[id] ?: return
                                rec.downloadedBytes = downloaded
                                rec.speedBps = speed
                                rec.etaSeconds = DownloadLogic.computeEtaSeconds(
                                    downloaded,
                                    rec.totalBytes,
                                    speed,
                                )
                            }
                            emitSnapshot()
                        }
                        consumeBandwidth(read)
                    }
                }
                synchronized(stateLock) {
                    val rec = records[id] ?: return
                    rec.downloadedBytes = downloaded
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun consumeBandwidth(bytesRead: Int) {
        val limitKbps = synchronized(stateLock) { settings.speedLimitKbps }
        if (limitKbps <= 0 || bytesRead <= 0) return
        val sleepMs = throttleMutex.withLock {
            val now = System.currentTimeMillis()
            val rateBytesPerMs = (limitKbps.toDouble() * 1024.0) / 1000.0
            val elapsed = (now - lastThrottleTickMs).coerceAtLeast(0L)
            lastThrottleTickMs = now
            val burstCap = (limitKbps.toDouble() * 1024.0).coerceAtLeast(BUFFER_BYTES.toDouble())
            throttleTokensBytes = (throttleTokensBytes + elapsed * rateBytesPerMs).coerceAtMost(burstCap)
            throttleTokensBytes -= bytesRead.toDouble()
            if (throttleTokensBytes < 0.0) {
                val deficit = -throttleTokensBytes
                (deficit / rateBytesPerMs).toLong().coerceAtLeast(1L)
            } else {
                0L
            }
        }
        if (sleepMs > 0L) delay(sleepMs)
    }

    private fun openSafeConnection(
        initialUrl: String,
        method: String,
        headers: Map<String, String> = emptyMap(),
    ): HttpsURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            val verifiedUri = NetworkGuard.verifyPublicUrl(currentUrl)
            val connection = URL(verifiedUri.toASCIIString()).openConnection() as? HttpsURLConnection
                ?: throw IOException("HTTPS required.")
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", "NagisumiDownloads/1.0")
            headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }

            val code = connection.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || hop >= MAX_REDIRECTS) {
                    throw IOException("Too many redirects")
                }
                val resolved = verifiedUri.resolve(location).toASCIIString()
                currentUrl = resolved
            } else {
                return connection
            }
        }
        throw IOException("Too many redirects")
    }

    private fun publishCompletedFile(stagingFile: File, fileName: String, mimeType: String): Uri {
        val resolver = appContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val mediaUri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()

        if (mediaUri != null) {
            try {
                resolver.openOutputStream(mediaUri)?.use { out ->
                    FileInputStream(stagingFile).use { input -> input.copyTo(out, BUFFER_BYTES) }
                } ?: throw IOException("Could not write to Downloads.")
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(mediaUri, done, null, null)
                return mediaUri
            } catch (err: Throwable) {
                resolver.delete(mediaUri, null, null)
                throw err
            }
        }

        // Fallback to private app completed directory served via FileProvider.
        val dest = File(fallbackCompletedDir, fileName)
        stagingFile.copyTo(dest, overwrite = false)
        return FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            dest,
        )
    }

    private fun emitSnapshot() {
        val snap = synchronized(stateLock) {
            val ordered = records.values
                .sortedByDescending { it.id }
                .map { it.toEntry() }
            val globalSpeed = ordered
                .filter { it.status == DownloadStatus.RUNNING }
                .sumOf { it.speedBps }
            EngineSnapshot(
                items = ordered,
                settings = settings,
                globalSpeedBps = globalSpeed,
                speedHistory = speedHistory.toList(),
            )
        }
        _snapshot.value = snap
    }

    private fun persistStateLocked() {
        runCatching {
            val root = JSONObject().apply {
                put("nextId", nextId.get())
                put("settings", JSONObject().apply {
                    put("maxConcurrent", settings.maxConcurrent)
                    put("defaultSegments", settings.defaultSegments)
                    put("speedLimitKbps", settings.speedLimitKbps)
                })
                val arr = JSONArray()
                records.values.forEach { rec ->
                    arr.put(JSONObject().apply {
                        put("id", rec.id)
                        put("url", rec.url)
                        put("fileName", rec.fileName)
                        put("status", rec.status.name)
                        put("category", rec.category.name)
                        put("mimeType", rec.mimeType)
                        put("downloadedBytes", rec.downloadedBytes)
                        put("totalBytes", rec.totalBytes)
                        put("resumable", rec.resumable)
                        put("segmentCount", rec.segmentCount)
                        put("errorReason", rec.errorReason ?: JSONObject.NULL)
                        put("scheduledForEpochMs", rec.scheduledForEpochMs ?: JSONObject.NULL)
                        put("createdAtEpochMs", rec.createdAtEpochMs)
                        put("validator", rec.validator ?: JSONObject.NULL)
                        put("stagingFileName", rec.stagingFileName)
                        put("contentUri", rec.contentUri ?: JSONObject.NULL)
                        put("sha256", rec.sha256 ?: JSONObject.NULL)
                        put("expectedSha256", rec.expectedSha256 ?: JSONObject.NULL)
                        put("checksumStatus", rec.checksumStatus.name)
                        val segArr = JSONArray()
                        rec.segments.forEach { seg ->
                            segArr.put(JSONObject().apply {
                                put("index", seg.index)
                                put("start", seg.start)
                                put("end", seg.end)
                                put("downloaded", seg.downloaded)
                            })
                        }
                        put("segments", segArr)
                    })
                }
                put("records", arr)
            }
            val tmp = File(appContext.filesDir, "state.json.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    private fun loadState() {
        if (!stateFile.exists()) return
        runCatching {
            val root = JSONObject(stateFile.readText())
            nextId.set(root.optLong("nextId", 1L).coerceAtLeast(1L))
            root.optJSONObject("settings")?.let { s ->
                settings = ManagerSettings(
                    maxConcurrent = s.optInt("maxConcurrent", 3),
                    defaultSegments = s.optInt("defaultSegments", 4),
                    speedLimitKbps = s.optInt("speedLimitKbps", 0),
                ).clamped()
            }
            val arr = root.optJSONArray("records") ?: return
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val rawStatus = runCatching {
                    DownloadStatus.valueOf(obj.getString("status"))
                }.getOrDefault(DownloadStatus.FAILED)
                val restoredStatus = if (rawStatus == DownloadStatus.RUNNING) {
                    if (obj.optBoolean("resumable", false)) DownloadStatus.PAUSED else DownloadStatus.QUEUED
                } else {
                    rawStatus
                }
                val segs = mutableListOf<SegmentProgress>()
                val segArr = obj.optJSONArray("segments")
                if (segArr != null) {
                    for (j in 0 until segArr.length()) {
                        val so = segArr.getJSONObject(j)
                        segs.add(
                            SegmentProgress(
                                index = so.getInt("index"),
                                start = so.getLong("start"),
                                end = so.getLong("end"),
                                downloaded = so.getLong("downloaded"),
                            ),
                        )
                    }
                }
                val id = obj.getLong("id")
                records[id] = InternalRecord(
                    id = id,
                    url = obj.getString("url"),
                    fileName = obj.getString("fileName"),
                    status = restoredStatus,
                    category = runCatching {
                        DownloadCategory.valueOf(obj.getString("category"))
                    }.getOrDefault(DownloadCategory.OTHER),
                    mimeType = obj.optString("mimeType", "application/octet-stream"),
                    downloadedBytes = obj.optLong("downloadedBytes", 0L),
                    totalBytes = obj.optLong("totalBytes", -1L),
                    speedBps = 0L,
                    etaSeconds = null,
                    resumable = obj.optBoolean("resumable", false),
                    segmentCount = obj.optInt("segmentCount", 4),
                    segments = segs,
                    errorReason = obj.optString("errorReason").takeIf { !obj.isNull("errorReason") && it.isNotEmpty() },
                    scheduledForEpochMs = if (obj.isNull("scheduledForEpochMs")) null else obj.optLong("scheduledForEpochMs"),
                    createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis()),
                    validator = obj.optString("validator").takeIf { !obj.isNull("validator") && it.isNotEmpty() },
                    stagingFileName = obj.optString("stagingFileName", "dl-$id.part"),
                    contentUri = obj.optString("contentUri").takeIf { !obj.isNull("contentUri") && it.isNotEmpty() },
                    sha256 = obj.optString("sha256").takeIf { !obj.isNull("sha256") && it.isNotEmpty() },
                    expectedSha256 = obj.optString("expectedSha256").takeIf { !obj.isNull("expectedSha256") && it.isNotEmpty() },
                    checksumStatus = runCatching {
                        ChecksumStatus.valueOf(obj.optString("checksumStatus", "NONE"))
                    }.getOrDefault(ChecksumStatus.NONE),
                )
            }
        }
    }

    private fun shortSuffix(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    companion object {
        @Volatile
        private var instance: DownloadEngine? = null

        fun getInstance(context: Context): DownloadEngine =
            instance ?: synchronized(this) {
                instance ?: DownloadEngine(context.applicationContext).also { instance = it }
            }
    }
}
