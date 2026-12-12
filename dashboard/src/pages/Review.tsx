import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import * as d3 from 'd3';
import * as topojson from 'topojson-client';
import type { Feature, Geometry } from 'geojson';
import type { Topology, GeometryCollection } from 'topojson-specification';
import WORLD from 'world-atlas/countries-110m.json?url';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { Flag } from '../components/Flag';
import { HBar } from '../components/HBar';
import { StatTile } from '../components/StatTile';
import { Icon } from '../lib/icons';
import { SIEVE, fetchJson } from '../data/snapshot';
import { ISO_NUMERIC, UNNUMBERED_FEATURES, countryName } from '../data/iso';
import { REGIME_BY_ID } from '../data/regimes';
import { money } from '../data/enforcement';
import { cssVar, fmt } from '../lib/format';
import { useTheme } from '../lib/theme';
import { useToast } from '../lib/useToast';

/** review-<year>.json, written nightly by scripts/review.mjs. */
export interface RawReview {
  formatVersion: number; year: number; generatedAt: string; sample?: boolean;
  listings: {
    records: number; entities: number; through: string | null; byMonth: number[]; bySource: Record<string, number>; byCountry: Record<string, number>;
    byType: Record<string, number>; byRegime: Record<string, number>; vessels: number;
    topDays: { date: string; records: number; bySource: Record<string, number> }[];
    pairs: [string, string, number][]; excluded: { source: string; date: string; records: number }[];
  };
  exportControls: { records: number };
  enforcement: {
    actions: number; byAuthority: Record<string, number>; byMonth: number[]; penalties: Record<string, number>;
    largest: { source: string; date: string; party?: string; amount: number; currency: string; programs?: string[]; url: string }[];
    notices: number; noticesBySource: Record<string, number>;
  };
  lists: { first: { date: string; records: number; lists: number } | null; last: { date: string; records: number; lists: number } | null };
}

type F = Feature<Geometry, { name: string }> & { id: string };
const ISO_BY_NUMERIC = Object.fromEntries(Object.entries(ISO_NUMERIC).map(([a, n]) => [n, a]));
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const MONTH_NAME = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
const TYPE_LABEL: Record<string, string> = { I: 'People', E: 'Entities', C: 'Companies', O: 'Organisations', V: 'Vessels', A: 'Aircraft', W: 'Wallets', S: 'Securities' };
const AUTHORITY: Record<string, string> = { FINCEN: 'FinCEN' };
const day = (d: string) => new Date(d + 'T12:00:00Z').toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' });
const plural = (n: number, one: string, many = one + 's') => `${fmt(n)} ${n === 1 ? one : many}`;
const listName = (id: string) => SIEVE.byId[id]?.name ?? id;
const sorted = (o: Record<string, number>) => Object.entries(o).sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));

/** The year shown when the address names none: last year in January, while this year has barely begun. */
const defaultYear = () => { const d = new Date(); return d.getUTCMonth() === 0 ? d.getUTCFullYear() - 1 : d.getUTCFullYear(); };

/** The year in sanctions, on one page: what the lists added, who acted and where, from review-<year>.json. */
export default function Review() {
  const { year: param } = useParams();
  const year = Number(param) || defaultYear();
  const [review, setReview] = useState<RawReview | null | undefined>(undefined);
  useEffect(() => { document.title = `Sanctions ${year} in review — Sieve`; }, [year]);
  useEffect(() => {
    let live = true;
    setReview(undefined);
    fetchJson<RawReview>(`review-${year}.json`).then(r => live && setReview(r), () => live && setReview(null));
    return () => { live = false; };
  }, [year]);
  return (
    <>
      <Header active="Watch" tab="/review" />
      <main className="wrap page rv">
        {review === undefined && <div className="card empty"><div className="skl" style={{ width: 160, height: 12, margin: '0 auto' }} /></div>}
        {review === null && <div className="card empty"><Icon name="info" size={36} /><h3>No review of {year} yet</h3>The nightly build writes it from the lists' own listing dates. <Link to="/">Back to the map</Link></div>}
        {review && <Body r={review} />}
      </main>
      <Footer />
    </>
  );
}

function Body({ r }: { r: RawReview }) {
  const toast = useToast();
  const L = r.listings, E = r.enforcement;
  const ended = L.through ? L.through >= `${r.year}-12-31` || new Date().getUTCFullYear() > r.year : false;
  const lists = Object.keys(L.bySource).length, countries = Object.keys(L.byCountry).length;
  const peak = L.byMonth.indexOf(Math.max(...L.byMonth));
  const penalties = sorted(E.penalties).map(([c, n]) => money(n, c)).join(' + ');
  const topCountries = sorted(L.byCountry).slice(0, 12), topLists = sorted(L.bySource).slice(0, 12), regimes = sorted(L.byRegime).slice(0, 10);
  const share = () => navigator.clipboard?.writeText(location.href).then(() => toast.show('Link copied'), () => toast.show('Could not copy'));

  return (
    <>
      {toast.node}
      {r.sample && <div className="callout" style={{ marginBottom: 16, borderColor: 'var(--amber)' }}><Icon name="warn" size={18} /><span><b>Sample data.</b> Every name and number here is fictional.</span></div>}
      <section className="rv-hero card">
        <YearMap r={r} />
        <div className="rv-hud">
          <p className="rv-kicker">Sanctions {r.year} {ended ? 'in review' : 'so far'}</p>
          <h1><span className="num">{fmt(L.records)}</span> new listings</h1>
          <p className="rv-line">
            {plural(lists, 'list')} added {plural(L.entities, 'party', 'parties')} linked to {plural(countries, 'country', 'countries')}
            {L.through && <>, through {day(L.through)}</>}.
            {L.records > 0 && <> The busiest month was <b>{MONTH_NAME[peak]}</b>.</>}
          </p>
          <div className="rv-actions">
            <button className="btn sm" onClick={share}><Icon name="link" size={14} />Copy link</button>
            <Link className="btn sm" to="/">Open the live map</Link>
          </div>
        </div>
      </section>

      <div className="grid g5 rv-kpis">
        <StatTile label="New listings" value={fmt(L.records)} note={`${fmt(L.entities)} distinct parties`} />
        <StatTile label="Vessels listed" value={fmt(L.vessels)} note="ships named on a list this year" />
        <StatTile label="Enforcement actions" value={fmt(E.actions)} note={sorted(E.byAuthority).map(([a, n]) => `${AUTHORITY[a] ?? a} ${n}`).join(' · ') || 'none published yet'} />
        <StatTile label="Penalties" value={penalties || '—'} note={E.largest[0] ? `largest ${money(E.largest[0].amount, E.largest[0].currency)}` : 'no penalty amounts'} />
        <StatTile label="Regulator notices" value={fmt(E.notices)} note={sorted(E.noticesBySource).map(([a, n]) => `${AUTHORITY[a] ?? a} ${n}`).join(' · ') || 'none'} />
      </div>

      <section className="card rv-months">
        <div className="card-h"><h3>Month by month</h3><span className="xs muted cl" style={{ gap: 12 }}><span className="cl" style={{ gap: 5 }}><i className="sw a" />new listings</span><span className="cl" style={{ gap: 5 }}><i className="sw r" />months with enforcement actions</span></span></div>
        <Months listings={L.byMonth} actions={E.byMonth} />
      </section>

      <div className="grid g3 rv-ch">
        <Chapter title="Who listed the most" sub="New listings per list">
          {topLists.map(([id, n]) => <HBar key={id} label={<Link to={`/source/${id}`}>{listName(id)}</Link>} pct={(100 * n) / topLists[0][1]} value={fmt(n)} />)}
        </Chapter>
        <Chapter title="Where they point" sub="Countries the new listings are linked to">
          {topCountries.map(([cc, n]) => <HBar key={cc} label={<Link to={`/?country=${cc}`}><Flag cc={cc} />{countryName(cc)}</Link>} pct={(100 * n) / topCountries[0][1]} value={fmt(n)} accent />)}
        </Chapter>
        <Chapter title="Programs" sub="Sanctions regimes of the new listings">
          {regimes.map(([id, n]) => <HBar key={id} label={<Link to={`/?program=${id}`}>{REGIME_BY_ID[id]?.label ?? id}</Link>} pct={(100 * n) / regimes[0][1]} value={fmt(n)} />)}
          {!regimes.length && <p className="muted xs">No program named.</p>}
        </Chapter>
        <Chapter title="The biggest days" sub="Days with the most new listings">
          <ol className="rv-days">
            {L.topDays.map(d => (
              <li key={d.date}><b className="num">{fmt(d.records)}</b><span><span className="rv-date">{day(d.date)}</span><span className="muted xs">{sorted(d.bySource).slice(0, 3).map(([s, n]) => `${listName(s)} ${n}`).join(' · ')}</span></span></li>
            ))}
          </ol>
        </Chapter>
        <Chapter title="Largest penalties" sub="Published enforcement actions with an amount">
          {E.largest.length ? (
            <ol className="rv-days">
              {E.largest.map(a => (
                <li key={a.url + a.date}><b className="num">{money(a.amount, a.currency)}</b><span><a href={a.url} target="_blank" rel="noreferrer" className="rv-date">{a.party ?? 'Undisclosed party'}</a><span className="muted xs">{AUTHORITY[a.source] ?? a.source} · {day(a.date)}{a.programs?.length ? ` · ${a.programs.join(', ')}` : ''}</span></span></li>
              ))}
            </ol>
          ) : <p className="muted xs">No penalty amounts published yet.</p>}
          <p className="xs"><Link to="/monitoring">All enforcement actions</Link></p>
        </Chapter>
        <Chapter title="What was listed" sub="New listings by kind of party">
          {sorted(L.byType).map(([t, n]) => <HBar key={t} label={TYPE_LABEL[t] ?? t} pct={(100 * n) / Math.max(...Object.values(L.byType))} value={fmt(n)} />)}
          {r.exportControls.records > 0 && <p className="muted xs" style={{ marginTop: 8 }}>Plus {fmt(r.exportControls.records)} export-control records dated to {r.year}.</p>}
        </Chapter>
      </div>

      <details className="card fold rv-about">
        <summary className="card-h"><h3>How these numbers are counted</h3><span className="xs muted">listing dates, folding, load dates</span></summary>
        <div className="xs muted" style={{ padding: 16 }}>
          <p>A new listing is a record that a list itself dates to {r.year}: the listing date it publishes. One party named by five authorities counts five times; "distinct parties" counts it once, folded across lists as the search does. Lists that publish no listing date are not counted. Countries are those the record names: nationality, citizenship, address or flag. An authority's arc starts in its own country; the EU starts in Brussels and the UN in New York.</p>
          {L.excluded.length > 0 && <p>Left out as load dates, days on which one list dated most of its records at once: {L.excluded.map(x => `${listName(x.source)} ${x.date} (${fmt(x.records)})`).join('; ')}.</p>}
          {r.lists.first && r.lists.last && <p>Sieve read {r.lists.last.lists} lists with {fmt(r.lists.last.records)} records on {day(r.lists.last.date)}, against {fmt(r.lists.first.records)} on {day(r.lists.first.date)}, its first night this year.</p>}
          <p>Enforcement actions and notices are those the authorities published with a date in {r.year}. Written {r.generatedAt.slice(0, 10)}.</p>
        </div>
      </details>
    </>
  );
}

function Chapter({ title, sub, children }: { title: string; sub: string; children: React.ReactNode }) {
  return <section className="card rv-chapter"><div className="card-h"><h3>{title}</h3><span className="xs muted">{sub}</span></div><div className="rv-body">{children}</div></section>;
}

function Months({ listings, actions }: { listings: number[]; actions: number[] }) {
  const max = Math.max(1, ...listings), amax = Math.max(1, ...actions);
  return (
    <div className="rv-bars" role="img" aria-label={'New listings per month: ' + listings.map((n, i) => `${MONTHS[i]} ${n}`).join(', ')}>
      {listings.map((n, i) => (
        <div key={i} className="rv-bar" title={`${MONTH_NAME[i]}: ${fmt(n)} new listings, ${actions[i]} enforcement actions`}>
          <span className="rv-n num">{n ? fmt(n) : ''}</span>
          <span className="rv-col"><i style={{ height: `${(100 * n) / max}%`, animationDelay: `${i * 60}ms` }} /></span>
          <span className="rv-act" style={{ opacity: actions[i] ? 0.35 + (0.65 * actions[i]) / amax : 0 }} />
          <span className="rv-m">{MONTHS[i]}</span>
        </div>
      ))}
    </div>
  );
}

/** The world shaded by the year's new listings, with a line from each authority to the countries it listed parties of. */
function YearMap({ r }: { r: RawReview }) {
  const { theme } = useTheme();
  const wrap = useRef<HTMLDivElement>(null);
  const [features, setFeatures] = useState<F[] | null>(null);
  const [size, setSize] = useState({ w: 1000, h: 520 });
  const [tip, setTip] = useState<{ x: number; y: number; cc: string } | null>(null);
  const [key, setKey] = useState(0);
  useEffect(() => {
    fetch(WORLD).then(x => x.json()).then((t: Topology) => setFeatures((topojson.feature(t, t.objects.countries as GeometryCollection) as unknown as { features: F[] }).features
      .map(f => ({ ...f, id: f.id ?? UNNUMBERED_FEATURES[f.properties?.name ?? ''] ?? '' })).filter(f => f.id !== '010'))).catch(() => setFeatures([]));
  }, []);
  useEffect(() => { const el = wrap.current; if (!el) return; const ro = new ResizeObserver(() => setSize({ w: el.clientWidth, h: el.clientHeight })); ro.observe(el); return () => ro.disconnect(); }, []);

  const geo = useMemo(() => {
    if (!features?.length) return null;
    const phone = size.w < 720;
    const land = { type: 'FeatureCollection', features } as unknown as d3.ExtendedFeatureCollection;
    const projection = d3.geoEqualEarth().fitExtent([[12, phone ? 150 : 24], [size.w - 12, size.h - 16]], land);
    if (phone) projection.rotate([-40, 0]).scale(projection.scale() * 1.6).translate([size.w / 2, 150 + (size.h - 166) / 2]);
    const path = d3.geoPath(projection);
    const max = Math.max(1, ...Object.values(r.listings.byCountry));
    const fill = d3.scaleSequentialSqrt(d3.interpolateRgbBasis([cssVar('--map-0'), cssVar('--map-1')])).domain([0, max]);
    const centre: Record<string, [number, number]> = {};
    for (const f of features) { const c = ISO_BY_NUMERIC[f.id]; if (c) { const p = projection(d3.geoCentroid(f)); if (p) centre[c] = p; } }
    const pairs = r.listings.pairs.filter(([a, b]) => centre[a] && centre[b]).slice(0, 50);
    const pmax = Math.max(1, ...pairs.map(p => p[2]));
    const arcs = pairs.map(([a, b, n]) => {
      const [x0, y0] = centre[a], [x1, y1] = centre[b], dx = x1 - x0, dy = y1 - y0, bend = dx >= 0 ? 0.25 : -0.25;
      return { k: a + b, d: `M${x0},${y0} Q${(x0 + x1) / 2 + dy * bend},${(y0 + y1) / 2 - Math.abs(dx) * 0.25} ${x1},${y1}`, w: 1 + 3.5 * Math.sqrt(n / pmax) };
    });
    const hubs = [...new Set(pairs.map(p => p[0]))].map(c => ({ c, x: centre[c][0], y: centre[c][1] }));
    return { path, fill, arcs, hubs, sphere: path({ type: 'Sphere' }) ?? '', graticule: path(d3.geoGraticule10()) ?? '' };
  }, [features, size, r, theme]);

  const move = (e: React.MouseEvent, cc: string) => {
    if (!wrap.current) return;
    const b = wrap.current.getBoundingClientRect(); let x = e.clientX - b.left + 14; const y = e.clientY - b.top + 14;
    if (x > b.width - 220) x -= 234;
    setTip({ x, y, cc });
  };
  return (
    <div className="rv-map" ref={wrap}>
      {geo && (
        <svg width={size.w} height={size.h} role="img" aria-label={`World map of the countries linked to ${r.year}'s new listings`}>
          <path d={geo.sphere} fill="var(--map-sea)" />
          <path d={geo.graticule} fill="none" stroke="var(--map-grid)" strokeWidth={0.5} />
          {features!.map(f => {
            const cc = ISO_BY_NUMERIC[f.id], n = r.listings.byCountry[cc] ?? 0;
            return <path key={f.id} d={geo.path(f) ?? ''} fill={n ? geo.fill(n) : 'var(--map-empty)'} stroke="var(--map-stroke)" strokeWidth={0.5}
              onMouseMove={e => cc && move(e, cc)} onMouseLeave={() => setTip(null)} />;
          })}
          <g className="watch-intro rv-arcs" key={key} pointerEvents="none">
            {geo.arcs.map((a, i) => <path key={a.k} d={a.d} pathLength={1} fill="none" stroke="var(--red)" strokeWidth={a.w} strokeLinecap="round" style={{ animationDelay: `${400 + i * 60}ms` }} />)}
            {geo.hubs.map((h, i) => <g key={h.c} transform={`translate(${h.x},${h.y})`} className="watch-intro-hub" style={{ animationDelay: `${200 + i * 100}ms` }}><circle r={4.5} /></g>)}
          </g>
        </svg>
      )}
      {tip && (
        <div className="tip on" style={{ left: tip.x, top: tip.y }}>
          <div className="t"><Flag cc={tip.cc} />{countryName(tip.cc)}</div>
          <div className="row"><span>New listings in {r.year}</span><b className="num">{fmt(r.listings.byCountry[tip.cc] ?? 0)}</b></div>
        </div>
      )}
      <button className="btn sm ghost rv-replay" onClick={() => setKey(k => k + 1)}>Replay</button>
    </div>
  );
}
