// Synthetic test data for a screening system: a customer file in which some customers are listed
// parties written the way they turn up in real customer data (a typo, another transliteration, the
// names in another order, an initial, a dropped middle name or legal form, an alias), and the rest
// are not listed, some of them near misses built from listed names. An answer key says which is which.
// Seeded, so the same seed and settings give the same file.
import type { Entry } from '../data/search';
import type { Customer } from '../rescreen/csv';
import { normalize } from '../lib/jw.ts';

export type Variation = 'exact' | 'case' | 'typo' | 'translit' | 'order' | 'initial' | 'drop' | 'legal' | 'alias' | 'near-miss' | 'clean';
export const HIT_VARIATIONS: Variation[] = ['exact', 'case', 'typo', 'translit', 'order', 'initial', 'drop', 'legal', 'alias'];
export const VARIATION_LABEL: Record<Variation, string> = {
  exact: 'Exact name', case: 'Case and spacing', typo: 'One typo', translit: 'Other transliteration', order: 'Names reordered',
  initial: 'First name as initial', drop: 'Middle name dropped', legal: 'Legal form changed', alias: 'Listed alias',
  'near-miss': 'Near miss (not listed)', clean: 'Not listed',
};

export interface TestRow {
  customer: Customer;
  /** Should a screening system raise it? */
  expect: 'hit' | 'no-hit';
  variation: Variation;
  /** The listed record the customer was made from. */
  key?: string; listedName?: string; list?: string;
}
export interface Options { size: number; hitShare: number; seed: number; lists?: string[]; withFacts: boolean }

/** mulberry32: small, fast and the same in every browser. */
export function rng(seed: number) {
  let a = seed >>> 0;
  return () => { a = (a + 0x6d2b79f5) >>> 0; let t = a; t = Math.imul(t ^ (t >>> 15), t | 1); t ^= t + Math.imul(t ^ (t >>> 7), t | 61); return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
}
type R = () => number;
const pick = <T,>(r: R, xs: T[]): T => xs[Math.floor(r() * xs.length)];
const words = (s: string) => s.split(/\s+/).filter(Boolean);
const latin = (s: string) => /^[\p{Script=Latin}\d\s.,'&()\-/]+$/u.test(s);
const isPerson = (e: Entry) => e.type === 'individual';
const isCompany = (e: Entry) => e.type === 'entity' || e.type === 'company' || e.type === 'organization';

const LEGAL = /\b(llc|l\.l\.c\.|ltd\.?|limited|inc\.?|corp\.?|corporation|co\.|company|gmbh|ag|sa|s\.a\.|srl|s\.r\.l\.|s\.r\.o\.|ooo|ojsc|pjsc|jsc|cjsc|zao|oao|fze|fzco|fzc|plc|bv|b\.v\.|pte|llp|lp|as|ab|oy|spa|s\.p\.a\.)$/i;
const LEGAL_SWAP: Record<string, string> = { llc: 'Ltd', ltd: 'LLC', limited: 'LLC', ooo: 'LLC', 'ltd.': 'LLC', inc: 'Corp', 'inc.': 'Corporation', jsc: 'JSC Company', fze: 'FZCO', gmbh: 'AG' };
const TRANSLIT: [RegExp, string][] = [[/kh/i, 'h'], [/ou/i, 'u'], [/yu/i, 'iu'], [/ya/i, 'ia'], [/ei/i, 'ey'], [/ks/i, 'x'], [/ph/i, 'f'], [/sh/i, 'ch'], [/w/i, 'v'], [/v/i, 'w'], [/y/i, 'i'], [/j/i, 'y'], [/c/i, 'k'], [/ee/i, 'i']];
const KEYS = 'qwertyuiopasdfghjklzxcvbnm';

function keepCase(src: string, out: string) { return src[0] === src[0].toUpperCase() ? out[0].toUpperCase() + out.slice(1) : out; }

/** One change to one word of four letters or more: swap, drop, double or replace a letter. */
function typo(r: R, name: string): string | null {
  const ws = words(name);
  const at = ws.map((w, i) => [w, i] as const).filter(([w]) => w.length >= 4 && /^\p{L}+$/u.test(w));
  if (!at.length) return null;
  const [w, i] = pick(r, at);
  const p = 1 + Math.floor(r() * (w.length - 2));
  const op = Math.floor(r() * 4);
  const out = op === 0 ? w.slice(0, p) + w[p + 1] + w[p] + w.slice(p + 2)
    : op === 1 ? w.slice(0, p) + w.slice(p + 1)
    : op === 2 ? w.slice(0, p) + w[p] + w.slice(p)
    : w.slice(0, p) + pick(r, KEYS.replace(w[p].toLowerCase(), '').split('')) + w.slice(p + 1);
  if (out === w) return null;
  ws[i] = out;
  return ws.join(' ');
}
function translit(r: R, name: string): string | null {
  const rules = TRANSLIT.filter(([re]) => re.test(name));
  if (!rules.length) return null;
  const [re, to] = pick(r, rules);
  const out = name.replace(re, m => keepCase(m, to));
  return out !== name ? out : null;
}
function variant(r: R, e: Entry, v: Variation): string | null {
  const ws = words(e.name);
  switch (v) {
    case 'exact': return e.name;
    case 'case': return (r() < 0.5 ? e.name.toUpperCase() : e.name.toLowerCase()).replace(/ /g, () => (r() < 0.3 ? '  ' : ' '));
    case 'typo': return typo(r, e.name);
    case 'translit': return translit(r, e.name);
    case 'order': return isPerson(e) && ws.length >= 2 ? [ws[ws.length - 1], ...ws.slice(0, -1)].join(' ') : null;
    case 'initial': return isPerson(e) && ws.length >= 2 && ws[0].length > 2 ? `${ws[0][0]}. ${ws.slice(1).join(' ')}` : null;
    case 'drop': return isPerson(e) && ws.length >= 3 ? [ws[0], ...ws.slice(2)].join(' ') : null;
    case 'legal': {
      if (!isCompany(e) || ws.length < 2 || !LEGAL.test(ws[ws.length - 1])) return null;
      const form = ws[ws.length - 1].toLowerCase();
      return r() < 0.5 || !LEGAL_SWAP[form] ? ws.slice(0, -1).join(' ') : [...ws.slice(0, -1), LEGAL_SWAP[form]].join(' ');
    }
    case 'alias': { const as = e.aliases.filter(a => latin(a) && normalize(a) !== normalize(e.name)); return as.length ? pick(r, as) : null; }
    default: return null;
  }
}

/** Names nobody is listed under, mixed from common first names and surnames of many countries. */
const FIRST = ['Maria', 'Anna', 'Elena', 'Sofia', 'Laura', 'Ioana', 'Olga', 'Fatima', 'Aisha', 'Mei', 'Yuki', 'Priya', 'Ana', 'Clara', 'Nadia', 'Sara', 'Lucia', 'Emma', 'John', 'Michael', 'David', 'Peter', 'Andrei', 'Ion', 'Mihai', 'Pavel', 'Tomas', 'Lukas', 'Marco', 'Luis', 'Carlos', 'Jan', 'Erik', 'Hiroshi', 'Wei', 'Arjun', 'Omar', 'Daniel', 'Samuel', 'Victor'];
const LAST = ['Popescu', 'Rusu', 'Ciobanu', 'Keller', 'Novak', 'Jensen', 'Lindqvist', 'Moreau', 'Rossi', 'Garcia', 'Silva', 'Kowalski', 'Horvat', 'Nagy', 'Tanaka', 'Sato', 'Chen', 'Nguyen', 'Patel', 'Okafor', 'Mensah', 'Haddad', 'Larsen', 'Brennan', 'Fischer', 'Dubois', 'Costa', 'Varga', 'Svoboda', 'Lungu', 'Morales', 'Kim'];
const COMPANY_A = ['Northwind', 'Bluefield', 'Silver Birch', 'Lakeside', 'Granite', 'Harbour Light', 'Meridian', 'Copperleaf', 'Westgate', 'Pinecrest', 'Riverbend', 'Sunrise', 'Old Mill', 'Clearwater', 'Amber Coast'];
const COMPANY_B = ['Trading', 'Logistics', 'Foods', 'Textiles', 'Consulting', 'Software', 'Furniture', 'Agro', 'Pharma', 'Engineering', 'Print', 'Travel'];
const COMPANY_C = ['Ltd', 'LLC', 'GmbH', 'SRL', 'S.A.', 'BV', 'AB', 'Inc.'];
const COUNTRIES = ['MD', 'RO', 'DE', 'FR', 'IT', 'ES', 'PL', 'NL', 'GB', 'US', 'CA', 'SE', 'JP', 'IN', 'BR', 'NG', 'AE', 'TR'];

const dobOf = (r: R) => `${1950 + Math.floor(r() * 50)}-${String(1 + Math.floor(r() * 12)).padStart(2, '0')}-${String(1 + Math.floor(r() * 28)).padStart(2, '0')}`;

/**
 * Builds the file. Listed customers come from records of the chosen lists, one per entity, with a
 * variation that applies to that record; the other customers are clean names and near misses (a
 * listed person's first name with another listed person's surname, a listed company's first word with
 * another's rest). A name a listed record carries, as its name or an alias, is never used as not listed.
 */
export function generate(entries: Entry[], o: Options): TestRow[] {
  const r = rng(o.seed);
  const pool = entries.filter(e => (isPerson(e) || isCompany(e)) && latin(e.name) && (!o.lists?.length || o.lists.includes(e.source)) && (e.topics.includes('SANCTION') || !e.topics.length));
  const listedNames = new Set<string>();
  for (const e of entries) for (const n of [e.name, ...e.aliases]) listedNames.add(normalize(n));
  const hits = Math.round(o.size * o.hitShare);
  const rows: TestRow[] = [];
  const used = new Set<string>();
  const ref = () => `T${String(rows.length + 1).padStart(5, '0')}`;

  // Listed customers: shuffle the pool, one record per entity
  const order = pool.map((e, i) => [r(), i] as const).sort((a, b) => a[0] - b[0]).map(([, i]) => pool[i]);
  let at = 0, tries = 0;
  while (rows.length < hits && order.length && tries < hits * 30) {
    tries++;
    const e = order[at++ % order.length];
    if (used.has(e.group) && at <= order.length) continue;
    const vs = HIT_VARIATIONS.filter(v => v !== 'exact' || r() < 0.5);
    const v = pick(r, vs);
    const name = variant(r, e, v);
    if (!name) continue;
    used.add(e.group);
    const c: Customer = { ref: ref(), type: isPerson(e) ? 'person' : 'company', name, aliases: [], identifiers: [] };
    if (o.withFacts) {
      if (e.dobs[0] && c.type === 'person') c.dateOfBirth = e.dobs[0];
      if (e.countries[0]) c.country = e.countries[0];
      if (e.ids[0] && r() < 0.3) c.identifiers = [e.ids[0]];
    }
    rows.push({ customer: c, expect: 'hit', variation: v, key: e.key, listedName: e.name, list: e.source });
  }

  // Not listed: near misses from listed names, then clean names
  const persons = pool.filter(isPerson).filter(e => words(e.name).length >= 2);
  const companies = pool.filter(isCompany).filter(e => words(e.name).length >= 2);
  tries = 0;
  while (rows.length < o.size && tries < o.size * 40) {
    tries++;
    const near = r() < 0.4 && (persons.length > 1 || companies.length > 1);
    let name: string, type: Customer['type'];
    if (near) {
      const usePerson = persons.length > 1 && (companies.length < 2 || r() < 0.7);
      const list = usePerson ? persons : companies;
      const a = pick(r, list), b = pick(r, list);
      if (a.group === b.group) continue;
      const wa = words(a.name), wb = words(b.name);
      if (normalize(wa[0]) === normalize(wb[0]) || normalize(wa[wa.length - 1]) === normalize(wb[wb.length - 1])) continue;
      name = usePerson ? `${wa[0]} ${wb[wb.length - 1]}` : `${wa[0]} ${wb.slice(1).join(' ')}`;
      type = usePerson ? 'person' : 'company';
    } else if (r() < 0.75) {
      name = `${pick(r, FIRST)} ${pick(r, LAST)}`; type = 'person';
    } else {
      name = `${pick(r, COMPANY_A)} ${pick(r, COMPANY_B)} ${pick(r, COMPANY_C)}`; type = 'company';
    }
    if (listedNames.has(normalize(name)) || rows.some(x => x.expect === 'no-hit' && x.customer.name === name)) continue;
    const c: Customer = { ref: ref(), type, name, aliases: [], identifiers: [] };
    if (o.withFacts) { if (type === 'person') c.dateOfBirth = dobOf(r); c.country = pick(r, COUNTRIES); }
    rows.push({ customer: c, expect: 'no-hit', variation: near ? 'near-miss' : 'clean' });
  }

  // Listed and not listed customers mixed, with refs in file order
  const mixed = rows.map(x => [r(), x] as const).sort((a, b) => a[0] - b[0]).map(([, x]) => x);
  mixed.forEach((x, i) => { x.customer.ref = `T${String(i + 1).padStart(5, '0')}`; });
  return mixed;
}

const q = (s: string | number | undefined) => { const v = String(s ?? ''); return /[",\n]/.test(v) ? `"${v.replace(/"/g, '""')}"` : v; };
/** The customer file, in the columns the Daily rescreen and most screening tools read. */
export const customersCsv = (rows: TestRow[]) => ['id,type,name,date of birth,country,id number', ...rows.map(({ customer: c }) => [c.ref, c.type, c.name, c.dateOfBirth, c.country, c.identifiers.join(';')].map(q).join(','))].join('\n') + '\n';
/** The answer key: what a screening system should do with each customer, and why. */
export const answerKeyCsv = (rows: TestRow[]) => ['id,expected,variation,listed_record,listed_name,list', ...rows.map(x => [x.customer.ref, x.expect, x.variation, x.key, x.listedName, x.list].map(q).join(','))].join('\n') + '\n';

export interface Score { tp: number; fn: number; fp: number; tn: number; byVariation: Record<string, { n: number; ok: number }> }
/** How a screening run did against the answer key: flagged means the system raised the customer at all. */
export function score(rows: TestRow[], flagged: (ref: string) => boolean): Score {
  const s: Score = { tp: 0, fn: 0, fp: 0, tn: 0, byVariation: {} };
  for (const x of rows) {
    const f = flagged(x.customer.ref);
    const ok = x.expect === 'hit' ? f : !f;
    if (x.expect === 'hit') { if (f) s.tp++; else s.fn++; } else if (f) s.fp++; else s.tn++;
    const b = (s.byVariation[x.variation] ??= { n: 0, ok: 0 });
    b.n++; if (ok) b.ok++;
  }
  return s;
}
