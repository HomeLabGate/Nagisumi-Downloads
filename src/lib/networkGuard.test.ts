// SPDX-License-Identifier: GPL-3.0-or-later

import test from 'node:test';
import assert from 'node:assert/strict';
import {
  isRestrictedHostname,
  isRestrictedIpAddress,
} from './networkGuard.ts';

test('blocks loopback, link-local metadata, and RFC1918 private IPs', () => {
  const blocked = [
    '127.0.0.1',
    '127.255.0.1',
    '10.0.0.1',
    '172.16.0.1',
    '172.31.255.254',
    '192.168.1.1',
    '169.254.169.254',
    '0.0.0.0',
    '::1',
    'fe80::1',
    'fc00::1',
    'fd12:3456::1',
    '::ffff:127.0.0.1',
    '::ffff:169.254.169.254',
  ];

  for (const ip of blocked) {
    assert.equal(isRestrictedIpAddress(ip), true, `Expected ${ip} to be blocked`);
  }
});

test('allows public routable IPs and hostnames', () => {
  assert.equal(isRestrictedIpAddress('93.184.216.34'), false);
  assert.equal(isRestrictedIpAddress('1.1.1.1'), false);
  assert.equal(isRestrictedIpAddress('2606:2800:220:1:248:1893:25c8:1946'), false);
  assert.equal(isRestrictedHostname('example.com'), false);
  assert.equal(isRestrictedHostname('github.com'), false);
});

test('blocks localhost and internal hostnames', () => {
  assert.equal(isRestrictedHostname('localhost'), true);
  assert.equal(isRestrictedHostname('sub.localhost'), true);
  assert.equal(isRestrictedHostname('printer.local'), true);
  assert.equal(isRestrictedHostname('metadata.google.internal'), true);
  assert.equal(isRestrictedHostname('127.0.0.1'), true);
});
