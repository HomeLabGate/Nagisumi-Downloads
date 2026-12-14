// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import java.net.URI
import java.net.URISyntaxException

private const val MAX_LINK_LENGTH = 4096
private val invalidNameChars = Regex("[^A-Za-z0-9._-]+")
private val safeSuffix = Regex("[A-Za-z0-9]{1,12}")

internal class DownloadLink private constructor(private val uri: URI) {
    // Avoid accidentally logging a signed query string via a data class's toString().
    val url: String get() = uri.toASCIIString().substringBefore('#')

    fun fileName(nonCollidingSuffix: String): String {
        // Split on the raw path; a percent-decoded slash can never choose another directory.
        val name = uri.rawPath.substringAfterLast('/').replace(invalidNameChars, "_")
            .trim('.', '_', '-')
        val rawSuffix = name.substringAfterLast('.', "")
        val extension = rawSuffix.takeIf { safeSuffix.matches(it) }
        val stem = if (extension == null) name else name.substringBeforeLast('.')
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

    companion object {
        fun parse(input: String): DownloadLink? {
            if (input.length > MAX_LINK_LENGTH) return null
            val candidate = input.trim()
            if (candidate.any { it.isISOControl() }) return null
            val uri = try {
                URI(candidate)
            } catch (_: URISyntaxException) {
                return null
            }
            if (!uri.scheme.equals("https", ignoreCase = true) ||
                uri.host.isNullOrEmpty() || uri.rawUserInfo != null ||
                (uri.port != -1 && uri.port !in 1..65535) ||
                uri.rawAuthority.endsWith(':')
            ) return null
            // AOSP DownloadManager expects its scheme spelling in lower case.
            val canonical = URI("https" + uri.toASCIIString().substringAfter(uri.scheme))
            return DownloadLink(canonical)
        }
    }
}
