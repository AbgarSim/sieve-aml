import { test } from 'node:test';
import assert from 'node:assert/strict';
import { generate, customersCsv, answerKeyCsv, score, rng } from '../src/testdata/gen.ts';
import { readCustomers } from '../src/rescreen/csv.ts';

const e = (key, name, type = 'individual', extra = {}) => ({ key, source: key.split('/')[0], id: key.split('/')[1], name, aliases: [], type, countries: ['RU'], programs: [], shard: 0, topics: ['SANCTION'], group: key, dobs: ['1968-03-14'], birthplaces: [], ids: ['X1'], addresses: [], ...extra });
const ENTRIES = [
  e('A/1', 'Viktor Anatolyevich Dubrovin', 'individual', { aliases: ['Victor Dubrovine'] }),
  e('A/2', 'Kim Chol Su'), e('A/3', 'Rustam Isayevich Karimov'), e('A/4', 'Sergei Petrovich Dobrynin'),
  e('A/5', 'Bright Horizon Shipping LLC', 'entity'), e('A/6', 'Pyongsan Trading Corporation', 'entity'),
  e('B/7', 'Мария Иванова'),
];

test('the same seed gives the same file, and the shares hold', () => {
  const o = { size: 40, hitShare: 0.25, seed: 7, withFacts: true };
  const a = generate(ENTRIES, o), b = generate(ENTRIES, o);
  assert.equal(customersCsv(a), customersCsv(b));
  assert.equal(a.length, 40);
  assert.equal(a.filter(x => x.expect === 'hit').length, 10);
  assert.notEqual(customersCsv(generate(ENTRIES, { ...o, seed: 8 })), customersCsv(a));
});

test('listed customers carry their record and a variation; not listed names are never a listed name', () => {
  const rows = generate(ENTRIES, { size: 60, hitShare: 0.5, seed: 3, withFacts: false });
  const listed = new Set(ENTRIES.flatMap(x => [x.name, ...x.aliases].map(n => n.toLowerCase())));
  for (const x of rows) {
    if (x.expect === 'hit') { assert.ok(x.key && x.listedName && x.variation !== 'clean'); assert.ok(!/[А-я]/.test(x.customer.name)); }
    else assert.ok(!listed.has(x.customer.name.toLowerCase()), x.customer.name);
  }
  assert.ok(rows.every((x, i) => x.customer.ref === `T${String(i + 1).padStart(5, '0')}`));
});

test('the customer file reads back in the Daily rescreen, and scoring counts both kinds of error', () => {
  const rows = generate(ENTRIES, { size: 20, hitShare: 0.5, seed: 1, withFacts: true });
  const back = readCustomers(customersCsv(rows));
  assert.equal(back.customers.length, 20);
  assert.ok(answerKeyCsv(rows).startsWith('id,expected,variation'));
  const s = score(rows, ref => ref === rows[0].customer.ref);
  assert.equal(s.tp + s.fn + s.fp + s.tn, 20);
  assert.equal(s.tp + s.fp, 1);
  const r = rng(1); assert.ok(r() >= 0 && r() < 1);
});
