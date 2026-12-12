// Posts the latest night's sanctions changes to Bluesky, Mastodon and Telegram, with the Sanctions watch share
// picture, so people can follow Sieve where they already read. Each network is optional: one whose secrets
// are not set is skipped.
//   Bluesky   BLUESKY_HANDLE, BLUESKY_APP_PASSWORD (an app password, not the account password), BLUESKY_SERVICE (default https://bsky.social)
//   Mastodon  MASTODON_URL (the server, e.g. https://mastodon.social), MASTODON_TOKEN (write:statuses and write:media)
//   Telegram  TELEGRAM_BOT_TOKEN, TELEGRAM_CHAT_ID (a channel such as @sieveaml, the bot an admin of it)
// A night is posted once: the site keeps data/posted.json with the last night posted, and the run carries it forward.
// Nights with no new listing and no delisting, and nights older than two days, are not posted.
// Usage: node scripts/post-night.mjs <dist dir> [site] [--dry-run]
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const MAX_AGE_DAYS = 2;
/** Where an authority is shown as in a post: the UK by its common name, not its ISO code. */
const SHORT = { GB: 'UK' };
const region = new Intl.DisplayNames(['en'], { type: 'region' });
const country = cc => { try { return region.of(cc) ?? cc; } catch { return cc; } };
const fmt = n => n.toLocaleString('en-US');
const dayOf = d => new Date(d + 'T12:00:00Z').toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' });
const read = f => (existsSync(f) ? JSON.parse(readFileSync(f, 'utf8')) : null);
const sorted = o => Object.entries(o).sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));

/** The newest night and what to say about it, or null when there is nothing worth a post. */
export function postOf({ changes, sources }, site, now = new Date()) {
  const night = [...(changes?.nights ?? [])].sort((a, b) => b.date.localeCompare(a.date))[0];
  if (!night) return null;
  if (Date.parse(now.toISOString().slice(0, 10)) - Date.parse(night.date) > MAX_AGE_DAYS * 86_400_000) return null;
  const jur = Object.fromEntries((sources?.sources ?? []).map(s => [s.source, s.jurisdiction]));
  const suspect = new Set(night.suspect ?? []);
  // Removals from a list that lost most of its records are a failed download, not delistings (as on the Watch page)
  const removed = night.removed - Object.entries(night.bySource ?? {}).filter(([s]) => suspect.has(s)).reduce((n, [, c]) => n + c[1], 0);
  const added = night.added;
  if (added + removed <= 0) return null;

  const byAuthority = {};
  for (const [src, [a]] of Object.entries(night.bySource ?? {})) if (a > 0) { const j = jur[src] ?? src; byAuthority[SHORT[j] ?? j] = (byAuthority[SHORT[j] ?? j] ?? 0) + a; }
  const byCountry = {};
  for (const r of night.records?.added ?? []) for (const c of new Set(r.c ?? [])) byCountry[c] = (byCountry[c] ?? 0) + 1;
  const lists = Object.values(night.bySource ?? {}).filter(([a, r]) => a > 0 || r > 0).length;
  const failed = (sources?.sources ?? []).filter(s => s.status === 'FAILED' || s.status === 'STALE').map(s => s.displayName ?? s.source);

  const link = `${site}/v/watch.html`;
  const head = `Sanctions lists, ${dayOf(night.date)}: ${fmt(added)} new listing${added === 1 ? '' : 's'}`
    + (removed > 0 ? ` and ${fmt(removed)} delisting${removed === 1 ? '' : 's'}` : '') + ` on ${lists} list${lists === 1 ? '' : 's'}.`;
  const by = sorted(byAuthority).slice(0, 5).map(([a, n]) => `${a} ${fmt(n)}`).join(' · ');
  const to = sorted(byCountry).slice(0, 4).map(([c, n]) => `${country(c)} ${fmt(n)}`).join(' · ');
  const lines = [head, by && `New by: ${by}`, to && `Linked to: ${to}`];
  const note = failed.length ? `Not read tonight: ${failed.slice(0, 3).join(', ')}${failed.length > 3 ? ` +${failed.length - 3}` : ''}` : '';
  // Bluesky allows 300 characters: keep the headline and the link, drop the failed-lists note, then countries, then authorities
  const fit = max => {
    const parts = [...lines, note].filter(Boolean);
    while (parts.length > 1 && [...parts, link].join('\n').length > max) parts.pop();
    return [...parts, link].join('\n');
  };
  const alt = `Sieve's sanctions map for ${dayOf(night.date)}: lines from each authority to the countries its new listings are linked to.`;
  return { date: night.date, added, removed, link, alt, short: fit(300), long: fit(1000) };
}

async function ok(res, what) {
  if (res.ok) return res.json();
  throw new Error(`${what}: HTTP ${res.status} ${(await res.text()).slice(0, 200)}`);
}

async function bluesky(post, image, env) {
  const service = (env.BLUESKY_SERVICE || 'https://bsky.social').replace(/\/$/, '');
  const session = await ok(await fetch(`${service}/xrpc/com.atproto.server.createSession`, {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ identifier: env.BLUESKY_HANDLE, password: env.BLUESKY_APP_PASSWORD }),
  }), 'Bluesky sign-in');
  const auth = { authorization: `Bearer ${session.accessJwt}` };
  const { blob } = await ok(await fetch(`${service}/xrpc/com.atproto.repo.uploadBlob`, { method: 'POST', headers: { ...auth, 'content-type': image.type }, body: image.bytes }), 'Bluesky upload');
  // A link is only clickable with a facet: its position in UTF-8 bytes
  const enc = new TextEncoder(), start = enc.encode(post.short.slice(0, post.short.lastIndexOf(post.link))).length;
  const record = {
    $type: 'app.bsky.feed.post', text: post.short, createdAt: new Date().toISOString(), langs: ['en'],
    facets: [{ index: { byteStart: start, byteEnd: start + enc.encode(post.link).length }, features: [{ $type: 'app.bsky.richtext.facet#link', uri: post.link }] }],
    embed: { $type: 'app.bsky.embed.images', images: [{ alt: post.alt, image: blob, aspectRatio: { width: 1200, height: 630 } }] },
  };
  const r = await ok(await fetch(`${service}/xrpc/com.atproto.repo.createRecord`, {
    method: 'POST', headers: { ...auth, 'content-type': 'application/json' }, body: JSON.stringify({ repo: session.did, collection: 'app.bsky.feed.post', record }),
  }), 'Bluesky post');
  return r.uri;
}

async function mastodon(post, image, env) {
  const base = env.MASTODON_URL.replace(/\/$/, ''), auth = { authorization: `Bearer ${env.MASTODON_TOKEN}` };
  const form = new FormData();
  form.append('file', new Blob([image.bytes], { type: image.type }), image.name);
  form.append('description', post.alt);
  const media = await ok(await fetch(`${base}/api/v2/media`, { method: 'POST', headers: auth, body: form }), 'Mastodon upload');
  const r = await ok(await fetch(`${base}/api/v1/statuses`, {
    method: 'POST', headers: { ...auth, 'content-type': 'application/json', 'idempotency-key': `sieve-${post.date}` },
    body: JSON.stringify({ status: post.long, media_ids: [media.id], language: 'en' }),
  }), 'Mastodon post');
  return r.url;
}

async function telegram(post, image, env) {
  const form = new FormData();
  form.append('chat_id', env.TELEGRAM_CHAT_ID);
  form.append('caption', post.long);
  form.append('photo', new Blob([image.bytes], { type: image.type }), image.name);
  const r = await ok(await fetch(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/sendPhoto`, { method: 'POST', body: form }), 'Telegram post');
  return `message ${r.result?.message_id}`;
}

export const NETWORKS = [
  { name: 'Bluesky', needs: ['BLUESKY_HANDLE', 'BLUESKY_APP_PASSWORD'], send: bluesky },
  { name: 'Mastodon', needs: ['MASTODON_URL', 'MASTODON_TOKEN'], send: mastodon },
  { name: 'Telegram', needs: ['TELEGRAM_BOT_TOKEN', 'TELEGRAM_CHAT_ID'], send: telegram },
];

/** The last night posted, from the live site, so a second run the same day does not post again. */
async function lastPosted(site) {
  try { const r = await fetch(`${site}/data/posted.json`); return r.ok ? await r.json() : null; } catch { return null; }
}

export async function run(dist, site, { dryRun = false, env = process.env, now = new Date() } = {}) {
  const data = join(dist, 'data');
  const post = postOf({ changes: read(join(data, 'changes.json')), sources: read(join(data, 'sources.json')) }, site, now);
  const prev = dryRun ? null : await lastPosted(site);
  const keep = rec => rec && writeFileSync(join(data, 'posted.json'), JSON.stringify(rec));
  if (!post) { console.log('Nothing to post: no new listing or delisting on a recent night'); keep(prev); return null; }
  if (dryRun) { console.log(`--- short (${post.short.length} characters)\n${post.short}\n--- long\n${post.long}`); return post; }
  if (prev?.date >= post.date) { console.log(`Night ${post.date} was already posted`); keep(prev); return null; }
  const file = existsSync(join(dist, 'og-image.jpg')) ? 'og-image.jpg' : 'share/watch.png';
  const image = { bytes: readFileSync(join(dist, file)), type: file.endsWith('.jpg') ? 'image/jpeg' : 'image/png', name: file.split('/').pop() };
  const done = {};
  for (const n of NETWORKS) {
    if (!n.needs.every(k => env[k])) { console.log(`${n.name}: not set up, skipped`); continue; }
    try { done[n.name] = await n.send(post, image, env); console.log(`${n.name}: posted ${done[n.name]}`); } catch (e) { console.log(`${n.name}: ${e.message}`); }
  }
  keep(Object.keys(done).length ? { date: post.date, at: now.toISOString(), networks: Object.keys(done) } : prev);
  return done;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const args = process.argv.slice(2), dryRun = args.includes('--dry-run'), [dist, site = 'https://sieveaml.org'] = args.filter(a => a !== '--dry-run');
  if (!dist) { console.error('Usage: node scripts/post-night.mjs <dist dir> [site] [--dry-run]'); process.exit(2); }
  await run(dist, site.replace(/\/$/, ''), { dryRun });
}
