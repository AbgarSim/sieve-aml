import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { bucketsOf, lookupOf } from './lookup.mjs';

const ix = { entries: [
  { k: 'OFAC_SDN/1', n: 'Viktor Anatolyevich Dubrovin', a: ['Viktor Dubrovin', 'Виктор Дубровин'], t: 'I', s: 'OFAC_SDN', c: ['RU'], b: ['1968-03-14'], f: 0 },
  { k: 'EU_CONSOLIDATED/9', n: 'Viktor Anatolyevich Dubrovin', t: 'I', s: 'EU_CONSOLIDATED', c: ['RU'], b: ['1968-03-14'], f: 0 },
  { k: 'X/2', n: 'Bright Horizon Shipping FZE', t: 'E', s: 'UK_HMT', c: ['AE'], f: 0 },
  { k: 'X/3', n: 'Some Politician', t: 'I', s: 'PEP_X', o: ['PEP'], f: 0 },
  { k: 'X/4', n: 'Ким Чол Су', t: 'I', s: 'UN', f: 0 },
] };

test('splits sanctioned Latin-script records by the two-letter starts of their words', () => {
  const { records, buckets } = lookupOf(ix);
  assert.equal(records, 3);
  assert.deepEqual(bucketsOf('Viktor A. Dubrovin'), ['vik', 'dub']);
  assert.deepEqual(bucketsOf('Al Burhan'), ['al', 'bur']);
  assert.equal(buckets.get('dub').length, 2);
  assert.deepEqual(buckets.get('dub')[0][2], ['Viktor Dubrovin']);
  assert.equal(buckets.has('so'), false);
});

/** Runs sheets/Sieve.gs with Apps Script's fetch and cache served from lookupOf(ix). */
function sheet() {
  const { buckets } = lookupOf(ix);
  const store = {};
  const ctx = {
    UrlFetchApp: { fetchAll: reqs => reqs.map(r => { const k = r.url.match(/lookup\/(\w+)\.json$/)[1]; const rows = buckets.get(k); return { getResponseCode: () => (rows ? 200 : 404), getContentText: () => JSON.stringify(rows ?? []) }; }) },
    CacheService: { getScriptCache: () => ({ getAll: ks => Object.fromEntries(ks.filter(k => k in store).map(k => [k, store[k]])), put: (k, v) => { store[k] = v; } }) },
  };
  vm.createContext(ctx);
  vm.runInContext(readFileSync(new URL('../../sheets/Sieve.gs', import.meta.url), 'utf8'), ctx);
  return ctx;
}

test('SIEVE screens one name or a column, and facts that disagree turn a match into a review', () => {
  const s = sheet();
  const [one] = s.SIEVE('Viktor Dubrovin');
  assert.equal(one[0], 'Match');
  assert.equal(one[1], 'Viktor Anatolyevich Dubrovin');
  assert.equal(one[3], 'OFAC_SDN, EU_CONSOLIDATED');
  assert.ok(one[4].startsWith('https://sieveaml.org/#/entity/'));
  const col = s.SIEVE([['Viktor Dubrovin'], ['Maria Popescu'], [''], ['Bright Horizon Shiping']], [[new Date(1971, 0, 2)], [''], [''], ['']], [['RU'], [''], [''], ['AE']]);
  assert.match(col[0][0], /^Review \(born 1968\)/);
  assert.equal(col[1][0], 'Clear');
  assert.equal(col[2][0], '');
  assert.equal(col[3][1], 'Bright Horizon Shipping FZE');
  assert.equal(s.SIEVE_HEADER()[0].length, 5);
});
