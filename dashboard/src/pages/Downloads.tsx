import { useEffect, useMemo } from 'react';
import { Link } from 'react-router-dom';
import { Header } from '../components/Header';
import { Footer } from '../components/Footer';
import { Icon } from '../lib/icons';
import { downloadUrl, size, useDownloads, type DownloadIndex, type DownloadSource } from '../data/downloads';
import { fmt } from '../lib/format';

const WHY: Record<DownloadSource['status'], string> = {
  OPEN: '',
  UNCLEAR: "The publisher's terms don't clearly allow republishing",
  RESTRICTED: "The publisher's terms require its permission to republish",
};

/** The nightly bulk files: every published record of the lists whose terms allow it, tonight's changes, and the credit each list asks for. */
export default function Downloads() {
  const { index, error } = useDownloads();
  useEffect(() => { document.title = 'Download the data — Sieve'; }, []);
  return (
    <>
      <Header active="Data" />
      <main className="wrap page">
        <section className="blk">
          <div className="blk-h"><h1>Download the data</h1><p>Every published record as CSV, JSON Lines and FollowTheMoney entities, rebuilt every night with the rest of the site. A daily changes file lists what was added, removed or changed.</p></div>
          {index === undefined && !error && <div className="card empty"><div className="skl" style={{ width: 160, height: 12, margin: '0 auto' }} /></div>}
          {error && <div className="card empty"><Icon name="warn" size={36} /><h3>Downloads unavailable</h3>{error}</div>}
          {index === null && <div className="card empty"><Icon name="info" size={36} /><h3>No download files yet</h3>The nightly run writes them from its next snapshot on.</div>}
          {index && <Body index={index} />}
        </section>
      </main>
      <Footer />
    </>
  );
}

function Body({ index }: { index: DownloadIndex }) {
  const included = useMemo(() => index.sources.filter(s => s.included).sort((a, b) => b.records - a.records || a.displayName.localeCompare(b.displayName)), [index]);
  const excluded = useMemo(() => index.sources.filter(s => !s.included && s.source !== 'WIKIDATA_PEP').sort((a, b) => a.displayName.localeCompare(b.displayName)), [index]);
  const shareAlike = included.filter(s => /BY-SA/.test(s.licence) && s.records > 0);
  return (
    <>
      <p className="statline small" style={{ marginBottom: 16 }}>
        <span><b className="num">{fmt(index.records)}</b> records from {included.filter(s => s.records > 0).length} lists</span>
        <span><b className="num">{included.length}</b> of {index.sources.length} lists included, as their terms allow republishing</span>
        <span>built <b className="num">{index.date}</b>, every night at 03:00 UTC</span>
        <span>CSV, JSON Lines and FollowTheMoney, UTF-8</span>
      </p>

      <div className="card" style={{ marginBottom: 20 }}>
        <div className="card-h"><h3>Files</h3></div>
        <table className="tbl cards">
          <thead><tr><th>File</th><th>What it holds</th><th className="r">Records</th><th className="r">Size</th><th>SHA-256</th></tr></thead>
          <tbody>
            {index.files.map(f => (
              <tr key={f.path} className="row">
                <td className="full" data-l="File"><a className="btn" href={downloadUrl(f.path)} download><Icon name="download" />{f.path}</a></td>
                <td className="full" data-l="What it holds"><span className="small">{f.description}</span></td>
                <td className="r num" data-l="Records">{fmt(f.records)}</td>
                <td className="r num" data-l="Size">{size(f.bytes)}</td>
                <td className="full" data-l="SHA-256"><span className="num small muted" style={{ wordBreak: 'break-all' }}>{f.sha256}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
        <div className="card-f">Stable link: <a href={downloadUrl('targets.csv')}>sieveaml.org/data/downloads/targets.csv</a> · file list and checksums in <a href={downloadUrl('index.json')}>index.json</a></div>
      </div>

      <div className="card" style={{ marginBottom: 20 }} id="mcp">
        <div className="card-h"><h3>From an AI assistant (MCP)</h3></div>
        <div className="card-b">
          <p className="small">The same lists answer AI assistants through a public MCP server at <code>https://mcp.sieveaml.org/mcp</code> (Streamable HTTP, no sign-in, 60 requests a minute). It screens names, wallets and identifiers and looks up records, associations, changes and enforcement, all read-only. In Claude, add it under Settings, Connectors; in Claude Code run <code>claude mcp add --transport http sieve https://mcp.sieveaml.org/mcp</code>.</p>
          <p className="small">Names you screen are sent to the server but not logged (<a href="https://github.com/AbgarSim/sieve-aml/blob/main/sieve-mcp/PRIVACY.md">privacy policy</a>). For customer data, run it yourself: <a href="https://github.com/AbgarSim/sieve-aml/tree/main/sieve-mcp">set-up guide</a>.</p>
        </div>
        <div className="card-f">Listed in the <a href="https://registry.modelcontextprotocol.io/v0/servers?search=io.github.AbgarSim">official MCP Registry</a> · try it on <a href="https://glama.ai/mcp/connectors/org.sieveaml.mcp/sieve-sanctions-screening">Glama</a></div>
      </div>

      <details className="card fold" style={{ marginBottom: 20 }}>
        <summary className="card-h"><h3>File format</h3><span className="xs muted">columns of the records and changes files</span></summary>
        <div className="grid g2" style={{ padding: 16 }}>
        <div className="card"><div className="card-h"><h3>CSV columns</h3></div><div className="card-b">
          <p className="small" style={{ marginBottom: 8 }}>A record's <b>key</b> is <span className="num">SOURCE/id</span> and stays the same from night to night. Fields with several values are joined with "; ". Dates are ISO 8601. <b>first_seen</b> and <b>last_change</b> are when Sieve first read the record and last saw it change.</p>
          <p className="num small muted" style={{ wordBreak: 'break-word' }}>{index.columns.targets.join(', ')}</p>
        </div></div>
        <div className="card"><div className="card-h"><h3>Changes file</h3></div><div className="card-b">
          <p className="small" style={{ marginBottom: 8 }}>Tonight's records that were <b>added</b> to a list, <b>removed</b> from it or <b>changed</b>, compared with the night before. A list that failed to load counts as unchanged. Earlier nights are on <Link to="/changes">Changes by night</Link>.</p>
          <p className="num small muted">{index.columns.changes.join(', ')}</p>
        </div></div>
        <div className="card"><div className="card-h"><h3>FollowTheMoney file</h3></div><div className="card-b">
          <p className="small"><span className="num">entities.jsonl.gz</span> holds the same records in the open <a href="https://followthemoney.tech/" target="_blank" rel="noopener">FollowTheMoney</a> entity format: one JSON object per line with an <b>id</b>, a <b>schema</b> (Person, Company, Organization, Vessel and so on) and its <b>properties</b>, each a list of values. A record's sanction, its links to other parties and the positions it names are objects of their own that point to it by id, so the file loads into FollowTheMoney, graph and entity-resolution tools as it is. A record a list publishes twice keeps its id both times, and FollowTheMoney tools merge the two into one entity.</p>
        </div></div>
        </div>
      </details>

      <details className="card fold" style={{ marginBottom: 20 }}>
        <summary className="card-h"><h3>Licences and credit</h3><span className="xs muted">give the credit shown for the lists you use</span></summary>
        <div className="card-b"><p className="small">Each list stays under its publisher's terms. When you reuse the files, give the credit shown for the lists you use.{shareAlike.length > 0 && <> Rows from {shareAlike.map(s => s.displayName).join(', ')} are under CC BY-SA 4.0, so a work that adapts them has to be shared under the same terms.</>} Sieve's own code is under the MIT licence.</p></div>
        <table className="tbl cards">
          <thead><tr><th>List</th><th>Licence</th><th>Credit</th><th className="r">Records</th></tr></thead>
          <tbody>
            {included.map(s => (
              <tr key={s.source} className="row">
                <td className="full" data-l="List"><Link to={`/source/${s.source}`} style={{ color: 'var(--heading)', fontWeight: 600 }}>{s.displayName}</Link><div className="small muted">{s.authority}</div></td>
                <td data-l="Licence"><span className="small">{s.terms ? <a href={s.terms} target="_blank" rel="noopener">{s.licence}</a> : s.licence}</span></td>
                <td className="full" data-l="Credit"><span className="small" style={{ color: 'var(--text-2)' }}>{s.attribution}</span></td>
                <td className="r num" data-l="Records">{s.loaded ? fmt(s.records) : <span className="muted" title="The list did not load tonight">—</span>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>

      {excluded.length > 0 && (
        <details className="card fold">
          <summary className="card-h"><h3>Not in the files</h3><span className="xs muted">{excluded.length} lists whose terms are unclear</span></summary>
          <div className="card-b"><p className="small">These lists are searchable on the site but left out of the bulk files, because their publishers' terms don't clearly allow republishing. They are added once the terms are confirmed. Politically exposed persons are never published, so they are not in the files either.</p></div>
          <table className="tbl cards">
            <thead><tr><th>List</th><th>Why</th></tr></thead>
            <tbody>
              {excluded.map(s => (
                <tr key={s.source} className="row">
                  <td className="full" data-l="List"><Link to={`/source/${s.source}`} style={{ color: 'var(--heading)', fontWeight: 600 }}>{s.displayName}</Link><div className="small muted">{s.authority}</div></td>
                  <td className="full" data-l="Why"><span className="small">{s.terms ? <a href={s.terms} target="_blank" rel="noopener">{WHY[s.status]}</a> : WHY[s.status]}</span></td>
                </tr>
              ))}
            </tbody>
          </table>
        </details>
      )}
    </>
  );
}
