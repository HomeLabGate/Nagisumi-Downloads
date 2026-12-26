// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildSegmentPlan,
  calculateEtaSeconds,
  classifyCategory,
  computeThrottleDelayMs,
  extractDispositionFileName,
  normalizeSha256,
  splitBatchInput,
} from './downloadEngine.ts';
import { formatEta, formatSpeed } from './formatters.ts';

test('classifies files accurately by extension and MIME fallback', () => {
  assert.equal(classifyCategory('report-abcd.pdf', ''), 'documents');
  assert.equal(classifyCategory('backup-abcd.tar.gz', ''), 'archives');
  assert.equal(classifyCategory('clip-abcd.mp4', ''), 'media');
  assert.equal(classifyCategory('nagisumi-abcd.apk', ''), 'programs');
  assert.equal(classifyCategory('download-abcd', 'image/webp'), 'media');
  assert.equal(classifyCategory('download-abcd', 'application/zip'), 'archives');
  assert.equal(classifyCategory('download-abcd', 'application/octet-stream'), 'other');
});

test('partitions known file sizes into exact contiguous inclusive byte ranges', () => {
  const segs = buildSegmentPlan(1_000_000, 4);
  assert.equal(segs.length, 4);
  assert.equal(segs[0].start, 0);
  assert.equal(segs[3].end, 999_999);
  for (let i = 1; i < segs.length; i += 1) {
    assert.equal(segs[i].start, segs[i - 1].end + 1);
  }

  // Small files do not over-split below minChunkBytes
  const small = buildSegmentPlan(4096, 8);
  assert.equal(small.length, 1);
  assert.deepEqual(
    { start: small[0].start, end: small[0].end },
    { start: 0, end: 4095 },
  );
});

test('calculates ETA, speed formatting, and throttle delays cleanly', () => {
  assert.equal(calculateEtaSeconds(500, 1500, 250), 4);
  assert.equal(calculateEtaSeconds(0, -1, 1000), null);
  assert.equal(formatEta(75), '1m 15s');
  assert.equal(formatSpeed(2 * 1024 * 1024), '2.00 MB/s');

  assert.equal(computeThrottleDelayMs(65536, 0, 1), 0);
  assert.equal(computeThrottleDelayMs(1024 * 1024, 1024, 1), 1000);
});

test('validates SHA-256 hashes and parses Content-Disposition safely', () => {
  const validHash = 'a'.repeat(64);
  assert.equal(normalizeSha256(`  ${validHash.toUpperCase()}  `), validHash);
  assert.equal(normalizeSha256('not-a-hash'), null);
  assert.equal(normalizeSha256(''), null);

  assert.equal(
    extractDispositionFileName('attachment; filename="release-v2.tar.gz"'),
    'release-v2.tar.gz',
  );
  assert.equal(
    extractDispositionFileName("attachment; filename*=UTF-8''..%2F..%2Fsecret.pdf"),
    'secret.pdf',
  );
  assert.deepEqual(
    splitBatchInput('  https://a.com/1 \n\n https://b.com/2 \r\n'),
    ['https://a.com/1', 'https://b.com/2'],
  );
});
