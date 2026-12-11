import { useEffect } from 'react';
import { Link } from 'react-router-dom';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { IngestChart } from '../components/IngestChart';
import { SourcesTable } from './Dashboard/SourcesTable';
import { SIEVE } from '../data/snapshot';
import { fmt, ms } from '../lib/format';

/** Every list Sieve reads: what loaded tonight, with each list's numbers, and how long each fetch took. */
export default function Sources() {
  const D = SIEVE, S = D.snapshot;
  useEffect(() => { document.title = 'Sources — Sieve'; }, []);
  const failed = D.sources.filter(s => s.status === 'failed').length;
  const waiting = D.sources.filter(s => s.status === 'needs-key').length;
  const stale = D.sources.filter(s => s.status === 'stale').length;
  const published = D.sources.reduce((a, s) => a + s.published, 0);
  const authorities = new Set(D.sources.map(s => s.authority)).size;
  return (
    <>
      <Header active="Data" />
      <main className="wrap page">
        <section className="blk">
          <div className="blk-h"><h1>Sources</h1><p>{D.sources.length} official lists from {authorities} authorities, fetched every night. Click a row for fetch details and the publisher's link; click a list's name for its page. The lists whose terms allow it are also <Link to="/downloads">downloadable</Link> as CSV and JSON Lines.</p></div>
          <p className="statline small" style={{ marginBottom: 16 }}>
            <span><b className="num">{S.sourcesLoaded}</b> of {S.sourcesTotal} lists online{failed ? `, ${failed} failed tonight` : stale ? `, ${stale} kept from an earlier night` : waiting ? `, ${waiting} waiting for an API key` : ''}</span>
            <span><b className="num">{fmt(published)}</b> records published{D.unpublished > 0 ? `, plus ${fmt(D.unpublished)} counted only` : ''}</span>
            {D.distinctEntities != null && <span><b className="num">{fmt(D.distinctEntities)}</b> distinct entities{D.onSeveralLists ? `, ${fmt(D.onSeveralLists)} on several lists` : ''}</span>}
            {S.ingestMs != null && <span>longest fetch <b className="num">{ms(S.ingestMs)}</b>, lists fetched in parallel</span>}
          </p>
          <SourcesTable />
        </section>
        <section className="blk" id="ingest">
          <div className="blk-h"><h2>Tonight's fetch</h2><p>Time to fetch and parse each list. Lists are fetched in parallel, so the longest one sets the ingest time.</p></div>
          <div className="card"><div className="card-b"><IngestChart /></div><div className="card-f">Measured by the nightly snapshot run · {S.date}</div></div>
        </section>
      </main>
      <Footer />
    </>
  );
}
