// Reads an ISO 20022 customer credit transfer (pacs.008, any version; pain.001 parties read the same way)
// into the parties to screen. One message can hold several transactions: each becomes a PaymentMessage.
import { all, child, find, parseXml, text, type El } from './xml.ts';
import { withCountry, type PartyRole, type PaymentMessage, type PaymentParty } from './types.ts';

const PARTIES: [string, PartyRole][] = [['Dbtr', 'debtor'], ['Cdtr', 'creditor'], ['UltmtDbtr', 'ultimateDebtor'], ['UltmtCdtr', 'ultimateCreditor'], ['InitgPty', 'initiatingParty']];
const AGENTS: [string, PartyRole][] = [
  ['DbtrAgt', 'debtorAgent'], ['CdtrAgt', 'creditorAgent'], ['IntrmyAgt1', 'intermediaryAgent1'], ['IntrmyAgt2', 'intermediaryAgent2'], ['IntrmyAgt3', 'intermediaryAgent3'],
  ['InstgAgt', 'instructingAgent'], ['InstdAgt', 'instructedAgent'],
];

function address(a: El | undefined): { address?: string; country?: string } {
  if (!a) return {};
  const parts = [
    [text(a, 'StrtNm'), text(a, 'BldgNb')].filter(Boolean).join(' '), text(a, 'BldgNm'), text(a, 'Flr'), text(a, 'PstBx'), text(a, 'Room'),
    [text(a, 'PstCd'), text(a, 'TwnNm')].filter(Boolean).join(' '), text(a, 'TwnLctnNm'), text(a, 'DstrctNm'), text(a, 'CtrySubDvsn'),
    ...all(a, 'AdrLine').map(l => l.text.trim()),
  ].filter(Boolean);
  return { address: parts.join(', ') || undefined, country: text(a, 'Ctry')?.toUpperCase() };
}

const others = (el: El | undefined) => all(el, 'Othr').map(o => [text(o, 'SchmeNm', 'Cd') ?? text(o, 'SchmeNm', 'Prtry'), text(o, 'Id')].filter(Boolean).join(' ')).filter(Boolean);

function party(el: El, role: PartyRole, acct?: El): PaymentParty {
  const { address: adr, country } = address(child(el, 'PstlAdr'));
  const org = child(el, 'Id', 'OrgId'), prv = child(el, 'Id', 'PrvtId');
  const birth = child(prv, 'DtAndPlcOfBirth');
  const res = text(el, 'CtryOfRes')?.toUpperCase();
  const p: PaymentParty = {
    role, kind: 'party', type: prv ? 'person' : org ? 'company' : undefined, name: text(el, 'Nm'), address: adr,
    country: country ?? res, countryFrom: country ? 'address' : res ? 'residence' : undefined,
    bic: text(org, 'AnyBIC') ?? text(org, 'BICOrBEI'), lei: text(org, 'LEI'),
    dateOfBirth: text(birth, 'BirthDt'), placeOfBirth: [text(birth, 'CityOfBirth'), text(birth, 'CtryOfBirth')].filter(Boolean).join(', ') || undefined,
    identifiers: [...others(org), ...others(prv)],
    account: acct ? text(acct, 'Id', 'IBAN') ?? text(acct, 'Id', 'Othr', 'Id') : undefined,
  };
  if (p.lei) p.identifiers.unshift('LEI ' + p.lei);
  return withCountry(p);
}

function agent(el: El, role: PartyRole, acct?: El): PaymentParty {
  const fi = child(el, 'FinInstnId') ?? el;
  const { address: adr, country } = address(child(fi, 'PstlAdr'));
  const bic = text(fi, 'BICFI') ?? text(fi, 'BIC');
  const lei = text(fi, 'LEI');
  const clr = text(fi, 'ClrSysMmbId', 'MmbId');
  return withCountry({
    role, kind: 'agent', type: 'company', name: text(fi, 'Nm'), bic, lei, address: adr, country, countryFrom: country ? 'address' : undefined,
    identifiers: [bic && 'BIC ' + bic, lei && 'LEI ' + lei, clr && 'Clearing ' + clr, ...others(fi)].filter((x): x is string => !!x),
    account: acct ? text(acct, 'Id', 'IBAN') ?? text(acct, 'Id', 'Othr', 'Id') : undefined,
  });
}

export function parsePacs008(xml: string): PaymentMessage[] {
  const doc = parseXml(xml);
  const root = find(doc, 'FIToFICstmrCdtTrf') ?? find(doc, 'CstmrCdtTrfInitn');
  if (!root) throw new Error('Not a pacs.008 (FIToFICstmrCdtTrf) or pain.001 (CstmrCdtTrfInitn) message');
  const hdr = child(root, 'GrpHdr');
  const txs = all(root, 'CdtTrfTxInf');
  // pain.001 nests transactions in payment information blocks that hold the debtor
  const blocks = txs.length ? [{ outer: root, txs }] : all(root, 'PmtInf').map(b => ({ outer: b, txs: all(b, 'CdtTrfTxInf') }));
  const out: PaymentMessage[] = [];
  for (const { outer, txs: list } of blocks) {
    for (const tx of list) {
      const warnings: string[] = [];
      const parties: PaymentParty[] = [];
      for (const [tag, role] of PARTIES) {
        const el = child(tx, tag) ?? (outer !== root ? child(outer, tag) : undefined) ?? (tag === 'InitgPty' ? child(hdr, tag) : undefined);
        if (el) parties.push(party(el, role, child(tx, tag + 'Acct') ?? child(outer, tag + 'Acct')));
      }
      for (const [tag, role] of AGENTS) {
        const el = child(tx, tag) ?? (outer !== root ? child(outer, tag) : undefined) ?? child(hdr, tag);
        if (el) parties.push(agent(el, role, child(tx, tag + 'Acct')));
      }
      for (const role of ['debtor', 'creditor'] as const) if (!parties.some(p => p.role === role)) warnings.push(`No ${role === 'debtor' ? 'payer (Dbtr)' : 'payee (Cdtr)'} in the message`);
      for (const p of parties) if (p.kind === 'party' && !p.name) warnings.push(`The ${p.role} has no name (Nm): screened on its identifiers only`);
      const amt = child(tx, 'IntrBkSttlmAmt') ?? child(tx, 'Amt', 'InstdAmt');
      out.push({
        format: 'pacs.008', reference: text(tx, 'PmtId', 'UETR') ?? text(tx, 'PmtId', 'EndToEndId') ?? text(hdr, 'MsgId'),
        amount: amt ? Number(amt.text.trim()) : undefined, currency: amt?.attrs.Ccy,
        date: text(tx, 'IntrBkSttlmDt') ?? text(hdr, 'IntrBkSttlmDt') ?? text(outer, 'ReqdExctnDt', 'Dt') ?? text(outer, 'ReqdExctnDt') ?? text(hdr, 'CreDtTm')?.slice(0, 10),
        parties, remittance: all(child(tx, 'RmtInf'), 'Ustrd').map(u => u.text.trim()).join(' ') || undefined,
        purpose: text(tx, 'Purp', 'Cd') ?? text(tx, 'Purp', 'Prtry'), warnings,
      });
    }
  }
  if (!out.length) throw new Error('The message holds no transaction (CdtTrfTxInf)');
  return out;
}
