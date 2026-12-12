// Writes review-<year>.json, the numbers behind the "<year> in review" page, from the nightly snapshot:
//   listings     records the lists themselves date to the year (their listedDate), per month, list,
//                country, type and regime, the busiest days and authority -> country pairs for the map
//   enforcement  enforcement actions and regulator notices dated to the year
//   lists        list totals at the first and last night of the year Sieve has collected
// Listing dates come from each list, so the year is complete even though Sieve started collecting in
// September 2026. A list that stamps one load date on most of its records would make one day look like
// a wave of listings: such a day is left out and named under `excluded`.
// Usage: node scripts/review.mjs <data dir> [year]   (no year: this year, and last year too in January)
import { existsSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { regimesOf } from '../src/data/regimes.ts';

/** A day holding more than this share of a list's records is a load date, not a day of listings. */
const BULK_SHARE = 0.4;
/** ... once it holds at least this many records. */
const BULK_MIN = 200;
const TOP_DAYS = 5;
const TOP_PAIRS = 80;
const TOP_ACTIONS = 5;
/** Authorities without a country of their own are drawn from the city they sit in. */
const SEAT = { EU: 'BE', UN: 'US' };

const read = (dir, f) => (existsSync(join(dir, f)) ? JSON.parse(readFileSync(join(dir, f), 'utf8')) : null);
const inc = (o, k, n = 1) => { o[k] = (o[k] ?? 0) + n; };
const month = d => Number(d.slice(5, 7)) - 1;
const top = (o, n) => Object.fromEntries(Object.entries(o).sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).slice(0, n));

/** Every record of the snapshot's entity shards. */
function* entitiesOf(dir) {
  const root = join(dir, 'entities');
  if (!existsSync(root)) return;
  for (const src of readdirSync(root).sort()) {
    for (const f of readdirSync(join(root, src)).filter(f => f.endsWith('.json')).sort()) {
      yield* JSON.parse(readFileSync(join(root, src, f), 'utf8'));
    }
  }
}

/** The review of one year from the snapshot's parts (plain objects, so a test can pass its own). */
export function reviewOf({ entities, index, sources, enforcement, history, sample }, year, now = new Date()) {
  const y = String(year);
  const byKey = new Map((index?.entries ?? []).map(e => [e.k, e]));
  const lists = new Map((sources?.sources ?? []).map(s => [s.source, s]));

  // Sanctions records dated to the year, and how many records each list holds at all
  const dated = [];
  const perList = {};
  let exportControls = 0;
  for (const e of entities) {
    const topics = e.topics ?? [];
    const sanction = topics.includes('SANCTION');
    if (!sanction && !topics.includes('EXPORT_CONTROL')) continue;
    if (sanction) inc(perList, e.listSource);
    const day = e.listedDate?.slice(0, 10);
    if (!day?.startsWith(y)) continue;
    if (!sanction) { exportControls++; continue; }
    const key = `${e.listSource}/${e.id}`;
    const ix = byKey.get(key);
    dated.push({ key, src: e.listSource, day, type: ix?.t, group: ix?.g ?? key, countries: ix?.c ?? [], programs: (e.programs ?? []).map(p => p.code ?? p.name ?? '').filter(Boolean), name: ix?.n ?? e.primaryName?.fullName });
  }

  // Load dates: one day holding most of a list
  const perDay = {};
  for (const r of dated) inc(perDay, `${r.src}|${r.day}`);
  const excluded = Object.entries(perDay)
    .filter(([k, n]) => n >= BULK_MIN && n > BULK_SHARE * perList[k.slice(0, k.indexOf('|'))])
    .map(([k, n]) => ({ source: k.slice(0, k.indexOf('|')), date: k.slice(k.indexOf('|') + 1), records: n }))
    .sort((a, b) => a.source.localeCompare(b.source));
  const skip = new Set(excluded.map(x => `${x.source}|${x.date}`));
  const kept = dated.filter(r => !skip.has(`${r.src}|${r.day}`));

  const byMonth = Array(12).fill(0);
  const bySource = {}, byCountry = {}, byType = {}, byRegime = {}, days = {}, pairs = {};
  const groups = new Set();
  let vessels = 0;
  let through = '';
  for (const r of kept) {
    byMonth[month(r.day)]++;
    inc(bySource, r.src);
    if (r.type) inc(byType, r.type);
    if (r.type === 'V') vessels++;
    groups.add(r.group);
    if (r.day > through) through = r.day;
    for (const c of r.countries) inc(byCountry, c);
    for (const g of regimesOf(r.programs)) inc(byRegime, g);
    (days[r.day] ??= { date: r.day, records: 0, bySource: {} }).records++;
    inc(days[r.day].bySource, r.src);
    const jur = lists.get(r.src)?.jurisdiction;
    const from = SEAT[jur] ?? jur;
    if (from) for (const c of r.countries) if (c !== from) inc(pairs, `${from}|${c}`);
  }
  const topDays = Object.values(days).sort((a, b) => b.records - a.records || b.date.localeCompare(a.date)).slice(0, TOP_DAYS)
    .map(d => ({ ...d, bySource: top(d.bySource, 5) }));

  // Enforcement and notices
  const actions = (enforcement?.actions ?? []).filter(a => a.date?.startsWith(y));
  const penalties = {}, byAuthority = {};
  const actionsByMonth = Array(12).fill(0);
  for (const a of actions) {
    inc(byAuthority, a.source);
    actionsByMonth[month(a.date)]++;
    if (a.amount) inc(penalties, a.currency, a.amount);
  }
  const largest = actions.filter(a => a.amount).sort((a, b) => b.amount - a.amount).slice(0, TOP_ACTIONS)
    .map(({ source, date, party, amount, currency, programs, url }) => ({ source, date, party, amount, currency, programs, url }));
  const notices = (enforcement?.notices ?? []).filter(n => n.date?.startsWith(y));
  const noticesBySource = {};
  for (const n of notices) inc(noticesBySource, n.source);

  // List totals over the nights collected this year
  const nights = (history ?? []).filter(h => h.date?.startsWith(y)).sort((a, b) => a.date.localeCompare(b.date));
  const row = h => h && { date: h.date, records: h.totalEntities, lists: Object.keys(h.bySource ?? {}).length };

  return {
    formatVersion: 1, year: Number(y), generatedAt: now.toISOString(), ...(sample ? { sample: true } : {}),
    listings: {
      records: kept.length, entities: groups.size, through: through || null, byMonth,
      bySource: top(bySource, 100), byCountry: top(byCountry, 300), byType, byRegime: top(byRegime, 100), vessels,
      topDays, pairs: Object.entries(top(pairs, TOP_PAIRS)).map(([k, n]) => [...k.split('|'), n]), excluded,
    },
    exportControls: { records: exportControls },
    enforcement: { actions: actions.length, byAuthority, byMonth: actionsByMonth, penalties, largest, notices: notices.length, noticesBySource },
    lists: { first: row(nights[0]) ?? null, last: row(nights.at(-1)) ?? null },
  };
}

/** Writes <dir>/review-<year>.json and returns the review. */
export function writeReview(dir, year = new Date().getUTCFullYear()) {
  const index = read(dir, 'search-index.json');
  const review = reviewOf({
    entities: entitiesOf(dir), index, sources: read(dir, 'sources.json'), enforcement: read(dir, 'enforcement.json'),
    history: read(dir, 'history.json'), sample: index?.sample || read(dir, 'changes.json')?.sample,
  }, year);
  writeFileSync(join(dir, `review-${year}.json`), JSON.stringify(review));
  return review;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const [dir, year] = process.argv.slice(2);
  if (!dir) { console.error('Usage: node scripts/review.mjs <data dir> [year]'); process.exit(2); }
  // In January the year just ended is still the one people look back on: write both
  const now = new Date();
  const years = year ? [Number(year)] : now.getUTCMonth() === 0 ? [now.getUTCFullYear() - 1, now.getUTCFullYear()] : [now.getUTCFullYear()];
  for (const y of years) {
    const r = writeReview(dir, y);
    console.log(`Review of ${r.year} written: ${r.listings.records} listings (${r.listings.entities} entities) through ${r.listings.through}, `
      + `${r.enforcement.actions} enforcement actions, ${r.enforcement.notices} notices, ${r.listings.excluded.length} load dates left out`);
  }
}
