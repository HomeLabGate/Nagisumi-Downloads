// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class NetworkGuardTest {
    @Test
    fun blocksLocalhostInternalAndMetadataHostnames() {
        listOf(
            "",
            "localhost",
            "LOCALHOST",
            "api.localhost",
            "printer.local",
            "metadata.google.internal",
            "service.internal",
            "router.home.arpa",
        ).forEach { host ->
            assertTrue("Expected blocked host: $host", NetworkGuard.isBlockedHostName(host))
        }
    }

    @Test
    fun blocksLoopbackPrivateCgnatAndMetadataIpv4() {
        listOf(
            "0.0.0.0",
            "10.0.0.1",
            "100.64.0.1",
            "127.0.0.1",
            "169.254.169.254",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.1",
            "224.0.0.1",
        ).forEach { ip ->
            assertTrue("Expected blocked IPv4: $ip", NetworkGuard.isBlockedHostName(ip))
            assertTrue("Expected blocked InetAddress: $ip", NetworkGuard.isBlockedAddress(InetAddress.getByName(ip)))
        }
    }

    @Test
    fun blocksLoopbackUlaLinkLocalAndIpv4MappedIpv6() {
        listOf(
            "::1",
            "::",
            "fc00::1",
            "fd12:3456:789a::1",
            "fe80::1",
            "ff02::1",
            "::ffff:127.0.0.1",
            "::ffff:169.254.169.254",
            "::ffff:10.0.0.5",
        ).forEach { ip ->
            assertTrue("Expected blocked IPv6: $ip", NetworkGuard.isBlockedHostName(ip))
        }
    }

    @Test
    fun allowsPublicHostnamesAndPublicIpLiterals() {
        listOf(
            "example.com",
            "cdn.github.com",
            "93.184.216.34",
            "1.1.1.1",
            "8.8.8.8",
            "2606:2800:220:1:248:1893:25c8:1946",
        ).forEach { host ->
            assertFalse("Expected allowed public host: $host", NetworkGuard.isBlockedHostName(host))
        }
    }
}
