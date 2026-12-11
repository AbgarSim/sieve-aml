// Diversion corridors: countries that official US, UK and EU texts name as transshipment or diversion points
// for goods bound for Russia. Kept by hand, with the date and link of each text, like the country-risk lists.
// Naming a country here repeats what the text says; it is no finding about that country or anyone in it.

export interface CorridorSource {
  id: string;
  /** Short label for badges and the legend. */
  short: string;
  name: string;
  issuer: string;
  /** Date of the text, or of its last update. */
  asOf: string;
  url: string;
  /** Where the goods are bound. */
  target: string;
  countries: string[];
  note: string;
}

export const CORRIDOR_SOURCES: CorridorSource[] = [
  {
    id: 'us-fincen-bis-2023', short: 'US FinCEN/BIS 2023', issuer: 'FinCEN and BIS (US)', asOf: '2023-05-19', target: 'RU',
    name: 'FinCEN and BIS supplemental joint alert on Russian export control evasion',
    url: 'https://www.bis.gov/node/6278',
    countries: ['AM', 'BR', 'CN', 'GE', 'IN', 'IL', 'KZ', 'KG', 'MX', 'NI', 'RS', 'SG', 'ZA', 'TW', 'TJ', 'TR', 'AE', 'UZ'],
    note: '"Transshipment countries of concern" for items bound for Russia and Belarus.',
  },
  {
    id: 'uk-dbt-2025', short: 'UK guidance 2025', issuer: 'Department for Business and Trade and OTSI (UK)', asOf: '2026-03-12', target: 'RU',
    name: 'Countering Russian sanctions evasion: guidance for exporters',
    url: 'https://www.gov.uk/government/publications/countering-russian-sanctions-evasion-and-circumvention/countering-russian-sanctions-evasion-guidance-for-exporters',
    countries: ['AM', 'CN', 'HK', 'MO', 'IN', 'IL', 'KZ', 'KG', 'MY', 'RS', 'TH', 'TR', 'AE', 'UZ', 'VN'],
    note: 'Third countries where exporters of at-risk goods should take enhanced care; the guidance says the list is not exhaustive and attributes no responsibility to the countries. First published 7 January 2025.',
  },
  {
    id: 'eu-12f-2026', short: 'EU Art. 12f 2026', issuer: 'Council of the EU', asOf: '2026-04-23', target: 'RU',
    name: 'Council Regulation (EU) 2026/506, anti-circumvention measure under Article 12f of Regulation 833/2014',
    url: 'https://eur-lex.europa.eu/eli/reg/2026/506/oj/eng',
    countries: ['KG'],
    note: 'First use of the EU anti-circumvention tool: a ban on selling certain machining centres and data-switching equipment to Kyrgyzstan.',
  },
];

/** The texts that name a country, oldest first. */
export const corridorSourcesOf = (cc: string) => CORRIDOR_SOURCES.filter(s => s.countries.includes(cc));

/** Every named country with how many texts name it. */
export function corridorCounts(): Record<string, number> {
  const m: Record<string, number> = {};
  for (const s of CORRIDOR_SOURCES) for (const c of s.countries) m[c] = (m[c] ?? 0) + 1;
  return m;
}
