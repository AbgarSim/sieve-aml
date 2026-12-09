// Reads the PDF417 barcode on the back of US and Canadian driving licences and ID cards (AAMVA
// DL/ID card design standard). No imports, so node --test can load this file.

export interface AamvaResult {
  surname: string;
  givenNames: string;
  documentNumber: string;
  /** YYYY-MM-DD */
  dateOfBirth?: string;
  expiryDate?: string;
  sex?: 'M' | 'F' | 'O';
  /** ISO alpha-2 of the issuing country. */
  country: string;
  /** Issuing state or province. */
  issuer?: string;
  address?: string;
}

/** Parses the barcode text; undefined when it is not AAMVA data. */
export function parseAamva(text: string): AamvaResult | undefined {
  if (!/ANSI ?\d{6}/.test(text) && !text.includes('AAMVA')) return undefined;
  const f = new Map<string, string>();
  // Elements are three-letter codes starting with D at the start of a line; the first follows the subfile type
  for (const raw of text.split(/[\n\r]+/)) {
    const line = raw.replace(/^.*?(DL|ID)(?=D[A-Z]{2})/, '');
    const m = /^(D[A-Z]{2})(.*)$/.exec(line.trim());
    if (m && !f.has(m[1])) f.set(m[1], m[2].trim());
  }
  const surname = f.get('DCS') ?? f.get('DAB') ?? '';
  const first = f.get('DAC') ?? f.get('DCT') ?? '';
  const middle = f.get('DAD') ?? '';
  const documentNumber = f.get('DAQ') ?? '';
  if (!surname || !documentNumber) return undefined;
  const country = (f.get('DCG') ?? 'USA') === 'CAN' ? 'CA' : 'US';
  const date = (v?: string) => {
    if (!v || !/^\d{8}$/.test(v)) return undefined;
    // US cards write MMDDCCYY, Canadian cards CCYYMMDD
    return country === 'CA' ? `${v.slice(0, 4)}-${v.slice(4, 6)}-${v.slice(6, 8)}` : `${v.slice(4, 8)}-${v.slice(0, 2)}-${v.slice(2, 4)}`;
  };
  const sex = ({ '1': 'M', '2': 'F', '9': 'O', M: 'M', F: 'F' } as Record<string, 'M' | 'F' | 'O'>)[f.get('DBC') ?? ''];
  const address = [f.get('DAG'), f.get('DAI'), f.get('DAJ')].filter(Boolean).join(', ') || undefined;
  return {
    surname, givenNames: [first, middle].filter(x => x && x !== 'NONE').join(' ').replace(/,/g, ' ').trim(), documentNumber,
    dateOfBirth: date(f.get('DBB')), expiryDate: date(f.get('DBA')), sex, country, issuer: f.get('DAJ'), address,
  };
}
