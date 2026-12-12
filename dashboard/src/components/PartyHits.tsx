// The verdict chip and hit list shared by the screening pages (payment check, rescreen).
import { Link } from 'react-router-dom';
import { TopicBadges } from './Badges';
import type { ScreeningHit, Verdict } from '../onboarding/types';

export const VERDICT: Record<Verdict, { label: string; cls: string }> = { clear: { label: 'Clear', cls: 'ok' }, review: { label: 'Review', cls: 'warn' }, match: { label: 'Match', cls: 'bad' } };

export function VerdictChip({ v, big }: { v: Verdict; big?: boolean }) {
  return <span className={(big ? 'ob-badge ' : 'ob-mini ') + VERDICT[v].cls} style={big ? undefined : { flex: 'none' }}>{VERDICT[v].label}</span>;
}

const entityPath = (h: ScreeningHit) => `/entity/${h.source}/${encodeURIComponent(h.key.slice(h.key.indexOf('/') + 1))}`;

/** List records a party matched, strongest first, each with the reason it counts. */
export function HitList({ hits }: { hits: ScreeningHit[] }) {
  return (
    <ul className="ph-hits">
      {hits.map(h => (
        <li key={h.key}>
          <div className="ph-hit-h"><Link to={entityPath(h)}>{h.name}</Link><span className="xs muted">{h.sourceName}</span><span className="num xs muted">{h.score.toFixed(2)}</span></div>
          <div className="xs">{h.strong && <b className="ob-strong">Match. </b>}{h.reason}</div>
          {h.topics.length > 0 && <div style={{ marginTop: 4 }}><TopicBadges topics={h.topics} /></div>}
        </li>
      ))}
    </ul>
  );
}
