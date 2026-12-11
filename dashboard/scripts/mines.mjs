// Fetches the USGS "Global distribution of selected mines, deposits and districts of critical minerals"
// (Labay et al., 2017, doi:10.5066/F7GH9GQR; US government, public domain) from the US Department of Energy's
// NETL map service that hosts it, and writes data/mines.json for the Sanctions watch map.
// The browser can't reach the service, so the nightly build fetches it. A failed fetch leaves no file.
// Usage: node scripts/mines.mjs <data dir> [service layer url]
import { writeFileSync } from 'node:fs';
import { join } from 'node:path';

export const MINES_LAYER = 'https://arcgis.netl.doe.gov/server/rest/services/Hosted/Global_distribution_of_CM_symbolized_by_CM_WFL1/FeatureServer/0';
const FIELDS = 'deposit_name,critical_mineral,deposit_type,latitude,longitude,location';
const PAGE = 1000;

/** Rows of one page of an ArcGIS query: [name, mineral, deposit type, place, lat, lon]. */
export function minesOf(page) {
  const out = [];
  for (const f of page.features ?? []) {
    const a = f.attributes ?? {};
    const lat = Number(a.latitude ?? f.geometry?.y), lon = Number(a.longitude ?? f.geometry?.x);
    if (!a.deposit_name || !Number.isFinite(lat) || !Number.isFinite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) continue;
    out.push([String(a.deposit_name).trim(), String(a.critical_mineral ?? '').trim(), String(a.deposit_type ?? '').trim(), String(a.location ?? '').trim(), Math.round(lat * 1e3) / 1e3, Math.round(lon * 1e3) / 1e3]);
  }
  return out;
}

async function main([dir, layer = MINES_LAYER]) {
  const mines = [];
  for (let offset = 0; offset < 50_000; offset += PAGE) {
    const url = `${layer}/query?where=1%3D1&outFields=${FIELDS}&returnGeometry=false&orderByFields=objectid&resultOffset=${offset}&resultRecordCount=${PAGE}&f=json`;
    const page = await fetch(url, { signal: AbortSignal.timeout(60_000) }).then(r => { if (!r.ok) throw new Error(`HTTP ${r.status}`); return r.json(); });
    if (page.error) throw new Error(page.error.message ?? 'service error');
    mines.push(...minesOf(page));
    if (!page.exceededTransferLimit && (page.features?.length ?? 0) < PAGE) break;
  }
  if (mines.length < 100) throw new Error(`Critical minerals: only ${mines.length} sites read`);
  writeFileSync(join(dir, 'mines.json'), JSON.stringify({
    source: 'USGS, Global distribution of selected mines, deposits and districts of critical minerals (2017)',
    url: 'https://doi.org/10.5066/F7GH9GQR', fetchedAt: new Date().toISOString(), mines,
  }));
  console.log(`${mines.length} critical-mineral sites written to ${join(dir, 'mines.json')}`);
}

if (import.meta.url === `file://${process.argv[1]}`) main(process.argv.slice(2)).catch(e => { console.error(e.message); process.exit(1); });
