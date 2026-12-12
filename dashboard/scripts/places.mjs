// Writes places/<cc>.json: the listed records of each country placed at the city of their published address, so the Watch
// map can split a selected country's one dot into city dots. Positions are city centres from the GeoNames gazetteer
// (cities1000, CC BY 4.0), never a street position: the lists publish free-text addresses, and a city is what can be
// placed reliably and offline.
//   places/index.json  { formatVersion, generatedAt, attribution, countries: { cc: [records with an address, placed, places] } }
//   places/<cc>.json   { formatVersion, cc, records, placed, places: [[city, lat, lon, parties, people, rows]] }
//     rows: [[name, type code, [[list, id], ...]], ...], one per party (records with the same name and type folded)
// The address country is written many ways ("IR", "Iran", "IRAN (ISLAMIC REPUBLIC OF)"); it is normalised first, and
// taken from the last part of the address line when the record has none. The city is the address's city field, else
// the first part of the line, read from the end, that names a place of that country in the gazetteer.
// Usage: node scripts/places.mjs <data dir> <cities1000.txt>
import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

export const norm = s => String(s ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase()
  .replace(/[’'`]/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();

// Places the world map does not draw on its own (too small at its scale), counted with the country that holds them.
export const MAP_COUNTRY = { HK: 'CN', MO: 'CN' };

const CODES = 'AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BV BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT GU GW GY HK HM HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG UM US UY UZ VA VC VE VG VI VN VU WF WS XK YE YT ZA ZM ZW'.split(' ');
// Names the lists use that differ from the English name of the code.
const EXTRA = {
  AE: ['UAE', 'U.A.E.'], BO: ['Bolivia (Plurinational State of)'], BY: ['Belarus', 'Byelorussia'], CD: ['Congo, Democratic Republic of the', 'Democratic Republic of the Congo', 'DRC', 'Congo (Kinshasa)'],
  CG: ['Congo', 'Republic of the Congo', 'Congo (Brazzaville)'], CI: ["Cote d'Ivoire", 'Ivory Coast'], CZ: ['Czech Republic'], GB: ['UK', 'United Kingdom', 'Great Britain', 'England', 'Scotland', 'Wales', 'Northern Ireland'],
  HK: ['Hong Kong SAR', 'Hong Kong, China'], IR: ['Iran (Islamic Republic of)', 'Islamic Republic of Iran'], KP: ['North Korea', 'DPRK', "Korea, Democratic People's Republic of", 'Korea, North', "Democratic People's Republic of Korea"],
  KR: ['South Korea', 'Korea, Republic of', 'Korea, South', 'Republic of Korea'], LA: ["Lao People's Democratic Republic", 'Lao PDR'], MD: ['Moldova, Republic of', 'Republic of Moldova'],
  MM: ['Burma', 'Myanmar (Burma)'], MO: ['Macao', 'Macau'], PS: ['Palestinian Territory', 'Palestine, State of', 'West Bank', 'Gaza', 'Gaza Strip'], RU: ['Russian Federation'], SY: ['Syrian Arab Republic'],
  TR: ['Turkey', 'Türkiye', 'Turkiye'], TW: ['Taiwan, Province of China', 'Chinese Taipei'], TZ: ['Tanzania, United Republic of'], US: ['USA', 'U.S.A.', 'United States of America', 'US'],
  VE: ['Venezuela (Bolivarian Republic of)'], VN: ['Viet Nam'], VA: ['Holy See'], MK: ['Macedonia', 'North Macedonia', 'The former Yugoslav Republic of Macedonia'], SZ: ['Swaziland'], CV: ['Cape Verde'],
  KG: ['Kyrgyz Republic'], SK: ['Slovak Republic'], BA: ['Bosnia-Herzegovina'], FM: ['Micronesia, Federated States of'], XK: ['Kosovo'],
};
const COUNTRY = new Map();
{
  const dn = new Intl.DisplayNames(['en'], { type: 'region' });
  for (const c of CODES) { COUNTRY.set(norm(c), c); try { COUNTRY.set(norm(dn.of(c)), c); } catch { /* no name */ } }
  for (const [c, names] of Object.entries(EXTRA)) for (const n of names) COUNTRY.set(norm(n), c);
  COUNTRY.delete('in'); // "IN" is also a word: only the full name India counts
}
/** The ISO code of a country as the lists write it, or null. */
export function countryOf(s) {
  if (!s) return null;
  const n = norm(s);
  if (COUNTRY.has(n)) return COUNTRY.get(n);
  const bare = norm(String(s).replace(/\(.*?\)/g, ''));
  if (COUNTRY.has(bare)) return COUNTRY.get(bare);
  return COUNTRY.get(n.replace(/^the /, '')) ?? null;
}

/** City index from GeoNames dump text: cc -> normalised name -> [name, lat, lon, population]; the largest place wins a name. */
export function gazetteerOf(text) {
  const by = new Map();
  for (const line of text.split('\n')) {
    if (!line) continue;
    const f = line.split('\t');
    const [name, ascii, alt, lat, lon, cc, pop] = [f[1], f[2], f[3], +f[4], +f[5], f[8], +f[14] || 0];
    if (!cc || !Number.isFinite(lat) || !Number.isFinite(lon)) continue;
    let m = by.get(cc); if (!m) by.set(cc, (m = new Map()));
    const place = [ascii || name, Math.round(lat * 1e4) / 1e4, Math.round(lon * 1e4) / 1e4, pop];
    for (const n of new Set([name, ascii, ...(alt ? alt.split(',') : [])])) {
      if (!n || n.length > 40 || !/^[\p{Script=Latin}\d\s.,'’\-()]+$/u.test(n)) continue;
      const k = norm(n);
      if (k.length < 3) continue;
      const had = m.get(k);
      if (!had || had[3] < pop) m.set(k, place);
    }
  }
  return by;
}

const STRIP = /\b(city|province|governorate|oblast|region|district|municipality|prefecture|emirate|island|krai|kray|ostan|shahr)\b/g;
/** The gazetteer place a piece of address text names in a country, or null. */
function cityIn(gaz, cc, text) {
  const m = gaz.get(cc);
  if (!m || !text) return null;
  const n = norm(text).replace(/\b\d+\b/g, ' ').replace(/\s+/g, ' ').trim();
  if (n.length < 3) return null;
  return m.get(n) ?? m.get(n.replace(STRIP, ' ').replace(/\s+/g, ' ').trim()) ?? null;
}

// A part of an address line that names a street, a building or a road, not a town.
const STREETY = /\b(street|str|road|rd|avenue|ave|blvd|boulevard|lane|ul|ulitsa|prospekt|pr|pereulok|sh|shosse|km|building|bldg|floor|fl|no|unit|room|suite|office|tower|block|alley|square|highway|expressway|p o box|po box|box|kuche|khiyaban|khiaban|plaque)\b/;

/** Where one address is: [map country, place] or null. */
export function placeOf(gaz, a) {
  const parts = String(a.fullAddress ?? '').split(/[,;\n]/).map(s => s.trim()).filter(Boolean);
  let cc = countryOf(a.country);
  if (!cc && parts.length > 1) cc = countryOf(parts[parts.length - 1]);
  if (!cc) return null;
  // A Chinese address in Hong Kong or Macau is placed there.
  const ccs = cc === 'CN' ? ['CN', 'HK', 'MO'] : [cc];
  const find = t => { for (const c of ccs) { const p = !t || countryOf(t) === c ? null : cityIn(gaz, c, t); if (p) return [MAP_COUNTRY[c] ?? c, p]; } return null; };
  // The city field when it names a known place; otherwise the largest place named by a part of the line that is not a street.
  for (const t of [a.city, ...(a.city ? String(a.city).split(',') : [])]) { const hit = find(t); if (hit) return hit; }
  let best = null;
  for (const t of [...parts, a.stateOrProvince, ...(a.street ? String(a.street).split(',') : [])]) {
    if (!t || STREETY.test(norm(t))) continue;
    const hit = find(t);
    if (hit && (!best || hit[1][3] > best[1][3])) best = hit;
  }
  return best ?? [MAP_COUNTRY[cc] ?? cc, null];
}

const TYPE = { INDIVIDUAL: 'I', ENTITY: 'E', VESSEL: 'V', AIRCRAFT: 'A' };

/** Places by map country from entity records (an iterable of shard arrays, so a test can pass its own). */
export function placesOf(gaz, shards) {
  const out = new Map();
  const country = cc => { let c = out.get(cc); if (!c) out.set(cc, (c = { records: new Set(), placed: new Set(), places: new Map() })); return c; };
  for (const shard of shards) for (const e of shard) {
    const as = e.addresses ?? [];
    if (!as.length) continue;
    const id = `${e.listSource}/${e.id}`;
    const name = e.primaryName?.fullName ?? e.id, type = TYPE[e.entityType] ?? 'O';
    for (const a of as) {
      const at = placeOf(gaz, a);
      if (!at) continue;
      const [cc, p] = at, c = country(cc);
      c.records.add(id);
      if (!p) continue;
      c.placed.add(id);
      const pk = `${p[1]},${p[2]}`;
      let place = c.places.get(pk); if (!place) c.places.set(pk, (place = { p, parties: new Map() }));
      const party = `${norm(name)}|${type}`;
      let row = place.parties.get(party); if (!row) place.parties.set(party, (row = [name, type, []]));
      if (!row[2].some(([s, i]) => s === e.listSource && i === e.id)) row[2].push([e.listSource, e.id]);
    }
  }
  const countries = {};
  for (const [cc, c] of out) {
    const places = [...c.places.values()].map(({ p, parties }) => {
      const rows = [...parties.values()].sort((a, b) => b[2].length - a[2].length || a[0].localeCompare(b[0]));
      return [p[0], p[1], p[2], rows.length, rows.filter(r => r[1] === 'I').length, rows];
    }).sort((a, b) => b[3] - a[3]);
    countries[cc] = { records: c.records.size, placed: c.placed.size, places };
  }
  return countries;
}

function* shardsIn(dir) {
  const root = join(dir, 'entities');
  for (const src of readdirSync(root).sort()) for (const f of readdirSync(join(root, src)).filter(f => f.endsWith('.json')).sort())
    yield JSON.parse(readFileSync(join(root, src, f), 'utf8'));
}

function main([dir, gazFile]) {
  if (!dir || !gazFile) throw new Error('Usage: node scripts/places.mjs <data dir> <cities1000.txt>');
  const gaz = gazetteerOf(readFileSync(gazFile, 'utf8'));
  const countries = placesOf(gaz, shardsIn(dir));
  const outDir = join(dir, 'places');
  if (existsSync(outDir)) rmSync(outDir, { recursive: true });
  mkdirSync(outDir, { recursive: true });
  const index = {}, generatedAt = new Date().toISOString();
  let records = 0, placed = 0, bytes = 0;
  for (const [cc, c] of Object.entries(countries).sort()) {
    index[cc] = [c.records, c.placed, c.places.length];
    records += c.records; placed += c.placed;
    if (!c.places.length) continue;
    const text = JSON.stringify({ formatVersion: 1, cc, generatedAt, records: c.records, placed: c.placed, places: c.places });
    writeFileSync(join(outDir, `${cc}.json`), text);
    bytes += text.length;
  }
  writeFileSync(join(outDir, 'index.json'), JSON.stringify({ formatVersion: 1, generatedAt, attribution: 'City positions: GeoNames (geonames.org), CC BY 4.0', countries: index }));
  console.log(`${placed} of ${records} records with an address placed at a city (${records ? Math.round((100 * placed) / records) : 0}%), ${Object.keys(index).length} countries, ${(bytes / 1e6).toFixed(1)} MB`);
  for (const cc of ['IR', 'RU', 'CN', 'AE', 'KP', 'SY', 'TR', 'BY', 'VE']) {
    const c = countries[cc];
    if (c) console.log(`  ${cc}: ${c.placed} of ${c.records} placed, ${c.places.length} cities; ${c.places.slice(0, 8).map(p => `${p[0]} ${p[3]}`).join(', ')}`);
  }
}

if (import.meta.url === `file://${process.argv[1]}`) main(process.argv.slice(2));
