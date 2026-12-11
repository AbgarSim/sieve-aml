import { test } from 'node:test';
import assert from 'node:assert/strict';
import { csvRows, portsOf } from './ports.mjs';

test('reads quoted CSV fields', () => {
  assert.deepEqual(csvRows('a,"b, c","d ""e"""\r\n1,2,3\n'), [['a', 'b, c', 'd "e"'], ['1', '2', '3']]);
});

test('reads ports by column name, in decimal or degrees and minutes', () => {
  const csv = '﻿World Port Index Number,Region Name,Main Port Name,Country Code,Harbor Size,Latitude,Longitude\n'
    + '1,X,Bandar Abbas,Iran,L,27.15,56.2\n'
    + '2,X,"Fujairah, Port of",United Arab Emirates,Medium,25 10N,56 22E\n'
    + '3,X,Nowhere,Atlantis,S,,\n';
  assert.deepEqual(portsOf(csv), [
    ['Bandar Abbas', 'Iran', 27.15, 56.2, 'L'],
    ['Fujairah, Port of', 'United Arab Emirates', 25.167, 56.367, 'M'],
  ]);
  assert.throws(() => portsOf('a,b\n1,2\n'), /columns not found/);
});
