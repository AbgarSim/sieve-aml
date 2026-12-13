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
import { Icon, Mark, PATHS, TYPE_ICON, type IconName } from '../lib/icons';
import { NewsThumb } from '../components/NewsThumb';
import { SIEVE, TOPIC_HINT, TYPE_LABEL as ENTITY_LABEL, type EntityType, byTopicOrder, fetchJson, topicLabel } from '../data/snapshot';
import { ISO_NUMERIC, UNNUMBERED_FEATURES, countryName } from '../data/iso';
import { loadChanges, nightsOf, recordPath, sourceOf, type RawChanges } from '../data/changes';
import { loadEnforcement, money, KIND_LABEL as ACTION_LABEL, type RawEnforcement } from '../data/enforcement';
import { cssVar, fmt, host } from '../lib/format';
import { HBar } from '../components/HBar';
import { RISK_LISTS, riskEntries, riskLevel } from '../data/jurisdictions';
import { REGIMES, REGIME_BY_ID, regimesOf } from '../data/regimes';
import { useTheme } from '../lib/theme';
import { useToast } from '../lib/useToast';
import { loadIndex, TYPE_BY_CODE, type Index } from '../data/search';
import { loadGraph, REL_LABEL, REL_TYPES, type RawRelations, type RelType } from '../data/relations';
import { arcsOf, arcsOfKinds, flagArcsOf, type Arc, type FlagArc } from '../data/arcs';
import { CORRIDOR_SOURCES, corridorCounts, corridorSourcesOf } from '../data/corridors';
import { CHOKEPOINTS, STS_AREAS, type Place } from '../data/maritime';
import { atLeastHalf, exposureOf, type Exposed } from '../data/exposure';
import { clock, useLive, type Live, type LiveItem } from '../data/live';
import { loadPlaces, TYPE_LABEL, type CityPlace, type RawPlaces } from '../data/places';
import { fanOf } from '../lib/fan';

interface Exposure { ix: Index; all: Exposed[]; byCountry: Record<string, Exposed[]> }
/** Loads the search index and the association links once, on first use, and works out ownership exposure. */
function useExposure(want: boolean) {
  const [x, setX] = useState<Exposure | null | 'loading' | 'failed'>(null);
  useEffect(() => {
    if (!want || x !== null) return;
    setX('loading');
    loadIndex().then(ix => loadGraph(ix).then(g => {
      const all = exposureOf(ix, g), byCountry: Record<string, Exposed[]> = {};
      for (const e of all) if (e.country) (byCountry[e.country] ??= []).push(e);
      setX({ ix, all, byCountry });
    })).catch(() => setX('failed'));
  }, [want, x]);
  return x;
}

type F = Feature<Geometry, { name?: string }> & { id: string };
type Layer = 'added' | 'removed' | 'enforcement' | 'news' | 'notices';
/** Layers drawn over the map from their own files, off until switched on. */
type Overlay = 'arcs' | 'flagarcs' | 'corridors' | 'lanes' | 'chokepoints' | 'sts' | 'ports' | 'mines';
const OVERLAYS: Overlay[] = ['arcs', 'flagarcs', 'corridors', 'lanes', 'chokepoints', 'sts', 'ports', 'mines'];
/** Shipping lane segments with how often routes use them, from a static file shipped with the site. */
interface RawLanes { source: string; lanes: [number, [number, number][]][] }
let lanesPending: Promise<RawLanes | null> | null = null;
const loadLanes = () => (lanesPending ??= fetch('maritime/lanes.json').then(r => (r.ok ? (r.json() as Promise<RawLanes>) : null)).catch(() => null));
/** USGS critical-mineral sites: name, mineral, deposit type, place, latitude, longitude. */
type Mine = [string, string, string, string, number, number];
interface RawMines { source: string; url: string; fetchedAt: string; mines: Mine[] }
let minesPending: Promise<RawMines | null> | null = null;
const loadMines = () => (minesPending ??= fetchJson<RawMines>('mines.json').catch(() => null));
/** World Port Index rows: name, country, latitude, longitude, harbour size (L, M, S, V). */
type Port = [string, string, number, number, string];
interface RawPorts { source: string; url: string; fetchedAt: string; ports: Port[] }
const PORT_SIZE: Record<string, string> = { L: 'Large harbour', M: 'Medium harbour', S: 'Small harbour', V: 'Very small harbour' };
let portsPending: Promise<RawPorts | null> | null = null;
const loadPorts = () => (portsPending ??= fetchJson<RawPorts>('ports.json').catch(() => null));
const CORRIDORS = corridorCounts();
type Win = 7 | 30 | 90 | 365;
type Shade = 'listed' | 'risk' | 'flags' | 'export' | 'owners';

/** One thing that happened, placed on the map by the countries it concerns. */
interface Event { id: string; date: string; layer: Layer; countries: string[]; title: string; sub: string; to?: string; href?: string; tag?: string; regimes: string[]; live?: LiveItem; /** Listings: what the record is. */ kind?: EntityType; /** News: the article's preview picture. */ image?: string; domain?: string }

const ISO_BY_NUMERIC = Object.fromEntries(Object.entries(ISO_NUMERIC).map(([a, n]) => [n, a]));
const LAYERS: Layer[] = ['added', 'removed', 'enforcement', 'news', 'notices'];
/** Regulator notices are listed in the feed only: most name a program, not a party, and would crowd the map. */
const MAP_LAYERS: Layer[] = ['added', 'removed', 'enforcement', 'news'];
const PUBLISHER: Record<string, string> = { OFAC: 'OFAC', FINCEN: 'FinCEN', OFSI: 'OFSI' };
const LABEL: Record<Layer, string> = { added: 'New listings', removed: 'Delistings', enforcement: 'Enforcement actions', news: 'Breach news (unverified)', notices: 'Regulator notices' };
const COLOR: Record<Layer, string> = { added: 'var(--red)', removed: 'var(--green)', enforcement: 'var(--blue)', news: 'var(--violet)', notices: 'var(--muted)' };
/** Markers of different layers on one country sit side by side. */
const OFFSET: Record<Layer, [number, number]> = { added: [0, 0], removed: [9, 7], enforcement: [-9, 7], news: [0, -10], notices: [0, 0] };
const WINDOWS: [Win, string][] = [[7, '7 days'], [30, '30 days'], [90, '90 days'], [365, '12 months']];
const SHADES: [Shade, string][] = [['listed', 'Listed entities'], ['risk', 'Country risk'], ['flags', 'Vessel flags'], ['export', 'Export controls'], ['owners', 'Ownership']];

/** A saved view: one click sets the program, the shading, the layers and the window. Mirrored in scripts/share-images.mjs (VIEWS). */
interface Preset { id: string; label: string; hint: string; program?: string; shade?: Shade; layers?: string[]; win?: Win }
const PRESETS: Preset[] = [
  { id: 'russia-oil', label: 'Russia oil', hint: 'Russia program with diversion corridors, chokepoints and ship-to-ship transfer areas, countries shaded by the flags listed vessels fly', program: 'russia', shade: 'flags', layers: ['added', 'enforcement', 'notices', 'flagarcs', 'corridors', 'chokepoints', 'sts'], win: 90 },
  { id: 'russia', label: 'Russia', hint: 'Russia program: listings, enforcement and notices, shaded by country risk', program: 'russia', shade: 'risk' },
  { id: 'iran-fleet', label: 'Iran shadow fleet', hint: 'Iran program, chokepoints and ship-to-ship transfer areas, countries shaded by the flags listed vessels fly', program: 'iran', shade: 'flags', layers: ['added', 'removed', 'enforcement', 'news', 'notices', 'flagarcs', 'chokepoints', 'sts'], win: 90 },
  { id: 'export', label: 'Export controls', hint: 'Entities on export-control lists by country, with enforcement actions', shade: 'export', layers: ['enforcement', 'notices'], win: 90 },
  { id: 'ownership', label: 'Ownership 50%', hint: 'Companies that sanctioned parties own, by country', shade: 'owners', layers: ['added', 'enforcement'] },
];

/** The view kept in the link: layers, shading and window, so a view can be shared. Defaults stay out of the URL. */
function viewOf(params: URLSearchParams) {
  const l = params.get('layers');
  const on = new Set<string>(l == null ? LAYERS : l.split(',').filter(x => (LAYERS as string[]).includes(x) || (OVERLAYS as string[]).includes(x)));
  const shade = (SHADES.find(x => x[0] === params.get('shade'))?.[0] ?? 'listed') as Shade;
  const win = (WINDOWS.find(x => String(x[0]) === params.get('win'))?.[0] ?? 30) as Win;
  return { on, shade, win };
}
const layersParam = (on: Set<string>) => (LAYERS.length === on.size && LAYERS.every(x => on.has(x)) ? null : [...LAYERS, ...OVERLAYS].filter(x => on.has(x)).join(','));

let relPending: Promise<RawRelations> | null = null;
/** Loads relations.json once, on first use. A snapshot without the file has no links. */
const loadRelations = () => (relPending ??= fetchJson<RawRelations>('relations.json').catch(() => ({ formatVersion: 1, generatedAt: '' })));

const RISK_FILL = ['', 'var(--amber)', 'var(--amber)', 'var(--amber)'];
const RISK_OPACITY = [0, 0.3, 0.6, 0.95];
const RISK_LABEL = ['Not on an AML risk list', 'On an official country risk list: FATF grey, EU high-risk or tax, US State Sponsor of Terrorism, or a FinCEN measure', 'FATF call for action: enhanced due diligence', 'FATF call for action: countermeasures'];
const WATCH_KEY = 'sieve-watchlist';

/** Countries the reader follows, kept in this browser only. */
function useWatchlist() {
  const [list, setList] = useState<Set<string>>(() => { try { return new Set(JSON.parse(localStorage.getItem(WATCH_KEY) ?? '[]') as string[]); } catch { return new Set(); } });
  const toggle = (cc: string) => setList(l => { const n = new Set(l); n.has(cc) ? n.delete(cc) : n.add(cc); localStorage.setItem(WATCH_KEY, JSON.stringify([...n])); return n; });
  return { list, toggle };
}

/** Who issues a list: a country, or the EU or UN. */
const issuerName = (cc: string) => ({ EU: 'European Union', UN: 'United Nations' } as Record<string, string>)[cc] ?? countryName(cc);

/** Where an authority's lines start on the map: its own country; the EU from Belgium, the UN from the United States. */
const ISSUER_AT: Record<string, string> = { EU: 'BE', UN: 'US' };
/** One line of the opening animation: an authority that listed parties linked to a country on the latest night. */
export interface IntroArc { from: string; to: string; n: number; issuer: string }
interface Intro { date: string; added: number; issuers: string[]; targets: number; arcs: IntroArc[] }
/** The latest night with new listings: who listed parties linked to which countries, as lines from the authority to the country. */
function introOf(changes: RawChanges | null): Intro | null {
  const night = nightsOf(changes).find(n => (n.records?.added ?? []).length > 0);
  if (!night) return null;
  const pairs: Record<string, IntroArc> = {}, issuers = new Set<string>(), targets = new Set<string>();
  for (const r of night.records!.added!) {
    const issuer = (SIEVE.byId[sourceOf(r.k)]?.cc ?? '').toUpperCase();
    if (!issuer) continue;
    issuers.add(issuer);
    const from = ISSUER_AT[issuer] ?? issuer;
    for (const to of r.c ?? []) {
      targets.add(to);
      if (to === from) continue;
      (pairs[from + '>' + to] ??= { from, to, n: 0, issuer }).n++;
    }
  }
  const arcs = Object.values(pairs).sort((a, b) => b.n - a.n).slice(0, 60);
  return { date: night.date, added: night.added, issuers: [...issuers], targets: targets.size, arcs };
}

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
          to: layer === 'added' ? recordPath(r.k) : undefined, regimes: regimesOf(r.p), kind: r.t ? TYPE_BY_CODE[r.t] : undefined,
        });
      }
    }
  }
  for (const a of enforcement?.actions ?? []) {
    out.push({
      id: 'enf:' + a.id, date: a.date, layer: 'enforcement', countries: a.targets,
      title: a.party ?? ACTION_LABEL[a.kind], sub: `${a.source} · ${ACTION_LABEL[a.kind]}${a.amount ? ' · ' + money(a.amount, a.currency) : ''}`,
      tag: a.programs[0], href: a.url, regimes: regimesOf(a.programs),
    });
  }
  for (const s of enforcement?.suspected ?? []) {
    out.push({ id: 'news:' + s.url, date: s.seenAt.slice(0, 10), layer: 'news', countries: s.targets, title: s.title, sub: s.domain || host(s.url), tag: s.programs[0], href: s.url, regimes: regimesOf(s.programs), image: s.image, domain: s.domain || host(s.url) });
  }
  for (const n of enforcement?.notices ?? []) {
    out.push({ id: 'notice:' + n.url, date: n.date, layer: 'notices', countries: n.targets, title: n.title, sub: PUBLISHER[n.source] ?? n.source, tag: n.programs[0], href: n.url, regimes: regimesOf(n.programs) });
  }
  return out;
}

const LIVE_LAYER: Record<LiveItem['type'], Layer> = { NOTICE: 'notices', ENFORCEMENT: 'enforcement', NEWS: 'news' };
const LIVE_SUB: Record<string, string> = { ...PUBLISHER, DOJ: 'DOJ · Criminal case', BIS: 'BIS' };

/** Items the live service saw today that the nightly snapshot doesn't hold yet, under the same ids. */
function liveEventsOf(items: LiveItem[], known: Set<string>): Event[] {
  const out: Event[] = [];
  for (const it of items) {
    const id = it.type === 'ENFORCEMENT' ? 'enf:' + it.id.replace(/^action:/, '') : it.id;
    if (known.has(id)) continue;
    out.push({
      id, date: it.published ?? it.seenAt.slice(0, 10), layer: LIVE_LAYER[it.type], countries: it.targets, title: it.title,
      sub: it.type === 'NEWS' ? it.source : LIVE_SUB[it.source] ?? it.source, tag: it.programs[0], href: it.url, regimes: regimesOf(it.programs), live: it, image: it.image, domain: it.type === 'NEWS' ? it.source : undefined,
    });
  }
  return out;
}

/** Newest day first; within a day, live items by the time they were seen, then the nightly ones. */
const byRecency = (a: Event, b: Event) => b.date.localeCompare(a.date) || (b.live?.seenAt ?? '').localeCompare(a.live?.seenAt ?? '') || a.layer.localeCompare(b.layer);

/**
 * A map-first view of what moved in sanctions: listings and delistings from the nightly change log,
 * published enforcement actions and news of suspected breaches, placed on the countries they concern.
 */
export default function Watch() {
  const [params, setParams] = useSearchParams();
  const cc = params.get('country')?.toUpperCase() ?? null;
  const program = REGIME_BY_ID[params.get('program') ?? ''] ? params.get('program') : null;
  const [changes, setChanges] = useState<RawChanges | null | undefined>(undefined);
  const [enforcement, setEnforcement] = useState<RawEnforcement | null | undefined>(undefined);
  const view = useMemo(() => viewOf(params), [params]);
  const { win, shade } = view;
  const on = view.on as Set<Layer>;
  const [shown, setShown] = useState(40);
  const toast = useToast();
  const [arcsAll, setArcsAll] = useState<Arc[] | null>(null);
  const [kinds, setKinds] = useState<Set<RelType>>(new Set(REL_TYPES));
  const [flagArcs, setFlagArcs] = useState<FlagArc[] | null>(null);
  useEffect(() => { if (view.on.has('arcs') && !arcsAll) loadRelations().then(r => setArcsAll(arcsOf(r))); }, [view.on, arcsAll]);
  useEffect(() => { if (view.on.has('flagarcs') && !flagArcs) loadRelations().then(r => setFlagArcs(flagArcsOf(r))); }, [view.on, flagArcs]);
  const flagShown = view.on.has('flagarcs') ? flagArcs : null;
  const [ports, setPorts] = useState<RawPorts | null | undefined>(undefined);
  useEffect(() => { if (view.on.has('ports') && ports === undefined) loadPorts().then(setPorts); }, [view.on, ports]);
  const [lanes, setLanes] = useState<RawLanes | null | undefined>(undefined);
  useEffect(() => { if (view.on.has('lanes') && lanes === undefined) loadLanes().then(setLanes); }, [view.on, lanes]);
  const [mines, setMines] = useState<RawMines | null | undefined>(undefined);
  useEffect(() => { if (view.on.has('mines') && mines === undefined) loadMines().then(setMines); }, [view.on, mines]);
  const arcs = useMemo(() => (arcsAll && view.on.has('arcs') ? arcsOfKinds(arcsAll, kinds) : null), [arcsAll, kinds, view.on]);
  const [mine, setMine] = useState(false);
  // The layer panel opens on demand; the feed starts open only where the map keeps most of the screen.
  const [panel, setPanel] = useState(false);
  const [drawer, setDrawer] = useState(() => typeof window !== 'undefined' && window.innerWidth >= 1600);
  const watch = useWatchlist();
  const [wantExposure, setWantExposure] = useState(false);
  const exposure = useExposure(wantExposure || shade === 'owners');

  useEffect(() => {
    document.title = 'Sanctions watch — Sieve';
    loadChanges().then(setChanges, () => setChanges(null));
    loadEnforcement().then(setEnforcement, () => setEnforcement(null));
  }, []);
  useEffect(() => setShown(40), [cc, win, on, mine, program]);
  // Picking a country opens its profile in the feed.
  useEffect(() => { if (cc) setDrawer(true); }, [cc]);

  const loading = changes === undefined || enforcement === undefined;
  const intro = useMemo(() => (changes ? introOf(changes) : null), [changes]);
  // The opening animation plays once per load on the plain view, unless the reader asked for less motion.
  const [playing, setPlaying] = useState(0);
  useEffect(() => {
    if (!intro || params.toString() || matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    setPlaying(1);
  }, [intro]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { if (!playing) return; const t = setTimeout(() => setPlaying(0), 9000); return () => clearTimeout(t); }, [playing]);
  const nightly = useMemo(() => (loading ? [] : eventsOf(changes ?? null, enforcement ?? null)), [loading, changes, enforcement]);
  const live = useLive();
  const all = useMemo(() => {
    const known = new Set(nightly.map(e => e.id));
    return [...nightly, ...liveEventsOf(live.items, known)].sort(byRecency);
  }, [nightly, live.items]);
  // The window ends at the latest night the snapshot knows, so a stale build still shows its own week.
  const end = useMemo(() => [SIEVE.snapshot.date, ...all.map(e => e.date)].sort().pop()!, [all]);
  const start = minus(end, win);
  // A program focus narrows every layer to the events that name that regime.
  const scoped = useMemo(() => (program ? all.filter(e => e.regimes.includes(program)) : all), [all, program]);
  const regimeCounts = useMemo(() => {
    const m: Record<string, number> = {};
    for (const e of all) if (e.date > start) for (const g of e.regimes) m[g] = (m[g] ?? 0) + 1;
    return m;
  }, [all, start]);
  const inWin = useMemo(() => scoped.filter(e => e.date > start && on.has(e.layer)), [scoped, start, on]);
  const feed = useMemo(() => (cc ? inWin.filter(e => e.countries.includes(cc)) : mine ? inWin.filter(e => e.countries.some(c => watch.list.has(c))) : inWin), [inWin, cc, mine, watch.list]);

  const counts = useMemo(() => {
    const per: Record<Layer, Record<string, number>> = { added: {}, removed: {}, enforcement: {}, news: {}, notices: {} };
    const tot: Record<Layer, number> = { added: 0, removed: 0, enforcement: 0, news: 0, notices: 0 };
    for (const e of scoped) {
      if (e.date <= start) continue;
      tot[e.layer]++;
      for (const c of e.countries) per[e.layer][c] = (per[e.layer][c] ?? 0) + 1;
    }
    return { per, tot };
  }, [scoped, start]);
  // Exact listing counts per night (the per-record lists are capped at 200 per kind).
  // Removals from a list that lost over half its records in one night are left out of the headline: most often a partial download.
  const exact = useMemo(() => {
    let added = 0, removed = 0, held = 0, back = 0;
    for (const n of nightsOf(changes)) if (n.date > start) {
      added += n.added;
      back += (n.restored ?? 0) + Object.values(n.firstLoad ?? {}).reduce((a, v) => a + v, 0);
      const sus = (n.suspect ?? []).reduce((a, s) => a + (n.bySource?.[s]?.[1] ?? 0), 0);
      removed += n.removed - sus; held += sus;
    }
    // Program counts come from the records, which are capped at 200 per kind per night.
    if (program) return { added: counts.tot.added, removed: counts.tot.removed, held: 0, back: 0 };
    return { added, removed, held, back };
  }, [changes, start, program, counts]);
  const penalties = useMemo(() => {
    const by: Record<string, number> = {};
    for (const a of enforcement?.actions ?? []) if (a.date > start && a.amount && (!program || regimesOf(a.programs).includes(program))) by[a.currency] = (by[a.currency] ?? 0) + a.amount;
    return Object.entries(by).sort((a, b) => b[1] - a[1]);
  }, [enforcement, start, program]);

  const brief = useMemo(() => (loading ? [] : briefOf({ all: scoped, changes: changes ?? null, enforcement: enforcement ?? null, start, end, label: WINDOWS.find(w => w[0] === win)![1], cc, program })), [loading, scoped, changes, enforcement, start, end, win, cc, program]);

  const pick = (g: string | null) => setParams(p => { const n = new URLSearchParams(p); if (g) n.set('program', g); else n.delete('program'); return n; }, { replace: true });
  const select = (c: string | null) => setParams(p => { const n = new URLSearchParams(p); if (c) n.set('country', c); else n.delete('country'); return n; }, { replace: true });
  const set = (k: string, v: string | null) => setParams(p => { const n = new URLSearchParams(p); if (v == null) n.delete(k); else n.set(k, v); return n; }, { replace: true });
  const toggle = (l: Layer | Overlay) => { const n = new Set<string>(on); n.has(l) ? n.delete(l) : n.add(l); set('layers', layersParam(n)); };
  const setShade = (x: Shade) => set('shade', x === 'listed' ? null : x);
  const setWin = (w: Win) => set('win', w === 30 ? null : String(w));
  const preset = PRESETS.find(x => (x.program ?? null) === program && (x.shade ?? 'listed') === shade && (x.win ?? 30) === win && layersParam(new Set(x.layers ?? LAYERS)) === layersParam(on));
  const apply = (x: Preset | null) => setParams(() => {
    const n = new URLSearchParams();
    if (x?.program) n.set('program', x.program);
    if (x?.shade && x.shade !== 'listed') n.set('shade', x.shade);
    const lp = x?.layers ? layersParam(new Set(x.layers)) : null; if (lp != null) n.set('layers', lp);
    if (x?.win && x.win !== 30) n.set('win', String(x.win));
    return n;
  }, { replace: true });
  // A story view without a country focus has its own page with a picture for link previews (written nightly by scripts/share-images.mjs).
  const shareUrl = () => (preset && !cc && !mine && import.meta.env.PROD ? new URL(`v/${preset.id}.html`, location.href.split('#')[0]).href : location.href);
  const share = () => navigator.clipboard?.writeText(shareUrl()).then(() => toast.show('Link to this view copied'), () => toast.show('Could not copy'));

  const lists = SIEVE.sources.filter(s => s.entities).length;
  const winLabel = WINDOWS.find(w => w[0] === win)![1];
  const where = Object.keys(counts.per.added).length;
  const layerCount = [...view.on].length + (shade === 'listed' ? 0 : 1);
  const story = (x: Preset | null) => { apply(x); setPanel(false); };

  return (
    <>
      <Header active="Watch" />
      <main className={'watch watch-stage' + (panel ? ' with-panel' : '') + (drawer ? ' with-drawer' : '')}>
        <div className="watch-mapbox">
          <WatchMap arcs={arcs} flagArcs={flagShown} ports={view.on.has('ports') ? ports?.ports ?? null : null} mines={view.on.has('mines') ? mines?.mines ?? null : null} lanes={view.on.has('lanes') ? lanes ?? null : null} overlays={view.on} counts={counts.per} on={on} cc={cc} onSelect={select} loading={loading || (shade === 'owners' && exposure === 'loading')} shade={shade} watched={watch.list} owned={typeof exposure === 'object' && exposure ? exposure.byCountry : null} panelOpen={panel} drawerOpen={drawer} intro={playing && intro ? intro.arcs : null} introKey={playing} ember={!playing && intro && !params.toString() ? intro.arcs : null} />
        </div>
        <div className="watch-left">
        <div className="watch-hud">
          <h1>Sanctions watch{program ? <span> · {REGIME_BY_ID[program].label}</span> : cc ? <span> · {countryName(cc)}</span> : null}</h1>
          <p className="watch-headline">{loading ? '\u00a0' : <><b className="num">{fmt(exact.added)}</b> new {exact.added === 1 ? 'listing' : 'listings'}{where ? <> in <b className="num">{fmt(where)}</b> {where === 1 ? 'country' : 'countries'}</> : null}, <b className="num">{fmt(exact.removed)}</b> {exact.removed === 1 ? 'delisting' : 'delistings'} and <b className="num">{fmt(counts.tot.enforcement)}</b> enforcement {counts.tot.enforcement === 1 ? 'action' : 'actions'} in the last {winLabel}</>}</p>
          {intro && (playing || !params.toString()) && <p className={'watch-night' + (playing ? ' on' : '')}>
            <span className="watch-night-dot" />Latest new listings, <span className="num">{intro.date}</span>: <b className="num">{fmt(intro.added)}</b> by {intro.issuers.length === 1 ? issuerName(intro.issuers[0]) : `${intro.issuers.length} authorities`}{intro.targets ? <>, linked to <b className="num">{fmt(intro.targets)}</b> {intro.targets === 1 ? 'country' : 'countries'}</> : null}
            {!playing && intro.arcs.length > 0 && <button className="link-btn" onClick={() => setPlaying(p => p + 1)} title="Draw the latest night's listings again: a line from each authority to the countries the parties it listed are linked to">Replay</button>}
          </p>}
          <p className="xs muted watch-sub">{lists} official lists, rebuilt nightly · latest night <span className="num">{end}</span></p>
        </div>
        <div className="watch-stories" role="group" aria-label="Stories">
          <button className="watch-story" aria-pressed={!preset && !program && on.size === LAYERS.length && view.on.size === LAYERS.length && shade === 'listed'} onClick={() => story(null)} title="Everything that moved, shaded by listed entities">Everything</button>
          {PRESETS.map(x => <button key={x.id} className="watch-story" aria-pressed={preset?.id === x.id} title={x.hint} onClick={() => story(preset?.id === x.id ? null : x)}>{x.label}</button>)}
        </div>
        </div>
        <div className="watch-tools">
          <div className="seg" role="group" aria-label="Time window">{WINDOWS.map(([w, l]) => <button key={w} aria-pressed={win === w} onClick={() => setWin(w)}>{l.replace(' days', 'd').replace('12 months', '1y')}</button>)}</div>
          <button className="btn sm" aria-expanded={panel} onClick={() => setPanel(x => !x)} title="Layers, shading, program and watchlist"><Icon name="funnel" size={13} />Layers<span className="num watch-n">{layerCount}</span></button>
          <button className="btn sm" aria-expanded={drawer} onClick={() => setDrawer(x => !x)} title="The latest events, newest first"><Icon name="list" size={13} />Latest<span className="num watch-n">{fmt(feed.length)}</span></button>
        </div>
        {panel && (
          <aside className="card watch-panel" aria-label="Map layers">
            <div className="watch-panel-h">
              <span className="watch-rail-h">Customise the map</span>
              <button className="btn sm watch-x" onClick={() => setPanel(false)} aria-label="Close layers"><Icon name="x" size={14} /></button>
            </div>
            <div className="watch-panel-b">
              <div className="watch-panel-row">
                <select className="sel watch-program" aria-label="Sanctions program" value={program ?? ''} onChange={e => pick(e.target.value || null)}>
                  <option value="">All programs</option>
                  {REGIMES.filter(g => regimeCounts[g.id] || g.id === program).sort((a, b) => (regimeCounts[b.id] ?? 0) - (regimeCounts[a.id] ?? 0)).map(g => <option key={g.id} value={g.id}>{g.label} · {fmt(regimeCounts[g.id] ?? 0)}</option>)}
                </select>
                <button className="btn sm" aria-pressed={mine} disabled={!watch.list.size} title={watch.list.size ? 'Show only events about the countries you follow' : 'Follow a country from its profile first'} onClick={() => setMine(m => !m)}><Icon name="star" size={12} />Watchlist{watch.list.size ? ` · ${watch.list.size}` : ''}</button>
              </div>
              <div className="watch-preset-acts">
                <button className="link-btn xs" onClick={share} title="Copy a link that opens this same view: program, country, layers, shading and window">Copy link to this view</button>
                {params.toString() && <button className="link-btn xs" onClick={() => apply(null)}>Reset</button>}
              </div>
              <Group title="Events" count={`${LAYERS.filter(l => on.has(l)).length}/${LAYERS.length}`}>
              <div className="watch-kpis">
            <Kpi layer="added" label="New listings" value={fmt(exact.added)} note={program ? 'Records naming ' + REGIME_BY_ID[program].label + ', up to 200 a night' : exact.back ? `${fmt(exact.back)} more from newly added lists or back after an outage, left out` : undefined} on={on} onClick={toggle} />
            <Kpi layer="removed" label="Delistings" value={fmt(exact.removed)} note={exact.held ? `${fmt(exact.held)} more from lists that lost over half their records in a night, left out` : undefined} on={on} onClick={toggle} />
            <Kpi layer="enforcement" label="Enforcement actions" value={fmt(counts.tot.enforcement)} note={penalties.length ? penalties.map(([c, n]) => money(n, c)).join(' + ') + ' in penalties' : undefined} on={on} onClick={toggle} />
            <Kpi layer="news" label="Breach news" value={fmt(counts.tot.news)} note="Unverified press reports" on={on} onClick={toggle} />
            <Kpi layer="notices" label="Regulator notices" value={fmt(counts.tot.notices)} note="OFAC, FinCEN and OFSI, in the feed" on={on} onClick={toggle} />
          </div>
              </Group>
              <Group title="Shade countries" count={SHADES.find(x => x[0] === shade)![1]}>
              <div className="watch-shades" role="group" aria-label="Shade countries by"><button aria-pressed={shade === 'listed'} onClick={() => setShade('listed')}>Listed entities</button><button aria-pressed={shade === 'risk'} onClick={() => setShade('risk')}>Country risk</button>{SIEVE.countries.some(c => c.vesselsFlagged) && <button aria-pressed={shade === 'flags'} onClick={() => setShade('flags')} title="Listed vessels by the flag they fly">Vessel flags</button>}{SIEVE.countries.some(c => c.byTopic.EXPORT_CONTROL) && <button aria-pressed={shade === 'export'} onClick={() => setShade('export')} title="Entities on export-control lists, such as entity and end-user lists">Export controls</button>}<button aria-pressed={shade === 'owners'} onClick={() => setShade('owners')} title="Companies that sanctioned parties own, as the lists state it">Ownership</button></div>
              </Group>
              <Group title="Networks" count={`${(['arcs', 'flagarcs'] as const).filter(x => view.on.has(x)).length}/2`}>
                <label className="watch-switch" title="Lines between the countries of parties the lists link: owners, directors, family, associates. Thicker lines carry more links"><input type="checkbox" checked={view.on.has('arcs')} onChange={() => toggle('arcs')} /><span>Association arcs</span>{arcs && <span className="xs muted num">{fmt(arcs.reduce((a, x) => a + x.n, 0))}</span>}</label>
                {view.on.has('arcs') && <div className="watch-kinds" role="group" aria-label="Kinds of link">
                  {REL_TYPES.map(t => <button key={t} aria-pressed={kinds.has(t)} onClick={() => setKinds(k => { const n = new Set(k); n.has(t) ? n.delete(t) : n.add(t); return n.size ? n : new Set(REL_TYPES); })}><i className="wdot" style={{ background: `var(--rel-${t})` }} />{REL_LABEL[t]}</button>)}
                  <span className="xs muted">{!arcsAll ? 'Loading links…' : `From the lists' own links between parties, placed by nationality, else address, else flag. ${cc ? 'Links of ' + countryName(cc) + '.' : 'All programs; the 120 heaviest pairs.'}`}</span>
                </div>}
                <label className="watch-switch" title="Lines from the country of a listed vessel's owner, manager or other linked party to the flag the vessel flies: flag-hopping as the lists record it"><input type="checkbox" checked={view.on.has('flagarcs')} onChange={() => toggle('flagarcs')} /><span>Vessel owners → flags</span>{flagArcs && <span className="xs muted num">{fmt(flagArcs.reduce((a, x) => a + x.n, 0))}</span>}</label>
                {view.on.has('flagarcs') && <div className="xs muted watch-src">{!flagArcs ? 'Loading links…' : flagArcs.length ? `From the lists' links between vessels and their owners, managers and other parties; a party in the flag's own country draws no line. ${cc ? 'Lines of ' + countryName(cc) + '.' : 'The 100 heaviest.'}` : 'Vessel flags arrive with the next nightly rebuild.'}</div>}
              </Group>
              <Group title="Maritime" count={`${(['lanes', 'chokepoints', 'sts', 'ports'] as const).filter(x => view.on.has(x)).length}/4`}>
                <label className="watch-switch" title="Sea routes, heavier where more routes use them; the least used appear as you zoom in"><input type="checkbox" checked={view.on.has('lanes')} onChange={() => toggle('lanes')} /><span>Shipping lanes</span></label>
                {view.on.has('lanes') && <div className="xs muted watch-src">{lanes === undefined ? 'Loading lanes…' : lanes ? <>From the {lanes.source}. No licence is stated for it.</> : 'Lanes could not be loaded.'}</div>}
                <label className="watch-switch" title="Straits and canals most oil and goods by sea pass through"><input type="checkbox" checked={view.on.has('chokepoints')} onChange={() => toggle('chokepoints')} /><span>Chokepoints</span><span className="xs muted num">{CHOKEPOINTS.length}</span></label>
                <label className="watch-switch" title="Sea areas official advisories name for ship-to-ship transfers that hide sanctioned cargo"><input type="checkbox" checked={view.on.has('sts')} onChange={() => toggle('sts')} /><span>Ship-to-ship transfer areas</span><span className="xs muted num">{STS_AREAS.length}</span></label>
                <label className="watch-switch" title="Ports of the World Port Index; large and medium harbours first, the rest as you zoom in"><input type="checkbox" checked={view.on.has('ports')} onChange={() => toggle('ports')} /><span>Ports</span>{ports && <span className="xs muted num">{fmt(ports.ports.length)}</span>}</label>
                {view.on.has('ports') && <div className="xs muted watch-src">{ports === undefined ? 'Loading ports…' : ports ? <>From the <a href={ports.url} target="_blank" rel="noopener">{ports.source}</a>, US government, read {ports.fetchedAt.slice(0, 10)}. Zoom in for smaller harbours.</> : 'Ports arrive with the next nightly rebuild.'}</div>}
              </Group>
              <Group title="Commodities" count={view.on.has('mines') ? '1/1' : '0/1'}>
                <label className="watch-switch" title="Mines, deposits and districts of minerals the US counts as critical, such as cobalt, rare earths and platinum metals"><input type="checkbox" checked={view.on.has('mines')} onChange={() => toggle('mines')} /><span>Critical-mineral sites</span>{mines && <span className="xs muted num">{fmt(mines.mines.length)}</span>}</label>
                {view.on.has('mines') && <div className="xs muted watch-src">{mines === undefined ? 'Loading sites…' : mines ? <>From the <a href={mines.url} target="_blank" rel="noopener">{mines.source}</a>, US government, read {mines.fetchedAt.slice(0, 10)}.</> : 'Sites arrive with the next nightly rebuild.'}</div>}
              </Group>
              <Group title="Context" count={view.on.has('corridors') ? '1/1' : '0/1'}>
                <label className="watch-switch" title="Countries that official US, UK and EU texts name as transshipment points for goods bound for Russia"><input type="checkbox" checked={view.on.has('corridors')} onChange={() => toggle('corridors')} /><span>Diversion corridors</span><span className="xs muted num">{Object.keys(CORRIDORS).length}</span></label>
                {view.on.has('corridors') && <div className="xs muted watch-src">Named in {CORRIDOR_SOURCES.map((x, i) => <span key={x.id}>{i ? ', ' : ''}<a href={x.url} target="_blank" rel="noopener" title={x.name + '. ' + x.note}>{x.short}</a></span>)}. Being named is no finding about a country or anyone in it.</div>}
              </Group>
              <details className="watch-group watch-about">
                <summary><span className="watch-rail-h">About this map</span></summary>
                <p className="xs muted">
            Listings are counted exactly per night; markers place the first 200 records of each kind per night by the countries they are linked to. Enforcement actions are placed on the countries the breached program targets. Breach news is what an article says, not a finding by any authority. Items marked Live were seen during the day and join the nightly data at the next run; the lists themselves update nightly. Country risk: {RISK_LISTS.map((l, i) => <span key={l.id}>{i ? ', ' : ''}<a href={l.url} target="_blank" rel="noopener">{l.short}</a> ({l.asOf})</span>)}. Relief shading from <a href="https://registry.opendata.aws/terrain-tiles/" target="_blank" rel="noopener">Terrain Tiles</a> (SRTM, GMTED2010, ETOPO1 and others). Details: <Link to="/changes">Changes by night</Link> · <Link to="/monitoring">Enforcement</Link>.
                </p>
              </details>
            </div>
          </aside>
        )}
        {drawer && (
          <aside className="card watch-feed watch-drawer" aria-label="Latest events">
              <div className="card-h">
                {cc ? <h3 className="cl"><Flag cc={cc} />{countryName(cc)}</h3> : <h3>{program ? REGIME_BY_ID[program].label + ' program' : mine ? 'My watchlist' : 'Latest'} · {WINDOWS.find(w => w[0] === win)![1]}</h3>}
                <span className="watch-feed-tools">
                  <LiveStatus live={live} />
                  <a className="watch-rss xs" href={'feeds/' + (cc ? 'country/' + cc : program ? 'program/' + program : 'all') + '.xml'} title={'RSS feed of the last 30 days' + (cc ? ' for ' + countryName(cc) : program ? ' under the ' + REGIME_BY_ID[program].label + ' program' : '')}>RSS</a>
                  {cc ? <button className="btn sm" onClick={() => select(null)}>All countries</button> : program ? <button className="btn sm" onClick={() => pick(null)}>All programs</button> : <span className="small muted num">{fmt(feed.length)}</span>}
                  <button className="btn sm watch-x" onClick={() => setDrawer(false)} aria-label="Close the feed"><Icon name="x" size={14} /></button>
                </span>
              </div>
              {brief.length > 0 && <Brief lines={brief} />}
              {cc && <Dossier cc={cc} counts={counts.per} watched={watch.list.has(cc)} onWatch={() => watch.toggle(cc)} exposure={exposure} onExposure={() => setWantExposure(true)} />}
              {loading ? <div className="empty"><div className="skl" style={{ width: 160, height: 12, margin: '0 auto' }} /></div>
                : !feed.length ? <div className="empty" style={{ padding: '32px 16px' }}><span className="small">Nothing in this window{cc ? ' for ' + countryName(cc) : ''}{program ? ' under the ' + REGIME_BY_ID[program].label + ' program' : ''}. Try a longer window.</span></div>
                : <ul className="watch-list">{feed.slice(0, shown).map(e => <Row key={e.id} e={e} onCountry={select} />)}</ul>}
              {feed.length > shown && <div className="map-foot"><span>Showing {shown} of {fmt(feed.length)}</span><button className="btn sm" onClick={() => setShown(s => s + 60)}>Show more</button></div>}
          </aside>
        )}
        {toast.node}
      </main>
      <Footer />
    </>
  );
}

/** A foldable group of the layer panel; its summary says what in it is on. */
function Group({ title, count, children }: { title: string; count: string; children: React.ReactNode }) {
  return (
    <details className="watch-group" open>
      <summary><span className="watch-rail-h">{title}</span><span className="xs muted">{count}</span></summary>
      {children}
    </details>
  );
}

function Kpi({ layer, label, value, note, on, onClick }: { layer: Layer; label: string; value: string; note?: string; on: Set<Layer>; onClick: (l: Layer) => void }) {
  return (
    <button className={'card kpi watch-kpi' + (on.has(layer) ? '' : ' off')} aria-pressed={on.has(layer)} title={(on.has(layer) ? 'Hide' : 'Show') + (MAP_LAYERS.includes(layer) ? ' this layer on the map' : ' these in the feed')} onClick={() => onClick(layer)}>
      <span className="l"><i className="wdot" style={{ background: COLOR[layer] }} />{label}</span>
      <span className="v num">{value}</span>
      {note && <span className="xs muted">{note}</span>}
    </button>
  );
}

/** Whether the feed is following the live service right now. Hidden when the site is built without one. */
function LiveStatus({ live }: { live: Live }) {
  if (live.state === 'off') return null;
  const n = live.items.length;
  const label = live.state === 'live' ? 'Live' : live.state === 'connecting' ? 'Connecting' : 'Live paused';
  const title = live.state === 'live'
    ? `Official notices (OFAC, OFSI, FinCEN, DOJ, EU Council, UN, FCDO) checked every one to two minutes, news every two minutes; ${n} item${n === 1 ? '' : 's'} in the last 48 hours. Sanctions lists still update nightly.`
    : live.state === 'down' ? 'The live service can\'t be reached; retrying. The feed shows the nightly data.' : 'Connecting to the live service';
  return <span className={'watch-live xs ' + live.state} title={title}><i />{label}</span>;
}

/** The icon a feed row leads with: what the listed record is, or what kind of item it is. */
const LAYER_ICON: Record<Layer, IconName> = { added: 'doc', removed: 'doc', enforcement: 'scale', news: 'newspaper', notices: 'megaphone' };
const markOf = (e: Event): IconName => (e.kind ? TYPE_ICON[e.kind] : LAYER_ICON[e.layer]);

function Row({ e, onCountry }: { e: Event; onCountry: (c: string) => void }) {
  const title = e.to ? <Link to={e.to}>{e.title}</Link> : e.href ? <a href={e.href} target="_blank" rel="noopener">{e.title}</a> : e.title;
  const news = e.layer === 'news';
  return (
    <li className={news ? 'news' : undefined}>
      {news ? <NewsThumb image={e.image} domain={e.domain} size="sm" /> : <Mark name={markOf(e)} color={COLOR[e.layer]} title={LABEL[e.layer] + (e.kind ? ' · ' + ENTITY_LABEL[e.kind] : '')} />}
      <div className="watch-row">
        <div className="nm">{title}</div>
        <div className="xs muted">
          {e.live && <><span className="badge live" title={e.live.seeded ? 'Published ' + (e.live.published ?? 'today') + '; seen by the live service, not yet in the nightly data' : 'Seen by the live service at ' + clock(e.live.seenAt) + '; not yet in the nightly data'}>Live{e.live.seeded ? '' : ' ' + clock(e.live.seenAt)}</span> · </>}
          <span className="num">{e.date}</span> · {LABEL[e.layer].replace(' (unverified)', '')} · {e.sub}
          {e.layer === 'news' && <> · <Badge>unverified</Badge></>}
        </div>
        {(e.tag || e.countries.length > 0) && (
          <div className="watch-tags">
            {e.tag && <Chip accent>{e.tag}</Chip>}
            {e.countries.slice(0, 4).map(c => <button key={c} className={'cl xs risk-' + riskLevel(c)} title={'Focus on ' + countryName(c) + (riskLevel(c) ? ' · ' + RISK_LABEL[riskLevel(c)] : '')} onClick={() => onCountry(c)}><Flag cc={c} />{c}</button>)}
          </div>
        )}
      </div>
    </li>
  );
}

function Dossier({ cc, counts, watched, onWatch, exposure, onExposure }: { cc: string; counts: Record<Layer, Record<string, number>>; watched: boolean; onWatch: () => void; exposure: Exposure | null | 'loading' | 'failed'; onExposure: () => void }) {
  const c = SIEVE.countryByCc[cc];
  const risk = riskEntries(cc);
  // Entries per issuing authority: which jurisdictions sanction this country, and how heavily
  const byIssuer: Record<string, number> = {};
  for (const [id, n] of Object.entries(c?.bySource ?? {})) { const j = (SIEVE.byId[id]?.cc ?? '').toUpperCase(); if (j) byIssuer[j] = (byIssuer[j] ?? 0) + n; }
  const issuers = Object.entries(byIssuer).sort((a, b) => b[1] - a[1]), imax = issuers[0]?.[1] ?? 1;
  return (
    <div className="watch-dossier">
      <div className="watch-risk">
        {corridorSourcesOf(cc).map(x => <a key={x.id} className="badge amber" href={x.url} target="_blank" rel="noopener" title={x.name + ' · ' + x.asOf + '. ' + x.note}>Diversion point · {x.short}</a>)}
        {risk.length ? risk.map((r, i) => <a key={i} className={'badge ' + (r.list.id === 'fatf-call' || r.list.id === 'us-sst' ? 'red' : r.list.id === 'eu-pending' || r.list.id === 'incsr' || (r.list.id === 'fincen-311' && !r.text.includes('jurisdiction')) ? '' : 'amber')} href={r.list.url} target="_blank" rel="noopener" title={r.list.name + ' · as of ' + r.list.asOf + '. ' + r.list.note}>{r.text}</a>)
          : <span className="xs muted">Not on the FATF, EU, US terrorism-sponsor or FinCEN country lists</span>}
        <button className="btn sm" aria-pressed={watched} onClick={onWatch}><Icon name="star" size={12} />{watched ? 'Following' : 'Follow'}</button>
      </div>
      <div className="watch-dossier-k">
        <div><span className="xs muted">Listed entities</span><b className="num">{fmt(c?.total ?? 0)}</b></div>
        {LAYERS.map(l => <div key={l}><span className="xs muted">{LABEL[l].replace(' (unverified)', '')}</span><b className="num" style={{ color: counts[l][cc] ? COLOR[l] : undefined }}>{fmt(counts[l][cc] ?? 0)}</b></div>)}
      </div>
      {c && Object.keys(c.byTopic).length > 0 && <div className="watch-topics">{Object.entries(c.byTopic).sort((a, b) => byTopicOrder(a[0], b[0])).map(([t, n]) => <span key={t} className="badge tp" title={TOPIC_HINT[t]}>{topicLabel(t)} <b className="num">{fmt(n)}</b></span>)}</div>}
      {(c?.vesselsFlagged ?? 0) > 0 && <div className="small">Listed vessels flying its flag: <b className="num">{fmt(c!.vesselsFlagged)}</b> <span className="xs muted">(counted once per list)</span></div>}
      {c && c.byListedYear.length > 1 && <Timeline years={c.byListedYear} />}
      <Ownership cc={cc} exposure={exposure} onLoad={onExposure} />
      {issuers.length > 0 && <div className="watch-issuers"><div className="xs muted">Listed by ({issuers.length} {issuers.length === 1 ? 'authority' : 'authorities'})</div>
        {issuers.slice(0, 6).map(([j, n]) => <HBar key={j} label={<><Flag cc={j.toLowerCase()} />{issuerName(j)}</>} pct={(n / imax) * 100} value={fmt(n)} />)}
        {issuers.length > 6 && <div className="xs muted">and {issuers.slice(6).map(([j]) => issuerName(j)).join(', ')}</div>}</div>}
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        <Link className="btn sm" to={`/search?country=${cc}`}>Entities linked to {countryName(cc)} <Icon name="right" size={12} /></Link>
        {(counts.enforcement[cc] ?? 0) > 0 && <Link className="btn sm" to={`/monitoring?country=${cc}`}>Enforcement <Icon name="right" size={12} /></Link>}
      </div>
    </div>
  );
}

function WatchMap({ arcs, flagArcs, ports, mines, lanes, overlays, counts, on, cc, onSelect, loading, shade, watched, owned, intro, introKey, ember, panelOpen, drawerOpen }: { panelOpen: boolean; drawerOpen: boolean; intro: IntroArc[] | null; introKey: number; ember: IntroArc[] | null; arcs: Arc[] | null; flagArcs: FlagArc[] | null; ports: Port[] | null; mines: Mine[] | null; lanes: RawLanes | null; overlays: Set<string>; counts: Record<Layer, Record<string, number>>; on: Set<Layer>; cc: string | null; onSelect: (c: string | null) => void; loading: boolean; shade: Shade; watched: Set<string>; owned: Record<string, Exposed[]> | null }) {
  const { theme } = useTheme();
  const wrap = useRef<HTMLDivElement>(null);
  const [features, setFeatures] = useState<F[] | null>(null);
  const [size, setSize] = useState({ w: 800, h: 460 });
  const [tip, setTip] = useState<{ x: number; y: number; cc: string; arc?: Arc; flag?: FlagArc; place?: Place & { kind: string }; port?: Port; mine?: Mine; city?: CityPlace; party?: string } | null>(null);
  // The selected country's listed records at the cities of their addresses, and the city picked among them.
  const [placesOf, setPlacesOf] = useState<RawPlaces | null>(null);
  const [city, setCity] = useState<CityPlace | null>(null);
  useEffect(() => {
    setCity(null); setPlacesOf(null);
    if (!cc) return;
    let live = true;
    loadPlaces(cc).then(d => { if (live) setPlacesOf(d); });
    return () => { live = false; };
  }, [cc]);
  useEffect(() => {
    if (!city) return;
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') setCity(null); };
    addEventListener('keydown', esc);
    return () => removeEventListener('keydown', esc);
  }, [city]);
  // Zoom and pan: wheel or pinch, drag, and the +/− buttons. Markers and borders keep their size.
  const svgRef = useRef<SVGSVGElement>(null);
  const zoomRef = useRef<d3.ZoomBehavior<SVGSVGElement, unknown> | null>(null);
  const [zt, setZt] = useState<d3.ZoomTransform>(d3.zoomIdentity);

  useEffect(() => {
    fetch(WORLD).then(r => r.json()).then((t: Topology) => setFeatures((topojson.feature(t, t.objects.countries as GeometryCollection) as unknown as { features: F[] }).features
      .map(f => ({ ...f, id: f.id ?? UNNUMBERED_FEATURES[f.properties?.name ?? ''] ?? '' })))).catch(() => setFeatures([]));
  }, []);
  useEffect(() => { const el = wrap.current; if (!el) return; const ro = new ResizeObserver(() => setSize({ w: el.clientWidth, h: el.clientHeight })); ro.observe(el); return () => ro.disconnect(); }, []);

  const geo = useMemo(() => {
    if (!features) return null;
    // The map has its own warmer colours (styles.css, .watch): read them where the map is, not from the page root.
    const mapVar = (n: string) => (wrap.current ? getComputedStyle(wrap.current).getPropertyValue(n).trim() : '') || cssVar(n);
    // Mercator: a flat, rectangular world, as an analyst's wall map; Antarctica is left out.
    const phone = size.w < 720, top = phone ? 150 : size.w < 1100 ? 130 : 96, bottom = phone ? 112 : 40;
    // Fitted to the inhabited band, 56°S to 76°N across all longitudes, so the map fills the width with no empty frame;
    // the Arctic and the far south are a drag away.
    const band = { type: 'MultiPoint', coordinates: [[-179.9, -56], [179.9, 76]] } as d3.GeoPermissibleObjects;
    const projection = d3.geoMercator().fitExtent([[0, top], [size.w, Math.max(top + 120, size.h - bottom)]], band);
    // On a narrow screen the whole world would be a thin strip: zoom in on Europe, Africa and Asia, where most listings are, and let it pan.
    if (phone) {
      const k = Math.min(2, (size.h - top - bottom) / (size.w * 0.75));
      projection.rotate([-40, 0]).scale(projection.scale() * k).translate([size.w / 2, top + (size.h - top - bottom) / 2 + 20]);
    }
    const path = d3.geoPath(projection);
    const max = d3.max(SIEVE.countries, c => c.total) ?? 1;
    const base = d3.scaleSequentialSqrt(d3.interpolateRgbBasis([mapVar('--map-0'), mapVar('--map-1')])).domain([0, max]);
    const fmax = d3.max(SIEVE.countries, c => c.vesselsFlagged) || 1;
    const flags = d3.scaleSequentialSqrt(d3.interpolateRgbBasis([mapVar('--map-0'), mapVar('--violet')])).domain([0, fmax]);
    const emax = d3.max(SIEVE.countries, c => c.byTopic.EXPORT_CONTROL ?? 0) || 1;
    const exp = d3.scaleSequentialSqrt(d3.interpolateRgbBasis([mapVar('--map-0'), mapVar('--blue')])).domain([0, emax]);
    const centre: Record<string, [number, number]> = {};
    for (const f of features) { const c = ISO_BY_NUMERIC[f.id]; if (c) { const p = projection(d3.geoCentroid(f)); if (p) centre[c] = p; } }
    const omax = Math.max(1, ...Object.values(owned ?? {}).map(l => l.length));
    const own = d3.scaleSequentialSqrt(d3.interpolateRgbBasis([mapVar('--map-0'), mapVar('--red')])).domain([0, omax]);
    const sphere = path({ type: 'Sphere' }) ?? '', graticule = path(d3.geoGraticule10()) ?? '';
    // All land as one outline: drawn twice under the countries, as the edge of a raised sheet and its shadow on the sea.
    const landD = features.filter(f => f.id !== '010').map(f => path(f) ?? '').join('');
    // The shaded relief image covers the projection's whole outline (public/relief, made by scripts/relief.py).
    const [[rx0, ry0], [rx1, ry1]] = path.bounds({ type: 'Sphere' });
    const relief = { href: `${import.meta.env.BASE_URL}relief/relief-${phone ? 40 : 0}.jpg`, x: rx0, y: ry0, w: rx1 - rx0, h: ry1 - ry0 };
    return { sphere, graticule, land: landD, relief, projection, path, base, flags, fmax, exp, emax, own, omax, centre, features: features.filter(f => f.id !== '010') };
  }, [features, size, theme, owned]);

  // What the layer panel (left), the feed drawer (right) or, on a phone, the bottom sheet cover of the map. The map's
  // home view fits the part left free, and it can be dragged out from under them.
  const phoneView = size.w < 720;
  const cover = phoneView ? { l: 0, r: 0, b: panelOpen || drawerOpen ? Math.round(size.h * 0.5) : 0 } : { l: panelOpen ? 316 : 0, r: drawerOpen ? Math.min(396, size.w - 32) : 0, b: 0 };
  const kMin = phoneView ? 1 : Math.max(0.4, Math.min(1, (size.w - cover.l - cover.r) / size.w));
  const home = useMemo(() => (kMin >= 1 ? d3.zoomIdentity : d3.zoomIdentity.translate(cover.l, (size.h * (1 - kMin)) / 2).scale(kMin)), [kMin, cover.l, size.h]);
  useEffect(() => {
    const svg = svgRef.current;
    if (!svg) return;
    // The map can be dragged as far as the globe's edge, or the frame when the globe fits inside it, and further by
    // the width of whatever covers it, so that no country stays hidden under a panel.
    const [[sx0, sy0], [sx1, sy1]] = geo ? geo.path.bounds({ type: 'Sphere' }) : [[0, 0], [size.w, size.h]];
    const z = d3.zoom<SVGSVGElement, unknown>().scaleExtent([kMin, 12])
      .translateExtent([[Math.min(0, sx0) - cover.l / kMin, Math.min(0, sy0)], [Math.max(size.w, sx1) + cover.r / kMin, Math.max(size.h, sy1) + cover.b / kMin]]).extent([[0, 0], [size.w, size.h]])
      .on('zoom', e => { setZt(e.transform); setTip(null); });
    zoomRef.current = z;
    d3.select(svg).call(z).on('dblclick.zoom', null);
    return () => { d3.select(svg).on('.zoom', null); };
  }, [geo, size, kMin, cover.l, cover.r, cover.b]);
  // Camera moves: every zoom eases in and out, and a jump to a country flies like a camera (d3's smooth zoom pulls back,
  // pans and dives in, slower the further it goes). Instant when the visitor asks for reduced motion.
  const still = () => typeof matchMedia !== 'undefined' && matchMedia('(prefers-reduced-motion: reduce)').matches;
  const fly = (t: d3.ZoomTransform, ms: number) => {
    const svg = svgRef.current, z = zoomRef.current;
    if (!svg || !z) return;
    const sel = d3.select(svg);
    if (still()) { sel.call(z.transform, t); return; }
    const from = d3.zoomTransform(svg);
    const a: [number, number, number] = [(size.w / 2 - from.x) / from.k, (size.h / 2 - from.y) / from.k, size.w / from.k];
    const b: [number, number, number] = [(size.w / 2 - t.x) / t.k, (size.h / 2 - t.y) / t.k, size.w / t.k];
    const i = d3.interpolateZoom(a, b);
    sel.transition().duration(Math.max(ms, Math.min(2200, i.duration * 0.9))).ease(d3.easeCubicInOut).call(z.transform, t);
  };
  const zoomBy = (k: number) => {
    const svg = svgRef.current;
    if (!svg) return;
    const t = d3.zoomTransform(svg), cx = cover.l + (size.w - cover.l - cover.r) / 2, cy = (size.h - cover.b) / 2, nk = Math.max(kMin, Math.min(12, t.k * k));
    fly(d3.zoomIdentity.translate(cx, cy).scale(nk).translate(-(cx - t.x) / t.k, -(cy - t.y) / t.k), 500);
  };
  const zoomReset = () => fly(home, 900);
  // Fly to the selected country, and back out when it is cleared.
  const hadCc = useRef<string | null>(null);
  useEffect(() => {
    if (!geo || !zoomRef.current) return;
    if (!cc) { if (hadCc.current) fly(home, 1000); hadCc.current = null; return; }
    hadCc.current = cc;
    const f = geo.features.find(x => ISO_BY_NUMERIC[x.id] === cc);
    if (!f) return;
    const [[x0, y0], [x1, y1]] = geo.path.bounds(f);
    // Land the country in the part of the map the panels (desktop, left and right) or the sheet (phone, bottom) leave free.
    const phone = size.w < 720, fw = phone ? size.w : size.w - cover.l - Math.max(cover.r, 396), fh = phone ? size.h * 0.55 : size.h;
    const k = Math.min(6, Math.max(1, 0.4 / Math.max((x1 - x0) / fw, (y1 - y0) / fh)));
    fly(d3.zoomIdentity.translate(cover.l + fw / 2, phone ? fh / 2 + 40 : size.h / 2 + 30).scale(k).translate(-(x0 + x1) / 2, -(y0 + y1) / 2), 1000);
  }, [cc, geo, size]); // eslint-disable-line react-hooks/exhaustive-deps
  // Opening or closing a panel with no country chosen moves the world into the space left free.
  const homeKey = `${home.k.toFixed(3)},${home.x.toFixed(0)},${home.y.toFixed(0)}`;
  const firstHome = useRef(true);
  useEffect(() => {
    if (!geo || !zoomRef.current) return;
    if (firstHome.current) { firstHome.current = false; if (!cc && svgRef.current) d3.select(svgRef.current).call(zoomRef.current.transform, home); return; }
    if (!cc) fly(home, 700);
  }, [homeKey, geo]); // eslint-disable-line react-hooks/exhaustive-deps

  /** A country's colour under the current shading. */
  const fillOf = (c: string | undefined) => {
    if (!geo) return 'var(--map-empty)';
    const total = c ? SIEVE.countryByCc[c]?.total ?? 0 : 0;
    const lvl = c ? riskLevel(c) : 0;
    const vf = c ? SIEVE.countryByCc[c]?.vesselsFlagged ?? 0 : 0;
    const ex = c ? SIEVE.countryByCc[c]?.byTopic.EXPORT_CONTROL ?? 0 : 0;
    const ow = c ? owned?.[c]?.length ?? 0 : 0;
    const fill = shade === 'owners' ? (ow ? geo.own(ow) : 'var(--map-empty)') : shade === 'export' ? (ex ? geo.exp(ex) : 'var(--map-empty)') : shade === 'risk' ? (lvl ? RISK_FILL[lvl] : 'var(--map-empty)') : shade === 'flags' ? (vf ? geo.flags(vf) : 'var(--map-empty)') : total ? geo.base(total) : 'var(--map-empty)';
    return fill;
  };
  // Markers, shadows and textures keep their size as the map zooms.
  const vk = zt.k;
  // The country under the pointer, or the selected one, rises off the map.
  const lifted = (tip && !tip.arc && !tip.place && !tip.flag && !tip.port && !tip.mine && !tip.city && tip.cc) || cc;
  const markerMax = useMemo(() => Math.max(1, ...MAP_LAYERS.flatMap(l => Object.values(counts[l]))), [counts]);
  // Markers scale with the map, so a phone isn't covered by them.
  const radius = (n: number) => (3 + 13 * Math.sqrt(n / markerMax)) * Math.min(1, Math.max(0.5, size.w / 1200));

  const move = (e: React.MouseEvent, c: string, arc?: Arc, place?: Place & { kind: string }, flag?: FlagArc) => {
    if (!wrap.current) return;
    const r = wrap.current.getBoundingClientRect(); let x = e.clientX - r.left + 14, y = e.clientY - r.top + 14;
    if (x > r.width - 240) x -= 254; if (y > r.height - 170) y -= 184;
    setTip({ x, y, cc: c, arc, place, flag });
  };
  // Ports projected once; smaller harbours appear as the map is zoomed in.
  const portXY = useMemo(() => (geo && ports ? ports.map(p => ({ p, xy: geo.projection([p[3], p[2]]) })).filter(x => x.xy) as { p: Port; xy: [number, number] }[] : []), [geo, ports]);
  // Lanes in three bands by route frequency, one path each, so 8,000 segments stay light.
  const lanePaths = useMemo(() => {
    if (!geo || !lanes) return [];
    const bands: [number, number][][][] = [[], [], []];
    for (const [f, line] of lanes.lanes) bands[f >= 100_000 ? 0 : f >= 1_000 ? 1 : 2].push(line);
    return bands.map((b, i) => ({ i, d: geo.path({ type: 'MultiLineString', coordinates: b } as d3.GeoPermissibleObjects) ?? '' }));
  }, [geo, lanes]);
  const mineXY = useMemo(() => (geo && mines ? mines.map(m => ({ m, xy: geo.projection([m[5], m[4]]) })).filter(x => x.xy) as { m: Mine; xy: [number, number] }[] : []), [geo, mines]);
  const mineTip = (e: React.MouseEvent, m: Mine) => {
    if (!wrap.current) return;
    const r = wrap.current.getBoundingClientRect(); let x = e.clientX - r.left + 14; const y = e.clientY - r.top + 14;
    if (x > r.width - 240) x -= 254;
    setTip({ x, y, cc: '', mine: m });
  };
  const portMin = zt.k >= 4 ? 'LMSV' : zt.k >= 2 ? 'LMS' : 'LM';
  // City dots of the selected country: the 300 biggest, sized by the parties there, labelled from the biggest down.
  const cityXY = useMemo(() => {
    if (!geo || !placesOf || placesOf.cc !== cc) return [];
    const xs = placesOf.places.slice(0, 300).map(p => ({ p, xy: geo.projection([p[2], p[1]]) })).filter(x => x.xy) as { p: CityPlace; xy: [number, number] }[];
    const max = Math.max(1, ...xs.map(x => x.p[3]));
    return xs.map((x, i) => ({ ...x, i, r: 3 + 11 * Math.sqrt(x.p[3] / max) }));
  }, [geo, placesOf, cc]);
  // A picked city fans out into its companies, vessels and aircraft; people are listed in the card, not placed.
  const fan = useMemo(() => {
    if (!city) return [];
    const rows = city[5].filter(r => r[1] !== 'I').slice(0, 60);
    return fanOf(rows.length, FAN_GAP).map((d, i) => ({ row: rows[i], d }));
  }, [city]);
  // Labels from the biggest city down, each only where it overlaps no label already placed (right of the dot, else left).
  const cityLabels = useMemo(() => {
    const boxes: [number, number, number, number][] = [], out = new Map<CityPlace, 'r' | 'l'>();
    const k = zt.k, limit = k >= 9 ? 300 : k >= 6 ? 24 : 8;
    const free = (b: [number, number, number, number]) => !boxes.some(o => b[0] < o[2] && b[2] > o[0] && b[1] < o[3] && b[3] > o[1]);
    const order = city ? [...cityXY.filter(x => x.p === city), ...cityXY.filter(x => x.p !== city)] : cityXY;
    for (const { p, xy, r, i } of order) {
      if (i >= limit && p !== city) { boxes.push([xy[0] * k - r, xy[1] * k - r, xy[0] * k + r, xy[1] * k + r]); continue; }
      const x = xy[0] * k, y = xy[1] * k, w = (p[0].length + String(p[3]).length + 1) * 7 + 4;
      // A city's own dot, and those of bigger cities, stay clear; a smaller city's dot may sit under a bigger one's label.
      boxes.push([x - r, y - r, x + r, y + r]);
      const right: [number, number, number, number] = [x + r + 3, y - 8, x + r + 3 + w, y + 8], left: [number, number, number, number] = [x - r - 3 - w, y - 8, x - r - 3, y + 8];
      // The picked city is named above its fan, which keeps other labels off it.
      if (p === city) { const f = 9 * (1.6 + Math.sqrt(fan.length + 1)) + 6; boxes.push([x - f, y - f - 22, x + f, y + f]); continue; }
      if (free(right)) { boxes.push(right); out.set(p, 'r'); } else if (free(left)) { boxes.push(left); out.set(p, 'l'); }
    }
    return out;
  }, [cityXY, zt.k, city, fan]);
  const cityTip = (e: React.MouseEvent, p: CityPlace, party?: string) => {
    if (!wrap.current) return;
    const r = wrap.current.getBoundingClientRect(); let x = e.clientX - r.left + 14, y = e.clientY - r.top + 14;
    if (x > r.width - 240) x -= 254; if (y > r.height - 170) y -= 120;
    setTip({ x, y, cc: '', city: p, party });
  };
  const portTip = (e: React.MouseEvent, p: Port) => {
    if (!wrap.current) return;
    const r = wrap.current.getBoundingClientRect(); let x = e.clientX - r.left + 14, y = e.clientY - r.top + 14;
    if (x > r.width - 240) x -= 254;
    setTip({ x, y, cc: '', port: p });
  };
  const shownFlags = useMemo(() => {
    if (!flagArcs || !geo) return [];
    const xs = flagArcs.filter(a => geo.centre[a.from] && geo.centre[a.to] && (!cc || a.from === cc || a.to === cc)).slice(0, cc ? 60 : 100);
    const max = Math.max(1, ...xs.map(a => a.n));
    return xs.map(a => {
      const [x0, y0] = geo.centre[a.from], [x1, y1] = geo.centre[a.to], dx = x1 - x0, dy = y1 - y0;
      return { a, d: `M${x0},${y0} Q${(x0 + x1) / 2 + dy * 0.25},${(y0 + y1) / 2 - dx * 0.25} ${x1},${y1}`, w: 0.8 + 4 * Math.sqrt(a.n / max) };
    }).reverse();
  }, [flagArcs, geo, cc]);
  // Diversion corridors: arrows from each named country to where the goods are bound.
  const corridorArrows = useMemo(() => {
    if (!geo || !overlays.has('corridors')) return [];
    return Object.keys(CORRIDORS).filter(c => geo.centre[c] && geo.centre.RU && c !== 'RU').map(c => {
      const [x0, y0] = geo.centre[c], [x1, y1] = geo.centre.RU, dx = x1 - x0, dy = y1 - y0;
      return { c, d: `M${x0},${y0} Q${(x0 + x1) / 2 + dy * 0.15},${(y0 + y1) / 2 - dx * 0.15} ${x1},${y1}` };
    });
  }, [geo, overlays]);
  const places = useMemo(() => {
    if (!geo) return [];
    const out: (Place & { kind: string; x: number; y: number })[] = [];
    for (const [kind, list] of [['chokepoints', CHOKEPOINTS], ['sts', STS_AREAS]] as const) if (overlays.has(kind))
      for (const p of list) { const xy = geo.projection([p.lon, p.lat]); if (xy) out.push({ ...p, kind, x: xy[0], y: xy[1] }); }
    return out;
  }, [geo, overlays]);
  // The opening animation: a line from each authority to each country its new listings are linked to, bowed upwards.
  const introArcs = useMemo(() => arcsOfIntro(intro), [intro, geo]); // eslint-disable-line react-hooks/exhaustive-deps
  const emberArcs = useMemo(() => arcsOfIntro(ember), [ember, geo]); // eslint-disable-line react-hooks/exhaustive-deps
  function arcsOfIntro(intro: IntroArc[] | null) {
    if (!intro || !geo) return [];
    const xs = intro.filter(a => geo.centre[a.from] && geo.centre[a.to]);
    const max = Math.max(1, ...xs.map(a => a.n));
    return xs.map(a => {
      const [x0, y0] = geo.centre[a.from], [x1, y1] = geo.centre[a.to], dx = x1 - x0, dy = y1 - y0;
      const bend = dx >= 0 ? 0.25 : -0.25;
      return { a, d: `M${x0},${y0} Q${(x0 + x1) / 2 + dy * bend},${(y0 + y1) / 2 - Math.abs(dx) * 0.25} ${x1},${y1}`, w: 1.6 + 3 * Math.sqrt(a.n / max) };
    });
  }
  const introHubs = useMemo(() => {
    if (!intro || !geo) return [];
    const by: Record<string, string> = {};
    for (const a of intro) by[a.from] ??= a.issuer;
    return Object.entries(by).filter(([c]) => geo.centre[c]).map(([c, issuer]) => ({ c: issuer, x: geo.centre[c][0], y: geo.centre[c][1] }));
  }, [intro, geo]);
  // With a country selected, only its links; otherwise the heaviest pairs.
  const shownArcs = useMemo(() => {
    if (!arcs || !geo) return [];
    const xs = arcs.filter(a => geo.centre[a.a] && geo.centre[a.b] && (!cc || a.a === cc || a.b === cc)).slice(0, cc ? 60 : 120);
    const max = Math.max(1, ...xs.map(a => a.n));
    return xs.map(a => {
      const [x0, y0] = geo.centre[a.a], [x1, y1] = geo.centre[a.b], dx = x1 - x0, dy = y1 - y0;
      const top = (Object.entries(a.by) as [RelType, number][]).sort((p, q) => q[1] - p[1])[0][0];
      // A curve bowed to one side, so lines between the same hubs don't sit on top of each other.
      return { a, d: `M${x0},${y0} Q${(x0 + x1) / 2 - dy * 0.2},${(y0 + y1) / 2 + dx * 0.2} ${x1},${y1}`, w: 0.8 + 5 * Math.sqrt(a.n / max), top };
    }).reverse();
  }, [arcs, geo, cc]);

  return (
    <div className="map-wrap watch-map" ref={wrap}>
      {geo && (
        <svg ref={svgRef} viewBox={`0 0 ${size.w} ${size.h}`} role="img" aria-label="World map of recent sanctions events by country">
          <defs>
            <pattern id="watch-hatch" width="6" height="6" patternUnits="userSpaceOnUse" patternTransform={`rotate(45) scale(${1 / zt.k})`}><line x1="0" y1="0" x2="0" y2="6" stroke="var(--amber)" strokeWidth="2.2" /></pattern>
            <marker id="watch-arrow-v" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="5" markerHeight="5" orient="auto"><path d="M0,1 L10,5 L0,9 z" fill="var(--violet)" /></marker>
            <marker id="watch-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,1 L10,5 L0,9 z" fill="var(--amber)" /></marker>
            {/* A soft shadow under the raised land, and a stronger one under a lifted country */}
            <filter id="watch-shadow" x="-5%" y="-5%" width="110%" height="115%"><feGaussianBlur stdDeviation={5 / vk} /></filter>
            <filter id="watch-lift" x="-20%" y="-20%" width="140%" height="160%"><feDropShadow dx="0" dy={5 / vk} stdDeviation={4 / vk} floodColor="var(--map-shadow)" floodOpacity="0.9" /></filter>
            {/* Halftone: a fine dot screen over the shaded countries, as in print */}
            <clipPath id="watch-land-clip"><path d={geo.land} /></clipPath>
            <pattern id="watch-dots" width="4" height="4" patternUnits="userSpaceOnUse" patternTransform={`scale(${1 / vk}) rotate(30)`}><circle cx="2" cy="2" r="0.75" fill="var(--map-dot)" /></pattern>
          </defs>
          <rect width={size.w} height={size.h} fill="transparent" onClick={() => onSelect(null)} />
          <g transform={zt.toString()}>
          <path className="watch-sphere" d={geo.sphere} onClick={() => onSelect(null)} />
          <path className="watch-graticule" d={geo.graticule} vectorEffect="non-scaling-stroke" pointerEvents="none" />
          <path className="watch-land-shadow" d={geo.land} transform={`translate(${3 / vk},${10 / vk})`} filter="url(#watch-shadow)" pointerEvents="none" />
          <path className="watch-land-edge" d={geo.land} transform={`translate(0,${3.4 / vk})`} pointerEvents="none" />
          <path className="watch-land-base" d={geo.land} pointerEvents="none" />
          <g className={'watch-countries' + (cc ? ' dim' : '')}>
          {geo.features.map((f, i) => {
            const c = ISO_BY_NUMERIC[f.id], w = c ? watched.has(c) : false, lvl = c ? riskLevel(c) : 0, fill = fillOf(c);
            return <path key={f.id || "u" + i} d={geo.path(f) ?? ''} fill={fill} fillOpacity={shade === 'risk' && lvl ? RISK_OPACITY[lvl] : 1} stroke={c && c === cc ? 'var(--heading)' : w ? 'var(--accent)' : 'var(--map-stroke)'} strokeWidth={c && c === cc ? 1.4 : w ? 1.2 : 0.5} strokeDasharray={w && c !== cc ? '3 2' : undefined} vectorEffect="non-scaling-stroke"
              style={{ cursor: c ? 'pointer' : 'default' }} onMouseMove={e => c && move(e, c)} onMouseLeave={() => setTip(null)} onClick={() => c && onSelect(c === cc ? null : c)} />;
          })}
          </g>
          <image className="watch-relief" href={geo.relief.href} x={geo.relief.x} y={geo.relief.y} width={geo.relief.w} height={geo.relief.h} preserveAspectRatio="none" clipPath="url(#watch-land-clip)" pointerEvents="none" />
          <g className="watch-halftone" pointerEvents="none">{geo.features.filter(f => (SIEVE.countryByCc[ISO_BY_NUMERIC[f.id]]?.total ?? 0) > 0).map(f => <path key={f.id} d={geo.path(f) ?? ''} fill="url(#watch-dots)" />)}</g>
          {lifted && (() => {
            const f = geo.features.find(x => ISO_BY_NUMERIC[x.id] === lifted);
            if (!f) return null;
            const d = geo.path(f) ?? '', lvl = riskLevel(lifted);
            return (
              <g key={'lift' + lifted} className={'watch-lifted' + (lifted === cc ? ' sel' : '')} transform={`translate(0,${(lifted === cc ? -6 : -3) / vk})`} filter="url(#watch-lift)" pointerEvents="none">
                <path d={d} fill="var(--map-empty)" />
                <path d={d} fill={fillOf(lifted)} fillOpacity={shade === 'risk' && lvl ? RISK_OPACITY[lvl] : 1} />
                <path d={d} fill="url(#watch-dots)" />
                <path d={d} className="watch-lifted-rim" fill="none" vectorEffect="non-scaling-stroke" />
              </g>
            );
          })()}
          {cc && geo.centre[cc] && <g key={'rip' + cc} className="watch-ripple" transform={`translate(${geo.centre[cc][0]},${geo.centre[cc][1]}) scale(${1 / vk})`} pointerEvents="none">
            <circle r={10} /><circle r={10} style={{ animationDelay: '.45s' }} /><circle r={10} style={{ animationDelay: '.9s' }} />
          </g>}
          {lanePaths.length > 0 && <g className="watch-lanes" pointerEvents="none">
            {lanePaths.filter(({ i }) => i < 2 || zt.k >= 3).map(({ i, d }) => <path key={i} d={d} fill="none" stroke="var(--lane)" strokeOpacity={[0.5, 0.22, 0.16][i]} strokeWidth={[1.1, 0.6, 0.45][i]} strokeLinejoin="round" strokeLinecap="round" vectorEffect="non-scaling-stroke" />)}
          </g>}
          {overlays.has('corridors') && <g className="watch-corridors" pointerEvents="none">
            {geo.features.filter(f => CORRIDORS[ISO_BY_NUMERIC[f.id]]).map(f => <path key={f.id} d={geo.path(f) ?? ''} fill="url(#watch-hatch)" fillOpacity={0.35 + 0.2 * CORRIDORS[ISO_BY_NUMERIC[f.id]]} stroke="var(--amber)" strokeWidth={0.8} vectorEffect="non-scaling-stroke" />)}
            {corridorArrows.map(a => <path key={a.c} d={a.d} fill="none" stroke="var(--amber)" strokeOpacity={0.6} strokeWidth={1.2} strokeDasharray="4 3" vectorEffect="non-scaling-stroke" markerEnd="url(#watch-arrow)" />)}
          </g>}
          {shownFlags.length > 0 && <g className="watch-arcs">
            {shownFlags.map(({ a, d, w }) => <path key={a.from + a.to} d={d} fill="none" stroke="var(--violet)" strokeWidth={w} strokeOpacity={0.6} strokeLinecap="round" vectorEffect="non-scaling-stroke" markerEnd="url(#watch-arrow-v)"
              onMouseMove={e => move(e, a.to, undefined, undefined, a)} onMouseLeave={() => setTip(null)} onClick={() => onSelect(a.from === cc ? a.to : a.from)} style={{ cursor: 'pointer' }} />)}
            {shownFlags.map(({ a, d, w }, i) => <path key={'f' + a.from + a.to} className="watch-flow" d={d} pathLength={1} fill="none" stroke="var(--map-rim)" strokeWidth={Math.max(1, w * 0.7)} vectorEffect="non-scaling-stroke" pointerEvents="none" style={{ animationDelay: `${-(i * 0.37) % 3}s` }} />)}
          </g>}
          {shownArcs.length > 0 && <g className="watch-arcs">
            {shownArcs.map(({ a, d, w, top }) => <path key={a.a + a.b} d={d} fill="none" stroke={`var(--rel-${top})`} strokeWidth={w} strokeOpacity={0.55} strokeLinecap="round" vectorEffect="non-scaling-stroke"
              onMouseMove={e => move(e, a.a === cc ? a.b : a.a, a)} onMouseLeave={() => setTip(null)} onClick={() => onSelect(a.a === cc ? a.b : a.a)} style={{ cursor: 'pointer' }} />)}
            {shownArcs.map(({ a, d, w }, i) => <path key={'f' + a.a + a.b} className="watch-flow slow" d={d} pathLength={1} fill="none" stroke="var(--map-rim)" strokeWidth={Math.max(1, w * 0.7)} vectorEffect="non-scaling-stroke" pointerEvents="none" style={{ animationDelay: `${-(i * 0.53) % 5}s` }} />)}
          </g>}
          {emberArcs.length > 0 && <g className="watch-ember" pointerEvents="none">
            {emberArcs.map(({ a, d, w }) => <path key={a.from + a.to} d={d} fill="none" stroke="var(--red)" strokeOpacity={0.22} strokeWidth={w * 0.6} strokeLinecap="round" vectorEffect="non-scaling-stroke" />)}
            {emberArcs.map(({ a, d, w }, i) => <path key={'f' + a.from + a.to} className="watch-flow ember" d={d} pathLength={1} fill="none" stroke="var(--red)" strokeWidth={Math.max(1.4, w * 0.8)} vectorEffect="non-scaling-stroke" style={{ animationDelay: `${(i * 0.9) % 6}s` }} />)}
          </g>}
          {introArcs.length > 0 && <g className="watch-intro" key={introKey} pointerEvents="none">
            {introArcs.map(({ a, d, w }, i) => <path key={a.from + a.to} d={d} pathLength={1} fill="none" stroke="var(--red)" strokeWidth={w} strokeLinecap="round" vectorEffect="non-scaling-stroke" style={{ animationDelay: `${300 + i * 70}ms` }} />)}
            {introHubs.map(({ c, x, y }, i) => <g key={c} transform={`translate(${x},${y}) scale(${1 / zt.k})`} style={{ animationDelay: `${150 + i * 120}ms` }} className="watch-intro-hub"><circle r={5} /><text y={-9} textAnchor="middle">{c}</text></g>)}
          </g>}
          {MAP_LAYERS.filter(l => on.has(l)).map(l => (
            <g key={l} className={'watch-layer ' + l}>
              {Object.entries(counts[l]).filter(([c]) => geo.centre[c]).sort((a, b) => b[1] - a[1]).map(([c, n]) => {
                const [x, y] = geo.centre[c], [dx, dy] = OFFSET[l], r = radius(n);
                return (
                  <g key={c} className={c === cc && cityXY.length ? 'watch-faded' : undefined} transform={`translate(${x + dx / zt.k},${y + dy / zt.k}) scale(${1 / zt.k})`} onMouseMove={e => move(e, c)} onMouseLeave={() => setTip(null)} onClick={() => onSelect(c === cc ? null : c)} style={{ cursor: 'pointer' }}>
                    {l === 'added' && <circle className="watch-pulse" r={r} fill="none" stroke={COLOR[l]} />}
                    {l === 'enforcement'
                      ? <rect x={-r * 0.8} y={-r * 0.8} width={r * 1.6} height={r * 1.6} transform="rotate(45)" fill={COLOR[l]} fillOpacity={0.75} stroke="var(--surface)" strokeWidth={0.8} />
                      : <circle r={r} fill={l === 'news' ? 'none' : COLOR[l]} fillOpacity={0.75} stroke={l === 'news' ? COLOR[l] : 'var(--surface)'} strokeWidth={l === 'news' ? 2 : 0.8} />}
                  </g>
                );
              })}
            </g>
          ))}
          {cityXY.length > 0 && cc && geo.centre[cc] && <g className="watch-cities" key={'cities' + cc}>
            {cityXY.map(({ p, xy, i, r }) => {
              const [cx, cy] = geo.centre[cc], on = city === p, label = cityLabels.get(p);
              return (
                <g key={p[1] + ',' + p[2]} transform={`translate(${xy[0]},${xy[1]}) scale(${1 / zt.k})`} className={'watch-city' + (on ? ' on' : city ? ' off' : '')}
                  onMouseMove={e => cityTip(e, p)} onMouseLeave={() => setTip(null)} onClick={e => { e.stopPropagation(); setTip(null); setCity(on ? null : p); }}>
                  {/* Each city flies out of the country's own dot */}
                  <g className="watch-city-in" style={{ '--fx': `${(cx - xy[0]) * zt.k}px`, '--fy': `${(cy - xy[1]) * zt.k}px`, animationDelay: `${700 + Math.min(i, 40) * 18}ms` } as React.CSSProperties}>
                    <circle r={r + 5} className="watch-city-halo" />
                    <circle r={r} className="watch-city-dot" />
                    {label && <text x={label === 'r' ? r + 4 : -r - 4} y={3.5} textAnchor={label === 'r' ? 'start' : 'end'} className="watch-city-l">{p[0]} <tspan className="n">{fmt(p[3])}</tspan></text>}
                  </g>
                </g>
              );
            })}
            {city && (() => {
              const at = cityXY.find(x => x.p === city);
              if (!at) return null;
              return (
                <g className="watch-fan" key={'fan' + city[1] + city[2]} transform={`translate(${at.xy[0]},${at.xy[1]}) scale(${1 / zt.k})`}>
                  {fan.map(({ d }, i) => <line key={'l' + i} x1={0} y1={0} x2={d[0]} y2={d[1]} style={{ animationDelay: `${i * 12}ms` }} />)}
                  {fan.map(({ row, d }, i) => (
                    <a key={i} href={`#/entity/${row[2][0][0]}/${encodeURIComponent(row[2][0][1])}`} onMouseMove={e => cityTip(e, city, row[0])} onMouseLeave={() => setTip(null)}>
                      <g transform={`translate(${d[0]},${d[1]})`}><g className={'watch-fan-dot t' + row[1]} style={{ animationDelay: `${i * 12}ms` }}>
                        <circle r={6.2} />
                        <path className="ico" transform="translate(-4.4,-4.4) scale(0.366)" d={PATHS[PLACE_ICON[row[1]] ?? 'cube']} />
                      </g></g>
                    </a>
                  ))}
                  <circle r={at.r} className="watch-city-dot" />
                  <text y={-(FAN_GAP * (1.6 + Math.sqrt(fan.length + 1)) + 12)} textAnchor="middle" className="watch-city-l big">{city[0]} <tspan className="n">{fmt(city[3])}</tspan></text>
                </g>
              );
            })()}
          </g>}
          {portXY.length > 0 && <g className="watch-ports">
            {portXY.filter(({ p }) => portMin.includes(p[4] || 'V')).map(({ p, xy }, i) => <circle key={i} cx={xy[0]} cy={xy[1]} r={(p[4] === 'L' ? 2.6 : p[4] === 'M' ? 1.9 : 1.3) / zt.k} onMouseMove={e => portTip(e, p)} onMouseLeave={() => setTip(null)} />)}
          </g>}
          {mineXY.length > 0 && <g className="watch-mines">
            {mineXY.map(({ m, xy }, i) => <path key={i} d="M0,-4 L3.6,2.6 L-3.6,2.6 Z" transform={`translate(${xy[0]},${xy[1]}) scale(${1 / zt.k})`} onMouseMove={e => mineTip(e, m)} onMouseLeave={() => setTip(null)} />)}
          </g>}
          {places.map(p => (
            <g key={p.id} className={'watch-place ' + p.kind} transform={`translate(${p.x},${p.y}) scale(${1 / zt.k})`} onMouseMove={e => move(e, '', undefined, p)} onMouseLeave={() => setTip(null)} style={{ cursor: 'help' }}>
              {p.kind === 'sts'
                ? <><circle r={11} fill="var(--red)" fillOpacity={0.12} stroke="var(--red)" strokeWidth={1.4} strokeDasharray="3 2" /><text y={3.5} textAnchor="middle" className="watch-place-t">STS</text></>
                : <><rect x={-4.5} y={-4.5} width={9} height={9} transform="rotate(45)" fill="var(--surface)" stroke="var(--heading)" strokeWidth={1.4} />{zt.k >= 2.5 && <text x={8} y={3.5} className="watch-place-l">{p.name.replace(/ \(.*\)| and SUMED pipeline/g, '')}</text>}</>}
            </g>
          ))}
          </g>
        </svg>
      )}
      {geo && (
        <div className="watch-zoom" role="group" aria-label="Zoom">
          <button className="btn sm" onClick={() => zoomBy(1.6)} aria-label="Zoom in">+</button>
          <button className="btn sm" onClick={() => zoomBy(1 / 1.6)} aria-label="Zoom out">−</button>
          <button className="btn sm" onClick={zoomReset} disabled={Math.abs(zt.k - home.k) < 1e-3 && Math.abs(zt.x - home.x) < 1 && Math.abs(zt.y - home.y) < 1} aria-label="Whole world" title="Whole world">⟲</button>
        </div>
      )}
      {(!geo || loading) && <div className="empty"><div className="skl" style={{ width: 160, height: 12, margin: '0 auto' }} /></div>}
      <div className="legend">
        {shade === 'owners' && geo ? <><span>Companies with sanctioned owners</span><span className="num">0</span><span className="bar" style={{ background: `linear-gradient(90deg,var(--map-0),var(--red))` }} /><span className="num">{fmt(geo.omax)}</span></>
          : shade === 'export' && geo ? <><span>Entities under export controls</span><span className="num">0</span><span className="bar" style={{ background: `linear-gradient(90deg,var(--map-0),var(--blue))` }} /><span className="num">{fmt(geo.emax)}</span></>
          : shade === 'flags' && geo ? <><span>Listed vessels by flag</span><span className="num">0</span><span className="bar" style={{ background: `linear-gradient(90deg,var(--map-0),var(--violet))` }} /><span className="num">{fmt(geo.fmax)}</span></>
          : shade === 'listed' ? <><span>Listed entities</span><span className="bar" style={{ background: `linear-gradient(90deg,var(--map-0),var(--map-1))` }} /></>
          : [3, 2, 1].map(l => <span key={l} className="watch-leg"><i className="wdot sq" style={{ background: RISK_FILL[l], opacity: RISK_OPACITY[l] }} />{['', 'Other official list', 'FATF call: EDD', 'FATF call: countermeasures'][l]}</span>)}
        {MAP_LAYERS.filter(l => on.has(l)).map(l => <span key={l} className="watch-leg"><i className={'wdot' + (l === 'news' ? ' ring' : l === 'enforcement' ? ' dia' : '')} style={{ background: l === 'news' ? 'transparent' : COLOR[l], borderColor: COLOR[l] }} />{LABEL[l].replace(' (unverified)', '')}</span>)}
        {overlays.has('corridors') && <span className="watch-leg"><i className="wdot sq" style={{ background: 'repeating-linear-gradient(45deg,var(--amber) 0 2px,transparent 2px 5px)' }} />Diversion corridors → Russia</span>}
        {lanePaths.length > 0 && <span className="watch-leg"><i style={{ display: 'inline-block', width: 14, height: 2, background: 'var(--blue)', opacity: 0.75 }} />Shipping lanes</span>}
        {mineXY.length > 0 && <span className="watch-leg"><svg viewBox="-5 -5 10 10" style={{ width: 9, height: 9, flex: "none" }}><path d="M0,-4 L3.6,2.6 L-3.6,2.6 Z" fill="var(--green)" /></svg>Critical minerals</span>}
        {cityXY.length > 0 && <span className="watch-leg" title="Cities named in the published addresses of listed parties (positions: GeoNames, CC BY 4.0)"><i className="wdot" style={{ background: 'var(--map-city)', borderColor: 'var(--surface)' }} />Cities in listed addresses</span>}
        {portXY.length > 0 && <span className="watch-leg"><i className="wdot" style={{ background: 'var(--text-2)', width: 5, height: 5 }} />Ports</span>}
        {overlays.has('chokepoints') && <span className="watch-leg"><i className="wdot dia" style={{ background: 'var(--surface)', borderColor: 'var(--heading)' }} />Chokepoints</span>}
        {overlays.has('sts') && <span className="watch-leg"><i className="wdot ring" style={{ borderColor: 'var(--red)', borderStyle: 'dashed' }} />Ship-to-ship transfer areas</span>}
        {shownFlags.length > 0 && <span className="watch-leg"><i style={{ display: 'inline-block', width: 14, height: 3, borderRadius: 2, background: 'var(--violet)' }} />Vessel owners → flags</span>}
        {shownArcs.length > 0 && <span className="watch-leg" title="Coloured by the most common kind of link between the two countries"><i style={{ display: 'inline-block', width: 14, height: 3, borderRadius: 2, background: 'var(--rel-OWNERSHIP)' }} />Association arcs</span>}
      </div>
      {tip?.city && (
        <div className="tip on" style={{ left: tip.x, top: tip.y }}>
          {tip.party ? <><div className="t">{tip.party}</div><div className="row"><span>{tip.city[0]}</span><span>{TYPE_LABEL[tip.city[5].find(r => r[0] === tip.party)?.[1] ?? 'O']}</span></div><div className="xs muted">Click to open the record</div></>
            : <><div className="t">{tip.city[0]}</div>
              <div className="row"><span>Listed parties with an address here</span><span className="num">{fmt(tip.city[3])}</span></div>
              {tip.city[4] > 0 && <div className="row"><span>of them people</span><span className="num">{fmt(tip.city[4])}</span></div>}
              <div className="xs muted">{city === tip.city ? 'Click to close' : 'Click to list them'}</div></>}
        </div>
      )}
      {city && cc && <CityCard city={city} cc={cc} left={size.w < 720 ? 8 : cover.l + 16} onClose={() => setCity(null)} />}
      {tip?.place && (
        <div className="tip on" style={{ left: tip.x, top: tip.y, maxWidth: 260 }}>
          <div className="t">{tip.place.name}</div>
          <div className="row"><span>{tip.place.kind === 'sts' ? 'Ship-to-ship transfer area' : 'Chokepoint'}</span></div>
          <div className="xs" style={{ whiteSpace: 'normal' }}>{tip.place.note}</div>
          <div className="xs muted" style={{ whiteSpace: 'normal', marginTop: 4 }}>{tip.place.source.name}, {tip.place.source.asOf}</div>
        </div>
      )}
      {tip?.mine && (
        <div className="tip on" style={{ left: tip.x, top: tip.y, maxWidth: 260 }}>
          <div className="t">{tip.mine[0]}</div>
          <div className="row"><span>{tip.mine[1]}</span><span>{tip.mine[3]}</span></div>
          {tip.mine[2] && <div className="xs muted">{tip.mine[2]}</div>}
        </div>
      )}
      {tip?.port && (
        <div className="tip on" style={{ left: tip.x, top: tip.y }}>
          <div className="t">{tip.port[0]}</div>
          <div className="row"><span>{tip.port[1]}</span><span>{PORT_SIZE[tip.port[4]] ?? ''}</span></div>
        </div>
      )}
      {tip?.flag && (
        <div className="tip on" style={{ left: tip.x, top: tip.y }}>
          <div className="t"><Flag cc={tip.flag.from} />{countryName(tip.flag.from)} → <Flag cc={tip.flag.to} />{countryName(tip.flag.to)} flag</div>
          <div className="row"><span>Listed vessels and their parties</span><span className="num">{fmt(tip.flag.n)}</span></div>
          <div className="xs muted" style={{ whiteSpace: 'normal' }}>Owners, managers or other parties placed in {countryName(tip.flag.from)}, linked to vessels flying the flag of {countryName(tip.flag.to)}</div>
        </div>
      )}
      {tip?.arc && (
        <div className="tip on" style={{ left: tip.x, top: tip.y }}>
          <div className="t"><Flag cc={tip.arc.a} />{countryName(tip.arc.a)} — <Flag cc={tip.arc.b} />{countryName(tip.arc.b)}</div>
          <div className="row"><span>Links between listed parties</span><span className="num">{fmt(tip.arc.n)}</span></div>
          {(Object.entries(tip.arc.by) as [RelType, number][]).sort((p, q) => q[1] - p[1]).map(([t, n]) => <div key={t} className="row"><span><i className="wdot" style={{ background: `var(--rel-${t})` }} /> {REL_LABEL[t]}</span><span className="num">{fmt(n)}</span></div>)}
        </div>
      )}
      {tip && !tip.arc && !tip.place && !tip.flag && !tip.port && !tip.mine && !tip.city && (
        <div className="tip on" style={{ left: tip.x, top: tip.y }}>
          <div className="t"><Flag cc={tip.cc} />{countryName(tip.cc)}</div>
          <div className="row"><span>Listed entities</span><span className="num">{fmt(SIEVE.countryByCc[tip.cc]?.total ?? 0)}</span></div>
          {(SIEVE.countryByCc[tip.cc]?.byTopic.EXPORT_CONTROL ?? 0) > 0 && <div className="row"><span>Under export controls</span><span className="num">{fmt(SIEVE.countryByCc[tip.cc].byTopic.EXPORT_CONTROL)}</span></div>}
          {(SIEVE.countryByCc[tip.cc]?.vesselsFlagged ?? 0) > 0 && <div className="row"><span>Listed vessels under its flag</span><span className="num">{fmt(SIEVE.countryByCc[tip.cc].vesselsFlagged)}</span></div>}
          {riskLevel(tip.cc) > 0 && <div className="row"><span style={{ color: RISK_FILL[riskLevel(tip.cc)] }}>{RISK_LABEL[riskLevel(tip.cc)]}</span></div>}
          {overlays.has('corridors') && CORRIDORS[tip.cc] > 0 && <div className="row"><span style={{ color: 'var(--amber)' }}>Named as a diversion point: {corridorSourcesOf(tip.cc).map(x => x.short).join(', ')}</span></div>}
          {LAYERS.map(l => counts[l][tip.cc] ? <div key={l} className="row"><span><i className="wdot" style={{ background: COLOR[l] }} /> {LABEL[l]}</span><span className="num">{fmt(counts[l][tip.cc])}</span></div> : null)}
        </div>
      )}
    </div>
  );
}

/** The parties with an address in a picked city: filter, open a record. */
/** Icons and tints of the party types places.json uses (I person, E company or organisation, V vessel, A aircraft, O other). */
/** Spacing of a picked city's fanned-out parties, room for an icon in each. */
const FAN_GAP = 14;
const PLACE_ICON: Record<string, IconName> = { I: 'user', E: 'building', V: 'ship', A: 'aircraft', O: 'cube' };
const PLACE_COLOR: Record<string, string> = { I: 'var(--muted)', E: 'var(--text-2)', V: 'var(--violet)', A: 'var(--blue)', O: 'var(--muted)' };

function CityCard({ city, cc, left, onClose }: { city: CityPlace; cc: string; left: number; onClose: () => void }) {
  const [q, setQ] = useState('');
  useEffect(() => setQ(''), [city]);
  const rows = city[5], by: Record<string, number> = {};
  for (const r of rows) by[r[1]] = (by[r[1]] ?? 0) + 1;
  const n = q.trim().toLowerCase(), shown = (n ? rows.filter(r => r[0].toLowerCase().includes(n)) : rows).slice(0, 200);
  return (
    <div className="watch-city-card" style={{ left }} role="dialog" aria-label={`Listed parties in ${city[0]}`}>
      <div className="wcc-h">
        <div><div className="wcc-t">{city[0]}</div><div className="xs muted"><Flag cc={cc} />{countryName(cc)} · {fmt(city[3])} listed {city[3] === 1 ? 'party' : 'parties'} with an address here</div></div>
        <button className="btn sm ghost" onClick={onClose} aria-label="Close">✕</button>
      </div>
      <div className="wcc-mix">{['E', 'I', 'V', 'A', 'O'].filter(t => by[t]).map(t => <span key={t}><Icon name={PLACE_ICON[t]} size={13} style={{ color: PLACE_COLOR[t] }} />{fmt(by[t])} {t === 'I' ? (by[t] === 1 ? 'person' : 'people') : t === 'E' ? 'companies and organisations' : TYPE_LABEL[t].toLowerCase() + (by[t] === 1 ? '' : 's')}</span>)}</div>
      {rows.length > 12 && <input className="input sm" placeholder={`Filter ${fmt(rows.length)} names`} value={q} onChange={e => setQ(e.target.value)} />}
      <ul className="wcc-list">
        {shown.map((r, i) => (
          <li key={i}>
            <Mark name={PLACE_ICON[r[1]] ?? 'cube'} color={PLACE_COLOR[r[1]]} title={TYPE_LABEL[r[1]]} size={22} />
            <Link to={`/entity/${r[2][0][0]}/${encodeURIComponent(r[2][0][1])}`}>{r[0]}</Link>
            <span className="xs muted">{[...new Set(r[2].map(x => x[0].replace(/_/g, ' ')))].join(', ')}</span>
          </li>
        ))}
        {!shown.length && <li className="muted xs">No name matches</li>}
      </ul>
      <div className="xs muted wcc-f">Placed at the city of the published address (city centre, GeoNames), not the street. People are listed here and never placed on the map on their own.</div>
    </div>
  );
}

/** Entities linked to a country by the year their list first listed them, for the last 20 years. */
function Timeline({ years }: { years: [number, number][] }) {
  const last = years[years.length - 1][0], first = Math.max(years[0][0], last - 19);
  const by = new Map(years);
  const rows = Array.from({ length: last - first + 1 }, (_, i) => [first + i, by.get(first + i) ?? 0] as const);
  const before = years.filter(([y]) => y < first).reduce((a, [, n]) => a + n, 0);
  const max = Math.max(1, ...rows.map(r => r[1])), peak = rows.reduce((a, r) => (r[1] > a[1] ? r : a));
  const W = 320, H = 64, bw = W / rows.length;
  return (
    <div className="watch-timeline">
      <div className="xs muted">First listed, by year · peak {peak[0]} ({fmt(peak[1])}){before ? ` · ${fmt(before)} before ${first}` : ''}</div>
      <svg viewBox={`0 0 ${W} ${H + 12}`} role="img" aria-label={`Listings per year from ${first} to ${last}, peak ${peak[0]}`}>
        {rows.map(([y, n], i) => { const h = (n / max) * H; return (
          <rect key={y} x={i * bw + 1} y={H - h} width={bw - 2} height={Math.max(h, n ? 1 : 0)} rx={1.5} fill={y === peak[0] ? 'var(--red)' : 'var(--map-1)'}><title>{y}: {fmt(n)}</title></rect>
        ); })}
        <text x={0} y={H + 11} className="tl-ax">{first}</text>
        <text x={W} y={H + 11} textAnchor="end" className="tl-ax">{last}</text>
      </svg>
    </div>
  );
}

const top = (m: Record<string, number>, k: number) => Object.entries(m).sort((a, b) => b[1] - a[1]).slice(0, k);
const plural = (n: number, one: string, many = one + 's') => `${fmt(n)} ${n === 1 ? one : many}`;
const joinAnd = (xs: string[]) => (xs.length < 2 ? xs.join('') : xs.slice(0, -1).join(', ') + ' and ' + xs[xs.length - 1]);

/** A short written summary of the window, for a briefing note: listings, where, which programs, enforcement, news. */
function briefOf({ all, changes, enforcement, start, end, label, cc, program }: { all: Event[]; changes: RawChanges | null; enforcement: RawEnforcement | null; start: string; end: string; label: string; cc: string | null; program: string | null }): string[] {
  const out: string[] = [];
  const under = program ? ` under the ${REGIME_BY_ID[program].label} program` : '';
  const where = under + (cc ? ` linked to ${countryName(cc)}` : '');
  const target = (cc ? ` over programs targeting ${countryName(cc)}` : '') + under;
  const evs = all.filter(e => e.date > start && (!cc || e.countries.includes(cc)));
  const added = evs.filter(e => e.layer === 'added'), removed = evs.filter(e => e.layer === 'removed');
  if (!cc && !program) {
    let a = 0, r = 0, held = 0; const bySrc: Record<string, number> = {};
    for (const n of nightsOf(changes)) if (n.date > start) {
      a += n.added; r += n.removed;
      for (const s of n.suspect ?? []) held += n.bySource?.[s]?.[1] ?? 0;
      for (const [id, v] of Object.entries(n.bySource ?? {})) bySrc[id] = (bySrc[id] ?? 0) + v[0];
    }
    r -= held;
    const lists = top(bySrc, 3).filter(([, n]) => n > 0).map(([id, n]) => `${SIEVE.byId[id]?.name ?? id} (${fmt(n)})`);
    out.push(`In the ${label} to ${end}: ${plural(a, 'new listing')} and ${plural(r, 'delisting')}.${lists.length ? ` Most new listings came from ${joinAnd(lists)}.` : ''}${held ? ` A further ${plural(held, 'removal')} from lists that lost over half their records in one night are left out as likely partial downloads.` : ''}`);
    const byC: Record<string, number> = {};
    for (const e of added) for (const c of e.countries) byC[c] = (byC[c] ?? 0) + 1;
    const cs = top(byC, 4).map(([c, n]) => `${countryName(c)} (${fmt(n)})`);
    if (cs.length) out.push(`The countries most named in new listings were ${joinAnd(cs)}.`);
  } else {
    const lists = top(Object.fromEntries(Object.entries(added.reduce<Record<string, number>>((m, e) => ((m[e.sub] = (m[e.sub] ?? 0) + 1), m), {}))), 3).map(([l, n]) => `${l} (${fmt(n)})`);
    out.push(`In the ${label} to ${end}: ${plural(added.length, 'new listing')} and ${plural(removed.length, 'delisting')}${where}.${lists.length ? ` New listings came from ${joinAnd(lists)}.` : ''}`);
  }
  const progs: Record<string, number> = {};
  for (const e of added) if (e.tag) progs[e.tag] = (progs[e.tag] ?? 0) + 1;
  const ps = top(progs, 3).map(([p, n]) => `${p} (${fmt(n)})`);
  if (ps.length) out.push(`Leading programs: ${joinAnd(ps)}.`);
  const acts = (enforcement?.actions ?? []).filter(a => a.date > start && (!cc || a.targets.includes(cc)) && (!program || regimesOf(a.programs).includes(program)));
  if (acts.length) {
    const big = acts.filter(a => a.amount).sort((x, y) => (y.amount ?? 0) - (x.amount ?? 0))[0];
    out.push(`${plural(acts.length, 'enforcement action')} published${target}${big ? `; the largest, ${money(big.amount!, big.currency)} by ${big.source}${big.party ? ' against ' + big.party : ''}` : ''}.`);
  } else out.push(`No enforcement action was published${target}.`);
  const news = evs.filter(e => e.layer === 'news');
  if (news.length) {
    const byC: Record<string, number> = {};
    for (const e of news) for (const c of e.countries) byC[c] = (byC[c] ?? 0) + 1;
    const cs = cc ? [] : top(byC, 3).map(([c]) => countryName(c));
    out.push(`${plural(news.length, 'press report')} of suspected breaches (unverified)${cs.length ? `, mostly about ${joinAnd(cs)}` : ''}.`);
  }
  const notices = evs.filter(e => e.layer === 'notices');
  if (notices.length) {
    const by = top(notices.reduce<Record<string, number>>((m, e) => ((m[e.sub] = (m[e.sub] ?? 0) + 1), m), {}), 3).map(([p, n]) => `${p} ${fmt(n)}`);
    out.push(`${plural(notices.length, 'regulator notice')} published${cc ? ' naming programs that target ' + countryName(cc) : ''}${under} (${by.join(', ')}).`);
  }
  return out;
}

function Brief({ lines }: { lines: string[] }) {
  const toast = useToast();
  const copy = () => {
    const text = lines.join(' ') + '\n\nSource: Sieve, ' + location.href;
    navigator.clipboard?.writeText(text).then(() => toast.show('Brief copied'), () => toast.show('Could not copy'));
  };
  return (
    <details className="watch-brief">
      <summary><b>Brief</b> <span>{lines[0]}</span></summary>
      <p>{lines.slice(1).join(' ')}</p>
      <button className="btn sm" onClick={copy}>Copy brief</button>
      {toast.node}
    </details>
  );
}

/** Companies in a country that sanctioned parties own: the ones no list names are the ones the 50% rule reaches. */
function Ownership({ cc, exposure, onLoad }: { cc: string; exposure: Exposure | null | 'loading' | 'failed'; onLoad: () => void }) {
  if (exposure === null) return <button className="btn sm watch-own-btn" onClick={onLoad}>Check ownership exposure</button>;
  if (exposure === 'loading') return <div className="xs muted">Working out ownership exposure…</div>;
  if (exposure === 'failed') return <div className="xs muted">Ownership links could not be loaded.</div>;
  const rows = exposure.byCountry[cc] ?? [];
  if (!rows.length) return <div className="xs muted">No company here has a sanctioned owner in the lists' ownership links.</div>;
  const half = rows.filter(atLeastHalf).length, unlisted = rows.filter(r => !r.listed).length;
  const name = (g: string) => { const i = exposure.ix.byGroup.get(g)?.[0]; return i != null ? exposure.ix.entries[i] : undefined; };
  return (
    <div className="watch-own">
      <div className="small">Companies with sanctioned owners: <b className="num">{fmt(rows.length)}</b> · <span title="Aggregate stated share of sanctioned owners">50% or more: <b className="num">{fmt(half)}</b></span> · <span title="Not sanctioned themselves: the companies ownership rules can reach">not listed themselves: <b className="num">{fmt(unlisted)}</b></span></div>
      <ul>{rows.slice(0, 5).map(r => { const e = name(r.key); return (
        <li key={r.key}>{e ? <Link to={`/entity/${e.source}/${encodeURIComponent(e.id)}`}>{e.name}</Link> : r.key}
          <span className="xs muted"> · {r.share ? `${Math.round(r.share)}% stated` : 'share not stated'}{r.unknown && r.share ? ` + ${r.unknown} more` : ''} · {r.listed ? 'listed' : <b style={{ color: 'var(--red)' }}>not listed</b>}</span></li>
      ); })}</ul>
      <div className="xs muted">From the lists' own ownership links; a share no list states is not counted toward 50%.</div>
    </div>
  );
}
