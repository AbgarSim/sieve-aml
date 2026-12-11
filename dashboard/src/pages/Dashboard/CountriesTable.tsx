import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Flag } from '../../components/Flag';
import { Icon } from '../../lib/icons';
import { SIEVE, type Country } from '../../data/snapshot';
import { fmt } from '../../lib/format';

type Key = 'name' | 'total' | 'nationality' | 'address' | 'individual' | 'entity' | 'vessel' | 'lists' | 'issued';
const SHOWN = 10;

const value = (c: Country, k: Key): number | string => {
  switch (k) {
    case 'name': return c.name;
    case 'total': case 'nationality': case 'address': return c[k];
    case 'individual': case 'entity': case 'vessel': return c.byType[k];
    case 'lists': return Object.values(c.bySource).filter(n => n > 0).length;
    case 'issued': return (SIEVE.authorities[c.cc] ?? []).length;
  }
};

/**
 * Coverage by country as a table: how many listed entities each country is linked to, on which basis and of which type,
 * how many lists carry them and how many lists the country itself issues. The map of the same countries is on Watch.
 */
export function CountriesTable() {
  const D = SIEVE;
  const [key, setKey] = useState<Key>('total');
  const [dir, setDir] = useState(-1);
  const [q, setQ] = useState('');
  const [all, setAll] = useState(false);
  const rows = useMemo(() => {
    const qq = q.trim().toLowerCase();
    const r = D.countries.filter(c => c.total > 0 && (!qq || c.name.toLowerCase().includes(qq) || c.cc.toLowerCase() === qq));
    return r.sort((a, b) => { const x = value(a, key), y = value(b, key); return (x > y ? 1 : x < y ? -1 : 0) * dir; });
  }, [D, key, dir, q]);
  const sort = (k: Key) => { if (k === key) setDir(d => -d); else { setKey(k); setDir(k === 'name' ? 1 : -1); } };
  const cols: [Key, string][] = [['total', 'Entities'], ['nationality', 'By nationality'], ['address', 'By address'], ['individual', 'Individuals'], ['entity', 'Organisations'], ['vessel', 'Vessels'], ['lists', 'Lists carrying'], ['issued', 'Lists it issues']];
  const shown = all || q ? rows : rows.slice(0, SHOWN);
  return (
    <div className="card">
      <div className="filters">
        <div className="search" style={{ width: 260, height: 30 }}><Icon name="search" /><input value={q} onChange={e => setQ(e.target.value)} placeholder="Filter countries…" aria-label="Filter countries" /></div>
        <span className="sp" /><span className="small muted">{rows.length} countries linked to listed entities</span>
      </div>
      <div style={{ overflowX: 'auto' }}>
        <table className="tbl cards">
          <thead><tr>
            <th className={key === 'name' ? 'on' + (dir < 0 ? ' desc' : '') : ''}><button onClick={() => sort('name')}>Country<Icon name="up" size={12} className="si" /></button></th>
            {cols.map(([k, l]) => <th key={k} className={'r' + (key === k ? ' on' : '') + (dir < 0 ? ' desc' : '')}><button onClick={() => sort(k)}>{l}<Icon name="up" size={12} className="si" /></button></th>)}
            <th />
          </tr></thead>
          <tbody>
            {shown.map(c => (
              <tr key={c.cc} className="row">
                <td className="full" data-l="Country"><span className="cl"><Flag cc={c.cc} /><Link to={`/?country=${c.cc}`} style={{ color: 'var(--heading)', fontWeight: 600 }} title={`${c.name} on the Watch map`}>{c.name}</Link></span></td>
                {cols.map(([k, l]) => <td key={k} className={'r num' + (k === 'total' || k === 'lists' ? '' : ' ph-hide')} data-l={l}>{fmt(value(c, k) as number)}</td>)}
                <td className="r ph-hide"><Link to={`/search?country=${c.cc}`} className="cl small" style={{ justifyContent: 'flex-end' }}>Entities <Icon name="right" size={12} /></Link></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="map-foot">
        <span>An entity linked to several countries counts once for each. A country name opens it on the Watch map, with its risk ratings, issuers and recent events.</span>
        {!q && rows.length > SHOWN && <button className="btn sm" onClick={() => setAll(a => !a)}>{all ? `Show the first ${SHOWN}` : `Show all ${rows.length}`}</button>}
      </div>
    </div>
  );
}
