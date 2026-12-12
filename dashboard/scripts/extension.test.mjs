import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { cleanName, screenUrl } from '../../extension/shared.js';

test('cleans a selected name: one line, no quotes or trailing punctuation', () => {
  assert.equal(cleanName('  “Viktor\n  Dubrovin”, '), 'Viktor Dubrovin');
  assert.equal(cleanName('(Bright Horizon Shipping FZE).'), 'Bright Horizon Shipping FZE');
  assert.equal(cleanName('x'.repeat(300)).length, 200);
  assert.equal(cleanName(undefined), '');
});

test('builds the search address on the site, with or without a scheme or slash', () => {
  assert.equal(screenUrl('https://sieveaml.org/', 'Kim Chol-su'), 'https://sieveaml.org/#/search?q=Kim%20Chol-su');
  assert.equal(screenUrl('sieve.example.com/app', 'A&B'), 'https://sieve.example.com/app/#/search?q=A%26B');
});

test('the manifest names every file it uses', () => {
  const m = JSON.parse(readFileSync(new URL('../../extension/manifest.json', import.meta.url)));
  assert.equal(m.manifest_version, 3);
  for (const f of [m.background.service_worker, m.action.default_popup, ...Object.values(m.icons)]) readFileSync(new URL('../../extension/' + f, import.meta.url));
});
