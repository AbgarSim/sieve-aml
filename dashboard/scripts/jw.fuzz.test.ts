// Property-based fuzzing of the name matcher with fast-check: random and hostile strings
// (any Unicode, combining marks, empty) must keep the score inside its contract.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fc from 'fast-check';
import { jaroWinkler, normalize, tokens } from '../src/lib/jw.ts';

const text = fc.oneof(fc.string(), fc.string({ unit: 'grapheme' }), fc.string({ unit: 'binary' }));
const runs = { numRuns: 2000 };

test('the score is a number between 0 and 1', () => {
  fc.assert(fc.property(text, text, (a, b) => {
    const s = jaroWinkler(a, b);
    return Number.isFinite(s) && s >= 0 && s <= 1;
  }), runs);
});

test('a name matches itself fully', () => {
  fc.assert(fc.property(text, a => jaroWinkler(a, a) === 1), runs);
});

test('swapping the two names gives the same score', () => {
  fc.assert(fc.property(text, text, (a, b) => Math.abs(jaroWinkler(a, b) - jaroWinkler(b, a)) < 1e-9), runs);
});

test('normalising twice gives the same name as normalising once', () => {
  fc.assert(fc.property(text, a => normalize(normalize(a)) === normalize(a)), runs);
});

test('a normalised name has no empty tokens and no leading, trailing or double spaces', () => {
  fc.assert(fc.property(text, a => {
    const n = normalize(a);
    return n === n.trim() && !n.includes('  ') && tokens(n).every(t => t.length > 0 && !t.includes(' '));
  }), runs);
});

test('normalising ignores case and accents', () => {
  fc.assert(fc.property(fc.string({ unit: 'grapheme-ascii' }), a => normalize(a.toUpperCase()) === normalize(a.toLowerCase())), runs);
  assert.equal(normalize('Ğürsoy-Àlvarez'), normalize('gursoy alvarez'));
});
