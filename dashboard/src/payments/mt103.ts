// Reads a SWIFT MT103 (single customer credit transfer) into the parties to screen. Accepts the whole
// message with its {1:}{2:}{4:} blocks, or only the fields of block 4.
import { withCountry, type PartyRole, type PaymentMessage, type PaymentParty } from './types.ts';

/** Fields of block 4 in order, as [tag, lines]; a line not starting a field continues the one before. */
export function fieldsOf(src: string): [string, string[]][] {
  const b4 = /\{4:\s*([\s\S]*?)\n?-\}/.exec(src)?.[1] ?? src;
  const out: [string, string[]][] = [];
  for (const raw of b4.split(/\r?\n/)) {
    const m = /^:(\d{2}[A-Z]?):(.*)$/.exec(raw);
    if (m) out.push([m[1], [m[2]]]);
    else if (out.length && raw.trim() && raw.trim() !== '-') out[out.length - 1][1].push(raw);
  }
  return out;
}

const BIC = /^[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?$/;
const isoDate = (d: string) => (/^\d{8}$/.test(d) ? `${d.slice(0, 4)}-${d.slice(4, 6)}-${d.slice(6, 8)}` : undefined);

/** Option A (a BIC after an optional account line), D (name and address) or K (customer name and address). */
function partyOf(role: PartyRole, kind: 'agent' | 'party', tag: string, lines: string[], warnings: string[]): PaymentParty {
  const opt = tag.slice(2);
  const p: PaymentParty = { role, kind, identifiers: [], ...(kind === 'agent' ? { type: 'company' as const } : {}) };
  let rest = [...lines];
  if (rest[0]?.startsWith('/')) { p.account = rest.shift()!.replace(/^\/(?:[CD]\/|\/)?/, '').trim() || undefined; }
  else if (/^[A-Z]{4}\/[A-Z]{2}\//.test(rest[0] ?? '')) { // 50F party identifier: CODE/CC/id
    const [code, cc, ...id] = rest.shift()!.split('/');
    p.identifiers.push(`${code} ${id.join('/')}`.trim());
    if (code === 'NIDN' || code === 'CCPT' || code === 'DRLC' || code === 'SOSE' || code === 'IBEI' || code === 'TXID') p.type = code === 'IBEI' ? 'company' : 'person';
    if (cc && !id.length) p.identifiers[p.identifiers.length - 1] += ' ' + cc;
  }
  if (opt === 'A' || (kind === 'agent' && rest.length === 1 && BIC.test(rest[0].trim()))) {
    const bic = rest[0]?.trim();
    if (bic && BIC.test(bic)) { p.bic = bic; p.identifiers.push('BIC ' + bic); }
    else warnings.push(`Field ${tag}: "${bic ?? ''}" is not a BIC`);
    if (kind === 'party' && bic) p.type = 'company';
    return withCountry(p);
  }
  if (opt === 'F') {
    // Numbered lines: 1 name, 2 address, 3 country/town, 4 date of birth, 5 place of birth, 6 customer id, 7 national id, 8 more
    const addr: string[] = [];
    const names: string[] = [];
    for (const l of rest) {
      const m = /^(\d)\/(.*)$/.exec(l.trim());
      if (!m) continue;
      const v = m[2].trim();
      if (m[1] === '1') names.push(v);
      else if (m[1] === '2') addr.push(v);
      else if (m[1] === '3') { const [cc, ...town] = v.split('/'); p.country = cc; p.countryFrom = 'address'; if (town.length) addr.push(town.join('/')); }
      else if (m[1] === '4') { p.dateOfBirth = isoDate(v); p.type = 'person'; }
      else if (m[1] === '5') { const [cc, ...town] = v.split('/'); p.placeOfBirth = [town.join('/'), cc].filter(Boolean).join(', '); p.type = 'person'; }
      else if (m[1] === '6' || m[1] === '7') { const parts = v.split('/'); p.identifiers.push(parts.slice(m[1] === '6' ? 2 : 1).join('/')); }
    }
    p.name = names.join(' ') || undefined;
    p.address = addr.join(', ') || undefined;
    return withCountry(p);
  }
  // K / D / no option: first line the name, the rest the address
  p.name = rest.shift()?.trim() || undefined;
  rest = rest.map(l => l.trim()).filter(Boolean);
  p.address = rest.join(', ') || undefined;
  return withCountry(p);
}

const ROLES: Record<string, [PartyRole, 'agent' | 'party']> = {
  '50': ['debtor', 'party'], '59': ['creditor', 'party'], '52': ['debtorAgent', 'agent'], '53': ['senderCorrespondent', 'agent'],
  '54': ['receiverCorrespondent', 'agent'], '55': ['intermediaryAgent2', 'agent'], '56': ['intermediaryAgent1', 'agent'], '57': ['creditorAgent', 'agent'],
};

export function parseMt103(src: string): PaymentMessage {
  const fields = fieldsOf(src);
  if (!fields.length) throw new Error('No MT fields found: each field starts a line with :tag:, such as :20:');
  const warnings: string[] = [];
  const kind = /\{2:[IO](\d{3})/.exec(src)?.[1];
  if (kind && kind !== '103') warnings.push(`This is an MT${kind}, read as an MT103`);
  const msg: PaymentMessage = { format: 'MT103', parties: [], warnings };
  // The sender and receiver of the message are banks too: block 1 and block 2 hold their BICs
  const sender = /\{1:F01([A-Z0-9]{8})[A-Z0-9]?([A-Z0-9]{3})?/.exec(src), receiver = /\{2:I\d{3}([A-Z0-9]{8})[A-Z0-9]?([A-Z0-9]{3})?/.exec(src) ?? /\{2:O\d{3}\d{4}\d{6}([A-Z0-9]{8})/.exec(src);
  for (const [tag, lines] of fields) {
    const base = tag.slice(0, 2);
    if (tag === '20') msg.reference = lines[0].trim();
    else if (tag === '32A') {
      const m = /^(\d{6})([A-Z]{3})([\d,]+)$/.exec(lines[0].trim());
      if (m) { msg.date = `20${m[1].slice(0, 2)}-${m[1].slice(2, 4)}-${m[1].slice(4, 6)}`; msg.currency = m[2]; msg.amount = Number(m[3].replace(',', '.')); }
      else warnings.push(`Field 32A "${lines[0]}" is not date, currency and amount`);
    } else if (tag === '70') msg.remittance = lines.map(l => l.trim()).join(' ');
    else if (tag === '26T') msg.purpose = lines[0].trim();
    else if (ROLES[base]) msg.parties.push(partyOf(ROLES[base][0], ROLES[base][1], tag, lines, warnings));
  }
  if (sender && !msg.parties.some(p => p.role === 'debtorAgent' || p.bic?.slice(0, 8) === sender[1])) msg.parties.push(withCountry({ role: 'instructingAgent', kind: 'agent', type: 'company', bic: sender[1] + (sender[2] && sender[2] !== 'XXX' ? sender[2] : ''), identifiers: ['BIC ' + sender[1]] }));
  const known = new Set(msg.parties.map(p => p.bic?.slice(0, 8)).filter(Boolean));
  if (receiver && !known.has(receiver[1])) msg.parties.push(withCountry({ role: 'instructedAgent', kind: 'agent', type: 'company', bic: receiver[1], identifiers: ['BIC ' + receiver[1]] }));
  if (!msg.parties.some(p => p.role === 'debtor')) warnings.push('No ordering customer (field 50)');
  if (!msg.parties.some(p => p.role === 'creditor')) warnings.push('No beneficiary (field 59)');
  return msg;
}
