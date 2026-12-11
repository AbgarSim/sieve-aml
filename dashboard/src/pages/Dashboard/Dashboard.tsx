import { useEffect } from 'react';
import { Link, Navigate, useSearchParams } from 'react-router-dom';
import { Header } from '../../components/Header';
import { Footer } from '../../components/Footer';
import { Kpis } from './Kpis';
import { CountriesTable } from './CountriesTable';
import { Composition } from './Composition';
import { Quality } from './Quality';
import { SIEVE } from '../../data/snapshot';
import { Icon } from '../../lib/icons';

export default function Dashboard() {
  const [params] = useSearchParams();
  const section = params.get('section');
  useEffect(() => { if (section) document.getElementById(section)?.scrollIntoView(); }, [section]);
  const S = SIEVE.snapshot;
  useEffect(() => { document.title = 'Data — Sieve'; }, []);
  if (section === 'sources') return <Navigate to="/sources" replace />;
  if (section === 'benchmarks') return <Navigate to="/about?section=benchmarks" replace />;
  return (
    <>
      <Header active="Data" />
      <main className="wrap page">
        <section className="blk" id="overview">
          {S.sample && <div className="callout" style={{ marginBottom: 16, borderColor: 'var(--amber)' }}><Icon name="warn" size={18} /><span><b>Sample data.</b> Every name and number on this page is fictional, for local development. The published site shows the nightly snapshot.</span></div>}
          <div className="blk-h"><h1>The data</h1><p>What tonight's snapshot holds, rebuilt nightly from {SIEVE.sources.length} official lists</p></div>
          <Kpis />
        </section>
        <section className="blk" id="map">
          <div className="blk-h"><h2>Coverage by country</h2><p>Entities linked to each country by nationality or address, by type and by the lists that carry them. The map, with recent events and risk ratings, is on <Link to="/">Watch</Link>.</p></div>
          <CountriesTable />
        </section>
        <section className="blk" id="composition">
          <div className="blk-h"><h2>Composition</h2><p>Entities per source, entity type mix, risk topics and the largest programs.</p></div>
          <Composition />
        </section>
        <section className="blk" id="quality">
          <div className="blk-h"><h2>Data quality</h2><p>Share of entities per source carrying each optional field, name scripts, identifiers and unresolved countries.</p></div>
          <Quality />
        </section>
      </main>
      <Footer />
    </>
  );
}
