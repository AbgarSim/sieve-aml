// A payment message read into the parties a screening needs: who pays, who is paid, the banks on the way.

export type PartyRole =
  | 'debtor' | 'creditor' | 'ultimateDebtor' | 'ultimateCreditor' | 'initiatingParty'
  | 'debtorAgent' | 'creditorAgent' | 'intermediaryAgent1' | 'intermediaryAgent2' | 'intermediaryAgent3'
  | 'instructingAgent' | 'instructedAgent' | 'senderCorrespondent' | 'receiverCorrespondent';

export interface PaymentParty {
  role: PartyRole;
  /** A bank on the payment's route, or a customer. */
  kind: 'agent' | 'party';
  /** Person or company when the message says so (a private or an organisation id); otherwise unknown. */
  type?: 'person' | 'company';
  name?: string;
  bic?: string;
  lei?: string;
  account?: string;
  /** ISO alpha-2: the address country, else the country of residence, else the BIC's or IBAN's country. */
  country?: string;
  /** Where the country was read from. */
  countryFrom?: 'address' | 'residence' | 'bic' | 'iban';
  address?: string;
  dateOfBirth?: string;
  placeOfBirth?: string;
  identifiers: string[];
}

export interface PaymentMessage {
  format: 'pacs.008' | 'MT103';
  reference?: string;
  amount?: number;
  currency?: string;
  /** Settlement or value date, YYYY-MM-DD. */
  date?: string;
  parties: PaymentParty[];
  /** Free text sent with the payment. */
  remittance?: string;
  purpose?: string;
  /** Things the reader noticed: a missing field, a line it could not read. */
  warnings: string[];
}

/** The order a payment's route is drawn in, from the payer to the payee. */
export const ROUTE: PartyRole[] = [
  'ultimateDebtor', 'initiatingParty', 'debtor', 'debtorAgent', 'instructingAgent', 'senderCorrespondent', 'intermediaryAgent1', 'intermediaryAgent2', 'intermediaryAgent3',
  'receiverCorrespondent', 'instructedAgent', 'creditorAgent', 'creditor', 'ultimateCreditor',
];

export const ROLE_LABEL: Record<PartyRole, string> = {
  debtor: 'Payer', creditor: 'Payee', ultimateDebtor: 'Ultimate payer', ultimateCreditor: 'Ultimate payee', initiatingParty: 'Initiating party',
  debtorAgent: "Payer's bank", creditorAgent: "Payee's bank", intermediaryAgent1: 'Intermediary bank', intermediaryAgent2: 'Second intermediary', intermediaryAgent3: 'Third intermediary',
  instructingAgent: 'Instructing bank', instructedAgent: 'Instructed bank', senderCorrespondent: "Sender's correspondent", receiverCorrespondent: "Receiver's correspondent",
};

/** The country in a BIC (letters 5 and 6). */
export const bicCountry = (bic?: string) => (bic && /^[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?$/.test(bic) ? bic.slice(4, 6) : undefined);
/** The country of an IBAN (its first two letters). */
export const ibanCountry = (iban?: string) => (iban && /^[A-Z]{2}\d{2}[A-Z0-9]{8,30}$/.test(iban.replace(/\s/g, '')) ? iban.slice(0, 2) : undefined);

/** Fills the country from the BIC or the IBAN when the message gives none. */
export function withCountry(p: PaymentParty): PaymentParty {
  if (p.country) return p;
  const b = bicCountry(p.bic);
  if (b) return { ...p, country: b, countryFrom: 'bic' };
  const i = ibanCountry(p.account);
  if (i) return { ...p, country: i, countryFrom: 'iban' };
  return p;
}
