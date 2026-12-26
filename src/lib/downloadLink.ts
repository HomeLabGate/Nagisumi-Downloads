// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

const MAX_LINK_LENGTH = 4096;
const ISO_CONTROL_OR_WHITESPACE = /[\u0000-\u0020\u007F-\u009F]/;
const INVALID_NAME_CHARS = /[^A-Za-z0-9._-]+/g;
const SAFE_SUFFIX = /^[A-Za-z0-9]{1,12}$/;
const TRIM_EDGE_CHARS = /^[._-]+|[._-]+$/g;
const TRIM_END_CHARS = /[._-]+$/g;

/**
 * Validated HTTPS-only download link.
 * Mirrors apps/downloads/.../DownloadLink.kt:
 * - Enforces explicit https:// scheme without embedded credentials or invalid ports
 * - Preserves signed query strings while stripping #fragments
 * - Never leaks signed URLs in toString()
 * - Generates single safe non-colliding leaf filenames from rawPath only
 */
export class DownloadLink {
  readonly #url: string;
  readonly #rawPath: string;
  readonly #hostname: string;

  private constructor(url: string, rawPath: string, hostname: string) {
    this.#url = url;
    this.#rawPath = rawPath;
    this.#hostname = hostname;
  }

  /** Canonical lowercase-https URL with any #fragment stripped. */
  get url(): string {
    return this.#url;
  }

  get hostname(): string {
    return this.#hostname;
  }

  /** Avoid accidentally logging a signed query string. */
  toString(): string {
    return '[DownloadLink]';
  }

  /**
   * Split on the raw path so a percent-decoded slash can never choose another directory.
   */
  fileName(nonCollidingSuffix: string): string {
    const cleanSuffix = nonCollidingSuffix
      .replace(/[^A-Za-z0-9_-]+/g, '')
      .slice(0, 24) || 'file';

    const lastSlash = this.#rawPath.lastIndexOf('/');
    const segment = lastSlash >= 0 ? this.#rawPath.slice(lastSlash + 1) : this.#rawPath;
    const name = segment
      .replace(INVALID_NAME_CHARS, '_')
      .replace(TRIM_EDGE_CHARS, '');

    const lastDot = name.lastIndexOf('.');
    const rawSuffix = lastDot >= 0 ? name.slice(lastDot + 1) : '';
    const extension = SAFE_SUFFIX.test(rawSuffix) ? rawSuffix : null;
    const stem = extension === null ? name : name.slice(0, lastDot);

    const safeStem =
      stem.slice(0, 72).replace(TRIM_END_CHARS, '') || 'download';

    return extension !== null
      ? `${safeStem}-${cleanSuffix}.${extension}`
      : `${safeStem}-${cleanSuffix}`;
  }

  static parse(input: string): DownloadLink | null {
    if (typeof input !== 'string' || input.length > MAX_LINK_LENGTH) {
      return null;
    }

    const candidate = input.trim();
    if (!candidate || ISO_CONTROL_OR_WHITESPACE.test(candidate)) {
      return null;
    }

    // Must explicitly start with https:// (case-insensitive); reject single-slash "https:/..."
    if (!/^https:\/\//i.test(candidate)) {
      return null;
    }

    // Extract raw authority (between "https://" and first "/", "?", or "#")
    const afterScheme = candidate.slice(8);
    const authorityEndMatch = afterScheme.search(/[/?#]/);
    const rawAuthority =
      authorityEndMatch === -1
        ? afterScheme
        : afterScheme.slice(0, authorityEndMatch);

    if (
      !rawAuthority ||
      rawAuthority.includes('@') ||
      rawAuthority.includes('\\') ||
      rawAuthority.endsWith(':')
    ) {
      return null;
    }

    // Check explicit port validity strictly in 1..65535 (handle IPv6 brackets)
    const hostPortMatch = rawAuthority.startsWith('[')
      ? /^\[([^\]]+)\](?::(\d*))?$/.exec(rawAuthority)
      : /^([^:]+)(?::(\d*))?$/.exec(rawAuthority);

    if (!hostPortMatch) {
      return null;
    }

    const rawPort = hostPortMatch[2];
    if (rawPort !== undefined) {
      if (rawPort.length === 0) return null;
      const portNum = Number(rawPort);
      if (!Number.isInteger(portNum) || portNum < 1 || portNum > 65535) {
        return null;
      }
    }

    let parsed: URL;
    try {
      parsed = new URL(candidate);
    } catch {
      return null;
    }

    if (
      parsed.protocol !== 'https:' ||
      !parsed.hostname ||
      parsed.username !== '' ||
      parsed.password !== ''
    ) {
      return null;
    }

    // Preserve raw path/query faithfully while canonicalizing scheme to lowercase "https"
    // and stripping any "#fragment".
    const restAfterAuthority =
      authorityEndMatch === -1 ? '' : afterScheme.slice(authorityEndMatch);
    const hashIndex = restAfterAuthority.indexOf('#');
    const pathAndQuery =
      hashIndex === -1
        ? restAfterAuthority
        : restAfterAuthority.slice(0, hashIndex);

    const queryIndex = pathAndQuery.indexOf('?');
    const rawPath =
      queryIndex === -1 ? pathAndQuery : pathAndQuery.slice(0, queryIndex);

    // Build canonical URL preserving exact raw path and signed query string
    const canonicalUrl = `https://${rawAuthority}${pathAndQuery}`;

    return new DownloadLink(canonicalUrl, rawPath, parsed.hostname);
  }
}
