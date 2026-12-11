import { test } from 'node:test';
import assert from 'node:assert/strict';
import { arcsOf, arcsOfKinds } from '../src/data/arcs.ts';

test('sums cross-border links per pair of countries, once per link', () => {
  const raw = {
    home: { 'A/1': 'RU', 'A/2': 'AE', 'B/3': 'RU', 'B/4': 'CY', 'B/5': 'RU' },
    edges: [
      { f: 'A/1', t: 'A/2', r: 'OWNERSHIP' },
      { f: 'A/2', t: 'A/1', r: 'OWNERSHIP' }, // the same link stated the other way
      { f: 'B/3', t: 'A/2', r: 'FAMILY' },
      { f: 'B/3', t: 'B/4', r: 'related-to' },
      { f: 'B/3', t: 'B/5', r: 'FAMILY' }, // same country: no arc
      { f: 'B/3', t: 'X/9', r: 'FAMILY' }, // no country: no arc
    ],
  };
  const arcs = arcsOf(raw);
  assert.deepEqual(arcs.map(a => [a.a, a.b, a.n]), [['AE', 'RU', 2], ['CY', 'RU', 1]]);
  assert.deepEqual(arcs[0].by, { OWNERSHIP: 1, FAMILY: 1 });
  assert.equal(arcs[1].by.LINKED, 1);
  assert.deepEqual(arcsOfKinds(arcs, new Set(['FAMILY'])).map(a => [a.a, a.b, a.n]), [['AE', 'RU', 1]]);
});
