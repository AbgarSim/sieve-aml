// A printable record of one screening, for the audit trail: what was searched, against which lists
// as of which snapshot, at what threshold, and what came back. Shown only when printed (or saved as
// PDF from the print dialog); the screen keeps the normal results.
import { SIEVE, TYPE_LABEL } from '../data/snapshot';
import type { Entry, Hit } from '../data/search';
import { FIELD_LABEL, type Criteria } from '../data/evidence';
import { countryName } from '../data/iso';
import { fmt } from '../lib/format';

export interface RecordHit extends Hit { all: Entry[] }

const OUTCOME: Record<string, string> = { MATCH: 'agrees', PARTIAL: 'partly agrees', MISMATCH: 'differs', NOT_ON_RECORD: 'not stated on the list' };

/** A reference for the record: date and time to the second, then a short hash of what was screened. */
export function recordId(at: Date, what: string): string {
  let h = 0;
  for (let i = 0; i < what.length; i++) h = (Math.imul(31, h) + what.charCodeAt(i)) | 0;
  const t = at.toISOString().replace(/[-:]/g, '').slice(0, 15);
  return `SR-${t}-${(h >>> 0).toString(36).toUpperCase().padStart(6, '0').slice(-6)}`;
}

export function ScreeningRecord({ query, criteria, threshold, filters, hits, at }: { query: string; criteria: Criteria; threshold: number; filters: [string, string[]][]; hits: RecordHit[]; at: Date }) {
  const D = SIEVE;
  const lists = D.sources.filter(s => !s.countsOnly && s.entities > 0);
  const fields = (Object.keys(criteria) as (keyof Criteria)[]).filter(k => criteria[k]?.trim());
  const id = recordId(at, JSON.stringify({ query, criteria, threshold, filters, snap: D.snapshot.generatedAt }));
  const top = hits.slice(0, 50);
  return (
    <section className="print-record" aria-hidden="true">
      <header>
        <h1>Sanctions screening record</h1>
        <table className="pr-meta"><tbody>
          <tr><th>Reference</th><td className="num">{id}</td></tr>
          <tr><th>Screened at</th><td className="num">{at.toISOString().replace('T', ' ').slice(0, 19)} UTC · {at.toLocaleString()} local</td></tr>
          <tr><th>Screened with</th><td>Sieve web screening ({location.origin}), run in the browser against the published snapshot</td></tr>
          <tr><th>Lists as of</th><td className="num">{D.snapshot.date} {D.snapshot.time} (snapshot generated {D.snapshot.generatedAt}{D.snapshot.commit ? `, code ${D.snapshot.commit}` : ''}){D.snapshot.sample ? ' · SAMPLE DATA, not real lists' : ''}</td></tr>
        </tbody></table>
      </header>

      <h2>What was screened</h2>
      <table className="pr-meta"><tbody>
        <tr><th>Name</th><td>{query || '(none)'}</td></tr>
        {fields.map(k => <tr key={k}><th>{FIELD_LABEL[k]}</th><td>{k === 'country' ? `${countryName(criteria[k]!)} (${criteria[k]})` : criteria[k]}</td></tr>)}
        <tr><th>Match threshold</th><td className="num">{threshold.toFixed(2)} (Jaro-Winkler name similarity, adjusted by the fields above)</td></tr>
        <tr><th>Filters</th><td>{filters.length ? filters.map(([k, v]) => `${k}: ${v.join(', ')}`).join('; ') : 'none: every list below was searched'}</td></tr>
      </tbody></table>

      <h2>Result</h2>
      <p className="pr-result">{hits.length ? <><b>{fmt(hits.length)} possible match{hits.length === 1 ? '' : 'es'}</b> at or above {threshold.toFixed(2)}{hits.length > top.length ? `; the ${top.length} highest are listed` : ''}. A possible match needs review: it is not a finding that the screened party is listed.</> : <><b>No match</b> at or above {threshold.toFixed(2)} on the lists below.</>}</p>
      {top.length > 0 && (
        <table className="pr-tbl"><thead><tr><th>#</th><th>Listed name</th><th>Matched on</th><th>Score</th><th>Type</th><th>Lists and record ids</th><th>Programs</th></tr></thead><tbody>
          {top.map((h, i) => (
            <tr key={h.e.key}>
              <td className="num">{i + 1}</td>
              <td>{h.e.name}{h.evidence?.length ? <div className="pr-ev">{h.evidence.map(f => `${FIELD_LABEL[f.field]} ${OUTCOME[f.outcome] ?? f.outcome}${f.value ? ` (${f.value})` : ''}`).join('; ')}</div> : null}</td>
              <td>{h.name !== h.e.name ? `alias “${h.name}”` : 'name'}</td>
              <td className="num">{h.s.toFixed(2)}{h.nameScore !== undefined && Math.abs(h.nameScore - h.s) > 0.005 ? ` (name ${h.nameScore.toFixed(2)})` : ''}</td>
              <td>{TYPE_LABEL[h.e.type]}</td>
              <td>{h.all.map(x => `${D.byId[x.source]?.name ?? x.source}: ${x.id}`).join('; ')}</td>
              <td>{[...new Set(h.all.flatMap(x => x.programs))].slice(0, 4).join(', ')}</td>
            </tr>
          ))}
        </tbody></table>
      )}

      <h2>Lists searched ({lists.length})</h2>
      <table className="pr-tbl pr-lists"><thead><tr><th>List</th><th>Authority</th><th>Records</th><th>Copy loaded</th></tr></thead><tbody>
        {lists.map(s => <tr key={s.id}><td>{s.name}</td><td>{s.authority}</td><td className="num">{fmt(s.entities)}</td><td className="num">{s.staleSince ? `${s.staleSince.slice(0, 10)} (kept; tonight's download failed)` : s.lastFetched ? s.lastFetched.slice(0, 10) : D.snapshot.date}</td></tr>)}
      </tbody></table>

      <h2>Review</h2>
      <table className="pr-sign"><tbody>
        <tr><th>Decision</th><td>☐ No match &nbsp; ☐ False positive &nbsp; ☐ True match, escalated &nbsp; ☐ Needs more information</td></tr>
        <tr><th>Reason</th><td /></tr>
        <tr><th>Reviewed by</th><td /></tr>
        <tr><th>Date</th><td /></tr>
      </tbody></table>
      <p className="pr-foot">Sieve screens names against official lists as published; a result reflects the lists as of the snapshot above and the threshold used. It is not legal advice. Politically exposed persons lists are not searched here.</p>
    </section>
  );
}
