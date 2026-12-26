// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * Blocks loopback, private RFC1918, link-local / cloud metadata, CGNAT, ULA, and local
 * hostnames before any outbound HTTPS connection or redirect hop is opened.
 */
internal object NetworkGuard {
    private val blockedExactHosts = setOf(
        "localhost",
        "localhost.localdomain",
        "ip6-localhost",
        "ip6-loopback",
        "metadata.google.internal",
        "metadata",
    )

    private val blockedSuffixes = listOf(
        ".localhost",
        ".local",
        ".internal",
        ".home.arpa",
    )

    fun isBlockedHostName(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase().removeSurrounding("[", "]").trimEnd('.')
        if (host.isEmpty()) return true
        if (host in blockedExactHosts) return true
        if (blockedSuffixes.any { host.endsWith(it) }) return true

        // Literal IPv4 or IPv6 address check without triggering DNS lookup.
        parseNumericIpv4(host)?.let { return isBlockedIpv4Bytes(it) }
        if (host.contains(':')) {
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
            return isBlockedAddress(addr)
        }
        return false
    }

    fun isBlockedAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        return when (address) {
            is Inet4Address -> isBlockedIpv4Bytes(address.address)
            is Inet6Address -> isBlockedIpv6Bytes(address.address)
            else -> true
        }
    }

    @Throws(IOException::class)
    fun verifyPublicUrl(url: String): URI {
        val parsed = DownloadLink.parse(url)
            ?: throw IOException("Only explicit HTTPS links are permitted.")
        val uri = URI(parsed.url)
        val host = uri.host ?: throw IOException("Missing host.")
        if (isBlockedHostName(host)) {
            throw IOException("Blocked private or local address.")
        }
        val resolved = InetAddress.getAllByName(host)
        if (resolved.isEmpty() || resolved.any(::isBlockedAddress)) {
            throw IOException("Blocked private or local address.")
        }
        return uri
    }

    internal fun isBlockedIpv4Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return when {
            b0 == 0 -> true // 0.0.0.0/8
            b0 == 10 -> true // 10.0.0.0/8
            b0 == 100 && b1 in 64..127 -> true // 100.64.0.0/10 CGNAT
            b0 == 127 -> true // 127.0.0.0/8 loopback
            b0 == 169 && b1 == 254 -> true // 169.254.0.0/16 link-local / cloud metadata
            b0 == 172 && b1 in 16..31 -> true // 172.16.0.0/12
            b0 == 192 && b1 == 168 -> true // 192.168.0.0/16
            b0 == 192 && b1 == 0 && ((bytes[2].toInt() and 0xFF) == 0 || (bytes[2].toInt() and 0xFF) == 2) -> true
            b0 == 198 && (b1 == 18 || b1 == 19) -> true // benchmark
            b0 >= 224 -> true // multicast & reserved
            else -> false
        }
    }

    internal fun isBlockedIpv6Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 16) return true
        val allZeroPrefix = (0 until 10).all { bytes[it] == 0.toByte() }
        // IPv4-mapped IPv6 ::ffff:a.b.c.d
        if (allZeroPrefix && bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()) {
            return isBlockedIpv4Bytes(bytes.copyOfRange(12, 16))
        }
        // :: or ::1
        if ((0 until 15).all { bytes[it] == 0.toByte() } && (bytes[15] == 0.toByte() || bytes[15] == 1.toByte())) {
            return true
        }
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        // fc00::/7 Unique Local Addresses
        if ((b0 and 0xFE) == 0xFC) return true
        // fe80::/10 Link-Local
        if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true
        // ff00::/8 Multicast
        if (b0 == 0xFF) return true
        return false
    }

    private fun parseNumericIpv4(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all(Char::isDigit)) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            out[i] = value.toByte()
        }
        return out
    }
}
