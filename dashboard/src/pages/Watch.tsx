import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import * as d3 from 'd3';
import * as topojson from 'topojson-client';
import type { Feature, Geometry } from 'geojson';
import type { Topology, GeometryCollection } from 'topojson-specification';
import WORLD from 'world-atlas/countries-110m.json?url';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { Flag } from '../components/Flag';
import { Badge, Chip } from '../components/Badges';
import { Icon } from '../lib/icons';
import { SIEVE } from '../data/snapshot';
import { ISO_NUMERIC, UNNUMBERED_FEATURES, countryName } from '../data/iso';
import { loadChanges, nightsOf, recordPath, sourceOf, type RawChanges } from '../data/changes';
import { loadEnforcement, money, KIND_LABEL as ACTION_LABEL, type RawEnforcement } from '../data/enforcement';
import { cssVar, fmt, host } from '../lib/format';
import { useTheme } from '../lib/theme';

type F = Feature<Geometry, { name?: string }> & { id: string };
type Layer = 'added' | 'removed' | 'enforcement' | 'news';
type Win = 7 | 30 | 90 | 365;

/** One thing that happened, placed on the map by the countries it concerns. */
interface Event { id: string; date: string; layer: Layer; countries: string[]; title: string; sub: string; to?: string; href?: string; tag?: string }

const ISO_BY_NUMERIC = Object.fromEntries(Object.entries(ISO_NUMERIC).map(([a, n]) => [n, a]));
const LAYERS: Layer[] = ['added', 'removed', 'enforcement', 'news'];
const LABEL: Record<Layer, string> = { added: 'New listings', removed: 'Delistings', enforcement: 'Enforcement actions', news: 'Breach news (unverified)' };
const COLOR: Record<Layer, string> = { added: 'var(--red)', removed: 'var(--green)', enforcement: 'var(--amber)', news: 'var(--violet)' };
/** Markers of different layers on one country sit side by side. */
const OFFSET: Record<Layer, [number, number]> = { added: [0, 0], removed: [9, 7], enforcement: [-9, 7], news: [0, -10] };
const WINDOWS: [Win, string][] = [[7, '7 days'], [30, '30 days'], [90, '90 days'], [365, '12 months']];

const minus = (date: string, days: number) => new Date(Date.parse(date) - days * 86_400_000).toISOString().slice(0, 10);

/** Everything in the snapshot that has a date and a country: listings, delistings, enforcement, news of suspected breaches. */
function eventsOf(changes: RawChanges | null, enforcement: RawEnforcement | null): Event[] {
  const out: Event[] = [];
  for (const night of nightsOf(changes)) {
    for (const layer of ['added', 'removed'] as const) {
      for (const r of night.records?.[layer] ?? []) {
        const src = SIEVE.byId[sourceOf(r.k)];
        out.push({
          id: `${layer}:${night.date}:${r.k}`, date: night.date, layer, countries: r.c ?? [],
          title: r.n ?? r.k.slice(r.k.indexOf('/') + 1), sub: src?.name ?? sourceOf(r.k), tag: r.p?.[0],
          to: layer === 'added' ? recordPath(r.k) : undefined,
        });
      }
    }
  }
  for (const a of enforcement?.actions ?? []) {
    out.push({
      id: 'enf:' + a.id, date: a.date, layer: 'enforcement', countries: a.targets,
      title: a.party ?? ACTION_LABEL[a.kind], sub: `${a.source} · ${ACTION_LABEL[a.kind]}${a.amount ? ' · ' + money(a.amount, a.currency) : ''}`,
      tag: a.programs[0], href: a.url,
    });
  }
  for (const s of enforcement?.suspected ?? []) {
    out.push({ id: 'news:' + s.url, date: s.seenAt.slice(0, 10), layer: 'news', countries: s.targets, title: s.title, sub: s.domain || host(s.url), tag: s.programs[0], href: s.url });
  }
  return out.sort((a, b) => b.date.localeCompare(a.date) || a.layer.localeCompare(b.layer));
}

/**
 * A map-first view of what moved in sanctions: listings and delistings from the nightly change log,
 * published enforcement actions and news of suspected breaches, placed on the countries they concern.
 */
export default function Watch() {
  const [params, setParams] = useSearchParams();
  const cc = params.get('country')?.toUpperCase() ?? null;
  const [changes, setChanges] = useState<RawChanges | null | undefined>(undefined);
  const [enforcement, setEnforcement] = useState<RawEnforcement | null | undefined>(undefined);
  const [win, setWin] = useState<Win>(30);
  const [on, setOn] = useState<Set<Layer>>(new Set(LAYERS));
  const [shown, setShown] = useState(40);

  useEffect(() => {
    document.title = 'Sanctions watch — Sieve';
    loadChanges().then(setChanges, () => setChanges(null));
    loadEnforcement().then(setEnforcement, () => setEnforcement(null));
  }, []);
  useEffect(() => setShown(40), [cc, win, on]);

  const loading = changes === undefined || enforcement === undefined;
  const all = useMemo(() => (loading ? [] : eventsOf(changes ?? null, enforcement ?? null)), [loading, changes, enforcement]);
  // The window ends at the latest night the snapshot knows, so a stale build still shows its own week.
  const end = useMemo(() => [SIEVE.snapshot.date, ...all.map(e => e.date)].sort().pop()!, [all]);
  const start = minus(end, win);
  const inWin = useMemo(() => all.filter(e => e.date > start && on.has(e.layer)), [all, start, on]);
  const feed = useMemo(() => (cc ? inWin.filter(e => e.countries.includes(cc)) : inWin), [inWin, cc]);

  const counts = useMemo(() => {
    const per: Record<Layer, Record<string, number>> = { added: {}, removed: {}, enforcement: {}, news: {} };
    const tot: Record<Layer, number> = { added: 0, removed: 0, enforcement: 0, news: 0 };
    for (const e of all) {
      if (e.date <= start) continue;
      tot[e.layer]++;
      for (const c of e.countries) per[e.layer][c] = (per[e.layer][c] ?? 0) + 1;
    }
    return { per, tot };
  }, [all, start]);
  // Exact listing counts per night (the per-record lists are capped at 200 per kind).
  const exact = useMemo(() => {
    let added = 0, removed = 0;
    for (const n of nightsOf(changes)) if (n.date > start) { added += n.added; removed += n.removed; }
    return { added, removed };
  }, [changes, start]);
  const penalties = useMemo(() => {
    const by: Record<string, number> = {};
    for (const a of enforcement?.actions ?? []) if (a.date > start && a.amount) by[a.currency] = (by[a.currency] ?? 0) + a.amount;
    return Object.entries(by).sort((a, b) => b[1] - a[1]);
  }, [enforcement, start]);

  const select = (c: string | null) => setParams(p => { const n = new URLSearchParams(p); if (c) n.set('country', c); else n.delete('country'); return n; }, { replace: true });
  const toggle = (l: Layer) => setOn(s => { const n = new Set(s); n.has(l) ? n.delete(l) : n.add(l); return n.size ? n : new Set(LAYERS); });

  return (
    <>
      <Header active="Watch" />
      <main className="wrap page watch">
        <section className="blk">
          <div className="blk-h">
            <h1>Sanctions watch</h1>
            <p>What moved in sanctions, on one map: new listings and delistings across {SIEVE.sources.filter(s => s.entities).length} official lists, enforcement actions and news of suspected breaches. Rebuilt every night at 03:00 UTC · latest night {end}</p>
          </div>

          <div className="watch-kpis">
            <Kpi layer="added" label="New listings" value={fmt(exact.added)} on={on} onClick={toggle} />
            <Kpi layer="removed" label="Delistings" value={fmt(exact.removed)} on={on} onClick={toggle} />
            <Kpi layer="enforcement" label="Enforcement actions" value={fmt(counts.tot.enforcement)} note={penalties.length ? penalties.map(([c, n]) => money(n, c)).join(' + ') + ' in penalties' : undefined} on={on} onClick={toggle} />
            <Kpi layer="news" label="Breach news" value={fmt(counts.tot.news)} note="Unverified press reports" on={on} onClick={toggle} />
          </div>

          <div className="filters watch-bar">
            <div className="seg" role="group" aria-label="Time window">{WINDOWS.map(([w, l]) => <button key={w} aria-pressed={win === w} onClick={() => setWin(w)}>{l}</button>)}</div>
            <span className="sp" />
            <span className="small muted">Click a figure above to show or hide its layer · click a country to focus on it</span>
          </div>

          <div className="watch-grid">
            <div className="card watch-map-card">
              <WatchMap counts={counts.per} on={on} cc={cc} onSelect={select} loading={loading} />
            </div>
            <aside className="card watch-feed" aria-label="Latest events">
              <div className="card-h">
                {cc ? <h3 className="cl"><Flag cc={cc} />{countryName(cc)}</h3> : <h3>Latest · {WINDOWS.find(w => w[0] === win)![1]}</h3>}
                {cc ? <button className="btn sm" onClick={() => select(null)}>All countries</button> : <span className="small muted num">{fmt(feed.length)}</span>}
              </div>
              {cc && <Dossier cc={cc} counts={counts.per} />}
              {loading ? <div className="empty"><div className="skl" style={{ width: 160, height: 12, margin: '0 auto' }} /></div>
                : !feed.length ? <div className="empty" style={{ padding: '32px 16px' }}><span className="small">Nothing in this window{cc ? ' for ' + countryName(cc) : ''}. Try a longer window.</span></div>
                : <ul className="watch-list">{feed.slice(0, shown).map(e => <Row key={e.id} e={e} onCountry={select} />)}</ul>}
              {feed.length > shown && <div className="map-foot"><span>Showing {shown} of {fmt(feed.length)}</span><button className="btn sm" onClick={() => setShown(s => s + 60)}>Show more</button></div>}
            </aside>
          </div>
          <p className="xs muted" style={{ marginTop: 12 }}>
            Listings are counted exactly per night; markers place the first 200 records of each kind per night by the countries they are linked to. Enforcement actions are placed on the countries the breached program targets. Breach news is what an article says, not a finding by any authority. Details: <Link to="/changes">What changed</Link> · <Link to="/monitoring">Monitoring</Link>.
          </p>
        </section>
      </main>
      <Footer />
    </>
  );
}

function Kpi({ layer, label, value, note, on, onClick }: { layer: Layer; label: string; value: string; note?: string; on: Set<Layer>; onClick: (l: Layer) => void }) {
  return (
    <button className={'card kpi watch-kpi' + (on.has(layer) ? '' : ' off')} aria-pressed={on.has(layer)} onClick={() => onClick(layer)}>
      <span className="l"><i className="wdot" style={{ background: COLOR[layer] }} />{label}</span>
      <span className="v num">{value}</span>
      {note && <span className="xs muted">{note}</span>}
    </button>
  );
}

function Row({ e, onCountry }: { e: Event; onCountry: (c: string) => void }) {
  const title = e.to ? <Link to={e.to}>{e.title}</Link> : e.href ? <a href={e.href} target="_blank" rel="noopener">{e.title}</a> : e.title;
  return (
    <li>
      <i className="wdot" style={{ background: COLOR[e.layer] }} title={LABEL[e.layer]} />
      <div className="watch-row">
        <div className="nm">{title}</div>
        <div className="xs muted">
          <span className="num">{e.date}</span> · {LABEL[e.layer].replace(' (unverified)', '')} · {e.sub}
          {e.layer === 'news' && <> · <Badge>unverified</Badge></>}
        </div>
        {(e.tag || e.countries.length > 0) && (
          <div className="watch-tags">
            {e.tag && <Chip accent>{e.tag}</Chip>}
            {e.countries.slice(0, 4).map(c => <button key={c} className="cl xs" title={'Focus on ' + countryName(c)} onClick={() => onCountry(c)}><Flag cc={c} />{c}</button>)}
          </div>
        )}
      </div>
    </li>
  );
}

function Dossier({ cc, counts }: { cc: string; counts: Record<Layer, Record<string, number>> }) {
  const c = SIEVE.countryByCc[cc];
  const top = c ? Object.entries(c.bySource).sort((a, b) => b[1] - a[1]).slice(0, 3) : [];
  return (
    <div className="watch-dossier">
      <div className="watch-dossier-k">
        <div><span className="xs muted">Listed entities</span><b className="num">{fmt(c?.total ?? 0)}</b></div>
        {LAYERS.map(l => <div key={l}><span className="xs muted">{LABEL[l].replace(' (unverified)', '')}</span><b className="num" style={{ color: counts[l][cc] ? COLOR[l] : undefined }}>{fmt(counts[l][cc] ?? 0)}</b></div>)}
      </div>
      {top.length > 0 && <div className="xs muted">Most listed by {top.map(([id, n]) => `${SIEVE.byId[id]?.name ?? id} (${fmt(n)})`).join(', ')}</div>}
      <Link className="btn sm" to={`/search?country=${cc}`}>Entities linked to {countryName(cc)} <Icon name="right" size={12} /></Link>
    </div>
  );
}

function WatchMap({ counts, on, cc, onSelect, loading }: { counts: Record<Layer, Record<string, number>>; on: Set<Layer>; cc: string | null; onSelect: (c: string | null) => void; loading: boolean }) {
  const { theme } = useTheme();
  const wrap = useRef<HTMLDivElement>(null);
  const [features, setFeatures] = useState<F[] | null>(null);
  const [size, setSize] = useState({ w: 800, h: 460 });
  const [tip, setTip] = useState<{ x: number; y: number; cc: string } | null>(null);

  useEffect(() => {
    fetch(WORLD).then(r => r.json()).then((t: Topology) => setFeatures((topojson.feature(t, t.objects.countries as GeometryCollection) as unknown as { features: F[] }).features
      .map(f => ({ ...f, id: f.id ?? UNNUMBERED_FEATURES[f.properties?.name ?? ''] ?? '' })))).catch(() => setFeatures([]));
  }, []);
  useEffect(() => { const el = wrap.current; if (!el) return; const ro = new ResizeObserver(() => setSize({ w: el.clientWidth, h: el.clientHeight })); ro.observe(el); return () => ro.disconnect(); }, []);

  const geo = useMemo(() => {
    if (!features) return null;
    const projection = d3.geoNaturalEarth1().fitExtent([[8, 8], [size.w - 8, size.h - 8]], { type: 'Sphere' });
    const path = d3.geoPath(projection);
    const max = d3.max(SIEVE.countries, c => c.total) ?? 1;
    const base = d3.scaleSequentialSqrt(d3.interpolateRgbBasis([cssVar('--map-0'), cssVar('--map-1')])).domain([0, max]);
    const centre: Record<string, [number, number]> = {};
    for (const f of features) { const c = ISO_BY_NUMERIC[f.id]; if (c) { const p = projection(d3.geoCentroid(f)); if (p) centre[c] = p; } }
    return { path, base, centre, sphere: path({ type: 'Sphere' }) ?? '' };
  }, [features, size, theme]);

  const markerMax = useMemo(() => Math.max(1, ...LAYERS.flatMap(l => Object.values(counts[l]))), [counts]);
  const radius = (n: number) => 3 + 13 * Math.sqrt(n / markerMax);

  const move = (e: React.MouseEvent, c: string) => {
    if (!wrap.current) return;
    const r = wrap.current.getBoundingClientRect(); let x = e.clientX - r.left + 14, y = e.clientY - r.top + 14;
    if (x > r.width - 240) x -= 254; if (y > r.height - 170) y -= 184;
    setTip({ x, y, cc: c });
  };

  return (
    <div className="map-wrap watch-map" ref={wrap}>
      {geo && (
        <svg viewBox={`0 0 ${size.w} ${size.h}`} role="img" aria-label="World map of recent sanctions events by country" onClick={e => { if (e.target === e.currentTarget) onSelect(null); }}>
          <path d={geo.sphere} fill="none" stroke="var(--border)" />
          {features!.map((f, i) => {
            const c = ISO_BY_NUMERIC[f.id], total = c ? SIEVE.countryByCc[c]?.total ?? 0 : 0;
            return <path key={f.id || "u" + i} d={geo.path(f) ?? ''} fill={total ? geo.base(total) : 'var(--map-empty)'} stroke={c && c === cc ? 'var(--heading)' : 'var(--map-stroke)'} strokeWidth={c && c === cc ? 1.4 : 0.5}
              style={{ cursor: c ? 'pointer' : 'default' }} onMouseMove={e => c && move(e, c)} onMouseLeave={() => setTip(null)} onClick={() => c && onSelect(c === cc ? null : c)} />;
          })}
          {LAYERS.filter(l => on.has(l)).map(l => (
            <g key={l} className={'watch-layer ' + l}>
              {Object.entries(counts[l]).filter(([c]) => geo.centre[c]).sort((a, b) => b[1] - a[1]).map(([c, n]) => {
                const [x, y] = geo.centre[c], [dx, dy] = OFFSET[l], r = radius(n);
                return (
                  <g key={c} transform={`translate(${x + dx},${y + dy})`} onMouseMove={e => move(e, c)} onMouseLeave={() => setTip(null)} onClick={() => onSelect(c === cc ? null : c)} style={{ cursor: 'pointer' }}>
                    {l === 'added' && <circle className="watch-pulse" r={r} fill="none" stroke={COLOR[l]} />}
                    {l === 'enforcement'
                      ? <rect x={-r * 0.8} y={-r * 0.8} width={r * 1.6} height={r * 1.6} transform="rotate(45)" fill={COLOR[l]} fillOpacity={0.75} stroke="var(--surface)" strokeWidth={0.8} />
                      : <circle r={r} fill={l === 'news' ? 'none' : COLOR[l]} fillOpacity={0.75} stroke={l === 'news' ? COLOR[l] : 'var(--surface)'} strokeWidth={l === 'news' ? 2 : 0.8} />}
                  </g>
                );
              })}
            </g>
          ))}
        </svg>
      )}
      {(!geo || loading) && <div className="empty"><div className="skl" style={{ width: 160, height: 12, margin: '0 auto' }} /></div>}
      <div className="legend">
        <span>Listed entities</span><span className="bar" style={{ background: `linear-gradient(90deg,${cssVar('--map-0')},${cssVar('--map-1')})` }} />
        {LAYERS.filter(l => on.has(l)).map(l => <span key={l} className="watch-leg"><i className={'wdot' + (l === 'news' ? ' ring' : l === 'enforcement' ? ' dia' : '')} style={{ background: l === 'news' ? 'transparent' : COLOR[l], borderColor: COLOR[l] }} />{LABEL[l].replace(' (unverified)', '')}</span>)}
      </div>
      {tip && (
        <div className="tip on" style={{ left: tip.x, top: tip.y }}>
          <div className="t"><Flag cc={tip.cc} />{countryName(tip.cc)}</div>
          <div className="row"><span>Listed entities</span><span className="num">{fmt(SIEVE.countryByCc[tip.cc]?.total ?? 0)}</span></div>
          {LAYERS.map(l => counts[l][tip.cc] ? <div key={l} className="row"><span><i className="wdot" style={{ background: COLOR[l] }} /> {LABEL[l]}</span><span className="num">{fmt(counts[l][tip.cc])}</span></div> : null)}
        </div>
      )}
    </div>
  );
}
