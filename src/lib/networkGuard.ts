// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

/**
 * Checks whether an IPv4 or IPv6 literal address is private, loopback,
 * link-local, metadata, or otherwise non-routable on the public internet.
 */
export function isRestrictedIpAddress(ip: string): boolean {
  const normalized = ip.trim().toLowerCase().replace(/^\[|\]$/g, '');
  if (!normalized) return true;

  // Handle IPv4-mapped IPv6 addresses (e.g. ::ffff:127.0.0.1 or ::ffff:7f00:1)
  if (normalized.startsWith('::ffff:')) {
    const rest = normalized.slice(7);
    if (rest.includes('.')) {
      return isRestrictedIpv4(rest);
    }
    const hexParts = rest.split(':');
    if (hexParts.length === 2) {
      const hi = parseInt(hexParts[0], 16);
      const lo = parseInt(hexParts[1], 16);
      if (!Number.isNaN(hi) && !Number.isNaN(lo)) {
        const ipv4 = `${(hi >> 8) & 0xff}.${hi & 0xff}.${(lo >> 8) & 0xff}.${lo & 0xff}`;
        return isRestrictedIpv4(ipv4);
      }
    }
    return true;
  }

  if (normalized.includes(':')) {
    return isRestrictedIpv6(normalized);
  }

  return isRestrictedIpv4(normalized);
}

function isRestrictedIpv4(ip: string): boolean {
  const parts = ip.split('.');
  if (parts.length !== 4) return true;
  const nums = parts.map((p) => {
    if (!/^\d{1,3}$/.test(p)) return NaN;
    return Number(p);
  });
  if (nums.some((n) => Number.isNaN(n) || n < 0 || n > 255)) return true;

  const [a, b] = nums;
  // 0.0.0.0/8 (this network)
  if (a === 0) return true;
  // 10.0.0.0/8 (private)
  if (a === 10) return true;
  // 100.64.0.0/10 (carrier-grade NAT)
  if (a === 100 && b >= 64 && b <= 127) return true;
  // 127.0.0.0/8 (loopback)
  if (a === 127) return true;
  // 169.254.0.0/16 (link-local & cloud metadata 169.254.169.254)
  if (a === 169 && b === 254) return true;
  // 172.16.0.0/12 (private)
  if (a === 172 && b >= 16 && b <= 31) return true;
  // 192.168.0.0/16 (private)
  if (a === 192 && b === 168) return true;
  // 192.0.0.0/24, 192.0.2.0/24, 198.18.0.0/15, 198.51.100.0/24, 203.0.113.0/24
  if (a === 192 && b === 0) return true;
  if (a === 198 && (b === 18 || b === 19)) return true;
  // Multicast & reserved (224.0.0.0/4 and 240.0.0.0/4)
  if (a >= 224) return true;

  return false;
}

function isRestrictedIpv6(ip: string): boolean {
  // Loopback (::1) or unspecified (::)
  if (ip === '::1' || ip === '::' || ip === '0:0:0:0:0:0:0:1' || ip === '0:0:0:0:0:0:0:0') {
    return true;
  }
  const firstSegment = ip.split(':')[0] || '0';
  const firstWord = parseInt(firstSegment, 16);
  if (Number.isNaN(firstWord)) return true;

  // Unique local fc00::/7 (fc00..fdff)
  if ((firstWord & 0xfe00) === 0xfc00) return true;
  // Link-local fe80::/10 (fe80..febf)
  if ((firstWord & 0xffc0) === 0xfe80) return true;
  // Multicast ff00::/8
  if ((firstWord & 0xff00) === 0xff00) return true;

  return false;
}

/**
 * Checks whether a hostname string is obviously local/internal before DNS lookup.
 */
export function isRestrictedHostname(hostname: string): boolean {
  const host = hostname.trim().toLowerCase().replace(/^\[|\]$/g, '').replace(/\.$/, '');
  if (!host) return true;
  if (
    host === 'localhost' ||
    host.endsWith('.localhost') ||
    host.endsWith('.local') ||
    host.endsWith('.internal') ||
    host === 'metadata.google.internal' ||
    host === 'metadata'
  ) {
    return true;
  }
  // If hostname is already an IP literal
  if (/^\d+\.\d+\.\d+\.\d+$/.test(host) || host.includes(':')) {
    return isRestrictedIpAddress(host);
  }
  return false;
}
