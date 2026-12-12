import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { SlideOver } from './SlideOver';
import { Icon } from '../lib/icons';
import { loadEntity, loadIndex, type Entry } from '../data/search';
import type { RawEntity } from '../data/raw';
import type { Party, ScreeningHit } from '../onboarding/types';
import { caseText, rules, ruleVerdict, type RecordSide, type Rule, type Side } from '../second-opinion/case';
import { askClaude, dropKey, MODEL, savedKey, saveKey, type Opinion } from '../second-opinion/ask';

const customerSide = (p: Party): Side => ({ name: p.name, type: p.type, aliases: p.aliases, datesOfBirth: p.dateOfBirth ? [p.dateOfBirth] : [], countries: p.country ? [p.country] : [], identifiers: p.identifiers, addresses: p.address ? [p.address] : [], gender: p.gender });

function recordSide(h: ScreeningHit, e?: Entry, r?: RawEntity): RecordSide {
  return {
    name: r?.primaryName.fullName ?? h.name, type: r?.entityType ?? h.type, list: h.sourceName,
    aliases: r?.aliases?.map(a => a.fullName) ?? e?.aliases, datesOfBirth: r?.datesOfBirth ?? e?.dobs, placesOfBirth: r?.placesOfBirth ?? e?.birthplaces,
    countries: e?.countries, identifiers: r?.identifiers?.map(i => i.value) ?? e?.ids,
    addresses: r?.addresses?.map(a => a.fullAddress ?? [a.street, a.city, a.country].filter(Boolean).join(', ')) ?? e?.addresses,
    gender: r?.gender ?? e?.gender, programs: r?.programs?.map(p => p.name ?? p.code) ?? e?.programs, topics: h.topics,
    listingReasons: r?.listingReasons, remarks: r?.remarks, listedDate: r?.listedDate,
  };
}

const RULE_ICON: Record<Rule['outcome'], { icon: 'check' | 'warn' | 'info'; cls: string; label: string }> = {
  agree: { icon: 'check', cls: 'agree', label: 'Agrees' }, differ: { icon: 'warn', cls: 'differ', label: 'Differs' }, unknown: { icon: 'info', cls: 'unknown', label: 'Open' },
};
const ASSESS: Record<Opinion['assessment'], { label: string; cls: string }> = {
  likely_same: { label: 'Likely the listed party', cls: 'bad' }, likely_different: { label: 'Likely a different party', cls: 'ok' }, unclear: { label: 'Unclear', cls: 'warn' },
};

/** An advisory second opinion on one hit: the fixed rule checks first, then, only when the reader asks with their own key, Claude's reading. */
export function SecondOpinion({ open, onClose, party, hit }: { open: boolean; onClose: () => void; party: Party; hit: ScreeningHit }) {
  const [rec, setRec] = useState<RecordSide | null>(null);
  const [key, setKey] = useState(() => savedKey());
  const [remember, setRemember] = useState(() => !!localStorage.getItem('sieve-anthropic-key'));
  const [busy, setBusy] = useState(false);
  const [answer, setAnswer] = useState<{ opinion: Opinion; model: string } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const abort = useRef<AbortController | null>(null);

  useEffect(() => {
    if (!open) return;
    let live = true;
    setRec(recordSide(hit)); setAnswer(null); setError(null);
    loadIndex().then(ix => { const e = ix.byKey.get(hit.key); return e ? loadEntity(e).then(r => live && setRec(recordSide(hit, e, r))) : undefined; }).catch(() => undefined);
    return () => { live = false; abort.current?.abort(); };
  }, [open, hit]);

  const c = customerSide(party);
  const rs = rec ? rules(c, rec) : [];
  const lean = ruleVerdict(rs);
  const text = rec ? caseText(c, rec, rs) : '';
  const conflict = answer && ((lean.lean === 'different' && answer.opinion.assessment === 'likely_same') || (lean.lean === 'same' && answer.opinion.assessment === 'likely_different'));

  const ask = async () => {
    if (!key.trim() || !rec) return;
    saveKey(key.trim(), remember);
    setBusy(true); setError(null); setAnswer(null);
    abort.current = new AbortController();
    try { setAnswer(await askClaude(key.trim(), text, abort.current.signal)); }
    catch (e) { if (!abort.current.signal.aborted) setError(e instanceof Error ? e.message : String(e)); }
    finally { setBusy(false); }
  };

  // Rendered at the page root: a card with a transform would otherwise hold the fixed panel inside it.
  return createPortal(
    <SlideOver open={open} onClose={onClose} title={<>Second opinion</>}>
      <div className="so2">
        <p className="so2-pair"><b>{party.name}</b><span className="muted"> against </span><b>{hit.name}</b><span className="xs muted"> · {hit.sourceName}</span></p>

        <h4 className="so2-h">Rule checks</h4>
        <ul className="so2-rules">
          {rs.map(r => <li key={r.field} className={RULE_ICON[r.outcome].cls}><Icon name={RULE_ICON[r.outcome].icon} size={14} /><span><b>{r.field}</b> · {RULE_ICON[r.outcome].label}<span className="xs muted"> · {r.detail}</span></span></li>)}
        </ul>
        <p className={'so2-lean ' + lean.lean}>{lean.text}</p>
        <p className="xs muted">These checks are fixed by code, as research on models for sanctions alerts advises: a model does not decide the date of birth or an ID number.</p>

        <h4 className="so2-h">Ask Claude</h4>
        {answer ? (
          <div className={'so2-answer ' + ASSESS[answer.opinion.assessment].cls}>
            <div className="so2-answer-h"><span className={'ob-mini ' + ASSESS[answer.opinion.assessment].cls}>{ASSESS[answer.opinion.assessment].label}</span><span className="xs muted">{answer.opinion.confidence} confidence · {answer.model}</span></div>
            {conflict && <p className="so2-conflict xs"><Icon name="warn" size={13} />This reading goes against the rule checks above. The rule checks stand.</p>}
            {answer.opinion.reasons.length > 0 && <><div className="xs muted">Why</div><ul className="so2-list">{answer.opinion.reasons.map((r, i) => <li key={i}>{r}</li>)}</ul></>}
            {answer.opinion.check_next.length > 0 && <><div className="xs muted">Check next</div><ul className="so2-list">{answer.opinion.check_next.map((r, i) => <li key={i}>{r}</li>)}</ul></>}
            <p className="xs muted">Advisory only. A person decides, and a model can miss a true match.</p>
          </div>
        ) : (
          <div className="so2-ask">
            <p className="small">Claude reads the customer's facts, the list record and the rule checks, and says whether they look like the same party, why, and what to check next. Off until you ask: nothing is sent before you press the button.</p>
            <label className="so2-key"><span className="xs muted">Your Anthropic API key</span><input type="password" autoComplete="off" spellCheck={false} placeholder="sk-ant-…" value={key} onChange={e => setKey(e.target.value)} /></label>
            <label className="so2-remember xs"><input type="checkbox" checked={remember} onChange={e => setRemember(e.target.checked)} />Remember on this device (otherwise kept for this tab only)</label>
            <div className="so2-actions">
              <button className="btn pri" disabled={!key.trim() || !rec || busy} onClick={ask}><Icon name="shield" size={14} />{busy ? 'Asking…' : 'Ask for a second opinion'}</button>
              {busy && <button className="btn sm" onClick={() => abort.current?.abort()}>Stop</button>}
              {key && !busy && <button className="link-btn xs" onClick={() => { dropKey(); setKey(''); }}>Forget key</button>}
            </div>
            {error && <div className="callout" style={{ borderColor: 'var(--red)' }}><Icon name="warn" size={16} /><span className="small">{error}</span></div>}
            <p className="xs muted">The request goes straight from this browser to the Anthropic API with your key ({MODEL}); Sieve has no server in between. It carries the customer's facts below, so use it only where your policy allows sending them.</p>
          </div>
        )}
        <details className="so2-sent"><summary className="xs">What is sent</summary><pre>{text}</pre></details>
      </div>
    </SlideOver>,
    document.body,
  );
}
