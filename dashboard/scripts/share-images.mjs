// Share images of the Sanctions watch, rebuilt nightly from the built site.
//
//   node scripts/share-images.mjs <dist dir> [site url]
//
// Serves the built site from <dist dir>, opens the watch's plain view and each story view in Chromium
// and writes, for link previews and the README:
//   share/<id>.png   1200x630 picture of the view (the plain view is taken while its opening lines are drawn)
//   share/hero.png   1600x900 at 2x of the plain view, for the README
//   v/<id>.html      a small page with the view's title, description and picture for link previews,
//                    which sends the reader on to the view itself
//   og-image.jpg     the plain view, the site's own link preview (replaces the hand-made one)
// The story views mirror PRESETS in src/pages/Watch.tsx; keep the two in step.
import { createServer } from 'node:http';
import { readFile, mkdir, writeFile, stat } from 'node:fs/promises';
import { extname, join, normalize } from 'node:path';
import { chromium } from 'playwright';

const [dist, site = 'https://sieveaml.org'] = process.argv.slice(2);
if (!dist) { console.error('usage: share-images.mjs <dist dir> [site url]'); process.exit(2); }

export const VIEWS = [
  { id: 'watch', query: '', title: 'Sanctions watch: who was listed, by whom, where', text: 'The latest sanctions listings from 40+ official lists, drawn from each authority to the countries they concern. Free and open source, rebuilt every night.' },
  { id: 'russia-oil', query: 'program=russia&shade=flags&layers=added,enforcement,notices,flagarcs,corridors,chokepoints,sts&win=90', title: 'Russia oil: shadow fleet flags, diversion corridors, chokepoints', text: 'Russia program listings and enforcement, countries shaded by the flags listed vessels fly, with official diversion corridors and ship-to-ship transfer areas.' },
  { id: 'russia', query: 'program=russia&shade=risk', title: 'Russia sanctions: listings, enforcement and notices', text: 'Russia program listings, enforcement actions and regulator notices, countries shaded by official AML country risk lists.' },
  { id: 'iran-fleet', query: 'program=iran&shade=flags&layers=added,removed,enforcement,news,notices,flagarcs,chokepoints,sts&win=90', title: 'Iran shadow fleet: flags, chokepoints and transfer areas', text: 'Iran program listings, enforcement and news, countries shaded by the flags listed vessels fly, with chokepoints and ship-to-ship transfer areas.' },
  { id: 'export', query: 'shade=export&layers=enforcement,notices&win=90', title: 'Export controls by country', text: 'Entities on export-control lists by country, with enforcement actions and regulator notices.' },
  { id: 'ownership', query: 'shade=owners&layers=added,enforcement', title: 'Ownership 50%: companies sanctioned parties own', text: 'Companies that sanctioned parties own, as the lists state it, by country.' },
];

// The year in review, a page of its own (#/review): last year in January, as the page itself shows
const now = new Date();
const reviewYear = now.getUTCMonth() === 0 ? now.getUTCFullYear() - 1 : now.getUTCFullYear();
export const PAGES = [
  { id: 'review', path: 'review', ready: '.rv-hud h1', wait: 3600, title: `Sanctions ${reviewYear} in review`, text: `Every new sanctions listing of ${reviewYear} on one map: who listed whom, where they point, the biggest days and the largest penalties. Free and open source.` },
];

const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg', '.woff2': 'font/woff2', '.gz': 'application/gzip', '.xml': 'application/xml' };
const esc = s => s.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;');

async function serve(root) {
  const server = createServer(async (req, res) => {
    let p = normalize(decodeURIComponent(new URL(req.url, 'http://x').pathname)).replace(/^(\.\.[/\\])+/, '');
    if (p.endsWith('/')) p += 'index.html';
    const file = join(root, p);
    try {
      if (!(await stat(file)).isFile()) throw new Error();
      res.writeHead(200, { 'content-type': TYPES[extname(file)] ?? 'application/octet-stream' });
      res.end(await readFile(file));
    } catch { res.writeHead(404); res.end(); }
  });
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  return { server, url: `http://127.0.0.1:${server.address().port}/` };
}

const { server, url } = await serve(dist);
const browser = await chromium.launch();
await mkdir(join(dist, 'share'), { recursive: true });
await mkdir(join(dist, 'v'), { recursive: true });
let written = 0;
try {
  for (const v of [...VIEWS, ...PAGES]) {
    const route = v.path ?? (v.query ? '?' + v.query : '');
    try {
      const shots = v.id === 'watch'
        ? [[`share/${v.id}.png`, 1200, 630, 1], ['og-image.jpg', 1200, 630, 1], ['share/hero.png', 1600, 900, 2]]
        : [[`share/${v.id}.png`, 1200, 630, 1]];
      for (const [out, width, height, scale] of shots) {
        const page = await browser.newPage({ viewport: { width, height }, deviceScaleFactor: scale, colorScheme: 'dark' });
        await page.addInitScript(() => localStorage.setItem('sieve-theme', 'dark'));
        await page.goto(url + '#/' + route, { waitUntil: 'networkidle', timeout: 60_000 });
        await page.waitForSelector(v.ready ?? '.watch-headline b', { timeout: 30_000 });
        // The plain view: wait for the opening lines to be drawn; story views: let lazy layers load and draw.
        if (v.id === 'watch') await page.waitForSelector('.watch-intro', { timeout: 10_000 }).then(() => page.waitForTimeout(3200), () => page.waitForTimeout(1500));
        else await page.waitForTimeout(v.wait ?? 2500);
        await page.screenshot({ path: join(dist, out), type: out.endsWith('.jpg') ? 'jpeg' : 'png', quality: out.endsWith('.jpg') ? 88 : undefined });
        await page.close();
      }
      const target = `${site}/#/${route}`;
      await writeFile(join(dist, 'v', v.id + '.html'), `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<title>${esc(v.title)} · Sieve</title>
<meta name="description" content="${esc(v.text)}">
<meta property="og:type" content="website"><meta property="og:site_name" content="Sieve">
<meta property="og:url" content="${site}/v/${v.id}.html">
<meta property="og:title" content="${esc(v.title)}"><meta property="og:description" content="${esc(v.text)}">
<meta property="og:image" content="${site}/share/${v.id}.png"><meta property="og:image:width" content="1200"><meta property="og:image:height" content="630">
<meta name="twitter:card" content="summary_large_image"><meta name="twitter:title" content="${esc(v.title)}">
<meta name="twitter:description" content="${esc(v.text)}"><meta name="twitter:image" content="${site}/share/${v.id}.png">
<link rel="canonical" href="${site}/">
<meta http-equiv="refresh" content="0; url=${esc(target)}">
</head><body><p><a href="${esc(target)}">${esc(v.title)}</a></p></body></html>
`);
      written++;
    } catch (e) {
      // A page of its own (the review) may have no data tonight; the map views must not fail quietly
      if (!v.path) throw e;
      console.log(`No share picture of ${v.id}: ${e.message.split('\n')[0]}`);
    }
  }
} finally {
  await browser.close();
  server.close();
}
console.log(`${written} share views written`);
