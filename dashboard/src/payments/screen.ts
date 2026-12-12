// Screens every party and bank of a payment message in the browser, against the nightly snapshot: names with
// the facts the message gives (country, address, date of birth, identifiers), BICs and LEIs as identifiers,
// IMO numbers in the payment's free text, and each country against the official AML country risk lists.
import { SIEVE } from '../data/snapshot';
import { loadIndex, search, type Index } from '../data/search';
import { INCSR, riskEntries, riskLevel } from '../data/jurisdictions';
import { screenParty, worst } from '../onboarding/local-screening';
import type { Party, PartyResult, ScreeningHit, Verdict } from '../onboarding/types';
import type { PaymentMessage, PaymentParty } from './types';

export interface ScreenedParty {
  party: PaymentParty;
  hits: ScreeningHit[];
  verdict: Verdict;
  notes: string[];
  /** Official country risk lists the party's country is on. */
  risk: { level: number; lists: string[] };
}
export interface PaymentScreening {
  verdict: Verdict;
  parties: ScreenedParty[];
  /** Vessels named by IMO number in the free text, and what they hit. */
  vessels: { imo: string; hits: ScreeningHit[] }[];
  ms: number;
  dataset: { date?: string; lists: number; records: number };
  threshold: number;
}

/** The lists that rate the country itself: not the INCSR badge, not a measure against one institution there, not a pending removal. */
const countryRisk = (cc: string) => riskEntries(cc).filter(e => e.list !== INCSR && !e.text.startsWith('FinCEN measure') && !e.text.startsWith('FinCEN proposed') && !e.text.startsWith('EU removal')).map(e => e.text);

const strip = (id: string) => id.replace(/^(BIC|LEI|Clearing)\s+/, '');

/** The fields a name screening needs, from a payment party. */
export function asParty(p: PaymentParty, type: 'person' | 'company'): Party {
  const ids = new Set<string>();
  if (p.bic) { ids.add(p.bic); if (p.bic.length === 11) ids.add(p.bic.slice(0, 8)); }
  if (p.lei) ids.add(p.lei);
  for (const i of p.identifiers) ids.add(strip(i));
  return { role: 'customer', type, name: p.name ?? '', dateOfBirth: p.dateOfBirth, country: p.country, address: p.address, identifiers: [...ids].filter(Boolean) };
}

function screenOne(ix: Index, p: PaymentParty, threshold: number): ScreenedParty {
  // A party the message does not type is screened as both, keeping what each finds
  const types: ('person' | 'company')[] = p.type ? [p.type] : ['company', 'person'];
  const results: PartyResult[] = types.map(t => screenParty(ix, asParty(p, t), threshold));
  const byKey = new Map<string, ScreeningHit>();
  for (const r of results) for (const h of r.hits) { const prev = byKey.get(h.key); if (!prev || h.score > prev.score) byKey.set(h.key, h); }
  const hits = [...byKey.values()].sort((a, b) => Number(b.strong) - Number(a.strong) || b.score - a.score).slice(0, 10);
  const notes: string[] = [];
  if (!p.name && !p.bic && !p.lei && !p.identifiers.length) notes.push('Nothing to screen: no name or identifier');
  else if (!p.name) notes.push('No name in the message: screened on identifiers only');
  if (p.kind === 'party' && p.type !== 'company' && !p.dateOfBirth) notes.push('No date of birth, so a person cannot be told apart from namesakes');
  if (p.countryFrom === 'bic' || p.countryFrom === 'iban') notes.push(`Country read from the ${p.countryFrom === 'bic' ? 'BIC' : 'IBAN'}`);
  const cc = p.country ?? '';
  const level = cc ? riskLevel(cc) : 0;
  let verdict: Verdict = hits.some(h => h.strong) ? 'match' : hits.length ? 'review' : 'clear';
  // A country under a FATF call for action needs a person to look, even when no name is listed
  if (level >= 2 && verdict === 'clear') { verdict = 'review'; notes.unshift('The country is under a FATF call for action'); }
  return { party: p, hits, notes, verdict, risk: { level, lists: cc ? countryRisk(cc) : [] } };
}

export async function screenPayment(m: PaymentMessage, threshold = 0.85): Promise<PaymentScreening> {
  const t0 = performance.now();
  const ix = await loadIndex();
  const parties = m.parties.map(p => screenOne(ix, p, threshold));
  const vessels = [...new Set([...(m.remittance ?? '').matchAll(/\bIMO[\s:.#-]*(\d{7})\b/gi)].map(x => x[1]))].map(imo => ({
    imo,
    hits: search(ix, '', threshold, { identifier: imo }).slice(0, 5).map(h => ({ key: h.e.key, name: h.e.name, source: h.e.source, sourceName: SIEVE.byId[h.e.source]?.name ?? h.e.source, topics: h.e.topics, type: h.e.type, score: 1, evidence: [], reason: 'The IMO number is on the record', strong: true })),
  }));
  const verdicts: Verdict[] = [...parties.map(p => p.verdict), ...vessels.map(v => (v.hits.length ? 'match' as const : 'clear' as const))];
  return { verdict: worst(verdicts), parties, vessels, ms: Math.round(performance.now() - t0), dataset: { date: SIEVE.snapshot.date, lists: SIEVE.snapshot.sourcesLoaded, records: ix.entries.length }, threshold };
}
