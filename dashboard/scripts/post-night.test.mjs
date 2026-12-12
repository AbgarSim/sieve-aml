import { test } from 'node:test';
import assert from 'node:assert/strict';
import { postOf, run, NETWORKS } from './post-night.mjs';

const sources = { sources: [{ source: 'OFAC_SDN', jurisdiction: 'US', status: 'LOADED' }, { source: 'UK_HMT', jurisdiction: 'GB', status: 'LOADED' }, { source: 'FR_TRESOR', displayName: 'FR Trésor', jurisdiction: 'FR', status: 'STALE' }, { source: 'UA_NSDC', jurisdiction: 'UA', status: 'NEEDS_KEY' }] };
const night = (date, extra = {}) => ({
  date, added: 3, removed: 1, changed: 0, bySource: { OFAC_SDN: [2, 0, 0], UK_HMT: [1, 1, 0] },
  records: { added: [{ k: 'OFAC_SDN/1', c: ['RU'] }, { k: 'OFAC_SDN/2', c: ['RU', 'IR'] }, { k: 'UK_HMT/3', c: ['IR'] }] }, ...extra,
});
const NOW = new Date('2026-12-12T15:00:00Z');

test('says what changed, by whom and where, with the map link', () => {
  const p = postOf({ changes: { nights: [night('2026-12-11'), night('2026-12-12')] }, sources }, 'https://s', NOW);
  assert.equal(p.date, '2026-12-12');
  assert.match(p.short, /^Sanctions lists, 12 Dec 2026: 3 new listings and 1 delisting on 2 lists\./);
  assert.match(p.short, /New by: US 2 · UK 1/);
  assert.match(p.short, /Linked to: Iran 2 · Russia 2/);
  assert.match(p.short, /Not read tonight: FR Trésor\n/);
  assert.doesNotMatch(p.short, /UA_NSDC/);
  assert.ok(p.short.endsWith('https://s/v/watch.html'));
});

test('keeps the post within 300 characters by dropping the least useful lines', () => {
  const many = { ...night('2026-12-12'), records: { added: Array.from({ length: 40 }, (_, i) => ({ k: 'OFAC_SDN/' + i, c: ['CD', 'CF', 'GQ', 'VC', 'KN', 'BA'].slice(0, 1 + (i % 6)) })) } };
  const p = postOf({ changes: { nights: [many] }, sources: { sources: [...sources.sources, ...Array.from({ length: 6 }, (_, i) => ({ source: 'X' + i, displayName: 'A list with a long name ' + i, status: 'FAILED' }))] } }, 'https://sieveaml.org', NOW);
  assert.ok(p.short.length <= 300, p.short);
  assert.ok(p.short.endsWith('/v/watch.html'));
  assert.ok(p.long.length > p.short.length);
});

test('does not post quiet nights, old nights, or removals from a list that failed to download', () => {
  assert.equal(postOf({ changes: { nights: [night('2026-12-12', { added: 0, removed: 0 })] }, sources }, 's', NOW), null);
  assert.equal(postOf({ changes: { nights: [night('2026-12-01')] }, sources }, 's', NOW), null);
  const p = postOf({ changes: { nights: [night('2026-12-12', { added: 0, removed: 900, bySource: { UK_HMT: [0, 900, 0] }, suspect: ['UK_HMT'] })] }, sources }, 's', NOW);
  assert.equal(p, null);
});

test('a dry run posts nothing, and networks without secrets are skipped', async () => {
  assert.deepEqual(NETWORKS.map(n => n.name), ['Bluesky', 'Mastodon', 'Telegram']);
  const p = await run('/nonexistent', 'https://s', { dryRun: true, env: {}, now: NOW });
  assert.equal(p, null);
});
