import { test } from 'node:test';
import assert from 'node:assert/strict';
import { minesOf } from './mines.mjs';

test('reads sites from an ArcGIS query page', () => {
  const page = { features: [
    { attributes: { deposit_name: 'Bayan Obo ', critical_mineral: 'REE', deposit_type: 'Carbonatite', location: 'China', latitude: 41.7833, longitude: 109.9667 } },
    { attributes: { deposit_name: 'Kolwezi', critical_mineral: 'Cobalt', location: 'Congo (Kinshasa)' }, geometry: { x: 25.47, y: -10.71 } },
    { attributes: { deposit_name: '', latitude: 1, longitude: 1 } },
    { attributes: { deposit_name: 'Bad', latitude: 99, longitude: 1 } },
  ] };
  assert.deepEqual(minesOf(page), [
    ['Bayan Obo', 'REE', 'Carbonatite', 'China', 41.783, 109.967],
    ['Kolwezi', 'Cobalt', '', 'Congo (Kinshasa)', -10.71, 25.47],
  ]);
});
