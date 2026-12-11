import { test } from 'node:test';
import assert from 'node:assert/strict';
import { inferNotes } from '../src/data/night-notes.ts';

const history = [
  { date: '2026-11-25', bySource: { A: 1000, B: 500 } },
  { date: '2026-11-26', bySource: { A: 1000, B: 500 } },
  { date: '2026-11-27', bySource: { A: 200, B: 500 } },
  { date: '2026-12-03', bySource: { A: 200, B: 500 } },
  { date: '2026-12-04', bySource: { A: 1010, B: 500, C: 300 } },
];

test('an outage, the records coming back and a new list are noted on old nights', () => {
  const nights = [
    { date: '2026-11-26', added: 3, removed: 1, changed: 0, bySource: { A: [2, 1, 0], B: [1, 0, 0] } },
    { date: '2026-11-27', added: 0, removed: 800, changed: 0, bySource: { A: [0, 800, 0] } },
    { date: '2026-12-04', added: 1110, removed: 0, changed: 0, bySource: { A: [810, 0, 0], C: [300, 0, 0] } },
  ];
  const out = inferNotes(nights, history);
  assert.equal(out[0].inferred, undefined);
  assert.deepEqual(out[1].suspect, ['A']);
  assert.equal(out[2].restored, 800);
  assert.deepEqual(out[2].firstLoad, { C: 300 });
  assert.equal(out[2].added, 10);
});

test('nights the snapshot already noted are left alone', () => {
  const n = { date: '2026-12-04', added: 10, removed: 0, changed: 0, bySource: { C: [300, 0, 0] }, firstLoad: { C: 300 } };
  assert.deepEqual(inferNotes([n], history)[0], n);
});
