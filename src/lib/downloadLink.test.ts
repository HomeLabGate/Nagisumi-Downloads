// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import test from 'node:test';
import assert from 'node:assert/strict';
import { DownloadLink } from './downloadLink.ts';
import { formatShortFileSize, describeDownloadState } from './formatters.ts';

test('preservesSignedQueriesButStripsFragments', () => {
  const link = DownloadLink.parse(
    ' HTTPS://example.com/file.pdf?token=fake%2Fvalue#reader ',
  );
  assert.ok(link, 'Expected valid HTTPS link');
  assert.equal(link.url, 'https://example.com/file.pdf?token=fake%2Fvalue');
  assert.equal(link.toString().includes('fake'), false);
  assert.equal(link.fileName('abcd'), 'file-abcd.pdf');
});

test('rejectsAnythingOtherThanAnExplicitHttpsUrlWithoutEmbeddedCredentials', () => {
  const rejected = [
    'http://example.com/file',
    'intent://example.com/file',
    'content://example.com/file',
    'HTTPS:/example.com/file',
    'https://user:password@example.com/file',
    'https://example.com:/file',
    'https://example.com:0/file',
    'https://example.com:70000/file',
    'https://example.com/file\nhttps://example.com/other',
    'Here is a file: https://example.com/file',
    'https://example.com/' + 'a'.repeat(4100),
    '',
    '   ',
  ];

  for (const candidate of rejected) {
    assert.equal(
      DownloadLink.parse(candidate),
      null,
      `Expected rejection for: ${candidate.slice(0, 64)}`,
    );
  }
});

test('generatesASingleSafeLeafAndDoesNotUseQueryOrFragmentForName', () => {
  const link = DownloadLink.parse(
    'https://example.com/path/..%2Fsecret.pdf?file=other.apk#private',
  );
  assert.ok(link);
  const name = link.fileName('abcd');
  assert.equal(name.startsWith('.'), false);
  assert.equal(name.includes('/'), false);
  assert.equal(name.includes('other'), false);
  assert.equal(name.includes('private'), false);
  assert.equal(name, '2Fsecret-abcd.pdf');
});

test('repeatRequestsChooseDifferentNonOverwritingNames', () => {
  const link = DownloadLink.parse('https://example.com/');
  assert.ok(link);
  assert.equal(link.fileName('abcd'), 'download-abcd');
  assert.notEqual(link.fileName('abcd'), link.fileName('efgh'));
});

test('formats file sizes and status descriptions cleanly', () => {
  assert.equal(formatShortFileSize(512), '512 B');
  assert.equal(formatShortFileSize(2048), '2.00 KB');
  assert.equal(formatShortFileSize(5 * 1024 * 1024), '5.00 MB');

  const base = {
    category: 'documents' as const,
    speedBps: 0,
    etaSeconds: null,
    resumable: false,
    segmentCount: 1,
    segments: [],
    sha256: null,
    expectedSha256: null,
    checksumStatus: 'none' as const,
    scheduledFor: null,
    completedAt: null,
  };

  assert.equal(
    describeDownloadState({
      ...base,
      id: 1,
      fileName: 'a.pdf',
      status: 'failed',
      reason: 'too_many_redirects',
      downloadedBytes: 0,
      totalBytes: 0,
      mimeType: 'application/octet-stream',
      createdAt: 0,
    }),
    'Too many redirects',
  );
  assert.equal(
    describeDownloadState({
      ...base,
      id: 2,
      fileName: 'b.pdf',
      status: 'successful',
      reason: 'none',
      downloadedBytes: 100,
      totalBytes: 100,
      mimeType: 'application/pdf',
      createdAt: 0,
    }),
    'Saved to Downloads',
  );
});
