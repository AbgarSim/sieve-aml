// The built-in identity provider: reads documents and compares faces entirely in the browser.
// Models and the OCR engine are served from the site itself (vendor/), so no image or face
// leaves the device. Libraries load only when a scan starts.
import type { DocumentReading, FaceComparison, FaceSample, IdentityProvider, LivenessResult } from './types';
import { findMrz } from './mrz';
import { parseAamva } from './aamva';

type FaceApi = typeof import('@vladmandic/face-api');
type Worker = import('tesseract.js').Worker;

const asset = (p: string) => new URL(`vendor/${p}`, document.baseURI).href;

let faceApi: Promise<FaceApi> | null = null;
/** Loads face-api and its three models (detector 190 KB, landmarks 350 KB, recognition 6.2 MB) once. */
function loadFaceApi(): Promise<FaceApi> {
  faceApi ??= (async () => {
    const f = await import('@vladmandic/face-api');
    await (f.tf as unknown as { ready?: () => Promise<void> }).ready?.();
    const base = asset('face');
    await Promise.all([f.nets.tinyFaceDetector.loadFromUri(base), f.nets.faceLandmark68Net.loadFromUri(base), f.nets.faceRecognitionNet.loadFromUri(base)]);
    return f;
  })().catch(e => { faceApi = null; throw e; });
  return faceApi;
}

let ocr: Promise<Worker> | null = null;
/** Starts one Tesseract worker for MRZ text: capitals, digits and the filler only. */
function loadOcr(): Promise<Worker> {
  ocr ??= (async () => {
    const { createWorker, PSM } = await import('tesseract.js');
    const w = await createWorker('eng', 1, { workerPath: asset('ocr/worker.min.js'), corePath: asset('ocr/'), langPath: asset('ocr'), gzip: true });
    await w.setParameters({ tessedit_char_whitelist: 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789<', tessedit_pageseg_mode: PSM.SINGLE_BLOCK, preserve_interword_spaces: '0' });
    return w;
  })().catch(e => { ocr = null; throw e; });
  return ocr;
}

/** Starts loading the libraries early, while the person reads the first step. */
export function warmUp(): void { void loadFaceApi().catch(() => undefined); }

/** A band of the image, scaled to a width OCR reads well, in grey with stretched contrast. */
function band(src: HTMLCanvasElement, top: number, height: number): HTMLCanvasElement {
  const w = 1600, sy = Math.round(src.height * top), sh = Math.round(src.height * height);
  const h = Math.round((sh / src.width) * w);
  const c = document.createElement('canvas'); c.width = w; c.height = h;
  const g = c.getContext('2d', { willReadFrequently: true })!;
  g.drawImage(src, 0, sy, src.width, sh, 0, 0, w, h);
  const img = g.getImageData(0, 0, w, h), d = img.data;
  let lo = 255, hi = 0;
  for (let i = 0; i < d.length; i += 4) { const v = (d[i] * 299 + d[i + 1] * 587 + d[i + 2] * 114) / 1000; d[i] = v; if (v < lo) lo = v; if (v > hi) hi = v; }
  const k = 255 / Math.max(1, hi - lo);
  for (let i = 0; i < d.length; i += 4) { const v = (d[i] - lo) * k; d[i] = d[i + 1] = d[i + 2] = v; }
  g.putImageData(img, 0, 0);
  return c;
}

function rotate180(src: HTMLCanvasElement): HTMLCanvasElement {
  const c = document.createElement('canvas'); c.width = src.width; c.height = src.height;
  const g = c.getContext('2d')!; g.translate(c.width, c.height); g.rotate(Math.PI); g.drawImage(src, 0, 0);
  return c;
}

async function readBarcode(image: HTMLCanvasElement): Promise<DocumentReading | undefined> {
  const BD = (globalThis as unknown as { BarcodeDetector?: new (o: { formats: string[] }) => { detect(i: CanvasImageSource): Promise<{ rawValue: string }[]> } }).BarcodeDetector;
  if (!BD) return undefined;
  try {
    const codes = await new BD({ formats: ['pdf417'] }).detect(image);
    for (const code of codes) {
      const r = parseAamva(code.rawValue);
      if (r) return { method: 'barcode', documentType: 'Driving licence or ID card', surname: r.surname, givenNames: r.givenNames, documentNumber: r.documentNumber, nationality: r.country, issuer: r.issuer, dateOfBirth: r.dateOfBirth, expiryDate: r.expiryDate, sex: r.sex, address: r.address, checks: [], raw: code.rawValue };
    }
  } catch { /* no barcode support for this format here */ }
  return undefined;
}

async function readMrz(image: HTMLCanvasElement, onProgress?: (m: string) => void): Promise<DocumentReading | undefined> {
  onProgress?.('Loading the text reader…');
  const w = await loadOcr();
  // The zone sits at the bottom of a passport page and of an ID card's back; try that first, then the whole image, then upside down
  const tries: [string, HTMLCanvasElement][] = [['bottom of the page', band(image, 0.55, 0.45)], ['whole page', band(image, 0, 1)], ['page upside down', band(rotate180(image), 0.55, 0.45)]];
  let best: ReturnType<typeof findMrz>;
  for (const [where, c] of tries) {
    onProgress?.(`Reading the machine-readable zone (${where})…`);
    const { data } = await w.recognize(c);
    const r = findMrz(data.text);
    if (r && (!best || r.checks.filter(x => x.ok).length > best.checks.filter(x => x.ok).length)) best = r;
    if (best?.valid) break;
  }
  if (!best) return undefined;
  const KIND: Record<string, string> = { P: 'Passport', I: 'Identity card', A: 'Identity card', C: 'Identity card', V: 'Visa' };
  return {
    method: 'mrz', documentType: KIND[best.documentType[0]] ?? best.documentType, surname: best.surname, givenNames: best.givenNames, documentNumber: best.documentNumber,
    nationality: best.nationalityIso, issuer: best.issuerIso ?? best.issuer, dateOfBirth: best.dateOfBirth, expiryDate: best.expiryDate, sex: best.sex,
    checks: best.checks.map(c => ({ label: `${c.field[0].toUpperCase()}${c.field.slice(1)} check digit`, ok: c.ok })), raw: best.lines.join('\n'),
  };
}

function crop(src: HTMLCanvasElement | HTMLVideoElement, box: { x: number; y: number; width: number; height: number }): string {
  const c = document.createElement('canvas'); c.width = c.height = 112;
  const pad = box.width * 0.25, s = Math.max(box.width, box.height) + pad * 2;
  c.getContext('2d')!.drawImage(src, box.x + box.width / 2 - s / 2, box.y + box.height / 2 - s / 2, s, s, 0, 0, 112, 112);
  return c.toDataURL('image/jpeg', 0.85);
}

/** Left-right head turn from the 68 landmarks: nose tip against the jaw line, -0.5 to 0.5. */
function yaw(points: { x: number; y: number }[]): number {
  const l = points[0], r = points[16], nose = points[30];
  return (nose.x - l.x) / Math.max(1, r.x - l.x) - 0.5;
}

const distance = (a: Float32Array, b: Float32Array) => { let s = 0; for (let i = 0; i < a.length; i++) s += (a[i] - b[i]) ** 2; return Math.sqrt(s); };

/** Distances below 0.5 are the same person for this model in most published tests; 0.5 to 0.6 is unsure. */
export function compare(a: Float32Array, b: Float32Array): FaceComparison {
  const d = distance(a, b);
  return { distance: Math.round(d * 1000) / 1000, similarity: Math.round(100 / (1 + Math.exp((d - 0.55) * 12))) / 100, outcome: d < 0.5 ? 'same' : d < 0.6 ? 'unsure' : 'different' };
}

const describe = (f: FaceApi, image: HTMLCanvasElement | HTMLVideoElement, inputSize: number) =>
  f.detectSingleFace(image, new f.TinyFaceDetectorOptions({ inputSize, scoreThreshold: 0.3 })).withFaceLandmarks().withFaceDescriptor();

const sleep = (ms: number) => new Promise(r => setTimeout(r, ms));

export const localIdentity: IdentityProvider = {
  id: 'sieve-browser',
  label: 'Built in, runs in this browser',
  processing: 'browser',

  async readDocument(image, onProgress) {
    onProgress?.('Looking for a licence barcode…');
    return (await readBarcode(image)) ?? readMrz(image, onProgress);
  },

  async detectFace(image, opts) {
    const f = await loadFaceApi();
    // The small detector misses faces at one input size and finds them at another, so stills try several
    let best: Awaited<ReturnType<typeof describe>>;
    for (const size of opts?.small ? [224, 320] : [416, 320, 608, 224]) {
      const r = await describe(f, image, size);
      if (r && (!best || r.detection.score > best.detection.score)) best = r;
      if (best && best.detection.score >= 0.7) break;
    }
    if (!best) return undefined;
    return { descriptor: best.descriptor, score: Math.round(best.detection.score * 100) / 100, crop: crop(image, best.detection.box) };
  },

  compareFaces: (a, b) => compare(a.descriptor, b.descriptor),

  async checkLiveness(video, onPrompt, signal): Promise<LivenessResult> {
    const f = await loadFaceApi();
    const options = new f.TinyFaceDetectorOptions({ inputSize: 224, scoreThreshold: 0.4 });
    const steps: { label: string; ok: boolean }[] = [];
    const method = 'Head-turn challenge (basic; not certified presentation-attack detection)';
    const fail = (label: string): LivenessResult => ({ passed: false, steps: [...steps, { label, ok: false }], method });
    const deadline = Date.now() + 40_000;
    let first: Float32Array | undefined, side = 0, lastSeen = Date.now();
    type Stage = 'front' | 'turn' | 'other' | 'back';
    let stage: Stage = 'front', held = 0;
    const PROMPT: Record<Stage, [string, number]> = { front: ['Look straight at the camera', 0.1], turn: ['Slowly turn your head to one side', 0.35], other: ['Now turn to the other side', 0.6], back: ['Look straight at the camera again', 0.85] };
    while (!signal.aborted) {
      if (Date.now() > deadline) return fail('Finished within 40 seconds');
      onPrompt(...PROMPT[stage]);
      const all = await f.detectAllFaces(video, options).withFaceLandmarks();
      if (all.length > 1) return fail('Only one face in view');
      const face = all[0];
      if (!face) { if (Date.now() - lastSeen > 2500) return fail('Face stayed in view'); await sleep(80); continue; }
      lastSeen = Date.now();
      const y = yaw(face.landmarks.positions);
      if (stage === 'front' || stage === 'back') {
        held = Math.abs(y) < 0.08 ? held + 1 : 0;
        if (held >= 4) {
          const s = await f.detectSingleFace(video, new f.TinyFaceDetectorOptions({ inputSize: 416, scoreThreshold: 0.4 })).withFaceLandmarks().withFaceDescriptor();
          if (s) {
            if (stage === 'front') { first = s.descriptor; steps.push({ label: 'Face found, looking at the camera', ok: true }); stage = 'turn'; held = 0; }
            else {
              const same = first ? distance(first, s.descriptor) < 0.5 : false;
              steps.push({ label: 'Same face at the start and the end', ok: same });
              return { passed: same && steps.every(x => x.ok), steps, method, face: { descriptor: s.descriptor, score: Math.round(s.detection.score * 100) / 100, crop: crop(video, s.detection.box) } };
            }
          }
        }
      } else if (stage === 'turn' && Math.abs(y) > 0.15) { side = Math.sign(y); steps.push({ label: 'Head turned to one side', ok: true }); stage = 'other'; }
      else if (stage === 'other' && Math.sign(y) === -side && Math.abs(y) > 0.15) { steps.push({ label: 'Head turned to the other side', ok: true }); stage = 'back'; held = 0; }
      await sleep(60);
    }
    return fail('Cancelled');
  },
};
