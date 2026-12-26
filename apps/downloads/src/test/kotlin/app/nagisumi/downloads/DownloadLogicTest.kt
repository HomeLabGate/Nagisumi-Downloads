// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class DownloadLogicTest {
    @Test
    fun classifiesCategoriesByExtensionAndMimeFallback() {
        assertEquals(DownloadCategory.DOCUMENTS, DownloadLogic.classifyCategory("spec.pdf"))
        assertEquals(DownloadCategory.ARCHIVES, DownloadLogic.classifyCategory("release.tar.gz"))
        assertEquals(DownloadCategory.MEDIA, DownloadLogic.classifyCategory("clip.mkv"))
        assertEquals(DownloadCategory.PROGRAMS, DownloadLogic.classifyCategory("nagisumi.apk"))
        assertEquals(
            DownloadCategory.DOCUMENTS,
            DownloadLogic.classifyCategory("index", "text/html; charset=utf-8"),
        )
        assertEquals(
            DownloadCategory.MEDIA,
            DownloadLogic.classifyCategory("stream", "audio/flac"),
        )
        assertEquals(
            DownloadCategory.OTHER,
            DownloadLogic.classifyCategory("blob.unknown", "application/octet-stream"),
        )
    }

    @Test
    fun buildsContiguousInclusiveSegmentRangesWithoutGapsOrOverlap() {
        val small = DownloadLogic.buildSegmentPlan(totalBytes = 100_000L, requestedSegments = 4)
        assertEquals(1, small.size)
        assertEquals(0L, small[0].start)
        assertEquals(99_999L, small[0].end)

        val total = 1_000_003L
        val segments = DownloadLogic.buildSegmentPlan(totalBytes = total, requestedSegments = 4)
        assertEquals(4, segments.size)
        assertEquals(0L, segments.first().start)
        assertEquals(total - 1L, segments.last().end)
        for (i in 1 until segments.size) {
            assertEquals(segments[i - 1].end + 1L, segments[i].start)
        }
        assertEquals(total, segments.sumOf { it.length })
    }

    @Test
    fun validatesSha256AndComputesStreamingDigest() {
        val expected = "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9"
        assertEquals(expected, DownloadLogic.normalizeSha256("  ${expected.uppercase()}  "))
        assertNull(DownloadLogic.normalizeSha256("not-a-hash"))
        assertNull(DownloadLogic.normalizeSha256("a".repeat(63)))

        val stream = ByteArrayInputStream("hello world".toByteArray(StandardCharsets.UTF_8))
        assertEquals(expected, DownloadLogic.computeSha256(stream))
    }

    @Test
    fun extractsSafeContentDispositionFilenamesWithoutPathTraversal() {
        assertEquals(
            "report.pdf",
            DownloadLogic.parseContentDispositionFileName("attachment; filename=\"report.pdf\""),
        )
        assertEquals(
            "secret.zip",
            DownloadLogic.parseContentDispositionFileName("attachment; filename=\"../../etc/secret.zip\""),
        )
        assertEquals(
            "notes final.txt",
            DownloadLogic.parseContentDispositionFileName("attachment; filename*=UTF-8''notes%20final.txt"),
        )
        assertNull(DownloadLogic.parseContentDispositionFileName("inline"))
    }

    @Test
    fun computesEtaSpeedThrottleAndBatchLines() {
        assertEquals(10L, DownloadLogic.computeEtaSeconds(downloadedBytes = 500L, totalBytes = 1500L, speedBps = 100L))
        assertNull(DownloadLogic.computeEtaSeconds(downloadedBytes = 500L, totalBytes = -1L, speedBps = 100L))
        assertEquals("1.0 MB/s", DownloadLogic.formatSpeed(1024L * 1024L))
        assertEquals("2m 5s", DownloadLogic.formatEta(125L))
        assertEquals(500L, DownloadLogic.computeThrottleDelayMs(chunkBytes = 512 * 1024, speedLimitKbps = 1024))
        assertEquals(0L, DownloadLogic.computeThrottleDelayMs(chunkBytes = 16 * 1024, speedLimitKbps = 0))
        assertEquals(
            listOf("https://a.example/1", "https://b.example/2"),
            DownloadLogic.splitBatchInput("  https://a.example/1 \n\n https://b.example/2  "),
        )
    }
}
