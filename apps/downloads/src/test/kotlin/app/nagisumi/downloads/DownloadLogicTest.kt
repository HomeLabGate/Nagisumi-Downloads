// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import android.app.DownloadManager
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class DownloadLogicTest {
    @Test fun classifiesCategoriesByExtensionAndMimeFallback() {
        assertEquals(DownloadCategory.DOCUMENTS, DownloadLogic.classifyCategory("spec.pdf"))
        assertEquals(DownloadCategory.ARCHIVES, DownloadLogic.classifyCategory("release.tar.gz"))
        assertEquals(DownloadCategory.MEDIA, DownloadLogic.classifyCategory("clip.mkv"))
        assertEquals(DownloadCategory.PROGRAMS, DownloadLogic.classifyCategory("nagisumi.apk"))
        assertEquals(DownloadCategory.DOCUMENTS, DownloadLogic.classifyCategory("index", "text/html; charset=utf-8"))
        assertEquals(DownloadCategory.MEDIA, DownloadLogic.classifyCategory("stream", "audio/flac"))
        assertEquals(DownloadCategory.OTHER, DownloadLogic.classifyCategory("blob.unknown", "application/octet-stream"))
    }

    @Test fun validatesSha256AndComputesStreamingDigest() {
        val expected = "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9"
        assertEquals(expected, DownloadLogic.normalizeSha256("  ${expected.uppercase()}  "))
        assertNull(DownloadLogic.normalizeSha256("not-a-hash"))
        assertNull(DownloadLogic.normalizeSha256("a".repeat(63)))
        assertEquals(expected, DownloadLogic.computeSha256(ByteArrayInputStream("hello world".toByteArray())))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", DownloadLogic.computeSha256(ByteArrayInputStream(byteArrayOf())))
    }

    @Test fun batchValidatesEveryLineAndDeduplicatesCanonicalUrls() {
        val expected = listOf("https://a.example/1", "https://b.example/2")
        assertEquals(expected, DownloadLogic.parseBatch("  HTTPS://a.example/1\n\nhttps://b.example/2\nhttps://a.example/1#fragment\n")?.map { it.url })
        assertNull(DownloadLogic.parseBatch("https://a.example/1\nhttp://b.example/2"))
        assertNull(DownloadLogic.parseBatch("https://user:secret@a.example/1"))
        assertNull(DownloadLogic.parseBatch("  "))
        assertNull(DownloadLogic.parseBatch((1..26).joinToString("\n") { "https://a.example/$it" }))
        assertEquals(25, DownloadLogic.parseBatch((1..25).joinToString("\n") { "https://a.example/$it" })?.size)
    }

    @Test fun filtersWithoutLosingOriginalRowsAndSortsUnknownSizesLast() {
        val items = listOf(
            DownloadItem(1, "Report.pdf", DownloadManager.STATUS_SUCCESSFUL, 0, 1000, 1000),
            DownloadItem(2, "track.MP3", DownloadManager.STATUS_RUNNING, 0, 10, -1),
            DownloadItem(3, "release.zip", DownloadManager.STATUS_FAILED, 0, 0, 2000),
            DownloadItem(4, "another.pdf", DownloadManager.STATUS_PAUSED, 0, 0, 500),
        )
        assertEquals(listOf(4L, 3L, 2L, 1L), DownloadLogic.browse(items, "", TransferFilter.ALL, null, TransferSort.NEWEST).map { it.id })
        assertEquals(listOf(3L, 1L, 4L, 2L), DownloadLogic.browse(items, "", TransferFilter.ALL, null, TransferSort.SIZE).map { it.id })
        assertEquals(listOf(4L, 1L), DownloadLogic.browse(items, ".pdf", TransferFilter.ALL, DownloadCategory.DOCUMENTS, TransferSort.NAME).map { it.id })
        assertEquals(listOf(1L), DownloadLogic.browse(items, "report", TransferFilter.COMPLETED, null, TransferSort.NAME).map { it.id })
        assertEquals(listOf(4L, 2L), DownloadLogic.browse(items, "", TransferFilter.ACTIVE, null, TransferSort.NEWEST).map { it.id })
        assertEquals(listOf(3L), DownloadLogic.browse(items, "", TransferFilter.FAILED, null, TransferSort.NEWEST).map { it.id })
        assertEquals(4, items.size)
    }
}
