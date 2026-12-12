// Reads a customer file for the rescreen: CSV (comma, semicolon or tab) with a header row, columns found by name.
import type { Party } from '../onboarding/types';

export interface Customer { ref: string; type: 'person' | 'company'; name: string; aliases: string[]; dateOfBirth?: string; country?: string; identifiers: string[]; address?: string }

/** RFC 4180 rows: quoted fields may hold the separator, quotes ("") and line breaks. */
export function parseCsv(text: string): string[][] {
  const src = text.replace(/^﻿/, '');
  const first = src.split(/\r?\n/, 1)[0] ?? '';
  const sep = [',', ';', '\t'].map(s => [s, first.split(s).length] as const).sort((a, b) => b[1] - a[1])[0][0];
  const rows: string[][] = [];
  let row: string[] = [], f = '', q = false;
  for (let i = 0; i < src.length; i++) {
    const ch = src[i];
    if (q) {
      if (ch === '"') { if (src[i + 1] === '"') { f += '"'; i++; } else q = false; } else f += ch;
    } else if (ch === '"' && f === '') q = true;
    else if (ch === sep) { row.push(f); f = ''; }
    else if (ch === '\n' || ch === '\r') { if (ch === '\r' && src[i + 1] === '\n') i++; row.push(f); rows.push(row); row = []; f = ''; }
    else f += ch;
  }
  if (f !== '' || row.length) { row.push(f); rows.push(row); }
  return rows.filter(r => r.some(c => c.trim()));
}

const COLUMNS: Record<keyof Customer | 'type', RegExp> = {
  ref: /^(id|ref|reference|customer[ _-]?(id|ref|no|number)|client[ _-]?id|account)$/,
  type: /^(type|kind|party[ _-]?type|entity[ _-]?type)$/,
  name: /^(name|full[ _-]?name|customer[ _-]?name|legal[ _-]?name|company[ _-]?name)$/,
  aliases: /^(aliases?|aka|other[ _-]?names?|trading[ _-]?name)$/,
  dateOfBirth: /^(dob|date[ _-]?of[ _-]?birth|birth[ _-]?date|born)$/,
  country: /^(country|nationality|country[ _-]?code|citizenship|jurisdiction)$/,
  identifiers: /^(ids|id[ _-]?numbers?|identifiers?|passport|national[ _-]?id|tax[ _-]?id|lei|registration[ _-]?(no|number)|imo)$/,
  address: /^(address|street|full[ _-]?address)$/,
};
const COMPANY = /\b(ltd|llc|l\.l\.c|inc|corp|co|company|gmbh|ag|sa|sarl|s\.a|plc|jsc|ojsc|pjsc|ooo|bv|nv|srl|spa|limited|holding|holdings|group|bank|trading|shipping|llp|lp|fze|fzco|as|ab|oy)\.?$/i;
const MAX = 5000;

/** The customers in a file, with what was read and what was skipped. */
export function readCustomers(text: string): { customers: Customer[]; columns: string[]; skipped: number; truncated: boolean } {
  const rows = parseCsv(text);
  if (rows.length < 2) throw new Error('The file needs a header row and at least one customer.');
  const head = rows[0].map(h => h.trim().toLowerCase());
  const at = (k: keyof typeof COLUMNS) => head.findIndex(h => COLUMNS[k].test(h));
  const col = Object.fromEntries((Object.keys(COLUMNS) as (keyof typeof COLUMNS)[]).map(k => [k, at(k)])) as Record<keyof typeof COLUMNS, number>;
  if (col.name < 0) throw new Error('No name column found. Name one column "name" (or "full name", "legal name").');
  const customers: Customer[] = [];
  let skipped = 0;
  const body = rows.slice(1);
  for (const [i, r] of body.slice(0, MAX).entries()) {
    const get = (k: keyof typeof COLUMNS) => (col[k] >= 0 ? (r[col[k]] ?? '').trim() : '');
    const name = get('name');
    if (!name) { skipped++; continue; }
    const t = get('type').toLowerCase();
    const type: Customer['type'] = /^(c|e|o|company|entity|org|organisation|organization|business|legal)/.test(t) ? 'company' : /^(p|i|person|individual|natural)/.test(t) ? 'person' : COMPANY.test(name.replace(/[.,]+$/, '')) ? 'company' : 'person';
    const country = get('country').toUpperCase();
    customers.push({
      ref: get('ref') || String(i + 1), type, name,
      aliases: get('aliases').split(/[|;]/).map(s => s.trim()).filter(Boolean),
      dateOfBirth: normDate(get('dateOfBirth')),
      country: /^[A-Z]{2}$/.test(country) ? country : undefined,
      identifiers: get('identifiers').split(/[|;,]/).map(s => s.trim()).filter(Boolean),
      address: get('address') || undefined,
    });
  }
  return { customers, columns: (Object.keys(col) as (keyof typeof COLUMNS)[]).filter(k => col[k] >= 0), skipped, truncated: body.length > MAX };
}

/** ISO dates as they are; day-first dates (31.12.1970, 31/12/1970) turned into ISO; a bare year kept. */
function normDate(s: string): string | undefined {
  if (!s) return undefined;
  if (/^\d{4}(-\d{2}(-\d{2})?)?$/.test(s)) return s;
  const m = s.match(/^(\d{1,2})[./-](\d{1,2})[./-](\d{4})$/);
  return m ? `${m[3]}-${m[2].padStart(2, '0')}-${m[1].padStart(2, '0')}` : undefined;
}

export const asParty = (c: Customer): Party => ({ role: 'customer', type: c.type, name: c.name, aliases: c.aliases, dateOfBirth: c.dateOfBirth, country: c.country, identifiers: c.identifiers, address: c.address });

/** A small made-up customer file: two people and a company that are on the sample lists, the rest ordinary. */
export const EXAMPLE_CSV = `id,type,name,date of birth,country,id number,address
C-1001,person,Anna Keller,1984-05-02,DE,,Lindenstrasse 4 Berlin
C-1002,person,Viktor Dubrovin,1968-03-14,RU,,
C-1003,company,Hollmann Werkzeugbau GmbH,,DE,5299000EXAMPLE000001,Industriestrasse 12 Stuttgart
C-1004,person,Farhad Hosseini,,IR,,
C-1005,company,Lotus Petrochemical Trading Co. Ltd,,CN,,
C-1006,person,Maria Popescu,1991-11-23,MD,,Strada Pushkin 10 Chisinau
C-1007,person,Rustam Karimov,1975-07-09,UZ,,
C-1008,company,Nordlicht Logistics AB,,SE,,
`;
