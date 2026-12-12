import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { TopicBadges } from '../components/Badges';
import { recordId } from '../components/ScreeningRecord';
import { Icon } from '../lib/icons';
import { RAW_TYPE, SIEVE, TYPE_LABEL } from '../data/snapshot';
import { loadGroup, type Entry, type Index } from '../data/search';
import type { RawEntity } from '../data/raw';
import { useIndex } from '../data/useIndex';
import { countryName } from '../data/iso';
import { riskEntries } from '../data/jurisdictions';
import { loadGraph, other, phrase, REL_LABEL, type Graph, type Link as Rel } from '../data/relations';
import { loadNews, type NewsArticle } from '../data/news';
import { host } from '../lib/format';
import { entityPath } from './Search';

type Rec = { e: Entry; r: RawEntity };
const uniq = <T,>(xs: T[], key: (x: T) => string = x => String(x)) => xs.filter((x, i) => xs.findIndex(y => key(y) === key(x)) === i);
const address = (a: NonNullable<RawEntity['addresses']>[number]) => a.fullAddress || [a.street, a.city, a.stateOrProvince, a.postalCode, a.country].filter(Boolean).join(', ');
const ID_TYPE: Record<string, string> = { PASSPORT: 'Passport', NATIONAL_ID: 'National ID', TAX_ID: 'Tax ID', IMO_NUMBER: 'IMO number', MMSI: 'MMSI', REGISTRATION_NUMBER: 'Registration number', SWIFT_BIC: 'SWIFT/BIC', LEI: 'LEI', BUSINESS_REGISTRATION: 'Business registration', ISIN: 'ISIN', CRYPTO_ADDRESS: 'Crypto address', OTHER: 'Other' };
const listed = (e?: Entry) => !!e && (e.topics.length === 0 || e.topics.includes('SANCTION'));

/** A one-page investigation file on a listed party: identity, listings, network two steps out, vessels and wallets, country risk, news and sources. Prints as a PDF. */
export default function Dossier() {
  const { source = '', id = '' } = useParams();
  const key = `${source}/${id}`;
  const { ix, error } = useIndex();
  const entry = ix?.byKey.get(key);
  const [recs, setRecs] = useState<Rec[] | null | undefined>(undefined);
  const [graph, setGraph] = useState<Graph | null>(null);
  const [news, setNews] = useState<Record<string, NewsArticle[]>>({});
  useEffect(() => {
    if (!ix) return;
    if (!entry) { setRecs(null); return; }
    let live = true;
    loadGroup(ix, entry).then(g => live && setRecs(g.length ? g : null), () => live && setRecs(null));
    loadGraph(ix).then(g => live && setGraph(g), () => live && setGraph({ links: new Map(), home: new Map() }));
    loadNews().then(n => live && setNews(n.records ?? {}), () => {});
    return () => { live = false; };
  }, [ix, entry]);

  const shell = (children: ReactNode) => <><Header active="Screen" tab="/search" /><main className="wrap page dz">{children}</main><Footer /></>;
  if (error) return shell(<div className="card empty"><Icon name="warn" size={36} /><h3>Snapshot unavailable</h3><p>{error}</p></div>);
  if (!ix || recs === undefined) return shell(<div className="card" style={{ padding: 24 }}><div className="skl" style={{ height: 28, width: '40%' }} /><div className="skl" style={{ height: 220, marginTop: 12 }} /></div>);
  if (!entry || !recs) return shell(<div className="card empty"><Icon name="warn" size={36} /><h3>No record {key}</h3><p>A dossier is made only for parties on a list in the latest snapshot. <Link to="/search">Back to search</Link></p></div>);
  return shell(<File ix={ix} entry={entry} recs={recs} graph={graph} news={news} />);
}

function File({ ix, entry, recs, graph, news }: { ix: Index; entry: Entry; recs: Rec[]; graph: Graph | null; news: Record<string, NewsArticle[]> }) {
  const here = recs.find(x => x.e.key === entry.key) ?? recs[0];
  const r = here.r, type = RAW_TYPE[r.entityType], name = r.primaryName.fullName;
  const at = useMemo(() => new Date(), []);
  const ref = recordId(at, entry.group + SIEVE.snapshot.generatedAt).replace(/^SR/, 'DOS');
  useEffect(() => { document.title = `Dossier: ${name} — Sieve`; }, [name]);

  const all = (f: (r: RawEntity) => string[] | undefined) => uniq(recs.flatMap(x => f(x.r) ?? []), s => s.toLowerCase());
  const names = uniq(recs.flatMap(x => [x.r.primaryName, ...(x.r.aliases ?? [])]), n => n.fullName.toLowerCase()).filter(n => n.fullName !== name);
  const ids = uniq(recs.flatMap(x => x.r.identifiers ?? []), i => i.type + i.value.replace(/\W/g, '').toUpperCase());
  const wallets = ids.filter(i => i.type === 'CRYPTO_ADDRESS'), docs = ids.filter(i => i.type !== 'CRYPTO_ADDRESS');
  const countries = uniq(recs.flatMap(x => x.e.countries));
  const topics = uniq(recs.flatMap(x => x.r.topics ?? x.e.topics));
  const pages = uniq(recs.flatMap(x => x.r.links ?? []), l => l.url);
  const mentions = uniq(recs.flatMap(x => news[`${x.r.listSource}/${x.r.id}`] ?? []), a => a.url).sort((a, b) => b.seenAt.localeCompare(a.seenAt)).slice(0, 12);

  // Network: the entity's links, then their links (two steps), from relations.json folded across lists
  const g = entry.group;
  const first = graph?.links.get(g) ?? [];
  const firstIds = new Set(first.map(l => other(l, g)));
  const second = first.flatMap(l => (graph?.links.get(other(l, g)) ?? []).filter(m => { const o = other(m, other(l, g)); return o !== g && !firstIds.has(o); }).map(m => ({ via: other(l, g), l: m, o: other(m, other(l, g)) })));
  const secondUniq = uniq(second, s => s.o);
  const ent = (k: string) => ix.byKey.get(k);
  const vessels = uniq([...firstIds, ...secondUniq.map(s => s.o)].map(ent).filter((e): e is Entry => !!e && e.type === 'vessel'), e => e.group);
  const risk = countries.map(c => ({ c, xs: riskEntries(c) })).filter(x => x.xs.length);
  const firstListed = recs.map(x => x.r.listedDate?.slice(0, 10)).filter(Boolean).sort()[0];

  const Section = ({ n, title, children }: { n: number; title: string; children: ReactNode }) => <section className="dz-sec"><h2><span className="num">{String(n).padStart(2, '0')}</span>{title}</h2>{children}</section>;
  let n = 0;
  return (
    <>
      <div className="dz-bar no-print">
        <Link to={entityPath(entry)} className="btn sm"><Icon name="user" size={13} />Back to the profile</Link>
        <button className="btn pri sm" onClick={() => window.print()}><Icon name="download" size={13} />Print or save as PDF</button>
        <span className="xs muted">Made only for parties on official lists, from the published snapshot. Nothing about private persons is looked up.</span>
      </div>
      <article className="dz-doc print-dossier">
        <header className="dz-cover">
          <div className="dz-kicker">Investigation dossier · <span className="num">{ref}</span></div>
          <h1>{name}</h1>
          <p className="dz-sum">{TYPE_LABEL[type]}{countries.length ? ` linked to ${countries.slice(0, 4).map(countryName).join(', ')}` : ''}. On {recs.length} list{recs.length === 1 ? '' : 's'}{firstListed ? `, first listed ${firstListed}` : ''}; {first.length} direct link{first.length === 1 ? '' : 's'} and {secondUniq.length} at two steps; {vessels.length} vessel{vessels.length === 1 ? '' : 's'}, {wallets.length} wallet{wallets.length === 1 ? '' : 's'}.</p>
          {topics.length > 0 && <TopicBadges topics={topics} />}
          <table className="dz-meta"><tbody>
            <tr><th>Prepared</th><td className="num">{at.toISOString().replace('T', ' ').slice(0, 16)} UTC</td></tr>
            <tr><th>Lists as of</th><td className="num">{SIEVE.snapshot.date}{SIEVE.snapshot.sample ? ' · SAMPLE DATA' : ''}</td></tr>
            <tr><th>Record</th><td className="num">{entry.key}</td></tr>
          </tbody></table>
        </header>

        <Section n={++n} title="Identity">
          <table className="dz-tbl"><tbody>
            {names.length > 0 && <tr><th>Other names</th><td>{names.slice(0, 24).map(x => x.fullName).join(' · ')}{names.length > 24 ? ` · and ${names.length - 24} more` : ''}</td></tr>}
            {all(x => x.datesOfBirth).length > 0 && <tr><th>Born</th><td className="num">{all(x => x.datesOfBirth).join(', ')}{all(x => x.placesOfBirth).length ? <span> · {all(x => x.placesOfBirth).join(', ')}</span> : null}</td></tr>}
            {all(x => x.nationalities).length > 0 && <tr><th>Nationality</th><td>{all(x => x.nationalities).join(', ')}</td></tr>}
            {docs.length > 0 && <tr><th>Identifiers</th><td><ul>{docs.slice(0, 20).map(i => <li key={i.type + i.value}>{ID_TYPE[i.type] ?? i.type}: <span className="num">{i.value}</span>{i.issuingCountry ? ` (${i.issuingCountry})` : ''}</li>)}</ul></td></tr>}
            {all(x => (x.addresses ?? []).map(address)).length > 0 && <tr><th>Addresses</th><td><ul>{all(x => (x.addresses ?? []).map(address)).slice(0, 10).map(a => <li key={a}>{a}</li>)}</ul></td></tr>}
            {r.vessel && <tr><th>Vessel</th><td>{[r.vessel.type, r.vessel.flag && `flag ${r.vessel.flag}`, r.vessel.callSign && `call sign ${r.vessel.callSign}`].filter(Boolean).join(' · ')}</td></tr>}
          </tbody></table>
        </Section>

        <Section n={++n} title="Listings">
          <table className="dz-tbl dz-grid"><thead><tr><th>List</th><th>Programs</th><th>Listed</th><th>Seen by Sieve</th></tr></thead><tbody>
            {recs.map(x => <tr key={x.e.key}><td>{SIEVE.byId[x.e.source]?.name ?? x.e.source}<div className="xs muted num">{x.r.id}</div></td><td>{uniq((x.r.programs ?? []).map(p => p.name ?? p.code)).join(', ') || '—'}</td><td className="num">{x.r.listedDate?.slice(0, 10) ?? '—'}</td><td className="num">{x.r.firstSeen ?? '—'}{x.r.lastChange && x.r.lastChange !== x.r.firstSeen ? ` · changed ${x.r.lastChange}` : ''}</td></tr>)}
          </tbody></table>
          {uniq(recs.flatMap(x => x.r.listingReasons ?? [])).slice(0, 2).map(t => <p key={t} className="dz-quote">“{t.length > 600 ? t.slice(0, 600) + '…' : t}”</p>)}
        </Section>

        <Section n={++n} title="Network">
          {!graph ? <p className="muted small">Loading links…</p> : !first.length ? <p className="muted small">The lists state no links for this party.</p> : (
            <div className="dz-net">
              <NetMap g={g} first={first} second={secondUniq} ent={ent} name={name} />
              <table className="dz-tbl dz-grid"><thead><tr><th>Link</th><th>Party</th><th>On a list</th></tr></thead><tbody>
                {first.slice(0, 40).map(l => { const o = other(l, g), e = ent(o); return <tr key={l.id}><td>{phrase(l, g)}{l.share != null ? ` (${l.share}%)` : ''}<div className="xs muted">{REL_LABEL[l.type]} · {l.lists.join(', ')}</div></td><td>{e ? <Link to={entityPath(e)}>{e.name}</Link> : <span className="muted num">{o}</span>}{e && <div className="xs muted">{TYPE_LABEL[e.type]}{e.countries.length ? ` · ${e.countries.join(', ')}` : ''}</div>}</td><td>{e ? (listed(e) ? <b className="dz-yes">Sanctioned</b> : e.topics.join(', ').toLowerCase()) : '—'}</td></tr>; })}
              </tbody></table>
              {secondUniq.length > 0 && <p className="small muted">At two steps: {secondUniq.slice(0, 30).map(s => ent(s.o)?.name ?? s.o).join(' · ')}{secondUniq.length > 30 ? ` and ${secondUniq.length - 30} more` : ''}.</p>}
            </div>
          )}
        </Section>

        {(vessels.length > 0 || wallets.length > 0) && (
          <Section n={++n} title="Vessels and wallets">
            {vessels.length > 0 && <table className="dz-tbl dz-grid"><thead><tr><th>Vessel</th><th>IMO</th><th>Countries</th></tr></thead><tbody>
              {vessels.map(v => <tr key={v.key}><td><Link to={entityPath(v)}>{v.name}</Link></td><td className="num">{v.ids.find(i => /^\d{7}$/.test(i)) ?? '—'}</td><td>{v.countries.join(', ') || '—'}</td></tr>)}
            </tbody></table>}
            {wallets.length > 0 && <ul className="dz-wallets">{wallets.map(w => <li key={w.value} className="num">{w.value}{w.remarks ? <span className="xs muted"> · {w.remarks}</span> : null}</li>)}</ul>}
          </Section>
        )}

        <Section n={++n} title="Country risk">
          {risk.length ? <table className="dz-tbl"><tbody>{risk.map(x => <tr key={x.c}><th>{countryName(x.c)}</th><td>{x.xs.map(e => e.text).join('; ')}</td></tr>)}</tbody></table> : <p className="small muted">None of the linked countries is on the country risk lists Sieve tracks.</p>}
        </Section>

        <Section n={++n} title="News mentions">
          {mentions.length ? <ul className="dz-news">{mentions.map(a => <li key={a.url}><a href={a.url} target="_blank" rel="noopener">{a.title ?? a.url}</a><span className="xs muted"> · {a.domain ?? host(a.url)} · {a.seenAt.slice(0, 10)}</span></li>)}</ul> : <p className="small muted">No article in the news window names this record.</p>}
          <p className="xs muted">Articles that name the record in an adverse context, found by name; unverified.</p>
        </Section>

        <Section n={++n} title="Sources">
          <ul className="dz-src">
            {recs.map(x => { const s = SIEVE.byId[x.e.source]; return <li key={x.e.key}>{s?.name ?? x.e.source}{s?.authority ? `, ${s.authority}` : ''}{s?.homepage ? <> · <a href={s.homepage} target="_blank" rel="noopener">{host(s.homepage)}</a></> : null}</li>; })}
            {pages.slice(0, 12).map(p => <li key={p.url}><a href={p.url} target="_blank" rel="noopener">{p.title ?? host(p.url)}</a>{p.date ? <span className="xs muted"> · {p.date}</span> : null}</li>)}
          </ul>
        </Section>

        <footer className="dz-foot">Compiled by Sieve from official sanctions and risk lists as published on {SIEVE.snapshot.date}. Links between parties are as the lists state them; news mentions are found by name and unverified. A dossier describes what lists say about a listed party: it is not a finding about anyone else and not legal advice.</footer>
      </article>
    </>
  );
}

/** The network as a small radial map: the party in the middle, direct links on the inner ring, links at two steps outside. Listed parties in red. */
function NetMap({ g, first, second, ent, name }: { g: string; first: Rel[]; second: { via: string; o: string }[]; ent: (k: string) => Entry | undefined; name: string }) {
  const W = 520, H = 340, cx = W / 2, cy = H / 2;
  const inner = first.slice(0, 18).map((l, i, a) => { const t = (i / a.length) * Math.PI * 2 - Math.PI / 2; return { k: other(l, g), x: cx + Math.cos(t) * 105, y: cy + Math.sin(t) * 105, t }; });
  const at = new Map(inner.map(p => [p.k, p]));
  const outer = second.filter(s => at.has(s.via)).slice(0, 40).map((s, i, a) => { const p = at.get(s.via)!; const t = p.t + ((i % 3) - 1) * 0.16 + (a.length > 20 ? ((i % 2) - 0.5) * 0.08 : 0); return { ...s, x: cx + Math.cos(t) * 158, y: cy + Math.sin(t) * 150, px: p.x, py: p.y }; });
  const cls = (k: string) => { const e = ent(k); return listed(e) ? 'listed' : e ? 'risk' : 'other'; };
  return (
    <svg className="dz-map" viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`Links of ${name}`}>
      {outer.map(o => <line key={'l2' + o.o} x1={o.px} y1={o.py} x2={o.x} y2={o.y} className="dz-e2" />)}
      {inner.map(p => <line key={'l1' + p.k} x1={cx} y1={cy} x2={p.x} y2={p.y} className="dz-e1" />)}
      {outer.map(o => <circle key={'n2' + o.o} cx={o.x} cy={o.y} r={3.5} className={'dz-n ' + cls(o.o)} />)}
      {inner.map(p => <g key={'n1' + p.k}><circle cx={p.x} cy={p.y} r={6} className={'dz-n ' + cls(p.k)} /><text x={p.x} y={p.y + (p.y > cy ? 17 : -10)} textAnchor="middle">{(ent(p.k)?.name ?? '').slice(0, 22)}</text></g>)}
      <circle cx={cx} cy={cy} r={10} className="dz-n me" /><text x={cx} y={cy + 25} textAnchor="middle" className="me">{name.slice(0, 30)}</text>
    </svg>
  );
}
