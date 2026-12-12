import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { Icon, TYPE_ICON } from '../lib/icons';
import { fmt } from '../lib/format';
import { SIEVE, fetchJson } from '../data/snapshot';
import { build, loadIndex, search, TYPE_BY_CODE, type Entry, type Index } from '../data/search';
import type { RawIndex, RawIndexEntry } from '../data/raw';

/** spans.json, written nightly by scripts/spans.mjs: the nights each record was published, as days after `since`. */
interface RawSpans {
  formatVersion: number; since: string; through: string; generatedAt?: string; sample?: boolean;
  records: Record<string, number[]>;
  /** Name and type code of records no longer published tonight. */
  names: Record<string, [string, string]>;
}

const DAY = 86_400_000;
const dayNo = (since: string, d: string) => Math.round((Date.parse(d + 'T00:00:00Z') - Date.parse(since + 'T00:00:00Z')) / DAY);
const dateOf = (since: string, n: number) => new Date(Date.parse(since + 'T00:00:00Z') + n * DAY).toISOString().slice(0, 10);
const long = (d: string) => new Date(d + 'T12:00:00Z').toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' });
const short = (d: string) => new Date(d + 'T12:00:00Z').toLocaleDateString('en-GB', { day: 'numeric', month: 'short', timeZone: 'UTC' });
const listName = (id: string) => SIEVE.byId[id]?.name ?? id;
const pairs = (s: number[]) => { const p: [number, number][] = []; for (let i = 0; i + 1 < s.length; i += 2) p.push([s[i], s[i + 1]]); return p; };

type State = 'on' | 'off' | 'before' | 'not-yet';
interface Verdict { state: State; line: string }

/** What the record's spans say about night `n`. */
function verdictOf(spans: RawSpans, s: number[] | undefined, n: number): Verdict {
  const since = spans.since;
  if (n < 0) return { state: 'before', line: `Sieve's nightly record begins on ${long(since)}` };
  // A record newer than tonight's spans file is published from tonight
  const ps = s?.length ? pairs(s) : [[dayNo(since, spans.through), dayNo(since, spans.through)] as [number, number]];
  const span = ps.find(([a, b]) => a <= n && n <= b);
  if (span) {
    const from = span[0] === 0 ? `Published since Sieve's first night, ${long(since)}` : `Published from ${long(dateOf(since, span[0]))}`;
    const to = span[1] >= dayNo(since, spans.through) ? ', and still on the list' : `, removed on ${long(dateOf(since, span[1] + 1))}`;
    return { state: 'on', line: from + to };
  }
  const next = ps.find(([a]) => a > n);
  const prev = [...ps].reverse().find(([, b]) => b < n);
  if (!prev) return { state: 'not-yet', line: `Not yet listed: first published on ${long(dateOf(since, next![0]))}` };
  const back = next ? `; back on ${long(dateOf(since, next[0]))}` : '';
  return { state: 'off', line: `Removed on ${long(dateOf(since, prev[1] + 1))}${back}` };
}

const STATE_LABEL: Record<State, string> = { on: 'On the list', off: 'Not on the list', 'not-yet': 'Not yet listed', before: 'Before the record' };

/** The search index with the records no longer published added from spans.json, so a removed name is found too. */
function withRemoved(ix: Index, spans: RawSpans): Index {
  const gone = Object.entries(spans.names).filter(([k]) => !ix.byKey.has(k));
  if (!gone.length) return ix;
  const code = Object.fromEntries(Object.entries(TYPE_BY_CODE).map(([c, t]) => [t, c])) as Record<Entry['type'], RawIndexEntry['t']>;
  const raw: RawIndexEntry[] = ix.entries.map(e => ({ k: e.key, n: e.name, a: e.aliases, t: code[e.type], s: e.source, c: e.countries, p: e.programs, f: e.shard, g: e.group, o: e.topics }));
  for (const [k, [n, t]] of gone) raw.push({ k, n, t: (t || 'E') as RawIndexEntry['t'], s: k.slice(0, k.indexOf('/')), c: [], p: [], f: -1 });
  return build({ entries: raw } as RawIndex);
}

/** The Data "History" tab: was a name on a list on a given night, and what the lists held that night. */
export default function History() {
  const [params, setParams] = useSearchParams();
  const [spans, setSpans] = useState<RawSpans | null | undefined>(undefined);
  const [ix, setIx] = useState<Index | null>(null);
  const [q, setQ] = useState(params.get('q') ?? '');
  const [query, setQuery] = useState(params.get('q') ?? '');
  useEffect(() => { document.title = 'History — Sieve'; }, []);
  useEffect(() => {
    fetchJson<RawSpans>('spans.json').then(setSpans, () => setSpans(null));
    loadIndex().then(setIx, () => setIx(null));
  }, []);

  const through = spans?.through ?? SIEVE.snapshot.date;
  const since = spans?.since ?? SIEVE.history[0]?.date ?? through;
  const last = dayNo(since, through);
  const wanted = params.get('d');
  const n = wanted && /^\d{4}-\d{2}-\d{2}$/.test(wanted) ? Math.min(last, dayNo(since, wanted)) : last;
  const date = dateOf(since, n);
  const setDate = (d: string) => { const p = new URLSearchParams(params); p.set('d', d); setParams(p, { replace: true }); };
  const ask = (text: string) => { setQ(text); setQuery(text); const p = new URLSearchParams(params); if (text) p.set('q', text); else p.delete('q'); setParams(p, { replace: true }); };

  const full = useMemo(() => (ix && spans ? withRemoved(ix, spans) : ix), [ix, spans]);
  const hits = useMemo(() => (full && query.trim() ? search(full, query, 0.86).slice(0, 40) : []), [full, query]);

  return (
    <>
      <Header active="Data" />
      <main className="wrap page hs">
        <div className="blk-h"><h1>History</h1><p>Was a name on a list on a given night? Pick a night and search: every record Sieve has collected, including those since removed</p></div>

        <Scrubber since={since} through={through} n={n} onPick={d => setDate(d)} />

        <div className="hs-grid">
          <section className="hs-main">
            <form className="card hs-q" onSubmit={e => { e.preventDefault(); ask(q.trim()); }}>
              <Icon name="search" size={16} />
              <input value={q} onChange={e => setQ(e.target.value)} placeholder="Name of a person, company or vessel" aria-label="Name" autoFocus />
              <input type="date" value={date} min={since} max={through} onChange={e => e.target.value && setDate(e.target.value)} aria-label="Night" />
              <button className="btn pri" type="submit">Look back</button>
            </form>
            {spans === null && <div className="callout" style={{ marginTop: 12 }}><Icon name="info" size={18} /><span>The record history is written with each night's lists and is not here yet. It appears after the next nightly run.</span></div>}

            {!query ? (
              spans && <Removed spans={spans} ask={ask} />
            ) : !full ? <p className="small muted" style={{ marginTop: 12 }}>Loading the index…</p> : !hits.length ? (
              <div className="card empty" style={{ marginTop: 12 }}><Icon name="search" size={30} /><h3>No record by that name</h3>Not on any list Sieve has collected since {long(since)}, under that name or a close spelling.</div>
            ) : (
              <>
                <p className="xs muted hs-count">{hits.length === 40 ? 'First 40 records' : `${hits.length} record${hits.length === 1 ? '' : 's'}`} named like “{query}”, as of the night of <b>{long(date)}</b></p>
                <ul className="hs-rows">
                  {spans && hits.map(h => <Row key={h.e.key} e={h.e} spans={spans} n={n} />)}
                </ul>
              </>
            )}
          </section>
          <Night date={date} through={through} />
        </div>

        <section className="card hs-about">
          <div className="card-h"><h3><Icon name="info" size={14} />How this works</h3></div>
          <div className="card-b small">
            <p>Each night Sieve notes which records every list publishes. This page keeps those nights for every record, from {long(since)} on, so a record that was removed still shows when it was there. A list that failed to load on a night is taken to hold what it held the night before.</p>
            <p>For dates before Sieve began collecting, the record's own page shows the listing date the list itself states. The lists' own notices are the authority: use this page to know where to look, not as proof.</p>
          </div>
        </section>
      </main>
      <Footer />
    </>
  );
}

/** Records published on the night, as a strip of nights to drag along. */
function Scrubber({ since, through, n, onPick }: { since: string; through: string; n: number; onPick: (d: string) => void }) {
  const last = dayNo(since, through);
  const rows = SIEVE.history.filter(h => h.date >= since && h.date <= through);
  const max = Math.max(1, ...rows.map(r => r.totalEntities));
  const min = Math.min(max, ...rows.map(r => r.totalEntities));
  const lo = min - (max - min) * 0.6;
  const ref = useRef<HTMLDivElement>(null);
  const W = 1000, H = 64;
  const x = (i: number) => (last ? (i / last) * W : W);
  const y = (v: number) => H - ((v - lo) / Math.max(1, max - lo)) * (H - 6);
  const pts = rows.map(r => [x(dayNo(since, r.date)), y(r.totalEntities)] as const);
  const line = pts.map((p, i) => `${i ? 'L' : 'M'}${p[0].toFixed(1)},${p[1].toFixed(1)}`).join('');
  const area = pts.length ? `${line}L${pts[pts.length - 1][0]},${H}L${pts[0][0]},${H}Z` : '';
  const pick = (clientX: number) => {
    const r = ref.current!.getBoundingClientRect();
    onPick(dateOf(since, Math.round(Math.max(0, Math.min(1, (clientX - r.left) / r.width)) * last)));
  };
  const months = useMemo(() => {
    const out: { i: number; l: string }[] = [];
    for (let i = 0; i <= last; i++) { const d = dateOf(since, i); if (d.endsWith('-01')) out.push({ i, l: short(d).split(' ')[1] }); }
    return out;
  }, [since, last]);
  return (
    <div className="card hs-scrub">
      <div className="hs-scrub-h">
        <span className="xs muted">Night</span>
        <b className="hs-date">{long(dateOf(since, n))}</b>
        {n < last && <button className="btn sm" onClick={() => onPick(through)}>Tonight</button>}
        <span className="xs muted hs-range num">{short(since)} – {short(through)}</span>
      </div>
      <div ref={ref} className="hs-strip" role="slider" tabIndex={0} aria-label="Night" aria-valuemin={0} aria-valuemax={last} aria-valuenow={n} aria-valuetext={dateOf(since, n)}
        onPointerDown={e => { (e.target as Element).setPointerCapture?.(e.pointerId); pick(e.clientX); }}
        onPointerMove={e => { if (e.buttons) pick(e.clientX); }}
        onKeyDown={e => { const step = e.key === 'ArrowLeft' ? -1 : e.key === 'ArrowRight' ? 1 : 0; if (step) { e.preventDefault(); onPick(dateOf(since, Math.max(0, Math.min(last, n + step)))); } }}>
        <svg viewBox={`0 0 ${W} ${H}`} preserveAspectRatio="none" aria-hidden="true">
          {area && <path className="hs-area" d={area} />}
          {line && <path className="hs-line" d={line} vectorEffect="non-scaling-stroke" />}
          <rect className="hs-past" x={0} y={0} width={x(n)} height={H} />
        </svg>
        <i className="hs-mark" style={{ left: `${last ? (n / last) * 100 : 100}%` }}><span style={{ transform: `translateX(-${last ? Math.round((n / last) * 100) : 100}%)` }}>{short(dateOf(since, n))}</span></i>
        {months.map(m => <em key={m.i} className="hs-month" style={{ left: `${(m.i / Math.max(1, last)) * 100}%` }}>{m.l}</em>)}
      </div>
    </div>
  );
}

function Row({ e, spans, n }: { e: Entry; spans: RawSpans; n: number }) {
  const s = spans.records[e.key];
  const v = verdictOf(spans, s, n);
  const last = dayNo(spans.since, spans.through);
  const live = e.shard >= 0;
  const ps = s?.length ? pairs(s) : [[last, last] as [number, number]];
  const pct = (i: number) => `${(i / Math.max(1, last + 1)) * 100}%`;
  return (
    <li className={`card hs-row ${v.state}`}>
      <div className="hs-row-h">
        <span className={`hs-chip ${v.state}`}>{STATE_LABEL[v.state]}</span>
        <span className="hs-name">
          <Icon name={TYPE_ICON[e.type]} size={14} />
          {live ? <Link to={`/entity/${e.source}/${encodeURIComponent(e.id)}`}>{e.name}</Link> : e.name}
        </span>
        <span className="xs muted hs-list">{listName(e.source)}{!live && ' · removed'}</span>
      </div>
      <div className="hs-bar" aria-hidden="true">
        {ps.map(([a, b]) => <i key={a} style={{ left: pct(a), width: pct(b - a + 1) }} />)}
        {n >= 0 && <b style={{ left: pct(n + 0.5) }} />}
      </div>
      <p className="xs hs-line-t">{v.line}.</p>
    </li>
  );
}

/** What the lists held on the night, against tonight. */
function Night({ date, through }: { date: string; through: string }) {
  const hist = SIEVE.history;
  const then = [...hist].reverse().find(h => h.date <= date);
  const now = hist[hist.length - 1];
  if (!then || !now) return <aside className="card hs-night"><div className="card-b small muted">No list totals for that night.</div></aside>;
  const same = then.date === now.date;
  const lists = Object.keys({ ...then.bySource, ...now.bySource });
  const diffs = lists.map(l => ({ l, a: then.bySource?.[l] ?? 0, b: now.bySource?.[l] ?? 0 })).filter(d => !same && d.a !== d.b).sort((p, q) => Math.abs(q.b - q.a) - Math.abs(p.b - p.a));
  const delta = now.totalEntities - then.totalEntities;
  return (
    <aside className="card hs-night">
      <div className="card-h"><h3><Icon name="list" size={14} />The lists that night</h3></div>
      <div className="card-b">
        <div className="hs-tot">
          <div><b className="num">{fmt(then.totalEntities)}</b><span className="xs muted">records on {short(then.date)}</span></div>
          <div><b className="num">{Object.keys(then.bySource ?? {}).length}</b><span className="xs muted">lists loaded</span></div>
        </div>
        {same ? <p className="xs muted">The latest night, {long(through)}. Pick an earlier night to compare it with tonight.</p> : (
          <>
            <p className="xs muted">Since then: <b className={`num ${delta >= 0 ? 'hs-up' : 'hs-down'}`}>{delta >= 0 ? '+' : '−'}{fmt(Math.abs(delta))}</b> records to {fmt(now.totalEntities)} tonight{then.date !== date ? ` (the nearest night with totals is ${short(then.date)})` : ''}.</p>
            {diffs.length > 0 && (
              <table className="hs-diff">
                <thead><tr><th>List</th><th className="num">Then</th><th className="num">Tonight</th></tr></thead>
                <tbody>
                  {diffs.slice(0, 10).map(d => (
                    <tr key={d.l}><td><Link to={`/source/${d.l}`}>{listName(d.l)}</Link></td><td className="num">{d.a ? fmt(d.a) : '—'}</td><td className="num">{d.b ? fmt(d.b) : '—'} <span className={d.b >= d.a ? 'hs-up' : 'hs-down'}>{d.b >= d.a ? '+' : '−'}{fmt(Math.abs(d.b - d.a))}</span></td></tr>
                  ))}
                </tbody>
              </table>
            )}
            {diffs.length > 10 && <p className="xs muted">{diffs.length - 10} more lists changed.</p>}
          </>
        )}
      </div>
    </aside>
  );
}

/** Before a search: the records removed since collection began, as a way in. */
function Removed({ spans, ask }: { spans: RawSpans; ask: (q: string) => void }) {
  const rows = Object.entries(spans.names)
    .map(([k, [name]]) => { const s = spans.records[k] ?? []; return { k, name, left: s.length ? s[s.length - 1] + 1 : 0 }; })
    .sort((a, b) => b.left - a.left).slice(0, 12);
  if (!rows.length) return null;
  return (
    <section className="card hs-removed">
      <div className="card-h"><h3><Icon name="trend" size={14} />Recently removed</h3><span className="xs muted">{fmt(Object.keys(spans.names).length)} records removed since {short(spans.since)}</span></div>
      <ul>
        {rows.map(r => (
          <li key={r.k}><button className="hs-link" onClick={() => ask(r.name)}>{r.name}</button><span className="xs muted">{listName(r.k.slice(0, r.k.indexOf('/')))} · removed {short(dateOf(spans.since, r.left))}</span></li>
        ))}
      </ul>
    </section>
  );
}
