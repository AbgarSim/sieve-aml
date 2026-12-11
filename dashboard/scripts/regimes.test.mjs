import { test } from 'node:test';
import assert from 'node:assert/strict';
import { regimesOf } from '../src/data/regimes.ts';

test('list codes and labels land on the same regime', () => {
  assert.deepEqual(regimesOf(['RUSSIA-EO14024']), ['russia']);
  assert.deepEqual(regimesOf(['UKRAINE-EO13662']), ['russia']);
  assert.deepEqual(regimesOf(['Russia']), ['russia']);
  assert.deepEqual(regimesOf(['DPRK (1718)', 'North Korea', 'NKSPEA']), ['north-korea']);
  assert.deepEqual(regimesOf(['IFSR', 'IRAN-EO13846']), ['iran']);
  assert.deepEqual(regimesOf(["ISIL (Da'esh) & Al-Qaida (1267)", 'SDGT']), ['terrorism']);
  assert.deepEqual(regimesOf(['CYBER2']), ['cyber']);
  assert.deepEqual(regimesOf(['NPWMD']), ['proliferation']);
});

test('South Sudan is not Sudan, and unknown codes give nothing', () => {
  assert.deepEqual(regimesOf(['South Sudan']), ['south-sudan']);
  assert.deepEqual(regimesOf(['Sudan']), ['sudan']);
  assert.deepEqual(regimesOf(['National list', '6415 Asset Freeze']), []);
});
