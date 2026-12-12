import { test } from 'node:test';
import assert from 'node:assert/strict';
import { dateOf, listedOn, spansOf } from './spans.mjs';

const row = (first, name = 'N', gone) => (gone ? [first, first, 'd', name, 'I', gone] : [first, first, 'd', name, 'I']);

test('starts from seen.json: first seen to tonight, tombstones up to the night before they left', () => {
  const s = spansOf(null, { records: { 'A/1': row('2026-10-01'), 'A/2': row('2026-10-03', 'Gone Name', '2026-10-05') } }, '2026-10-10');
  assert.equal(s.since, '2026-10-01');
  assert.deepEqual(s.records['A/1'], [0, 9]);
  assert.deepEqual(s.records['A/2'], [2, 3]);
  assert.deepEqual(s.names, { 'A/2': ['Gone Name', 'I'] });
  assert.equal(listedOn(s.records['A/2'], 3), true);
  assert.equal(listedOn(s.records['A/2'], 4), false);
  assert.equal(dateOf(s.since, 3), '2026-10-04');
});

test('extends open spans night by night, closes delistings and opens a new span when a record comes back', () => {
  let s = spansOf(null, { records: { 'A/1': row('2026-10-01'), 'A/2': row('2026-10-01') } }, '2026-10-02');
  s = spansOf(s, { records: { 'A/1': row('2026-10-01'), 'A/2': row('2026-10-01', 'Two', '2026-10-03') } }, '2026-10-03');
  assert.deepEqual(s.records['A/1'], [0, 2]);
  assert.deepEqual(s.records['A/2'], [0, 1]);
  assert.deepEqual(s.names['A/2'], ['Two', 'I']);
  s = spansOf(s, { records: { 'A/1': row('2026-10-01'), 'A/2': row('2026-10-01', 'Two') , 'A/3': row('2026-10-05') } }, '2026-10-05');
  assert.deepEqual(s.records['A/1'], [0, 4]);
  assert.deepEqual(s.records['A/2'], [0, 1, 4, 4]);
  assert.deepEqual(s.records['A/3'], [4, 4]);
  assert.equal(s.names['A/2'], undefined);
});

test('keeps the history of a record whose tombstone has expired, and a second run on the same night changes nothing', () => {
  let s = spansOf(null, { records: { 'A/1': row('2026-10-01', 'One', '2026-10-03') } }, '2026-10-04');
  s = spansOf(s, { records: {} }, '2026-11-20');
  assert.deepEqual(s.records['A/1'], [0, 1]);
  assert.deepEqual(s.names['A/1'], ['One', 'I']);
  const again = spansOf(s, { records: { 'B/1': row('2026-11-20') } }, '2026-11-20');
  const twice = spansOf(again, { records: { 'B/1': row('2026-11-20') } }, '2026-11-20');
  assert.deepEqual(twice.records, again.records);
});
