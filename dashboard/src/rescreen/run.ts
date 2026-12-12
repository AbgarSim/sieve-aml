// Rescreens a stored customer file against tonight's lists in the browser, and tells what is new since the last check.
import { SIEVE } from '../data/snapshot';
import { loadIndex } from '../data/search';
import { loadChanges } from '../data/changes';
import { screenParty } from '../onboarding/local-screening';
import type { ScreeningHit, Verdict } from '../onboarding/types';
import { asParty, type Customer } from './csv';

export type Scope = 'all' | 'eu';
/** EU financial sanctions: the list the EU Instant Payments Regulation (Art. 5d) asks providers to check customers against daily. */
export const EU_LISTS = new Set(['EU_CONSOLIDATED']);

export interface RescreenRow {
  customer: Customer;
  verdict: Verdict;
  hits: (ScreeningHit & { isNew: boolean; listed?: string })[];
  notes: string[];
}
export interface Rescreen {
  at: string; snapshot?: string; scope: Scope; threshold: number; ms: number;
  rows: RescreenRow[];
  /** Customers with a hit that was not there at the last check. */
  fresh: number;
  /** When the last check ran, if one did on this device. */
  since?: string;
  dataset: { lists: number; records: number };
}

/** What the last check found per customer: record keys, kept on this device to tell new hits from known ones. */
export type Seen = Record<string, string[]>;

const yieldToPage = () => new Promise(r => setTimeout(r, 0));

export async function rescreen(customers: Customer[], opts: { scope: Scope; threshold?: number; seen?: Seen; since?: string; onProgress?: (done: number) => void }): Promise<Rescreen> {
  const t0 = performance.now(), threshold = opts.threshold ?? 0.88;
  const [ix, changes] = await Promise.all([loadIndex(), loadChanges().catch(() => null)]);
  // The night each record first appeared on its list, from the change log (30 nights)
  const listed = new Map<string, string>();
  for (const n of changes?.nights ?? []) for (const r of n.records?.added ?? []) if (!listed.has(r.k) || listed.get(r.k)! > n.date) listed.set(r.k, n.date);
  const rows: RescreenRow[] = [];
  let fresh = 0;
  for (let i = 0; i < customers.length; i++) {
    const c = customers[i];
    const r = screenParty(ix, asParty(c), threshold);
    const known = new Set(opts.seen?.[c.ref] ?? []);
    const hits = r.hits.filter(h => opts.scope === 'all' || EU_LISTS.has(h.source)).map(h => ({ ...h, isNew: !!opts.seen && !known.has(h.key), listed: listed.get(h.key) }));
    const verdict: Verdict = hits.some(h => h.strong) ? 'match' : hits.length ? 'review' : 'clear';
    if (hits.some(h => h.isNew)) fresh++;
    rows.push({ customer: c, verdict, hits, notes: r.notes });
    if (i % 25 === 24) { opts.onProgress?.(i + 1); await yieldToPage(); }
  }
  opts.onProgress?.(customers.length);
  return { at: new Date().toISOString(), snapshot: SIEVE.snapshot.date, scope: opts.scope, threshold, ms: Math.round(performance.now() - t0), rows, fresh, since: opts.since, dataset: { lists: SIEVE.snapshot.sourcesLoaded, records: ix.entries.length } };
}

export const seenOf = (r: Rescreen): Seen => Object.fromEntries(r.rows.filter(x => x.hits.length).map(x => [x.customer.ref, x.hits.map(h => h.key)]));

const q = (s: string | number | undefined) => { const v = String(s ?? ''); return /[",\n]/.test(v) ? `"${v.replace(/"/g, '""')}"` : v; };
/** The results as CSV, one line per customer and hit, for a case file or the next system. */
export function toCsv(r: Rescreen): string {
  const out = [['customer_ref', 'customer_name', 'verdict', 'new_since_last_check', 'record_name', 'list', 'record_key', 'score', 'reason', 'listed_night', 'checked_at', 'snapshot'].join(',')];
  for (const x of r.rows) {
    if (!x.hits.length) out.push([x.customer.ref, x.customer.name, x.verdict, '', '', '', '', '', '', '', r.at, r.snapshot].map(q).join(','));
    for (const h of x.hits) out.push([x.customer.ref, x.customer.name, x.verdict, h.isNew ? 'yes' : 'no', h.name, h.sourceName, h.key, h.score, h.reason, h.listed, r.at, r.snapshot].map(q).join(','));
  }
  return out.join('\n') + '\n';
}
