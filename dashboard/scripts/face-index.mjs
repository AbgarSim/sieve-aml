#!/usr/bin/env node
// Writes faces.json: face descriptors of the photos that lists publish for listed people (for
// example wanted notices), so the onboarding scan can show a selfie that looks like one as an
// unverified hint. Runs nightly after the snapshot is written, with the same model the browser
// uses (face-api in headless Chromium), so descriptors compare.
//
//   node scripts/face-index.mjs <snapshot dir> [--max 4000] [--minutes 12]
//
// Only published individual records are read; politically exposed persons are never published,
// so their photos are never indexed. Photos are fetched, described and dropped: only the 128
// numbers and the photo's URL are kept.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const here = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const dir = args.find(a => !a.startsWith('--'));
const opt = (k, d) => { const i = args.indexOf(`--${k}`); return i >= 0 ? Number(args[i + 1]) : d; };
const MAX = opt('max', 4000), BUDGET = opt('minutes', 12) * 60_000;
if (!dir) { console.error('usage: face-index.mjs <snapshot dir>'); process.exit(2); }

const SCALE = 0.005;
const UA = 'SieveFaceIndex/1.0 (+https://github.com/AbgarSim/sieve-aml)';
const face = path.join(here, '..', 'node_modules', '@vladmandic', 'face-api');

/** Individuals in the search index that have a photo in their shard record. */
function photos() {
  const index = JSON.parse(fs.readFileSync(path.join(dir, 'search-index.json'), 'utf8'));
  const people = new Map(index.entries.filter(e => e.t === 'I').map(e => [e.k, e]));
  const out = [], seen = new Set();
  const root = path.join(dir, 'entities');
  if (!fs.existsSync(root)) return out;
  for (const source of fs.readdirSync(root)) {
    for (const shard of fs.readdirSync(path.join(root, source))) {
      if (!shard.endsWith('.json')) continue;
      for (const r of JSON.parse(fs.readFileSync(path.join(root, source, shard), 'utf8'))) {
        const e = people.get(`${source}/${r.id}`);
        if (!e || !r.images?.length) continue;
        for (const img of r.images.slice(0, 2)) {
          const u = img.thumbnailUrl ?? img.url;
          if (!u || seen.has(u)) continue;
          seen.add(u);
          out.push({ k: e.k, n: e.n, s: e.s, u });
        }
      }
    }
  }
  return out;
}

async function fetchImage(url) {
  const ctl = new AbortController();
  const t = setTimeout(() => ctl.abort(), 15_000);
  try {
    const r = await fetch(url, { headers: { 'User-Agent': UA }, signal: ctl.signal, redirect: 'follow' });
    const type = r.headers.get('content-type') ?? '';
    if (!r.ok || !type.startsWith('image/')) return null;
    const buf = Buffer.from(await r.arrayBuffer());
    return buf.length > 5_000_000 ? null : `data:${type};base64,${buf.toString('base64')}`;
  } catch { return null; } finally { clearTimeout(t); }
}

const quantize = d => Buffer.from(Int8Array.from(d, v => Math.max(-127, Math.min(127, Math.round(v / SCALE)))).buffer).toString('base64');

const list = photos().slice(0, MAX);
console.log(`Face index: ${list.length} photos of listed people`);
const browser = await chromium.launch();
const page = await browser.newPage();
await page.route('https://face-index.local/**', route => {
  const p = new URL(route.request().url()).pathname;
  if (p === '/') return route.fulfill({ contentType: 'text/html', body: '<!doctype html><html><body></body></html>' });
  const f = p === '/face-api.js' ? path.join(face, 'dist', 'face-api.js') : path.join(face, 'model', path.basename(p));
  return fs.existsSync(f) ? route.fulfill({ path: f }) : route.fulfill({ status: 404 });
});
await page.goto('https://face-index.local/');
await page.addScriptTag({ url: 'https://face-index.local/face-api.js' });
await page.evaluate(async () => {
  const f = globalThis.faceapi;
  await f.tf.ready();
  await Promise.all([f.nets.tinyFaceDetector.loadFromUri('/'), f.nets.faceLandmark68Net.loadFromUri('/'), f.nets.faceRecognitionNet.loadFromUri('/')]);
});

const started = Date.now();
const faces = [];
let fetched = 0, none = 0, several = 0;
for (let i = 0; i < list.length; i += 8) {
  if (Date.now() - started > BUDGET) { console.log(`Face index: time budget reached after ${i} photos`); break; }
  const batch = list.slice(i, i + 8);
  const images = await Promise.all(batch.map(p => fetchImage(p.u)));
  for (let j = 0; j < batch.length; j++) {
    if (!images[j]) continue;
    fetched++;
    const r = await page.evaluate(async src => {
      const f = globalThis.faceapi;
      const img = new Image();
      img.src = src;
      try { await img.decode(); } catch { return { n: 0 }; }
      // The small detector finds a face at one input size and misses it at another: keep the size that finds the most, surest faces
      let best = [];
      for (const inputSize of [416, 320, 608, 224]) {
        const all = await f.detectAllFaces(img, new f.TinyFaceDetectorOptions({ inputSize, scoreThreshold: 0.3 })).withFaceLandmarks().withFaceDescriptors();
        if (all.length > best.length || (all.length === 1 && best.length === 1 && all[0].detection.score > best[0].detection.score)) best = all;
        if (best.length === 1 && best[0].detection.score >= 0.7) break;
      }
      // A photo with several faces cannot say which one is the listed person
      return best.length === 1 ? { n: 1, d: Array.from(best[0].descriptor) } : { n: best.length };
    }, images[j]);
    if (r.n === 1) faces.push({ ...batch[j], d: quantize(r.d) });
    else if (r.n === 0) none++; else several++;
  }
}
await browser.close();

const out = { v: 1, model: 'face-api 1.7.15 tiny_face_detector + face_recognition', scale: SCALE, made: new Date().toISOString(), faces };
fs.writeFileSync(path.join(dir, 'faces.json'), JSON.stringify(out));
console.log(`Face index: ${faces.length} faces from ${fetched} photos fetched (${none} without a face, ${several} with several) in ${Math.round((Date.now() - started) / 1000)} s`);
