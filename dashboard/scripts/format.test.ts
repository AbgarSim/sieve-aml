// Edge cases for the dashboard's small format helpers (src/lib/format.ts).
// cssVar is left out: it needs a browser.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { ago, clock, fmt, host, ms } from '../src/lib/format.ts';

test('fmt adds thousands separators', () => {
  assert.equal(fmt(0), '0');
  assert.equal(fmt(999), '999');
  assert.equal(fmt(1000), '1,000');
  assert.equal(fmt(1234567), '1,234,567');
});

test('ago names today and yesterday, then counts days', () => {
  assert.equal(ago(0), 'today');
  assert.equal(ago(1), 'yesterday');
  assert.equal(ago(2), '2d ago');
  assert.equal(ago(30), '30d ago');
});

test('clock is the UTC time of day of an ISO timestamp', () => {
  assert.equal(clock('2026-12-29T03:04:05.000Z'), '03:04:05');
  assert.equal(clock('2026-12-29T23:59:59Z'), '23:59:59');
  // An offset timestamp is converted to UTC, not shown as written.
  assert.equal(clock('2026-12-29T05:04:05+02:00'), '03:04:05');
});

test('ms switches from milliseconds to seconds at 1000', () => {
  assert.equal(ms(0), '0 ms');
  assert.equal(ms(850), '850 ms');
  assert.equal(ms(999), '999 ms');
  assert.equal(ms(1000), '1.0 s');
  assert.equal(ms(1200), '1.2 s');
  assert.equal(ms(60500), '60.5 s');
});

test('host strips the scheme and path, keeping any port', () => {
  assert.equal(host('example.com'), 'example.com');
  assert.equal(host('https://example.com'), 'example.com');
  assert.equal(host('http://example.com/some/path?q=1'), 'example.com');
  assert.equal(host('https://example.com:8443/lists'), 'example.com:8443');
  assert.equal(host('example.com:8080'), 'example.com:8080');
});
