// Writes lookup/<xxx>.json: the sanctioned records of the search index split by the first three letters
// of each word of their names (two for a two-letter word), so a spreadsheet function (sheets/Sieve.gs) can screen a name by
// fetching only the few small files its words point to instead of the whole index.
//   lookup/index.json  { formatVersion, generatedAt, snapshot, records, buckets: { xx: rows } }
//   lookup/<xxx>.json  [[key, name, aliases, type, countries, birth dates, list], ...]
// Only Latin-script names and aliases are kept (a sheet types Latin names); a record is in the file of
// every start of its words of two letters or more.
// Usage: node scripts/lookup.mjs <data dir>
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const MAX_ALIASES = 12;
export const norm = s => String(s ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[^\p{L}\p{N}\s]/gu, ' ').replace(/\s+/g, ' ').trim();
const latin = s => /^[\p{Script=Latin}\d\s.,'’&()\-/"]+$/u.test(s);
/** The three-letter starts of a name's words (two for a two-letter word): the files a name is looked up in. */
export const bucketsOf = name => [...new Set(norm(name).split(' ').filter(w => w.length >= 2 && /^[a-z0-9]{2}/.test(w)).map(w => (/^[a-z0-9]{3}/.test(w) ? w.slice(0, 3) : w.slice(0, 2))))];

/** Rows by bucket from a search index (plain object, so a test can pass its own). */
export function lookupOf(index) {
  const buckets = new Map();
  let records = 0;
  for (const e of index?.entries ?? []) {
    const topics = e.o ?? ['SANCTION'];
    if (!topics.includes('SANCTION')) continue;
    const names = [e.n, ...(e.a ?? [])].filter(n => n && latin(n));
    if (!names.length) continue;
    const [name, ...aliases] = names;
    const row = [e.k, name, aliases.slice(0, MAX_ALIASES), e.t, e.c ?? [], e.b ?? [], e.s];
    const keys = new Set(names.slice(0, MAX_ALIASES + 1).flatMap(bucketsOf));
    if (!keys.size) continue;
    records++;
    for (const k of keys) { let l = buckets.get(k); if (!l) buckets.set(k, (l = [])); l.push(row); }
  }
  return { records, buckets };
}

function main([dir]) {
  if (!dir) throw new Error('Usage: node scripts/lookup.mjs <data dir>');
  const index = JSON.parse(readFileSync(join(dir, 'search-index.json'), 'utf8'));
  const { records, buckets } = lookupOf(index);
  const out = join(dir, 'lookup');
  if (existsSync(out)) rmSync(out, { recursive: true });
  mkdirSync(out, { recursive: true });
  let bytes = 0;
  const sizes = {};
  for (const [k, rows] of [...buckets].sort()) {
    const text = JSON.stringify(rows);
    writeFileSync(join(out, `${k}.json`), text);
    bytes += text.length; sizes[k] = rows.length;
  }
  writeFileSync(join(out, 'index.json'), JSON.stringify({ formatVersion: 1, generatedAt: new Date().toISOString(), snapshot: index.generatedAt ?? null, records, buckets: sizes }));
  const largest = Object.entries(sizes).sort((a, b) => b[1] - a[1])[0];
  console.log(`${records} sanctioned records in ${buckets.size} lookup files, ${(bytes / 1e6).toFixed(1)} MB${largest ? `; largest ${largest[0]} with ${largest[1]} rows` : ''}`);
}

if (import.meta.url === `file://${process.argv[1]}`) main(process.argv.slice(2));
