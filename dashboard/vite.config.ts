import fs from 'node:fs';
import path from 'node:path';
import { defineConfig, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';

/**
 * Serves snapshot files under /data/ in dev and preview: from SIEVE_DATA_DIR, else from
 * ../snapshot (the default output of `sieve snapshot`), else from the fictional sample/.
 */
function snapshotData(): Plugin {
  const dir = () => [process.env.SIEVE_DATA_DIR, path.resolve(__dirname, '../snapshot'), path.resolve(__dirname, 'sample')]
    .find(d => d && fs.existsSync(path.join(d, 'overview.json')))!;
  const serve = (server: { middlewares: { use: (p: string, h: (req: { url?: string }, res: NodeJS.WritableStream & { setHeader: (k: string, v: string) => void; statusCode: number }, next: () => void) => void) => void } }) =>
    server.middlewares.use('/data', (req, res, next) => {
      const root = dir(), file = path.join(root, decodeURIComponent((req.url ?? '').split('?')[0]));
      if (!file.startsWith(root) || !fs.existsSync(file) || !fs.statSync(file).isFile()) return next();
      res.setHeader('Content-Type', 'application/json');
      fs.createReadStream(file).pipe(res);
    });
  return {
    name: 'sieve-snapshot-data',
    configureServer(server) { console.log(`  snapshot data: ${dir()}`); serve(server); },
    configurePreviewServer(server) { serve(server); },
  };
}

/**
 * The onboarding scan's models and OCR engine, served from the site itself under vendor/ so no
 * image leaves the browser and no third-party CDN is called: served from node_modules in dev and
 * copied into dist/vendor/ on build.
 */
function onboardingAssets(): Plugin {
  const nm = (p: string) => path.resolve(__dirname, 'node_modules', p);
  const files: Record<string, string> = {};
  for (const m of ['tiny_face_detector_model', 'face_landmark_68_model', 'face_recognition_model']) {
    files[`face/${m}-weights_manifest.json`] = nm(`@vladmandic/face-api/model/${m}-weights_manifest.json`);
    files[`face/${m}.bin`] = nm(`@vladmandic/face-api/model/${m}.bin`);
  }
  files['ocr/worker.min.js'] = nm('tesseract.js/dist/worker.min.js');
  for (const v of ['', '-simd', '-relaxedsimd']) files[`ocr/tesseract-core${v}-lstm.wasm.js`] = nm(`tesseract.js-core/tesseract-core${v}-lstm.wasm.js`);
  files['ocr/eng.traineddata.gz'] = nm('@tesseract.js-data/eng/4.0.0_best_int/eng.traineddata.gz');
  const type = (f: string) => (f.endsWith('.js') ? 'text/javascript' : f.endsWith('.json') ? 'application/json' : 'application/octet-stream');
  const serve = (server: { middlewares: { use: (p: string, h: (req: { url?: string }, res: NodeJS.WritableStream & { setHeader: (k: string, v: string) => void }, next: () => void) => void) => void } }) =>
    server.middlewares.use('/vendor', (req, res, next) => {
      const f = files[decodeURIComponent((req.url ?? '').split('?')[0]).replace(/^\//, '')];
      if (!f) return next();
      res.setHeader('Content-Type', type(f));
      fs.createReadStream(f).pipe(res);
    });
  let outDir = 'dist';
  return {
    name: 'sieve-onboarding-assets',
    configResolved(c) { outDir = path.resolve(c.root, c.build.outDir); },
    configureServer(server) { serve(server); },
    configurePreviewServer(server) { serve(server); },
    closeBundle() {
      for (const [to, from] of Object.entries(files)) {
        const dest = path.join(outDir, 'vendor', to);
        fs.mkdirSync(path.dirname(dest), { recursive: true });
        fs.copyFileSync(from, dest);
      }
    },
  };
}

export default defineConfig({
  plugins: [react(), snapshotData(), onboardingAssets()],
  base: './',
  server: { proxy: { '/api': 'http://localhost:8080' } },
});
