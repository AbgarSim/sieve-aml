// The verdict chip and hit list shared by the screening pages (payment check, rescreen).
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { SecondOpinion } from './SecondOpinion';
import { TopicBadges } from './Badges';
import type { Party, ScreeningHit, Verdict } from '../onboarding/types';

export const VERDICT: Record<Verdict, { label: string; cls: string }> = { clear: { label: 'Clear', cls: 'ok' }, review: { label: 'Review', cls: 'warn' }, match: { label: 'Match', cls: 'bad' } };

export function VerdictChip({ v, big }: { v: Verdict; big?: boolean }) {
  return <span className={(big ? 'ob-badge ' : 'ob-mini ') + VERDICT[v].cls} style={big ? undefined : { flex: 'none' }}>{VERDICT[v].label}</span>;
}

const entityPath = (h: ScreeningHit) => `/entity/${h.source}/${encodeURIComponent(h.key.slice(h.key.indexOf('/') + 1))}`;

/** List records a party matched, strongest first, each with the reason it counts. Given the party, each hit offers an advisory second opinion. */
export function HitList({ hits, party }: { hits: ScreeningHit[]; party?: Party }) {
  const [asked, setAsked] = useState<ScreeningHit | null>(null);
  return (
    <>
      <ul className="ph-hits">
        {hits.map(h => (
          <li key={h.key}>
            <div className="ph-hit-h"><Link to={entityPath(h)}>{h.name}</Link><span className="xs muted">{h.sourceName}</span><span className="num xs muted">{h.score.toFixed(2)}</span></div>
            <div className="xs">{h.strong && <b className="ob-strong">Match. </b>}{h.reason}</div>
            {(h.topics.length > 0 || party) && <div className="ph-hit-f">{h.topics.length > 0 && <TopicBadges topics={h.topics} />}{party && <button className="link-btn xs ph-so" onClick={() => setAsked(h)} title="Rule checks on date of birth, ID, country and gender, and, if you ask with your own API key, Claude's advisory reading">Second opinion</button>}</div>}
          </li>
        ))}
      </ul>
      {party && asked && <SecondOpinion open={!!asked} onClose={() => setAsked(null)} party={party} hit={asked} />}
    </>
  );
}
