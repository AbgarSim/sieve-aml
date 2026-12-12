import { test } from 'node:test';
import assert from 'node:assert/strict';
import { cpSync, mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { reviewOf, writeReview } from './review.mjs';

const rec = (src, id, day, extra = {}) => ({ id, listSource: src, topics: ['SANCTION'], listedDate: day && `${day}T00:00:00Z`, programs: [{ code: 'RUSSIA-EO14024' }], ...extra });
const ix = (k, c, t = 'I', g = k) => ({ k, c, t, g, n: k });

test('counts the year by month, list, country and regime, and folds one entity across lists', () => {
  const r = reviewOf({
    entities: [
      rec('OFAC_SDN', '1', '2026-03-02'), rec('EU_CONSOLIDATED', '9', '2026-03-05'), rec('OFAC_SDN', '2', '2025-12-31'),
      rec('OFAC_SDN', '3', '2026-07-01', { topics: ['EXPORT_CONTROL'] }), rec('OFAC_SDN', '4', '2026-07-01', { topics: ['PEP'] }),
      rec('UN_CONSOLIDATED', '5', '2026-11-20', { programs: [{ code: 'DPRK (1718)' }] }),
    ],
    index: { entries: [ix('OFAC_SDN/1', ['RU'], 'I', 'g1'), ix('EU_CONSOLIDATED/9', ['RU'], 'I', 'g1'), ix('UN_CONSOLIDATED/5', ['KP'], 'V')] },
    sources: { sources: [{ source: 'OFAC_SDN', jurisdiction: 'US' }, { source: 'EU_CONSOLIDATED', jurisdiction: 'EU' }, { source: 'UN_CONSOLIDATED', jurisdiction: 'UN' }] },
    enforcement: {
      actions: [{ source: 'OFAC', date: '2026-05-01', amount: 100, currency: 'USD', programs: [] }, { source: 'OFSI', date: '2026-06-01', amount: 50, currency: 'GBP', programs: [] }, { source: 'OFAC', date: '2025-05-01', amount: 9, currency: 'USD' }],
      notices: [{ source: 'FINCEN', date: '2026-02-01' }],
    },
    history: [{ date: '2026-09-03', totalEntities: 100, bySource: { A: 1 } }, { date: '2026-12-11', totalEntities: 120, bySource: { A: 1, B: 1 } }],
  }, 2026);
  assert.equal(r.listings.records, 3);
  assert.equal(r.listings.entities, 2);
  assert.equal(r.listings.byMonth[2], 2);
  assert.equal(r.listings.byMonth[10], 1);
  assert.deepEqual(r.listings.byCountry, { RU: 2, KP: 1 });
  assert.deepEqual(r.listings.byRegime, { russia: 2, 'north-korea': 1 });
  assert.equal(r.listings.vessels, 1);
  assert.equal(r.listings.through, '2026-11-20');
  assert.deepEqual(r.listings.pairs, [['BE', 'RU', 1], ['US', 'KP', 1], ['US', 'RU', 1]]);
  assert.equal(r.exportControls.records, 1);
  assert.deepEqual(r.enforcement.penalties, { USD: 100, GBP: 50 });
  assert.equal(r.enforcement.actions, 2);
  assert.equal(r.enforcement.largest[0].amount, 100);
  assert.equal(r.enforcement.notices, 1);
  assert.deepEqual(r.lists.first, { date: '2026-09-03', records: 100, lists: 1 });
  assert.equal(r.lists.last.lists, 2);
});

test('leaves out a day holding most of a list, a load date rather than listings', () => {
  const entities = [];
  for (let i = 0; i < 300; i++) entities.push(rec('XX_LIST', 'b' + i, '2026-04-10'));
  for (let i = 0; i < 100; i++) entities.push(rec('XX_LIST', 'o' + i, '2019-01-01'));
  entities.push(rec('XX_LIST', 'n', '2026-06-01'));
  const r = reviewOf({ entities, index: { entries: [] }, sources: { sources: [] } }, 2026);
  assert.equal(r.listings.records, 1);
  assert.deepEqual(r.listings.excluded, [{ source: 'XX_LIST', date: '2026-04-10', records: 300 }]);
});

test('writes review-<year>.json from the sample snapshot', () => {
  const dir = mkdtempSync(join(tmpdir(), 'review-'));
  cpSync('sample', dir, { recursive: true });
  const r = writeReview(dir, 2022);
  assert.ok(r.listings.records > 0);
  assert.equal(JSON.parse(readFileSync(join(dir, 'review-2022.json'), 'utf8')).year, 2022);
});
