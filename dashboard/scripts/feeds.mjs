// Writes RSS 2.0 feeds from the nightly snapshot, so an analyst can follow a country or a sanctions
// program in any feed reader, Teams, Slack or Outlook without visiting the site:
//   feeds/all.xml                 everything
//   feeds/country/<CC>.xml        listings, delistings, enforcement and notices linked to a country
//   feeds/program/<id>.xml        the same for one sanctions regime (ids as in src/data/regimes.ts)
// Usage: node scripts/feeds.mjs <data dir> <out dir> [site url]
import { mkdirSync, readFileSync, writeFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { REGIMES, regimesOf } from '../src/data/regimes.ts';

const MAX_ITEMS = 100;
const DAYS = 30;

const esc = s => String(s ?? '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const rfc822 = d => new Date(d.length === 10 ? d + 'T03:00:00Z' : d).toUTCString();
const read = (dir, f) => (existsSync(join(dir, f)) ? JSON.parse(readFileSync(join(dir, f), 'utf8')) : null);
const recordPath = key => { const i = key.indexOf('/'); return `/entity/${key.slice(0, i)}/${encodeURIComponent(key.slice(i + 1))}`; };

/** Every dated event of the snapshot, newest first, with the countries and regimes it concerns. */
export function eventsOf({ changes, enforcement, sources = {} }, site) {
  const out = [];
  for (const night of changes?.nights ?? []) {
    for (const kind of ['added', 'removed']) {
      for (const r of night.records?.[kind] ?? []) {
        const src = r.k.slice(0, r.k.indexOf('/'));
        const list = sources[src] ?? src;
        out.push({
          guid: `${kind}:${night.date}:${r.k}`, date: night.date, countries: r.c ?? [], regimes: regimesOf(r.p),
          title: `${kind === 'added' ? 'New listing' : 'Delisted'}: ${r.n ?? r.k.slice(r.k.indexOf('/') + 1)} (${list})`,
          text: [kind === 'added' ? `Added to ${list}` : `Removed from ${list}`, r.p?.length ? `programs ${r.p.join(', ')}` : '', r.c?.length ? `countries ${r.c.join(', ')}` : ''].filter(Boolean).join('; ') + '.',
          link: `${site}/#${kind === 'added' ? recordPath(r.k) : '/changes'}`, category: kind === 'added' ? 'New listing' : 'Delisting',
        });
      }
    }
  }
  for (const a of enforcement?.actions ?? []) {
    out.push({
      guid: 'enf:' + a.id, date: a.date, countries: a.targets ?? [], regimes: regimesOf(a.programs),
      title: `${a.source} enforcement: ${a.party ?? a.kind.replace(/_/g, ' ').toLowerCase()}${a.amount ? ` (${a.amount.toLocaleString('en-US')} ${a.currency})` : ''}`,
      text: a.summary ?? (a.programs?.length ? `Programs: ${a.programs.join(', ')}.` : ''), link: a.url, category: 'Enforcement',
    });
  }
  for (const n of enforcement?.notices ?? []) {
    const who = { FINCEN: 'FinCEN' }[n.source] ?? n.source;
    out.push({ guid: 'notice:' + n.url, date: n.date, countries: n.targets ?? [], regimes: regimesOf(n.programs), title: `${who}: ${n.title}`, text: n.title, link: n.url, category: 'Regulator notice' });
  }
  return out.sort((a, b) => b.date.localeCompare(a.date) || a.guid.localeCompare(b.guid));
}

export function rss({ title, description, link, self, items }) {
  const body = items.slice(0, MAX_ITEMS).map(e => `    <item>
      <title>${esc(e.title)}</title>
      <link>${esc(e.link)}</link>
      <guid isPermaLink="false">${esc(e.guid)}</guid>
      <pubDate>${rfc822(e.date)}</pubDate>
      <category>${esc(e.category)}</category>
      <description>${esc(e.text)}</description>
    </item>`).join('\n');
  return `<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:atom="http://www.w3.org/2005/Atom">
  <channel>
    <title>${esc(title)}</title>
    <link>${esc(link)}</link>
    <atom:link href="${esc(self)}" rel="self" type="application/rss+xml"/>
    <description>${esc(description)}</description>
    <language>en</language>
    <ttl>720</ttl>
${body}
  </channel>
</rss>
`;
}

/** Writes the feeds and returns how many were written. */
export function writeFeeds(dataDir, outDir, site = 'https://sieveaml.org') {
  const changes = read(dataDir, 'changes.json'), enforcement = read(dataDir, 'enforcement.json'), srcs = read(dataDir, 'sources.json');
  const sources = Object.fromEntries((srcs?.sources ?? []).map(s => [s.source, s.displayName ?? s.source]));
  const all = eventsOf({ changes, enforcement, sources }, site);
  const latest = all[0]?.date ?? new Date().toISOString().slice(0, 10);
  const cutoff = new Date(Date.parse(latest) - DAYS * 86_400_000).toISOString().slice(0, 10);
  const recent = all.filter(e => e.date > cutoff);
  const base = `${site}/feeds`;
  mkdirSync(join(outDir, 'country'), { recursive: true });
  mkdirSync(join(outDir, 'program'), { recursive: true });
  let n = 0;
  const put = (path, feed) => { writeFileSync(join(outDir, path), rss(feed)); n++; };
  put('all.xml', { title: 'Sieve: sanctions changes', description: 'New listings, delistings, enforcement actions and regulator notices from the nightly snapshot of official sanctions lists.', link: `${site}/#/`, self: `${base}/all.xml`, items: recent });
  // Every country the lists link to gets a feed, even a quiet one, so a subscription never breaks.
  const ccs = new Set([...Object.keys(read(dataDir, 'countries.json')?.countries ?? {}), ...recent.flatMap(e => e.countries)].filter(c => /^[A-Z]{2}$/.test(c)));
  for (const cc of ccs) {
    put(`country/${cc}.xml`, { title: `Sieve: sanctions changes linked to ${cc}`, description: `Listings, delistings, enforcement actions and regulator notices linked to ${cc}, from the nightly snapshot.`, link: `${site}/#/?country=${cc}`, self: `${base}/country/${cc}.xml`, items: recent.filter(e => e.countries.includes(cc)) });
  }
  for (const g of REGIMES) {
    put(`program/${g.id}.xml`, { title: `Sieve: ${g.label} sanctions`, description: `Listings, delistings, enforcement actions and regulator notices under ${g.label} programs, from the nightly snapshot.`, link: `${site}/#/?program=${g.id}`, self: `${base}/program/${g.id}.xml`, items: recent.filter(e => e.regimes.includes(g.id)) });
  }
  return n;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const [dataDir, outDir, site] = process.argv.slice(2);
  if (!dataDir || !outDir) { console.error('Usage: node scripts/feeds.mjs <data dir> <out dir> [site url]'); process.exit(2); }
  console.log(`${writeFeeds(dataDir, outDir, site)} RSS feeds written to ${outDir}`);
}
