import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { HBar } from '../components/HBar';
import { Icon } from '../lib/icons';
import { fmt } from '../lib/format';
import { useToast } from '../lib/useToast';
import { SIEVE } from '../data/snapshot';
import { loadIndex, type Index } from '../data/search';
import { answerKeyCsv, customersCsv, generate, score, VARIATION_LABEL, type Score, type TestRow } from '../testdata/gen';
import { rescreen } from '../rescreen/run';
import { saveStored } from '../rescreen/store';

const SIZES = [100, 500, 1000, 5000];
const SHARES: [number, string][] = [[0.1, '10%'], [0.25, '25%'], [0.5, '50%']];
const LISTS: [string, string, string[] | undefined][] = [
  ['all', 'All lists', undefined], ['eu', 'EU', ['EU_CONSOLIDATED']], ['us', 'OFAC SDN', ['OFAC_SDN']], ['un', 'UN', ['UN_CONSOLIDATED']], ['uk', 'UK', ['UK_HMT', 'UK_FCDO']],
];

function save(name: string, text: string) {
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob([text], { type: 'text/csv' }));
  a.download = name; a.click(); URL.revokeObjectURL(a.href);
}

/** The Data "Test data" tab: a customer file with listed parties hidden in it, and the answer key, to test any screening system. */
export default function TestData() {
  const [ix, setIx] = useState<Index | null>(null);
  const [size, setSize] = useState(500);
  const [share, setShare] = useState(0.25);
  const [list, setList] = useState('all');
  const [facts, setFacts] = useState(true);
  const [seed, setSeed] = useState(2026);
  const [answers, setAnswers] = useState(true);
  const [run, setRun] = useState<{ s: Score; ms: number } | null>(null);
  const [progress, setProgress] = useState<number | null>(null);
  const toast = useToast();
  const nav = useNavigate();
  useEffect(() => { document.title = 'Test data — Sieve'; }, []);
  useEffect(() => { loadIndex().then(setIx, () => setIx(null)); }, []);

  const lists = LISTS.find(l => l[0] === list)![2];
  const rows: TestRow[] = useMemo(() => (ix ? generate(ix.entries, { size, hitShare: share, seed, lists, withFacts: facts }) : []), [ix, size, share, seed, lists, facts]);
  useEffect(() => setRun(null), [rows]);
  const listed = rows.filter(r => r.expect === 'hit').length;
  const near = rows.filter(r => r.variation === 'near-miss').length;
  const stem = `sieve-test-${size}-${list}-${seed}`;

  const scoreSieve = async () => {
    setProgress(0);
    try {
      const r = await rescreen(rows.map(x => x.customer), { scope: 'all', onProgress: setProgress });
      const flagged = new Set(r.rows.filter(x => x.hits.length).map(x => x.customer.ref));
      setRun({ s: score(rows, ref => flagged.has(ref)), ms: r.ms });
    } finally { setProgress(null); }
  };
  const openInRescreen = () => {
    saveStored({ customers: rows.map(x => x.customer), file: `${stem}.csv`, savedAt: new Date().toISOString() });
    nav('/rescreen');
  };

  return (
    <>
      <Header active="Data" />
      {toast.node}
      <main className="wrap page td">
        <div className="blk-h"><h1>Test data</h1><p>A customer file with listed parties hidden in it the way real data spells them, and the answer key: test any screening system, or tune its threshold</p></div>

        <div className="td-grid">
          <section className="card td-set">
            <div className="card-h"><h3><Icon name="funnel" size={14} />Make a file</h3></div>
            <div className="card-b td-form">
              <label><span className="xs muted">Customers</span>
                <div className="seg" role="group" aria-label="Customers">{SIZES.map(n => <button key={n} aria-pressed={size === n} onClick={() => setSize(n)}>{fmt(n)}</button>)}</div></label>
              <label><span className="xs muted">Listed among them</span>
                <div className="seg" role="group" aria-label="Listed share">{SHARES.map(([v, l]) => <button key={v} aria-pressed={share === v} onClick={() => setShare(v)}>{l}</button>)}</div></label>
              <label><span className="xs muted">Listed parties from</span>
                <div className="seg" role="group" aria-label="Lists">{LISTS.map(([id, l]) => <button key={id} aria-pressed={list === id} onClick={() => setList(id)}>{l}</button>)}</div></label>
              <label className="td-check"><input type="checkbox" checked={facts} onChange={e => setFacts(e.target.checked)} />Add date of birth, country and some ID numbers</label>
              <label><span className="xs muted">Seed: the same seed and settings give the same file</span>
                <span className="td-seed"><input type="number" value={seed} onChange={e => setSeed(Number(e.target.value) || 0)} aria-label="Seed" /><button className="btn sm" onClick={() => setSeed(Math.floor(Math.random() * 1e6))}>New seed</button></span></label>
            </div>
            <div className="card-b td-dl">
              <button className="btn pri" disabled={!rows.length} onClick={() => { save(`${stem}.csv`, customersCsv(rows)); toast.show('Customer file downloaded'); }}><Icon name="download" size={14} />Customer file (CSV)</button>
              <button className="btn" disabled={!rows.length} onClick={() => { save(`${stem}-answers.csv`, answerKeyCsv(rows)); toast.show('Answer key downloaded'); }}><Icon name="download" size={14} />Answer key (CSV)</button>
              <button className="btn" disabled={!rows.length} onClick={openInRescreen}><Icon name="shield" size={14} />Open in Daily rescreen</button>
            </div>
            <p className="pay-local xs"><Icon name="shield" size={13} />Made in your browser from tonight's lists ({SIEVE.snapshot.date}). Names that are not listed are invented or mixed from listed names; none is a listed name.</p>
          </section>

          <section className="td-out">
            <div className="card td-sum">
              <div className="card-b">
                <div className="rs-kpis">
                  <div><b className="num">{fmt(rows.length)}</b><span className="xs muted">customers</span></div>
                  <div><b className="num" style={{ color: 'var(--red)' }}>{fmt(listed)}</b><span className="xs muted">listed, in disguise</span></div>
                  <div><b className="num" style={{ color: 'var(--amber)' }}>{fmt(near)}</b><span className="xs muted">near misses</span></div>
                  <div><b className="num" style={{ color: 'var(--green)' }}>{fmt(rows.length - listed - near)}</b><span className="xs muted">clean</span></div>
                </div>
                <div className="pay-meta">
                  <button className="btn sm pri" disabled={!rows.length || progress !== null} onClick={scoreSieve}><Icon name="check" size={13} />{progress !== null ? `Screening ${fmt(progress)} of ${fmt(rows.length)}…` : 'Score Sieve on it'}</button>
                  <label className="td-check xs"><input type="checkbox" checked={answers} onChange={e => setAnswers(e.target.checked)} />Show answers</label>
                </div>
                {run && <Result s={run.s} ms={run.ms} />}
              </div>
            </div>

            {!ix ? <div className="card empty" style={{ marginTop: 12 }}><span className="small">Loading tonight's lists…</span></div> : (
              <div className="card td-table">
                <table>
                  <thead><tr><th>id</th><th>Name</th><th>Born</th><th>Country</th>{answers && <><th>Expected</th><th>How it was made</th></>}</tr></thead>
                  <tbody>
                    {rows.slice(0, 40).map(x => (
                      <tr key={x.customer.ref}>
                        <td className="num muted">{x.customer.ref}</td>
                        <td><b>{x.customer.name}</b></td>
                        <td className="num">{x.customer.dateOfBirth ?? ''}</td>
                        <td className="num">{x.customer.country ?? ''}</td>
                        {answers && <>
                          <td><span className={`td-chip ${x.expect}`}>{x.expect === 'hit' ? 'Hit' : 'No hit'}</span></td>
                          <td className="xs">{VARIATION_LABEL[x.variation]}{x.listedName && x.variation !== 'exact' && <span className="muted"> · listed as {x.listedName}</span>}</td>
                        </>}
                      </tr>
                    ))}
                  </tbody>
                </table>
                {rows.length > 40 && <p className="xs muted td-more">First 40 of {fmt(rows.length)}. The files have them all.</p>}
              </div>
            )}
          </section>
        </div>
      </main>
      <Footer />
    </>
  );
}

function Result({ s, ms }: { s: Score; ms: number }) {
  const recall = s.tp / Math.max(1, s.tp + s.fn);
  const fpr = s.fp / Math.max(1, s.fp + s.tn);
  const vs = Object.entries(s.byVariation).sort((a, b) => a[1].ok / a[1].n - b[1].ok / b[1].n);
  return (
    <div className="td-res">
      <p className="small">Sieve, at its default threshold, raised <b>{Math.round(recall * 100)}%</b> of the listed customers ({fmt(s.tp)} of {fmt(s.tp + s.fn)}) and <b>{(fpr * 100).toFixed(1)}%</b> of the others ({fmt(s.fp)} of {fmt(s.fp + s.tn)}) in {(ms / 1000).toFixed(1)} s.</p>
      <div className="td-bars">
        {vs.map(([v, b]) => <HBar key={v} label={VARIATION_LABEL[v as keyof typeof VARIATION_LABEL]} pct={(100 * b.ok) / b.n} value={`${b.ok}/${b.n}`} accent={b.ok === b.n} />)}
      </div>
      <p className="xs muted">Each bar counts the customers handled right: listed ones raised, others not. A near miss raised is a false alert worth a look, not always a fault: it shares a name with a listed party.</p>
    </div>
  );
}
