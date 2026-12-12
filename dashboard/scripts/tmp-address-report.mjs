// TEMP: address coverage report for the map investigation. Not for merge.
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
const dir = process.argv[2], root = join(dir, 'entities');
const inc = (o, k, n = 1) => { o[k] = (o[k] ?? 0) + n; };
const tot = { records: 0, withAddr: 0, withCity: 0, withStreet: 0, withPostal: 0, fullOnly: 0, addrs: 0 };
const byCc = {}, cities = {}, ccCities = {}, perList = {};
const FOCUS = ['IR', 'RU', 'CN', 'AE', 'KP', 'SY', 'TR', 'HK', 'BY', 'VE'];
const samples = {};
for (const src of readdirSync(root).sort()) for (const f of readdirSync(join(root, src)).filter(f => f.endsWith('.json'))) {
  for (const e of JSON.parse(readFileSync(join(root, src, f), 'utf8'))) {
    if (!(e.topics ?? []).includes('SANCTION')) continue;
    tot.records++;
    const as = e.addresses ?? [];
    const pl = (perList[src] ??= { records: 0, withAddr: 0, withCity: 0, withStreet: 0 }); pl.records++;
    if (!as.length) continue;
    tot.withAddr++; pl.withAddr++; tot.addrs += as.length;
    const hasCity = as.some(a => a.city), hasStreet = as.some(a => a.street), hasPostal = as.some(a => a.postalCode);
    if (hasCity) { tot.withCity++; pl.withCity++; } if (hasStreet) { tot.withStreet++; pl.withStreet++; } if (hasPostal) tot.withPostal++;
    if (as.every(a => !a.city && !a.street && a.fullAddress)) tot.fullOnly++;
    for (const a of as) {
      const cc = a.country || '??';
      const c = (byCc[cc] ??= { addrs: 0, city: 0, street: 0, fullOnly: 0 }); c.addrs++;
      if (a.city) { c.city++; inc(cities, cc); const k = cc + '|' + a.city.trim().toLowerCase(); inc(ccCities, k); }
      if (a.street) c.street++;
      if (!a.city && !a.street && a.fullAddress) c.fullOnly++;
      if (FOCUS.includes(cc) && (samples[cc] ??= []).length < 6 && (!a.city || Math.random() < 0.05)) samples[cc].push([src, a.street ?? '', a.city ?? '', a.fullAddress ?? ''].map(s => String(s).slice(0, 80)).join(' | '));
    }
  }
}
console.log('TOTALS', JSON.stringify(tot));
console.log('LISTS (records, withAddr, withCity, withStreet)');
for (const [s, v] of Object.entries(perList).sort((a, b) => b[1].records - a[1].records)) console.log(' ', s, v.records, v.withAddr, v.withCity, v.withStreet);
console.log('COUNTRIES top 25 by addresses (addrs, city, street, fullOnly)');
for (const [cc, v] of Object.entries(byCc).sort((a, b) => b[1].addrs - a[1].addrs).slice(0, 25)) console.log(' ', cc, v.addrs, v.city, v.street, v.fullOnly);
const distinct = Object.keys(ccCities).length;
console.log('DISTINCT country|city pairs', distinct);
for (const cc of FOCUS) {
  const top = Object.entries(ccCities).filter(([k]) => k.startsWith(cc + '|')).sort((a, b) => b[1] - a[1]);
  console.log(`CITIES ${cc} distinct ${top.length}:`, top.slice(0, 30).map(([k, n]) => `${k.slice(3)}=${n}`).join('; '));
  console.log(`SAMPLES ${cc}:`); (samples[cc] ?? []).forEach(s => console.log('   ', s));
}
