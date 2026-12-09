import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { TopicBadges } from '../components/Badges';
import { Icon } from '../lib/icons';
import { countryName, ISO_NUMERIC } from '../data/iso';
import { parseDate } from '../data/evidence';
import { warmUp } from '../onboarding/local-identity';
import { exposeRegistry, identityProviders, onProvidersChanged, screeningProviders, serverScreening } from '../onboarding/providers';
import { worst } from '../onboarding/local-screening';
import type { CaseRecord, CustomerProfile, DocumentReading, FaceComparison, FaceSample, IdentityProvider, LivenessResult, Party, PartyRole, ScreeningOutcome, ScreeningProvider, Verdict } from '../onboarding/types';

type Kind = 'person' | 'company';
type Step = 'start' | 'document' | 'selfie' | 'details' | 'result';
const STEPS: Record<Kind, [Step, string][]> = {
  person: [['document', 'Document'], ['selfie', 'Face'], ['details', 'Details'], ['result', 'Result']],
  company: [['details', 'Details'], ['result', 'Result']],
};
const COUNTRIES = Object.keys(ISO_NUMERIC).map(cc => [cc, countryName(cc)] as const).sort((a, b) => a[1].localeCompare(b[1]));
const VERDICT: Record<Verdict, { label: string; cls: string; text: string }> = {
  clear: { label: 'Clear', cls: 'ok', text: 'Nothing found that needs a person to look.' },
  review: { label: 'Review', cls: 'warn', text: 'A person should look at the points below before onboarding.' },
  match: { label: 'Match', cls: 'bad', text: 'A list record agrees on facts beyond the name. Do not onboard without a compliance decision.' },
};
const ROLES: PartyRole[] = ['owner', 'director', 'signatory', 'representative'];
const emptyParty = (role: PartyRole, type: Kind): Party => ({ role, type, name: '' });

/** A canvas with the image drawn at its natural size. */
function toCanvas(src: CanvasImageSource, w: number, h: number): HTMLCanvasElement {
  const c = document.createElement('canvas'); c.width = w; c.height = h;
  c.getContext('2d')!.drawImage(src, 0, 0, w, h);
  return c;
}

async function fileToCanvas(f: File): Promise<HTMLCanvasElement> {
  const bmp = await createImageBitmap(f);
  const scale = Math.min(1, 2400 / Math.max(bmp.width, bmp.height));
  return toCanvas(bmp, Math.round(bmp.width * scale), Math.round(bmp.height * scale));
}

/** A live camera with a capture button; the stream stops when the component goes away. */
function Camera({ facing, onVideo, children, overlay }: { facing: 'user' | 'environment'; onVideo?: (v: HTMLVideoElement | null) => void; children?: (video: HTMLVideoElement) => ReactNode; overlay?: ReactNode }) {
  const ref = useRef<HTMLVideoElement>(null);
  const [err, setErr] = useState<string | null>(null);
  const [ready, setReady] = useState(false);
  useEffect(() => {
    let stream: MediaStream | null = null, live = true;
    navigator.mediaDevices?.getUserMedia({ video: { facingMode: facing, width: { ideal: facing === 'environment' ? 1920 : 1280 }, height: { ideal: facing === 'environment' ? 1080 : 720 } }, audio: false })
      .then(s => { if (!live) { s.getTracks().forEach(t => t.stop()); return; } stream = s; if (ref.current) { ref.current.srcObject = s; void ref.current.play(); } }, e => setErr(e instanceof Error ? e.message : String(e)));
    if (!navigator.mediaDevices) setErr('This browser offers no camera here (a camera needs https).');
    return () => { live = false; stream?.getTracks().forEach(t => t.stop()); onVideo?.(null); };
  }, [facing]);
  if (err) return <div className="ob-cam-err"><Icon name="warn" /> Camera unavailable: {err}. Upload a photo instead.</div>;
  return (
    <div className="ob-cam">
      <div className={'ob-video' + (facing === 'user' ? ' mirror' : '')}>
        <video ref={ref} playsInline muted onLoadedMetadata={() => { setReady(true); onVideo?.(ref.current); }} />
        {overlay}
      </div>
      {ready && ref.current && children?.(ref.current)}
    </div>
  );
}

function Checks({ items }: { items: { label: string; ok: boolean | null; note?: string }[] }) {
  return <ul className="ob-checks">{items.map(c => <li key={c.label} className={c.ok === null ? 'na' : c.ok ? 'ok' : 'bad'}><b aria-hidden>{c.ok === null ? '–' : c.ok ? '✓' : '✕'}</b><span>{c.label}{c.note && <span className="muted"> · {c.note}</span>}</span></li>)}</ul>;
}

const expired = (d?: string) => !!d && d < new Date().toISOString().slice(0, 10);

/** Step 1: read the identity document from a photo or the camera. */
function DocumentStep({ provider, onDone, onSkip }: { provider: IdentityProvider; onDone: (r: DocumentReading | undefined, face: FaceSample | undefined, preview: string) => void; onSkip: () => void }) {
  const [busy, setBusy] = useState<string | null>(null);
  const [cam, setCam] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const run = async (c: HTMLCanvasElement) => {
    setErr(null); setCam(false);
    const preview = (() => { const s = Math.min(1, 640 / c.width); return toCanvas(c, Math.round(c.width * s), Math.round(c.height * s)).toDataURL('image/jpeg', 0.8); })();
    try {
      setBusy('Finding the photo on the document…');
      const face = await provider.detectFace(c).catch(() => undefined);
      const r = await provider.readDocument(c, setBusy);
      onDone(r, face, preview);
    } catch (e) { setErr(e instanceof Error ? e.message : String(e)); } finally { setBusy(null); }
  };
  return (
    <div className="card"><div className="card-b ob-step">
      <h2>Scan an identity document</h2>
      <p className="muted">The photo page of a passport, or the back of an ID card with its machine-readable lines (the rows of letters and &lt;&lt;&lt;). A US or Canadian licence is read from its barcode where this browser can read barcodes. Hold it flat, fill the frame, avoid glare.</p>
      {busy ? <div className="ob-busy"><span className="spin" />{busy}</div> : cam ? (
        <Camera facing="environment" overlay={<div className="ob-frame doc" />}>{v => <div className="ob-actions"><button className="btn pri" onClick={() => run(toCanvas(v, v.videoWidth, v.videoHeight))}><Icon name="check" />Capture</button><button className="btn" onClick={() => setCam(false)}>Cancel</button></div>}</Camera>
      ) : (
        <div className="ob-actions">
          <button className="btn pri" onClick={() => setCam(true)}><Icon name="doc" />Use the camera</button>
          <label className="btn"><Icon name="download" style={{ transform: 'rotate(180deg)' }} />Upload a photo<input type="file" accept="image/*" hidden onChange={async e => { const f = e.target.files?.[0]; e.target.value = ''; if (f) await run(await fileToCanvas(f)); }} /></label>
          <button className="btn" onClick={onSkip}>Type the details instead</button>
        </div>
      )}
      {err && <p className="ob-err"><Icon name="warn" /> {err}</p>}
      <p className="xs muted ob-priv"><Icon name="shield" size={14} /> {provider.processing === 'browser' ? 'Read in this browser. The image is not uploaded anywhere.' : `Sent to ${provider.label} for reading.`}</p>
    </div></div>
  );
}

/** Step 2: liveness check on the camera, then compare the face with the document photo. */
function SelfieStep({ provider, docFace, onDone, onSkip }: { provider: IdentityProvider; docFace?: FaceSample; onDone: (l: LivenessResult | undefined, face: FaceSample | undefined) => void; onSkip: () => void }) {
  const [mode, setMode] = useState<'idle' | 'live'>('idle');
  const [prompt, setPrompt] = useState<[string, number]>(['Getting ready…', 0]);
  const [video, setVideo] = useState<HTMLVideoElement | null>(null);
  const [result, setResult] = useState<LivenessResult | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (mode !== 'live' || !video) return;
    const ctl = new AbortController();
    provider.checkLiveness(video, (p, n) => setPrompt([p, n]), ctl.signal).then(r => { if (!ctl.signal.aborted) { setResult(r); setMode('idle'); } }, e => { setResult({ passed: false, steps: [{ label: e instanceof Error ? e.message : String(e), ok: false }], method: 'error' }); setMode('idle'); });
    return () => ctl.abort();
  }, [mode, video, provider]);
  const upload = async (f: File) => {
    setBusy(true);
    try { const face = await provider.detectFace(await fileToCanvas(f)); onDone(undefined, face); } finally { setBusy(false); }
  };
  return (
    <div className="card"><div className="card-b ob-step">
      <h2>Check the face</h2>
      <p className="muted">A short live check: look at the camera, turn your head to each side, look back. The face is then compared with the photo on the document{docFace ? '' : ' (none was found on the document, so only the live check runs)'}.</p>
      {mode === 'live' ? (
        <Camera facing="user" onVideo={setVideo} overlay={<><div className="ob-frame face" /><div className="ob-prompt">{prompt[0]}<i style={{ width: `${Math.round(prompt[1] * 100)}%` }} /></div></>}>{() => <div className="ob-actions"><button className="btn" onClick={() => setMode('idle')}>Cancel</button></div>}</Camera>
      ) : busy ? <div className="ob-busy"><span className="spin" />Finding the face…</div> : (
        <>
          {result && <div className={'ob-live ' + (result.passed ? 'ok' : 'bad')}><b>{result.passed ? 'Live check passed' : 'Live check did not pass'}</b><Checks items={result.steps} /></div>}
          <div className="ob-actions">
            {result?.passed ? <button className="btn pri" onClick={() => onDone(result, result.face)}>Continue</button> : <button className="btn pri" onClick={() => { setResult(null); setMode('live'); }}><Icon name="user" />{result ? 'Try again' : 'Start the live check'}</button>}
            {result && !result.passed && <button className="btn" onClick={() => onDone(result, result.face)}>Continue without a pass</button>}
            {!result && <label className="btn">Upload a selfie instead<input type="file" accept="image/*" capture="user" hidden onChange={e => { const f = e.target.files?.[0]; e.target.value = ''; if (f) void upload(f); }} /></label>}
            <button className="btn" onClick={onSkip}>Skip the face check</button>
          </div>
        </>
      )}
      <p className="xs muted ob-priv"><Icon name="shield" size={14} /> {provider.processing === 'browser' ? 'Checked in this browser. No video or photo is uploaded.' : `Sent to ${provider.label}.`} The live check is a basic one and is not certified against masks or replayed video.</p>
    </div></div>
  );
}

function PartyFields({ p, set, kind, compact }: { p: Party; set: (p: Party) => void; kind: Kind; compact?: boolean }) {
  const badDob = !!p.dateOfBirth && !parseDate(p.dateOfBirth);
  const f = (k: keyof Party) => (e: { target: { value: string } }) => set({ ...p, [k]: e.target.value || undefined });
  return (
    <div className={'adv ob-fields' + (compact ? ' compact' : '')}>
      <label className="wide"><span>{kind === 'company' ? 'Legal name' : 'Full name'}</span><input value={p.name} onChange={e => set({ ...p, name: e.target.value })} placeholder={kind === 'company' ? 'Acme Trading LLC' : 'Given names and surname'} /></label>
      {kind === 'person' && <label><span>Date of birth</span><input value={p.dateOfBirth ?? ''} onChange={f('dateOfBirth')} placeholder="1970-05-12" aria-invalid={badDob} /></label>}
      <label><span>{kind === 'company' ? 'Country of registration' : 'Nationality'}</span><select value={p.country ?? ''} onChange={f('country')}><option value="">Not given</option>{COUNTRIES.map(([cc, n]) => <option key={cc} value={cc}>{n}</option>)}</select></label>
      <label><span>{kind === 'company' ? 'Registration number, LEI or tax ID' : 'ID numbers'}</span><input value={(p.identifiers ?? []).join(', ')} onChange={e => set({ ...p, identifiers: e.target.value ? e.target.value.split(/,\s*/) : undefined })} placeholder="Separate several with commas" /></label>
      {kind === 'person' && !compact && <label><span>Gender</span><select value={p.gender ?? ''} onChange={e => set({ ...p, gender: (e.target.value || undefined) as Party['gender'] })}><option value="">Not given</option><option value="M">Male</option><option value="F">Female</option><option value="O">Other</option></select></label>}
      {!compact && <label className="wide"><span>Address</span><input value={p.address ?? ''} onChange={f('address')} placeholder="Street, city, country" /></label>}
      {!compact && <label className="wide"><span>Other names</span><input value={(p.aliases ?? []).join('; ')} onChange={e => set({ ...p, aliases: e.target.value ? e.target.value.split(/;\s*/) : undefined })} placeholder="Former names, other spellings; separate with semicolons" /></label>}
    </div>
  );
}

/** Step 3: the facts to screen, filled from the document where it was read. */
function DetailsStep({ kind, profile, setProfile, onScreen, busy }: { kind: Kind; profile: CustomerProfile; setProfile: (p: CustomerProfile) => void; onScreen: () => void; busy: boolean }) {
  const parties = profile.relatedParties;
  const setParty = (i: number, p: Party) => setProfile({ ...profile, relatedParties: parties.map((x, j) => (j === i ? p : x)) });
  return (
    <div className="card"><div className="card-b ob-step">
      <h2>{kind === 'company' ? 'The company and the people behind it' : 'Check the details'}</h2>
      <p className="muted">Each fact you add is weighed against list records: a date of birth, country or ID number that agrees makes a match certain, one that differs rules a namesake out.</p>
      <PartyFields p={profile.customer} set={c => setProfile({ ...profile, customer: c })} kind={kind} />
      <h3 className="ob-h3">{kind === 'company' ? 'Owners, directors and signatories' : 'Related people'} <span className="xs muted">optional</span></h3>
      {parties.map((p, i) => (
        <div className="ob-party" key={i}>
          <div className="ob-party-h">
            <select className="sel" value={p.role} onChange={e => setParty(i, { ...p, role: e.target.value as PartyRole })}>{ROLES.map(r => <option key={r} value={r}>{r[0].toUpperCase() + r.slice(1)}</option>)}</select>
            <select className="sel" value={p.type} onChange={e => setParty(i, { ...p, type: e.target.value as Kind })}><option value="person">Person</option><option value="company">Company</option></select>
            {p.role === 'owner' && <label className="xs muted ob-own">Share <input className="inp" type="number" min={0} max={100} value={p.ownership ?? ''} onChange={e => setParty(i, { ...p, ownership: e.target.value ? +e.target.value : undefined })} />%</label>}
            <button className="btn sm" style={{ marginLeft: 'auto' }} onClick={() => setProfile({ ...profile, relatedParties: parties.filter((_, j) => j !== i) })}>Remove</button>
          </div>
          <PartyFields p={p} set={x => setParty(i, x)} kind={p.type} compact />
        </div>
      ))}
      <button className="btn sm" onClick={() => setProfile({ ...profile, relatedParties: [...parties, emptyParty(kind === 'company' ? 'owner' : 'representative', 'person')] })}>+ Add {kind === 'company' ? 'an owner or director' : 'a related person'}</button>
      <h3 className="ob-h3">Crypto wallets <span className="xs muted">optional</span></h3>
      <textarea className="ob-wallets" rows={3} value={profile.wallets.join('\n')} onChange={e => setProfile({ ...profile, wallets: e.target.value.split('\n') })} placeholder="One address per line: Bitcoin, Ethereum, Tron…" spellCheck={false} />
      <div className="ob-actions"><button className="btn pri" disabled={busy || !profile.customer.name.trim()} onClick={onScreen}>{busy ? <><span className="spin" />Screening…</> : <><Icon name="search" />Screen</>}</button></div>
    </div></div>
  );
}

/** The overall result: the screening verdict, raised to review when an identity check did not pass. */
function overall(s: ScreeningOutcome, doc?: DocumentReading, match?: FaceComparison, live?: LivenessResult, kind?: Kind): { outcome: Verdict; reasons: string[] } {
  const reasons = [...s.reasons];
  const raise: Verdict[] = [s.verdict];
  if (kind === 'person') {
    if (doc && doc.checks.some(c => !c.ok)) { raise.push('review'); reasons.push('A check digit on the document does not agree: the reading or the document may be wrong'); }
    if (expired(doc?.expiryDate)) { raise.push('review'); reasons.push(`The document expired on ${doc!.expiryDate}`); }
    if (match && match.outcome !== 'same') { raise.push('review'); reasons.push(match.outcome === 'different' ? 'The face does not match the document photo' : 'The face match with the document photo is uncertain'); }
    if (live && !live.passed) { raise.push('review'); reasons.push('The live face check did not pass'); }
  }
  return { outcome: worst(raise), reasons };
}

function Result({ rec, kind, embed, docPreview, docFace, selfie, onRestart }: { rec: CaseRecord; kind: Kind; embed: boolean; docPreview?: string; docFace?: FaceSample; selfie?: FaceSample; onRestart: () => void }) {
  const v = VERDICT[rec.outcome];
  const s = rec.screening;
  const download = () => {
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([JSON.stringify(rec, null, 2)], { type: 'application/json' }));
    a.download = `sieve-case-${rec.caseId}.json`; a.click(); URL.revokeObjectURL(a.href);
  };
  const doc = rec.document;
  const idChecks: { label: string; ok: boolean | null; note?: string }[] = kind === 'person' ? [
    { label: doc ? `Document read (${doc.method === 'mrz' ? 'machine-readable zone' : doc.method === 'barcode' ? 'barcode' : doc.method})` : 'Document not scanned', ok: doc ? true : null, note: doc?.documentType },
    ...(doc?.checks.length ? [{ label: 'Document check digits agree', ok: doc.checks.every(c => c.ok), note: doc.checks.filter(c => !c.ok).map(c => c.label).join(', ') || undefined }] : []),
    { label: doc?.expiryDate ? (expired(doc.expiryDate) ? `Expired ${doc.expiryDate}` : `Valid until ${doc.expiryDate}`) : 'Expiry date not read', ok: doc?.expiryDate ? !expired(doc.expiryDate) : null },
    { label: rec.liveness ? (rec.liveness.passed ? 'Live face check passed' : 'Live face check did not pass') : 'Live face check not done', ok: rec.liveness ? rec.liveness.passed : null, note: rec.liveness ? 'basic head-turn check' : undefined },
    { label: rec.faceMatch ? `Face ${rec.faceMatch.outcome === 'same' ? 'matches' : rec.faceMatch.outcome === 'unsure' ? 'may match' : 'does not match'} the document photo` : 'Face not compared with the document', ok: rec.faceMatch ? rec.faceMatch.outcome === 'same' : null, note: rec.faceMatch ? `similarity ${Math.round(rec.faceMatch.similarity * 100)}%, distance ${rec.faceMatch.distance}` : undefined },
  ] : [];
  return (
    <>
      <div className={`card ob-verdict ${v.cls}`}><div className="card-b">
        <div className="ob-verdict-h"><span className="ob-badge">{v.label}</span><div><h2>{rec.profile.customer.name}</h2><p className="muted">{v.text}</p></div></div>
        <ul className="ob-reasons">{rec.outcomeReasons.map(r => <li key={r}>{r}</li>)}</ul>
        <div className="ob-actions"><button className="btn" onClick={download}><Icon name="download" />Download the case record</button><button className="btn" onClick={onRestart}>New scan</button></div>
        <p className="xs muted num">Case {rec.caseId} · {new Date(rec.createdAt).toLocaleString()} · {s.dataset.label}{s.dataset.date ? `, ${s.dataset.date}` : ''} · {s.dataset.lists} lists, {s.dataset.records.toLocaleString()} records · threshold {s.threshold.toFixed(2)}</p>
      </div></div>
      {kind === 'person' && (
        <div className="card"><div className="card-h"><h3>Identity checks</h3><span className="xs muted">{rec.identityProvider}</span></div><div className="card-b ob-id">
          <div className="ob-faces">
            {docPreview && <figure><img src={docPreview} alt="Document as scanned" /><figcaption className="xs muted">Document</figcaption></figure>}
            {docFace?.crop && <figure><img src={docFace.crop} alt="Face on the document" className="face" /><figcaption className="xs muted">Document photo</figcaption></figure>}
            {selfie?.crop && <figure><img src={selfie.crop} alt="Face on camera" className="face" /><figcaption className="xs muted">Live face</figcaption></figure>}
          </div>
          <Checks items={idChecks} />
        </div></div>
      )}
      {s.faceHints.length > 0 && (
        <div className="card ob-hints"><div className="card-h"><h3>Faces that look alike</h3><span className="pill warn"><span className="d" />Unverified hint</span></div><div className="card-b">
          <p className="small muted">The live face resembles these photos that lists publish. Face likeness names the wrong person often; it is never a match by itself. A reviewer must compare the faces and the facts.</p>
          <div className="ob-hint-row">{s.faceHints.map(h => (
            <figure key={h.key}><img src={h.imageUrl} alt={`Published photo of ${h.name}`} referrerPolicy="no-referrer" /><figcaption><b>{embed ? h.name : <Link to={`/entity/${h.source}/${encodeURIComponent(h.key.slice(h.key.indexOf('/') + 1))}`}>{h.name}</Link>}</b><span className="xs muted">{h.source} · likeness {Math.round(h.similarity * 100)}%</span></figcaption></figure>
          ))}</div>
        </div></div>
      )}
      {s.parties.map((r, i) => (
        <div className="card" key={i}>
          <div className="card-h"><h3><Icon name={r.party.role === 'wallet' ? 'wallet' : 'type' in r.party && r.party.type === 'company' ? 'building' : 'user'} size={14} /> {r.party.name} <span className="xs muted">{r.party.role}</span></h3><span className={`ob-mini ${VERDICT[r.verdict].cls}`}>{VERDICT[r.verdict].label}</span></div>
          {r.hits.length === 0 ? <div className="card-b small muted">Not on any list screened.{r.notes.length > 0 && <> {r.notes.join('. ')}.</>}</div> : (
            <table className="tbl"><thead><tr><th>Record</th><th>List</th><th>Why</th><th className="r">Score</th></tr></thead><tbody>
              {r.hits.map(h => (
                <tr key={h.key}><td>{embed ? h.name : <Link to={`/entity/${h.source}/${encodeURIComponent(h.key.slice(h.key.indexOf('/') + 1))}`}>{h.name}</Link>}<div style={{ marginTop: 4 }}><TopicBadges topics={h.topics} /></div></td><td className="small">{h.sourceName}</td><td className="small">{h.strong && <b className="ob-strong">Match. </b>}{h.reason}</td><td className="r num">{h.score.toFixed(2)}</td></tr>
              ))}
            </tbody></table>
          )}
          {r.hits.length > 0 && r.notes.length > 0 && <div className="card-f">{r.notes.join(' · ')}</div>}
        </div>
      ))}
    </>
  );
}

export default function Onboarding() {
  const [sp] = useSearchParams();
  const embed = sp.get('embed') === '1';
  const api = sp.get('api');
  const parentOrigin = sp.get('origin');
  const [, bump] = useState(0);
  useEffect(() => { exposeRegistry(); return onProvidersChanged(() => bump(n => n + 1)); }, []);
  const identity = identityProviders().find(p => p.id === sp.get('identity')) ?? identityProviders().at(-1)!;
  const screening: ScreeningProvider = useMemo(() => (api ? serverScreening(api) : screeningProviders().find(p => p.id === sp.get('screening')) ?? screeningProviders().at(-1)!), [api, sp, identity]);

  const [kind, setKind] = useState<Kind>('person');
  const [step, setStep] = useState<Step>('start');
  const [profile, setProfile] = useState<CustomerProfile>({ customer: emptyParty('customer', 'person'), relatedParties: [], wallets: [] });
  const [doc, setDoc] = useState<DocumentReading>();
  const [docPreview, setDocPreview] = useState<string>();
  const [docFace, setDocFace] = useState<FaceSample>();
  const [live, setLive] = useState<LivenessResult>();
  const [selfie, setSelfie] = useState<FaceSample>();
  const [threshold, setThreshold] = useState(0.85);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [rec, setRec] = useState<CaseRecord>();
  const [skipped, setSkipped] = useState<Set<Step>>(new Set());
  const skip = (from: Step, to: Step) => { setSkipped(s => new Set(s).add(from)); setStep(to); };

  const restart = () => { setStep('start'); setDoc(undefined); setDocPreview(undefined); setDocFace(undefined); setLive(undefined); setSelfie(undefined); setRec(undefined); setErr(null); setSkipped(new Set()); setProfile({ customer: emptyParty('customer', kind), relatedParties: [], wallets: [] }); };
  const begin = (k: Kind) => { setKind(k); setProfile({ customer: emptyParty('customer', k), relatedParties: [], wallets: [] }); setStep(k === 'person' ? 'document' : 'details'); if (k === 'person') warmUp(); };

  const fromDocument = (r: DocumentReading | undefined, face: FaceSample | undefined, preview: string) => {
    setDoc(r); setDocFace(face); setDocPreview(preview);
    if (r) setProfile(p => ({ ...p, customer: { ...p.customer, name: [r.givenNames, r.surname].filter(Boolean).join(' ') || p.customer.name, dateOfBirth: r.dateOfBirth ?? p.customer.dateOfBirth, country: r.nationality ?? p.customer.country, identifiers: r.documentNumber ? [r.documentNumber] : p.customer.identifiers, gender: r.sex ?? p.customer.gender, address: r.address ?? p.customer.address } }));
    setStep('selfie');
  };

  const faceMatch = docFace && selfie ? identity.compareFaces(docFace, selfie) : undefined;

  const screen = async () => {
    setBusy(true); setErr(null);
    try {
      const clean: CustomerProfile = { ...profile, wallets: profile.wallets.map(w => w.trim()).filter(Boolean), relatedParties: profile.relatedParties.filter(p => p.name.trim()) };
      const s = await screening.screen(clean, { threshold, face: selfie });
      const { outcome, reasons } = overall(s, doc, faceMatch, live, kind);
      const { face: _f, ...liveness } = live ?? ({} as LivenessResult);
      const r: CaseRecord = {
        caseId: s.caseId ?? crypto.randomUUID(), createdAt: new Date().toISOString(), identityProvider: identity.label, screeningProvider: screening.label,
        profile: clean, document: doc, documentFace: docFace ? { score: docFace.score } : undefined, faceMatch, liveness: live ? liveness : undefined, screening: s, outcome, outcomeReasons: reasons,
      };
      setRec(r); setStep('result');
      if (embed && parentOrigin && window.parent !== window) window.parent.postMessage({ type: 'sieve-onboarding-result', record: r }, parentOrigin);
    } catch (e) { setErr(e instanceof Error ? e.message : String(e)); } finally { setBusy(false); }
  };

  const steps = STEPS[kind];
  const at = steps.findIndex(([s]) => s === step);
  const body = (
    <main className={'wrap page ob' + (embed ? ' embed' : '')}>
      {!embed && <div className="ob-head"><h1>Onboarding scan</h1><p className="muted">Read an identity document, check the face is live and matches it, then screen the customer, the people behind it and its wallets in one go. Everything here runs in your browser.</p></div>}
      {step !== 'start' && (
        <ol className="ob-steps">{steps.map(([s, l], i) => <li key={s} className={i < at ? (skipped.has(s) ? 'skip' : 'done') : i === at ? 'on' : ''}><span className="n">{i < at ? (skipped.has(s) ? '–' : '✓') : i + 1}</span>{l}{i < at && skipped.has(s) && <span className="xs"> skipped</span>}</li>)}</ol>
      )}
      {step === 'start' && (
        <div className="ob-start">
          <button className="card ob-kind" onClick={() => begin('person')}><Icon name="user" size={28} /><h2>A person</h2><p className="muted small">Scan a passport or ID card, check the face, screen the name, date of birth, nationality and wallets.</p></button>
          <button className="card ob-kind" onClick={() => begin('company')}><Icon name="building" size={28} /><h2>A company</h2><p className="muted small">Screen the company with its owners, directors and wallets.</p></button>
          <details className="card ob-plug"><summary className="card-b small">How this plugs into your own app</summary><div className="card-b small">
            <p>Embed this page in an iframe with <code>#/onboard?embed=1&amp;origin=https://your.app</code>: the finished case record is posted to that origin as a <code>sieve-onboarding-result</code> message. Add <code>&amp;api=https://your-sieve-server</code> to screen on your own Sieve server, which can hold lists this public site does not publish, such as politically exposed persons.</p>
            <p>The document reader, face checker and screening are providers behind one interface each. A host page can add its own, for example an identity vendor's SDK, with <code>window.SieveOnboarding.registerIdentityProvider(…)</code> and <code>registerScreeningProvider(…)</code>; pick one with <code>?identity=</code> or <code>?screening=</code>.</p>
            <p className="muted">In use now: {identity.label} for documents and faces; {screening.label} for screening.</p>
          </div></details>
        </div>
      )}
      {step === 'document' && <DocumentStep provider={identity} onDone={fromDocument} onSkip={() => skip('document', 'selfie')} />}
      {step === 'selfie' && <SelfieStep provider={identity} docFace={docFace} onDone={(l, f) => { setLive(l); setSelfie(f); setStep('details'); }} onSkip={() => skip('selfie', 'details')} />}
      {step === 'details' && (
        <>
          {doc && <div className="card ob-read"><div className="card-b small"><b>Read from the {doc.documentType?.toLowerCase() ?? 'document'}:</b> {[doc.givenNames, doc.surname].filter(Boolean).join(' ')}{doc.dateOfBirth && `, born ${doc.dateOfBirth}`}{doc.nationality && `, ${countryName(doc.nationality)}`}{doc.documentNumber && `, No. ${doc.documentNumber}`}. {doc.checks.length > 0 && (doc.checks.every(c => c.ok) ? 'All check digits agree.' : <span className="ob-warn-t">Some check digits do not agree: check the fields below against the document.</span>)}</div></div>}
          {kind === 'person' && !doc && step === 'details' && docPreview && <div className="card ob-read"><div className="card-b small ob-warn-t">The document's text could not be read. Type the details below.</div></div>}
          {faceMatch && <div className="card ob-read"><div className="card-b small"><b>Face:</b> {faceMatch.outcome === 'same' ? 'matches the document photo' : faceMatch.outcome === 'unsure' ? 'may match the document photo' : 'does not match the document photo'} (similarity {Math.round(faceMatch.similarity * 100)}%).</div></div>}
          <DetailsStep kind={kind} profile={profile} setProfile={setProfile} onScreen={screen} busy={busy} />
          <details className="ob-th small muted"><summary>Match threshold {threshold.toFixed(2)}</summary><input type="range" min={0.75} max={0.95} step={0.01} value={threshold} onChange={e => setThreshold(+e.target.value)} /><span className="xs">Lower finds more spellings and more namesakes.</span></details>
          {err && <p className="ob-err"><Icon name="warn" /> {err}</p>}
        </>
      )}
      {step === 'result' && rec && <Result rec={rec} kind={kind} embed={embed} docPreview={docPreview} docFace={docFace} selfie={selfie} onRestart={restart} />}
      <p className="xs muted ob-foot">Sieve is a screening tool, not legal advice. The face checks here are basic and run on open models; they are not a certified identity verification service. Official lists are authoritative.</p>
    </main>
  );
  if (embed) return body;
  return <><Header active="Onboarding" />{body}<Footer /></>;
}
