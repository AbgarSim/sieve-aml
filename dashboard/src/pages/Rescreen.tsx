import { useEffect, useMemo, useState } from 'react';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { Flag } from '../components/Flag';
import { HitList, VerdictChip } from '../components/PartyHits';
import { Icon } from '../lib/icons';
import { fmt } from '../lib/format';
import { useToast } from '../lib/useToast';
import { SIEVE } from '../data/snapshot';
import { asParty, EXAMPLE_CSV, readCustomers, type Customer } from '../rescreen/csv';
import { rescreen, seenOf, toCsv, type Rescreen as Result, type Scope } from '../rescreen/run';
import { forget, loadStored, saveStored, type Stored } from '../rescreen/store';
import type { Verdict } from '../onboarding/types';

const SCOPES: [Scope, string, string][] = [
  ['all', 'All lists', 'Every list in tonight\'s snapshot'],
  ['eu', 'EU financial sanctions', 'Only the EU consolidated list: the daily check the EU Instant Payments Regulation (Art. 5d) asks of payment providers'],
];
type Show = 'hits' | 'new' | 'all';
const COLUMN_LABEL: Record<string, string> = { ref: 'id', type: 'type', name: 'name', aliases: 'aliases', dateOfBirth: 'date of birth', country: 'country', identifiers: 'ID number', address: 'address' };
const when = (iso?: string) => (iso ? new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) : '');

/** Keep a customer file in this browser and rescreen it against each night's lists, seeing what is new since the last check. */
export default function Rescreen() {
  const [stored, setStored] = useState<Stored | null>(() => loadStored());
  const [scope, setScope] = useState<Scope>(() => stored?.last?.scope ?? 'all');
  const [result, setResult] = useState<Result | null>(null);
  const [progress, setProgress] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);
  const [show, setShow] = useState<Show>('hits');
  const toast = useToast();
  useEffect(() => { document.title = 'Daily rescreen — Sieve'; }, []);

  const customers = stored?.customers ?? [];
  const tonight = SIEVE.snapshot.date;
  const due = !!stored?.last && stored.last.snapshot !== tonight;

  const take = (text: string, file?: string) => {
    setError(null); setResult(null);
    try {
      const r = readCustomers(text);
      const s: Stored = { customers: r.customers, file, savedAt: new Date().toISOString() };
      const kept = saveStored(s);
      setStored(s);
      setNote(`${fmt(r.customers.length)} customers read from the columns ${r.columns.map(c => COLUMN_LABEL[c] ?? c).join(', ')}${r.skipped ? `; ${r.skipped} rows without a name skipped` : ''}${r.truncated ? '; only the first 5,000 kept' : ''}.${kept ? '' : ' The file is too large to keep in this browser, so it will be gone after a reload.'}`);
    } catch (e) { setError(e instanceof Error ? e.message : String(e)); }
  };
  const open = (f: File) => f.text().then(t => take(t, f.name));

  const run = async () => {
    if (!stored) return;
    setError(null); setProgress(0);
    try {
      const r = await rescreen(stored.customers, { scope, seen: stored.last?.scope === scope ? stored.last.seen : undefined, since: stored.last?.scope === scope ? stored.last.at : undefined, onProgress: setProgress });
      setResult(r);
      setShow(r.fresh ? 'new' : 'hits');
      const s = { ...stored, last: { at: r.at, snapshot: r.snapshot, scope, seen: seenOf(r) } };
      saveStored(s); setStored(s);
    } catch (e) { setError('Rescreen failed: ' + (e instanceof Error ? e.message : String(e))); } finally { setProgress(null); }
  };
  const drop = () => { forget(); setStored(null); setResult(null); setNote(null); };
  const download = () => {
    if (!result) return;
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([toCsv(result)], { type: 'text/csv' }));
    a.download = `sieve-rescreen-${result.at.slice(0, 10)}.csv`;
    a.click(); URL.revokeObjectURL(a.href);
    toast.show('Results downloaded');
  };

  const counts = useMemo(() => {
    const c: Record<Verdict, number> = { clear: 0, review: 0, match: 0 };
    for (const r of result?.rows ?? []) c[r.verdict]++;
    return c;
  }, [result]);
  const rows = (result?.rows ?? []).filter(r => show === 'all' || (show === 'new' ? r.hits.some(h => h.isNew) : r.hits.length > 0))
    .sort((a, b) => Number(b.hits.some(h => h.isNew)) - Number(a.hits.some(h => h.isNew)) || ['match', 'review', 'clear'].indexOf(a.verdict) - ['match', 'review', 'clear'].indexOf(b.verdict));

  return (
    <>
      <Header active="Screen" />
      {toast.node}
      <main className="wrap page rs">
        <div className="blk-h"><h1>Daily rescreen</h1><p>Keep your customer file in this browser and check it against each night's lists: see who matches, and what is new since your last check</p></div>

        <div className="rs-grid">
          <section className="card rs-in">
            <div className="card-h"><h3><Icon name="list" size={14} />Customers</h3>{stored && <button className="btn sm" onClick={drop} title="Remove the customer file and the last check from this browser"><Icon name="x" size={13} />Forget</button>}</div>
            <div className="card-b">
              {stored ? (
                <>
                  <p className="rs-file"><b className="num">{fmt(customers.length)}</b> customers{stored.file && <> from <span className="num">{stored.file}</span></>}<span className="xs muted"> · saved {when(stored.savedAt)}</span></p>
                  <p className="xs muted">{customers.filter(c => c.type === 'person').length} people, {customers.filter(c => c.type === 'company').length} companies · {customers.filter(c => c.dateOfBirth).length} with a date of birth · {customers.filter(c => c.country).length} with a country</p>
                </>
              ) : (
                <p className="small">Open a CSV with a header row. Columns are found by name: <span className="num">name</span> (required), <span className="num">id</span>, <span className="num">type</span> (person or company), <span className="num">date of birth</span>, <span className="num">country</span> (two letters), <span className="num">id number</span>, <span className="num">address</span>, <span className="num">aliases</span>.</p>
              )}
              <div className="rs-actions">
                <label className="btn sm"><Icon name="doc" size={13} />{stored ? 'Replace file' : 'Open CSV'}<input type="file" accept=".csv,.tsv,.txt,text/csv" hidden onChange={e => { const f = e.target.files?.[0]; if (f) void open(f); e.target.value = ''; }} /></label>
                <button className="btn sm" onClick={() => take(EXAMPLE_CSV, 'example-customers.csv')}>Try an example file</button>
              </div>
              {note && <p className="xs muted">{note}</p>}
              {error && <div className="callout" style={{ borderColor: 'var(--red)', marginTop: 10 }}><Icon name="warn" size={18} /><span>{error}</span></div>}
            </div>
            <div className="card-b rs-scope">
              <span className="xs muted">Check against</span>
              <div className="seg" role="group" aria-label="Lists to check against">{SCOPES.map(([s, l, t]) => <button key={s} aria-pressed={scope === s} title={t} onClick={() => setScope(s)}>{l}</button>)}</div>
              <p className="xs muted">{SCOPES.find(s => s[0] === scope)![2]}.</p>
              <button className="btn pri" disabled={!stored || progress !== null} onClick={run}>
                <Icon name="shield" size={14} />{progress !== null ? `Screening ${fmt(progress)} of ${fmt(customers.length)}…` : due ? 'Rescreen against tonight\'s lists' : 'Screen customers'}
              </button>
              {progress !== null && <div className="rs-bar" aria-hidden="true"><i style={{ width: `${(100 * progress) / Math.max(1, customers.length)}%` }} /></div>}
              {stored?.last && <p className="xs muted">Last check {when(stored.last.at)} against the snapshot of <span className="num">{stored.last.snapshot}</span>{due ? <b className="rs-due"> · new lists tonight ({tonight})</b> : ' · up to date'}</p>}
            </div>
            <p className="pay-local xs"><Icon name="shield" size={13} />Runs in your browser. The file stays on this device (browser storage) and is never uploaded.</p>
          </section>

          <section className="rs-out">
            {!result ? (
              <div className="card empty">
                <Icon name="shield" size={36} /><h3>Results appear here</h3>
                Each customer is screened by name with the date of birth, country, ID numbers and address you give as evidence. Hits that were not there at your last check on this device are marked New, and records that joined a list in the last 30 nights show the night they did.
              </div>
            ) : (
              <>
                <div className={`card ob-verdict ${result.fresh ? 'bad' : counts.match ? 'bad' : counts.review ? 'warn' : 'ok'}`}>
                  <div className="card-b">
                    <div className="rs-kpis">
                      <div><b className="num rs-new">{fmt(result.fresh)}</b><span className="xs muted">{result.since ? `new since ${when(result.since)}` : 'new (first check here)'}</span></div>
                      <div><b className="num" style={{ color: 'var(--red)' }}>{fmt(counts.match)}</b><span className="xs muted">match</span></div>
                      <div><b className="num" style={{ color: 'var(--amber)' }}>{fmt(counts.review)}</b><span className="xs muted">to review</span></div>
                      <div><b className="num" style={{ color: 'var(--green)' }}>{fmt(counts.clear)}</b><span className="xs muted">clear</span></div>
                    </div>
                    <div className="pay-meta">
                      <div className="seg" role="group" aria-label="Show">{([['new', 'New'], ['hits', 'With hits'], ['all', 'All']] as [Show, string][]).map(([s, l]) => <button key={s} aria-pressed={show === s} onClick={() => setShow(s)}>{l}</button>)}</div>
                      <button className="btn sm" onClick={download}><Icon name="download" size={13} />Download CSV</button>
                      <span className="xs muted num">{fmt(result.rows.length)} customers · {(result.ms / 1000).toFixed(1)} s · snapshot {result.snapshot} · {result.scope === 'eu' ? 'EU consolidated list' : `${result.dataset.lists} lists, ${fmt(result.dataset.records)} records`} · threshold {result.threshold.toFixed(2)}</span>
                    </div>
                  </div>
                </div>
                {!rows.length ? <div className="card empty" style={{ marginTop: 12 }}><span className="small">{show === 'new' ? 'Nothing new since the last check.' : 'No customer has a hit.'}</span></div> : (
                  <ul className="rs-rows">
                    {rows.slice(0, 300).map(r => <Row key={r.customer.ref} r={r} />)}
                  </ul>
                )}
                {rows.length > 300 && <p className="xs muted">Showing 300 of {fmt(rows.length)}. The CSV has them all.</p>}
              </>
            )}
          </section>
        </div>
      </main>
      <Footer />
    </>
  );
}

function Row({ r }: { r: Result['rows'][number] }) {
  const c: Customer = r.customer;
  const fresh = r.hits.some(h => h.isNew);
  return (
    <li className={'card rs-row' + (fresh ? ' fresh' : '')}>
      <div className="rs-row-h">
        <VerdictChip v={r.verdict} />
        <span className="rs-name"><Icon name={c.type === 'company' ? 'building' : 'user'} size={14} />{c.name}</span>
        {fresh && <span className="rs-tag">New</span>}
        <span className="xs muted num rs-ref">{c.ref}</span>
      </div>
      <div className="pay-facts xs">
        {c.country && <span><Flag cc={c.country} />{c.country}</span>}
        {c.dateOfBirth && <span className="num">born {c.dateOfBirth}</span>}
        {c.identifiers.length > 0 && <span className="num">ID {c.identifiers.join(', ')}</span>}
      </div>
      {r.hits.length > 0 && <HitList hits={r.hits} party={asParty(c)} />}
      {r.hits.some(h => h.isNew || h.listed) && <div className="rs-why xs">{r.hits.filter(h => h.isNew || h.listed).map(h => <span key={h.key}>{h.name}: {h.isNew ? 'new since the last check' : ''}{h.isNew && h.listed ? ', ' : ''}{h.listed ? `listed on the night of ${h.listed}` : ''}</span>)}</div>}
      {r.verdict !== 'clear' && r.notes.length > 0 && <p className="xs muted">{r.notes.join('. ')}.</p>}
    </li>
  );
}
