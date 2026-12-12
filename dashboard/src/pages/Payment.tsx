import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { Flag } from '../components/Flag';
import { HitList, VerdictChip } from '../components/PartyHits';
import { Icon } from '../lib/icons';
import { countryName } from '../data/iso';
import { fmt } from '../lib/format';
import { useToast } from '../lib/useToast';
import { parseMessage, type Format } from '../payments';
import { EXAMPLES } from '../payments/examples';
import { ROLE_LABEL, ROUTE, type PaymentMessage } from '../payments/types';
import { asParty, screenPayment, type PaymentScreening, type ScreenedParty } from '../payments/screen';

const FORMATS: [Format, string][] = [['auto', 'Auto'], ['pacs.008', 'ISO 20022 pacs.008'], ['MT103', 'SWIFT MT103']];
const VERDICT_TEXT = { clear: 'No party, bank or vessel in the message is on a list screened.', review: 'Some names look like list records, or a country needs a closer look. A person should review before the payment goes on.', match: 'A party, bank or vessel agrees with a list record on more than the name. Hold the payment for a compliance decision.' };

/** Paste a payment message and see every party and bank on its route screened, in this browser. */
export default function Payment() {
  const [params, setParams] = useSearchParams();
  const [text, setText] = useState('');
  const [format, setFormat] = useState<Format>('auto');
  const [messages, setMessages] = useState<PaymentMessage[] | null>(null);
  const [pick, setPick] = useState(0);
  const [result, setResult] = useState<PaymentScreening | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const toast = useToast();
  useEffect(() => { document.title = 'Check a payment message — Sieve'; }, []);

  const run = async (src = text, at = 0) => {
    setError(null); setResult(null);
    let ms: PaymentMessage[];
    try { ms = parseMessage(src, format); } catch (e) { setMessages(null); setError(e instanceof Error ? e.message : String(e)); return; }
    setMessages(ms); setPick(at); setBusy(true);
    try { setResult(await screenPayment(ms[at])); } catch (e) { setError('Screening failed: ' + (e instanceof Error ? e.message : String(e))); } finally { setBusy(false); }
  };
  // An example named in the address loads and runs, so a link can show a screening
  const example = params.get('example');
  useEffect(() => { const ex = EXAMPLES.find(e => e.id === example); if (ex) { setText(ex.text); void run(ex.text); } /* eslint-disable-next-line react-hooks/exhaustive-deps */ }, [example]);
  const load = (id: string) => setParams({ example: id }, { replace: true });
  const open = (f: File) => f.text().then(t => { setText(t); setParams({}, { replace: true }); void run(t); });

  const m = messages?.[pick];
  const summary = () => {
    if (!m || !result) return;
    const lines = [`Payment check ${new Date().toISOString().slice(0, 16).replace('T', ' ')} UTC: ${result.verdict.toUpperCase()}`, `${m.format} ${m.reference ?? ''} ${m.amount !== undefined ? fmt(m.amount) + ' ' + (m.currency ?? '') : ''} ${m.date ?? ''}`.trim()];
    for (const p of result.parties) lines.push(`- ${ROLE_LABEL[p.party.role]}: ${p.party.name ?? p.party.bic ?? '(no name)'}${p.party.country ? ` [${p.party.country}]` : ''}: ${p.verdict}${p.hits[0] ? ` (${p.hits[0].name}, ${p.hits[0].sourceName}: ${p.hits[0].reason})` : ''}`);
    for (const v of result.vessels) lines.push(`- Vessel IMO ${v.imo}: ${v.hits.length ? `on ${v.hits.map(h => h.sourceName).join(', ')}` : 'not listed'}`);
    lines.push(`Against the Sieve snapshot of ${result.dataset.date ?? 'tonight'}: ${result.dataset.lists} lists, ${fmt(result.dataset.records)} records, threshold ${result.threshold.toFixed(2)}.`);
    navigator.clipboard?.writeText(lines.join('\n')).then(() => toast.show('Summary copied'), () => toast.show('Could not copy'));
  };

  return (
    <>
      <Header active="Screen" />
      {toast.node}
      <main className="wrap page pay">
        <div className="blk-h"><h1>Check a payment message</h1><p>Paste an ISO 20022 pacs.008 or a SWIFT MT103: every party and bank on its route is screened against tonight's lists</p></div>
        <div className="pay-grid">
          <section className="card pay-in">
            <div className="card-h">
              <div className="seg" role="group" aria-label="Message format">{FORMATS.map(([f, l]) => <button key={f} aria-pressed={format === f} onClick={() => setFormat(f)}>{l}</button>)}</div>
              <label className="btn sm"><Icon name="doc" size={13} />Open file<input type="file" accept=".xml,.txt,.fin,.mt,text/*" hidden onChange={e => e.target.files?.[0] && open(e.target.files[0])} /></label>
            </div>
            <textarea className="pay-text" spellCheck={false} value={text} onChange={e => setText(e.target.value)} placeholder={'<Document xmlns="urn:iso:std:iso:20022:tech:xsd:pacs.008.001.08">…\n\nor\n\n{1:F01…}{2:I103…}{4:\n:20:…\n:32A:…\n:50K:…\n:59:…\n-}'} aria-label="Payment message" />
            <div className="pay-actions">
              <button className="btn pri" disabled={!text.trim() || busy} onClick={() => run()}><Icon name="shield" size={14} />{busy ? 'Screening…' : 'Check payment'}</button>
              <span className="xs muted">Examples:</span>
              {EXAMPLES.map(e => <button key={e.id} className="btn sm" title={e.hint} onClick={() => load(e.id)}>{e.label}</button>)}
            </div>
            <p className="pay-local xs"><Icon name="shield" size={13} />Runs in your browser. The message is not uploaded or stored.</p>
          </section>

          <section className="pay-out">
            {error && <div className="callout" style={{ borderColor: 'var(--red)' }}><Icon name="warn" size={18} /><span><b>Could not read the message.</b> {error}</span></div>}
            {!error && !m && (
              <div className="card empty">
                <Icon name="list" size={36} /><h3>The payment's route appears here</h3>
                Payer, banks and payee, each screened by name with the country, address, date of birth and identifiers the message carries; BICs and LEIs are checked as identifiers, IMO numbers in the free text as vessels.
              </div>
            )}
            {m && (
              <>
                {messages!.length > 1 && <div className="seg" style={{ marginBottom: 12 }}>{messages!.map((x, i) => <button key={i} aria-pressed={i === pick} onClick={() => run(text, i)}>Transaction {i + 1}</button>)}</div>}
                <div className={`card ob-verdict pay-verdict ${result ? { clear: 'ok', review: 'warn', match: 'bad' }[result.verdict] : ''}`}>
                  <div className="card-b">
                    <div className="ob-verdict-h">
                      {result ? <VerdictChip v={result.verdict} big /> : <span className="ob-badge">…</span>}
                      <div>
                        <h2 className="num">{m.amount !== undefined ? `${fmt(m.amount)} ${m.currency ?? ''}` : 'Amount not read'}</h2>
                        <p className="muted small">{m.format}{m.reference && <> · <span className="num">{m.reference}</span></>}{m.date && <> · {m.date}</>}{m.purpose && <> · purpose {m.purpose}</>}</p>
                      </div>
                    </div>
                    {result && <p className="small">{VERDICT_TEXT[result.verdict]}</p>}
                    {m.remittance && <p className="small muted">“{m.remittance}”</p>}
                    {m.warnings.length > 0 && <ul className="ob-reasons small">{m.warnings.map(w => <li key={w}>{w}</li>)}</ul>}
                    {result && (
                      <div className="pay-meta">
                        <button className="btn sm" onClick={summary}><Icon name="doc" size={13} />Copy summary</button>
                        <span className="xs muted num">{result.parties.length} parties and banks · {result.ms} ms · snapshot {result.dataset.date ?? ''} · {result.dataset.lists} lists, {fmt(result.dataset.records)} records · threshold {result.threshold.toFixed(2)}</span>
                      </div>
                    )}
                  </div>
                </div>
                <ol className="pay-route">
                  {(result?.parties ?? m.parties.map(p => ({ party: p, hits: [], verdict: 'clear' as const, notes: [], risk: { level: 0, lists: [] } })))
                    .slice().sort((a, b) => ROUTE.indexOf(a.party.role) - ROUTE.indexOf(b.party.role))
                    .map((p, i) => <Stop key={p.party.role + i} p={p} pending={!result} />)}
                </ol>
                {result && result.vessels.length > 0 && (
                  <div className="card" style={{ marginTop: 12 }}>
                    <div className="card-h"><h3><Icon name="globe" size={14} />Vessels named in the free text</h3></div>
                    <div className="card-b">{result.vessels.map(v => <div key={v.imo} style={{ marginBottom: 8 }}><b className="num">IMO {v.imo}</b> {v.hits.length ? <HitList hits={v.hits} /> : <span className="muted small">not on any list screened</span>}</div>)}</div>
                  </div>
                )}
              </>
            )}
          </section>
        </div>
      </main>
      <Footer />
    </>
  );
}

function Stop({ p, pending }: { p: ScreenedParty; pending: boolean }) {
  const x = p.party;
  return (
    <li className={`pay-stop ${x.kind}`}>
      <span className={`pay-dot ${pending ? '' : { clear: 'ok', review: 'warn', match: 'bad' }[p.verdict]}`} aria-hidden="true" />
      <div className="card pay-card">
        <div className="pay-card-h">
          <span className="xs muted pay-role">{ROLE_LABEL[x.role]}</span>
          {!pending && <VerdictChip v={p.verdict} />}
        </div>
        <div className="pay-name"><Icon name={x.kind === 'agent' || x.type === 'company' ? 'building' : x.type === 'person' ? 'user' : 'briefcase'} size={14} />{x.name ?? (x.bic ? <span className="num">{x.bic}</span> : <span className="muted">No name</span>)}</div>
        <div className="pay-facts xs">
          {x.bic && <span className="num">BIC {x.bic}</span>}
          {x.country && <span className="cl" style={{ gap: 5 }}><Flag cc={x.country} />{countryName(x.country)}{x.countryFrom && x.countryFrom !== 'address' && <span className="muted">(from {x.countryFrom === 'bic' ? 'BIC' : x.countryFrom === 'iban' ? 'IBAN' : 'residence'})</span>}</span>}
          {x.dateOfBirth && <span>born {x.dateOfBirth}{x.placeOfBirth ? `, ${x.placeOfBirth}` : ''}</span>}
          {x.account && <span className="num muted">{x.account}</span>}
          {x.identifiers.filter(i => !i.startsWith('BIC ')).map(i => <span key={i} className="num muted">{i}</span>)}
        </div>
        {x.address && <div className="xs muted">{x.address}</div>}
        {p.risk.lists.length > 0 && <div className="pay-risk xs"><Icon name="warn" size={12} />{p.risk.lists.join(' · ')}</div>}
        {p.hits.length > 0 && <HitList hits={p.hits} party={asParty(x, x.type ?? (x.kind === 'agent' ? 'company' : 'person'))} />}
        {!pending && p.notes.length > 0 && <div className="xs muted pay-notes">{p.notes.join(' · ')}</div>}
      </div>
    </li>
  );
}
