// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadLinkTest {
    @Test
    fun preservesSignedQueriesButStripsFragments() {
        val link = requireNotNull(
            DownloadLink.parse(" HTTPS://example.com/file.pdf?token=fake%2Fvalue#reader "),
        )
        assertEquals("https://example.com/file.pdf?token=fake%2Fvalue", link.url)
        assertFalse(link.toString().contains("fake"))
        assertEquals("file-abcd.pdf", link.fileName("abcd"))
    }

    @Test
    fun rejectsAnythingOtherThanAnExplicitHttpsUrlWithoutEmbeddedCredentials() {
        listOf(
            "http://example.com/file",
            "intent://example.com/file",
            "content://example.com/file",
            "HTTPS:/example.com/file",
            "https://user:password@example.com/file",
            "https://example.com:/file",
            "https://example.com:0/file",
            "https://example.com:70000/file",
            "https://example.com/file\nhttps://example.com/other",
            "Here is a file: https://example.com/file",
            "https://example.com/" + "a".repeat(4100),
        ).forEach { assertNull(it, DownloadLink.parse(it)) }
    }

    @Test
    fun generatesASingleSafeLeafAndDoesNotUseQueryOrFragmentForName() {
        val link = requireNotNull(
            DownloadLink.parse("https://example.com/path/..%2Fsecret.pdf?file=other.apk#private"),
        )
        val name = link.fileName("abcd")
        assertFalse(name.startsWith("."))
        assertFalse(name.contains('/'))
        assertFalse(name.contains("other"))
        assertFalse(name.contains("private"))
        assertEquals("2Fsecret-abcd.pdf", name)
    }

    @Test
    fun repeatRequestsChooseDifferentNonOverwritingNames() {
        val link = requireNotNull(DownloadLink.parse("https://example.com/"))
        assertEquals("download-abcd", link.fileName("abcd"))
        assertNotEquals(link.fileName("abcd"), link.fileName("efgh"))
    }
}
