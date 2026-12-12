// Screens a customer profile in the browser against the site's nightly snapshot: every party by
// name with its date of birth, country, identifiers and address as evidence, every wallet by exact
// address, and optionally the selfie against photos that lists publish (a hint, never a match).
import { SIEVE, fetchJson } from '../data/snapshot';
import { loadIndex, search, type Entry, type Hit, type Index } from '../data/search';
import { identifierKey, type Criteria } from '../data/evidence';
import { compare } from './local-identity';
import type { CustomerProfile, FaceHint, FaceSample, Party, PartyResult, ScreeningHit, ScreeningOutcome, ScreeningProvider, Verdict } from './types';

const RANK: Verdict[] = ['clear', 'review', 'match'];
export const worst = (vs: Verdict[]): Verdict => vs.reduce<Verdict>((a, b) => (RANK.indexOf(b) > RANK.indexOf(a) ? b : a), 'clear');
const PERSON_TYPES = new Set(['individual']);
const MAX_HITS = 10;

const sourceName = (id: string) => SIEVE.byId[id]?.name ?? id;

function criteria(p: Party): Criteria {
  return { dob: p.dateOfBirth || undefined, country: p.country || undefined, identifier: p.identifiers?.filter(Boolean).join(', ') || undefined, address: p.address || undefined, gender: p.type === 'person' ? p.gender : undefined };
}

/** Why a hit matters, and whether the facts make it a match rather than one to review. */
function classify(h: Hit, p: Party): { strong: boolean; reason: string } {
  const ev = new Map((h.evidence ?? []).map(f => [f.field, f.outcome]));
  const nameScore = h.nameScore ?? h.s;
  if (ev.get('identifier') === 'MATCH') return { strong: true, reason: 'An ID number you gave is on the record' };
  if (p.type === 'person' && nameScore >= 0.95 && ev.get('dob') === 'MATCH') return { strong: true, reason: 'Name and date of birth agree with the record' };
  if (p.type === 'company' && nameScore >= 0.97 && ev.get('country') === 'MATCH') return { strong: true, reason: 'Company name and country agree with the record' };
  const parts = [`Name ${nameScore >= 0.97 ? 'matches' : 'is similar'} (${nameScore.toFixed(2)})`];
  const said = { dob: 'date of birth', country: 'country', address: 'address', identifier: 'ID number', placeOfBirth: 'place of birth', gender: 'gender' } as const;
  const agree = [...ev].filter(([, o]) => o === 'MATCH' || o === 'PARTIAL').map(([k]) => said[k]);
  const absent = [...ev].filter(([, o]) => o === 'NOT_ON_RECORD').map(([k]) => said[k]);
  const differ = [...ev].filter(([, o]) => o === 'MISMATCH').map(([k]) => said[k]);
  if (agree.length) parts.push(`${agree.join(', ')} agree${agree.length === 1 ? 's' : ''}`);
  if (differ.length) parts.push(`${differ.join(', ')} differ${differ.length === 1 ? 's' : ''}`);
  if (absent.length) parts.push(`the list does not state ${absent.join(', ')}`);
  return { strong: false, reason: parts.join('; ') };
}

function toHit(h: Hit, p: Party): ScreeningHit {
  const { strong, reason } = classify(h, p);
  return { key: h.e.key, name: h.e.name, source: h.e.source, sourceName: sourceName(h.e.source), topics: h.e.topics, type: h.e.type, score: Math.round(h.s * 100) / 100, nameScore: h.nameScore !== undefined ? Math.round(h.nameScore * 100) / 100 : undefined, evidence: (h.evidence ?? []).map(f => ({ field: f.field, outcome: f.outcome, value: f.value })), reason, strong };
}

export function screenParty(ix: Index, p: Party, threshold: number): PartyResult {
  const names = [p.name, ...(p.aliases ?? [])].map(n => n.trim()).filter(Boolean);
  const c = criteria(p);
  const best = new Map<string, Hit>();
  for (const n of names) {
    for (const h of search(ix, n, threshold, c)) {
      const isPerson = PERSON_TYPES.has(h.e.type);
      if ((p.type === 'person') !== isPerson) continue;
      const prev = best.get(h.e.group);
      if (!prev || h.s > prev.s) best.set(h.e.group, h);
    }
  }
  // An identifier alone finds records whatever the name says
  if (c.identifier) for (const h of search(ix, '', threshold, { identifier: c.identifier })) if (!best.has(h.e.group)) best.set(h.e.group, h);
  const hits = [...best.values()].sort((a, b) => b.s - a.s).slice(0, MAX_HITS).map(h => toHit(h, p));
  const notes: string[] = [];
  if (p.type === 'person' && !p.dateOfBirth) notes.push('No date of birth given, so name matches cannot be told apart from namesakes');
  if (!p.country) notes.push('No country given');
  return { party: p, hits, verdict: hits.some(h => h.strong) ? 'match' : hits.length ? 'review' : 'clear', notes };
}

/** Exact address match against wallet records; EVM addresses compare without case, others exactly. */
function screenWallet(ix: Index, address: string): PartyResult {
  const a = address.trim();
  const evm = /^0x[0-9a-fA-F]{40}$/.test(a);
  const same = (v: string) => (evm ? v.toLowerCase() === a.toLowerCase() : v === a);
  const key = identifierKey(a);
  const found = new Map<string, Entry>();
  for (const e of ix.entries) {
    if ((e.type === 'wallet' && (same(e.name) || e.aliases.some(same))) || e.ids.includes(key)) found.set(e.key, e);
  }
  const hits: ScreeningHit[] = [...found.values()].map(e => ({ key: e.key, name: e.name, source: e.source, sourceName: sourceName(e.source), topics: e.topics, type: e.type, score: 1, evidence: [], reason: e.type === 'wallet' ? 'The address is on the list' : 'The address is an identifier of this record', strong: true }));
  return { party: { role: 'wallet', name: a }, hits, verdict: hits.length ? 'match' : 'clear', notes: [] };
}

interface RawFaces { v: number; model: string; scale: number; faces: { k: string; n: string; s: string; u: string; d: string }[] }
let faces: Promise<{ key: string; name: string; source: string; url: string; d: Float32Array }[]> | null = null;

/** Face descriptors of photos that lists publish, computed nightly (faces.json); empty when absent. */
export function loadFaces() {
  faces ??= fetchJson<RawFaces>('faces.json').then(raw => raw.faces.map(f => {
    const bytes = Uint8Array.from(atob(f.d), ch => ch.charCodeAt(0));
    const d = new Float32Array(bytes.length);
    for (let i = 0; i < bytes.length; i++) d[i] = ((bytes[i] << 24) >> 24) * raw.scale;
    return { key: f.k, name: f.n, source: f.s, url: f.u, d };
  }), () => []);
  return faces;
}

/** Stricter than the same-person cut-off: a hint must look very alike before a reviewer sees it. */
const HINT_DISTANCE = 0.45;

export async function faceHints(face: FaceSample): Promise<FaceHint[]> {
  const all = await loadFaces();
  return all.map(f => ({ f, c: compare(face.descriptor, f.d) })).filter(x => x.c.distance < HINT_DISTANCE).sort((a, b) => a.c.distance - b.c.distance).slice(0, 3)
    .map(({ f, c }) => ({ key: f.key, name: f.name, source: f.source, imageUrl: f.url, similarity: c.similarity }));
}

export const localScreening: ScreeningProvider = {
  id: 'sieve-snapshot',
  label: "Tonight's public snapshot, in this browser",
  async screen(profile: CustomerProfile, { threshold, face }) {
    const ix = await loadIndex();
    const parties = [profile.customer, ...profile.relatedParties].filter(p => p.name.trim()).map(p => screenParty(ix, p, threshold));
    for (const w of profile.wallets.map(x => x.trim()).filter(Boolean)) parties.push(screenWallet(ix, w));
    const hints = face ? await faceHints(face) : [];
    return outcome(parties, hints, threshold, { label: "Sieve public snapshot (sanctions and other published lists; PEPs are not published on this site)", date: SIEVE.snapshot.date, lists: SIEVE.snapshot.sourcesLoaded, records: ix.entries.length });
  },
};

/** The overall verdict and its reasons, from the parties' results and any face hints. */
export function outcome(parties: PartyResult[], faceHints: FaceHint[], threshold: number, dataset: ScreeningOutcome['dataset']): ScreeningOutcome {
  const reasons: string[] = [];
  for (const r of parties) {
    const who = r.party.role === 'wallet' ? `Wallet ${r.party.name}` : `${r.party.role === 'customer' ? 'Customer' : r.party.role[0].toUpperCase() + r.party.role.slice(1)} ${r.party.name}`;
    const strong = r.hits.filter(h => h.strong);
    if (strong.length) reasons.push(`${who}: ${strong[0].reason} on ${strong[0].sourceName}${strong.length > 1 ? ` and ${strong.length - 1} more` : ''}`);
    else if (r.hits.length) reasons.push(`${who}: ${r.hits.length} possible match${r.hits.length === 1 ? '' : 'es'} to review`);
  }
  let verdict = worst(parties.map(p => p.verdict));
  if (faceHints.length) {
    reasons.push(`The selfie looks like a photo published for ${faceHints[0].name}. Unverified: a reviewer must compare them; it is never a match by itself`);
    if (verdict === 'clear') verdict = 'review';
  }
  if (!reasons.length) reasons.push('No party or wallet is on any list screened');
  return { verdict, reasons, parties, faceHints, dataset, threshold };
}
