import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, readdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { eventsOf, rss, writeFeeds } from './feeds.mjs';

test('events carry their countries and regimes, newest first', () => {
  const ev = eventsOf({
    changes: { nights: [{ date: '2026-12-10', records: { added: [{ k: 'OFAC_SDN/1', n: 'Ivan & Co <Ltd>', c: ['RU'], p: ['RUSSIA-EO14024'] }] } }] },
    enforcement: { actions: [], notices: [{ source: 'FINCEN', date: '2026-12-11', title: 'Advisory on North Korean IT workers', url: 'https://x/1', programs: ['North Korea'], targets: ['KP'] }] },
    sources: { OFAC_SDN: 'OFAC SDN' },
  }, 'https://s');
  assert.equal(ev[0].guid, 'notice:https://x/1');
  assert.deepEqual(ev[0].regimes, ['north-korea']);
  assert.deepEqual(ev[1].regimes, ['russia']);
  assert.equal(ev[1].link, 'https://s/#/entity/OFAC_SDN/1');
  assert.match(rss({ title: 't', description: 'd', link: 'l', self: 's', items: ev }), /Ivan &amp; Co &lt;Ltd&gt;/);
});

test('sample data gives a feed for all, each country and each program', () => {
  const out = mkdtempSync(join(tmpdir(), 'feeds-'));
  const n = writeFeeds('sample', out, 'https://sieveaml.org');
  assert.ok(n > 30);
  assert.ok(readdirSync(join(out, 'country')).includes('RU.xml'));
  assert.match(readFileSync(join(out, 'program', 'russia.xml'), 'utf8'), /<rss version="2.0"/);
});
