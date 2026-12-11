import { test } from 'node:test';
import assert from 'node:assert/strict';
import { CORRIDOR_SOURCES, corridorCounts, corridorSourcesOf } from '../src/data/corridors.ts';
import { CHOKEPOINTS, STS_AREAS } from '../src/data/maritime.ts';

test('corridor sources are dated, linked and use ISO codes', () => {
  for (const s of CORRIDOR_SOURCES) {
    assert.match(s.asOf, /^\d{4}-\d{2}-\d{2}$/);
    assert.match(s.url, /^https:\/\//);
    for (const c of s.countries) assert.match(c, /^[A-Z]{2}$/);
    assert.equal(new Set(s.countries).size, s.countries.length, s.id + ' has a duplicate');
  }
  assert.equal(corridorCounts().KG, 3);
  assert.deepEqual(corridorSourcesOf('BR').map(s => s.id), ['us-fincen-bis-2023']);
});

test('maritime places sit on the globe and cite a source', () => {
  for (const p of [...CHOKEPOINTS, ...STS_AREAS]) {
    assert.ok(Math.abs(p.lat) <= 90 && Math.abs(p.lon) <= 180, p.id);
    assert.match(p.source.url, /^https:\/\//);
    assert.match(p.source.asOf, /^\d{4}-\d{2}-\d{2}$/);
  }
});
