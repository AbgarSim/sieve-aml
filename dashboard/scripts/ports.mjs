// Fetches the World Port Index (NGA Pub. 150, a US government publication in the public domain) and writes
// data/ports.json for the Sanctions watch map: one row per port with its name, country, position and harbour size.
// The site can't reach NGA from the browser, so the nightly build fetches it. A failed fetch leaves no file,
// and the map says the layer is unavailable.
// Usage: node scripts/ports.mjs <data dir> [csv url or file]
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

export const WPI_URL = 'https://msi.nga.mil/api/publications/download?key=16694622/SFH00000/UpdatedPub150.csv&type=download';
const SIZES = { L: 'L', LARGE: 'L', M: 'M', MEDIUM: 'M', S: 'S', SMALL: 'S', V: 'V', 'VERY SMALL': 'V' };

/** Splits CSV text into rows, with quoted fields that may hold commas, quotes and line breaks. */
export function csvRows(text) {
  const rows = []; let row = [], f = '', q = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (q) { if (c === '"') { if (text[i + 1] === '"') { f += '"'; i++; } else q = false; } else f += c; }
    else if (c === '"') q = true;
    else if (c === ',') { row.push(f); f = ''; }
    else if (c === '\n' || c === '\r') { if (c === '\r' && text[i + 1] === '\n') i++; row.push(f); rows.push(row); row = []; f = ''; }
    else f += c;
  }
  if (f || row.length) { row.push(f); rows.push(row); }
  return rows.filter(r => r.some(x => x.trim()));
}

/** A decimal degree, or "36 50N"-style degrees and minutes. */
const degrees = v => {
  const s = String(v ?? '').trim();
  if (/^-?\d+(\.\d+)?$/.test(s)) return Number(s);
  const m = s.match(/^(\d+)[°\s-]+(\d+(?:\.\d+)?)?'?\s*([NSEW])$/i);
  if (!m) return NaN;
  const d = Number(m[1]) + Number(m[2] ?? 0) / 60;
  return /[SW]/i.test(m[3]) ? -d : d;
};

/** The ports of the index: [name, country, lat, lon, harbour size L/M/S/V]. Columns are found by their names. */
export function portsOf(text) {
  const [head, ...rows] = csvRows(text.replace(/^﻿/, ''));
  const col = re => head.findIndex(h => re.test(h.trim()));
  const name = col(/^main port name$|^port name$|^main_port_$/i), country = col(/^country( code| name)?$|^countrycode$/i);
  const lat = col(/^latitude$/i), lon = col(/^longitude$/i), size = col(/^harbou?r size$|^harbor_siz$/i);
  if (name < 0 || lat < 0 || lon < 0) throw new Error('World Port Index: columns not found in ' + head.join(','));
  const out = [];
  for (const r of rows) {
    const y = degrees(r[lat]), x = degrees(r[lon]);
    if (!r[name]?.trim() || !Number.isFinite(y) || !Number.isFinite(x) || Math.abs(y) > 90 || Math.abs(x) > 180) continue;
    out.push([r[name].trim(), country >= 0 ? (r[country] ?? '').trim() : '', Math.round(y * 1e3) / 1e3, Math.round(x * 1e3) / 1e3, SIZES[(r[size] ?? '').trim().toUpperCase()] ?? '']);
  }
  return out;
}

async function main([dir, from = WPI_URL]) {
  const text = /^https?:/.test(from)
    ? await fetch(from, { signal: AbortSignal.timeout(60_000) }).then(r => { if (!r.ok) throw new Error(`HTTP ${r.status}`); return r.text(); })
    : readFileSync(from, 'utf8');
  const ports = portsOf(text);
  if (ports.length < 1000) throw new Error(`World Port Index: only ${ports.length} ports read`);
  writeFileSync(join(dir, 'ports.json'), JSON.stringify({ source: 'World Port Index (NGA Pub. 150)', url: 'https://msi.nga.mil/Publications/WPI', fetchedAt: new Date().toISOString(), ports }));
  console.log(`${ports.length} ports written to ${join(dir, 'ports.json')}`);
}

if (import.meta.url === `file://${process.argv[1]}`) main(process.argv.slice(2)).catch(e => { console.error(e.message); process.exit(1); });
