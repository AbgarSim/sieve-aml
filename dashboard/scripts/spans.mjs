// Writes spans.json, the record history behind the Data "History" tab: for every record Sieve has
// collected, the runs of nights it was published, so the page can answer "was this name on a list on
// that day?" for any night since collection began.
//
//   { formatVersion, since, through, generatedAt,
//     records: { "<list>/<id>": [from, to, from, to, ...] },   nights as days after `since`, inclusive
//     names:   { "<list>/<id>": [name, typeCode] } }           only records no longer published tonight
//
// Records still published are named by the search index, so only removed ones carry a name here.
// Each night extends last night's file, read back from the published site like seen.json is. Without
// one (the first run, or the site unreachable) the spans start from seen.json: the night a record was
// first seen up to tonight, or up to the night before its delisting for a row kept as a tombstone.
// That start cannot know of a record that left and came back before it, nor of one whose tombstone
// has expired; every later night is exact. A record whose list failed to load tonight keeps its row
// in seen.json and so counts as still published: as far as Sieve knows, it is.
// Usage: node scripts/spans.mjs <data dir> [site url]
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const DAY = 86_400_000;
const dayNo = (since, d) => Math.round((Date.parse(d + 'T00:00:00Z') - Date.parse(since + 'T00:00:00Z')) / DAY);
export const dateOf = (since, n) => new Date(Date.parse(since + 'T00:00:00Z') + n * DAY).toISOString().slice(0, 10);

/** A seen.json row: first seen, last change, digest, name, type code, and the night it left (tombstones only). */
const goneOf = row => (row.length > 5 && row[5] ? row[5] : null);

/**
 * Tonight's spans from last night's file (or none) and tonight's seen.json rows.
 * Days are kept as dates while working and turned into day numbers at the end.
 */
export function spansOf(prev, seen, today) {
  const rows = seen?.records ?? {};
  const since = prev?.since ?? Object.values(rows).map(r => r[0]).filter(Boolean).reduce((a, b) => (b < a ? b : a), today);
  /** key -> [[from, to], ...] as day numbers after `since` */
  const spans = new Map();
  for (const [k, s] of Object.entries(prev?.records ?? {})) {
    const pairs = [];
    for (let i = 0; i + 1 < s.length; i += 2) pairs.push([s[i], s[i + 1]]);
    spans.set(k, pairs);
  }
  const names = new Map(Object.entries(prev?.names ?? {}));
  const t = dayNo(since, today);
  const lastRun = prev ? dayNo(since, prev.through) : null;

  for (const [key, row] of Object.entries(rows)) {
    if (!key.includes('/') || !row?.[0]) continue;
    const gone = goneOf(row);
    const end = gone ? dayNo(since, gone) - 1 : t;
    const pairs = spans.get(key);
    if (!pairs?.length) {
      const from = Math.max(0, dayNo(since, row[0]));
      // A tombstone the file has no span for left before the file began: nothing to add
      if (prev && gone) continue;
      if (end >= from) spans.set(key, [[from, end]]);
    } else {
      const last = pairs[pairs.length - 1];
      if (gone) {
        if (last[1] >= end) last[1] = Math.max(last[0], end);
      } else if (lastRun !== null && last[1] >= lastRun) {
        last[1] = t;
      } else if (last[1] < t) {
        pairs.push([t, t]);
      }
    }
    if (gone) { if (row[3]) names.set(key, [row[3], row[4] ?? '']); } else names.delete(key);
  }
  // Records that left more than 30 nights ago have no row any more: their spans stay as they were,
  // and so do their names. A record still open on the last run but with no row tonight is closed then.
  for (const [key, pairs] of spans) {
    if (key in rows) continue;
    const last = pairs[pairs.length - 1];
    if (lastRun !== null && last[1] > lastRun) last[1] = lastRun;
  }

  const records = {};
  for (const k of [...spans.keys()].sort()) records[k] = spans.get(k).flat();
  const named = {};
  for (const k of [...names.keys()].sort()) if (k in records && !isOpen(records[k], t)) named[k] = names.get(k);
  return { formatVersion: 1, since, through: today, records, names: named };
}

const isOpen = (s, t) => s.length > 0 && s[s.length - 1] >= t;

/** Was the record published on the night with day number `n`? */
export const listedOn = (s, n) => { for (let i = 0; i + 1 < s.length; i += 2) if (s[i] <= n && n <= s[i + 1]) return true; return false; };

async function previous(site) {
  if (!site) return null;
  try {
    const r = await fetch(new URL('data/spans.json', site.endsWith('/') ? site : site + '/'));
    if (!r.ok) { console.log(`No published spans.json (HTTP ${r.status}): starting from seen.json`); return null; }
    const j = await r.json();
    return j?.formatVersion === 1 && j.since && j.through ? j : null;
  } catch (e) {
    console.log(`Published spans.json not read (${e.message}): starting from seen.json`);
    return null;
  }
}

async function main([dir, site]) {
  if (!dir) throw new Error('Usage: node scripts/spans.mjs <data dir> [site url]');
  const file = join(dir, 'seen.json');
  if (!existsSync(file)) throw new Error(`${file} not found`);
  const seen = JSON.parse(readFileSync(file, 'utf8'));
  const today = (seen.generatedAt ?? new Date().toISOString()).slice(0, 10);
  let prev = await previous(site);
  if (prev && prev.through > today) prev = null;
  // A second run on the same day starts from the night before it, which the published file already holds
  const out = { ...spansOf(prev, seen, today), generatedAt: new Date().toISOString() };
  writeFileSync(join(dir, 'spans.json'), JSON.stringify(out));
  const n = Object.keys(out.records).length;
  const rows = Object.values(seen.records ?? {});
  console.log(`seen.json: ${rows.length} rows, ${rows.filter(r => goneOf(r)).length} of them records removed in the last 30 days`);
  console.log(`${n} record histories written (${Object.keys(out.names).length} no longer published), ${out.since} to ${out.through}${prev ? '' : ', started from seen.json'}`);
}

if (import.meta.url === `file://${process.argv[1]}`) main(process.argv.slice(2)).catch(e => { console.error(e.message); process.exit(1); });
