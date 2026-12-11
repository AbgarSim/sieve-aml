// Country risk lists that compliance teams apply to customers and payments: the FATF's public
// statements, the EU list of high-risk third countries, the EU list of non-cooperative tax
// jurisdictions, the US State Sponsors of Terrorism and FinCEN's special measures. They change a
// few times a year, so they are kept here by hand, each with its date and official source. Update
// them after every FATF plenary (February, June, October), every EU delegated act amending
// 2016/1675, every EU tax list revision (February, October), a State Department designation or
// rescission, every FinCEN special measure and each March INCSR.

export type RiskLevel = 'countermeasures' | 'call' | 'monitored' | 'eu';

export interface RiskList { id: string; name: string; short: string; asOf: string; url: string; note: string }

export const FATF_CALL: RiskList = {
  id: 'fatf-call', name: 'FATF high-risk jurisdictions subject to a call for action', short: 'FATF call for action', asOf: '2026-10-30',
  url: 'https://www.fatf-gafi.org/en/publications/High-risk-and-other-monitored-jurisdictions/call-for-action-october-2026.html',
  note: 'The FATF calls on all jurisdictions to apply enhanced due diligence and, where it says so, countermeasures.',
};
export const FATF_GREY: RiskList = {
  id: 'fatf-grey', name: 'FATF jurisdictions under increased monitoring', short: 'FATF increased monitoring', asOf: '2026-10-30',
  url: 'https://www.fatf-gafi.org/en/publications/High-risk-and-other-monitored-jurisdictions/increased-monitoring-october-2026.html',
  note: 'Jurisdictions working with the FATF to fix strategic deficiencies in their AML/CFT regimes.',
};
export const EU_HIGH_RISK: RiskList = {
  id: 'eu-hrtc', name: 'EU high-risk third countries (Delegated Regulation 2016/1675 as amended)', short: 'EU high-risk third country', asOf: '2026-01-29',
  url: 'https://finance.ec.europa.eu/financial-crime/anti-money-laundering-and-countering-financing-terrorism-international-level_en',
  note: 'Business with these countries requires enhanced due diligence under Article 18a of Directive 2015/849. In force since 29 January 2026 (Delegated Regulations 2026/46 and 2026/83).',
};
export const EU_PENDING: RiskList = {
  id: 'eu-pending', name: 'EU amendment adopted 7 December 2026, not yet in force', short: 'EU change pending', asOf: '2026-12-07',
  url: 'https://finance.ec.europa.eu/news/commission-updates-list-high-risk-third-countries-support-international-fight-against-financial-2026-12-07_en',
  note: 'Applies 20 days after publication in the Official Journal, once the Parliament and Council scrutiny ends.',
};

export const EU_TAX: RiskList = {
  id: 'eu-tax', name: 'EU list of non-cooperative jurisdictions for tax purposes (Annex I)', short: 'EU tax non-cooperative', asOf: '2026-10-09',
  url: 'https://taxation-customs.ec.europa.eu/news/council-updates-eu-list-non-cooperative-tax-jurisdictions-cooperation-delivers-further-progress-2026-10-09_en',
  note: 'Jurisdictions that the Council finds do not meet EU tax-good-governance standards. A tax list, not an AML list, but many policies treat it as a risk factor. Revised each February and October.',
};
export const US_SST: RiskList = {
  id: 'us-sst', name: 'US State Sponsors of Terrorism', short: 'US State Sponsor of Terrorism', asOf: '2026-08-25',
  url: 'https://www.state.gov/state-sponsors-of-terrorism/',
  note: 'Countries the US Secretary of State finds have repeatedly supported international terrorism. Brings export, aid and financial restrictions. Syria was removed in August 2026.',
};
export const FINCEN_311: RiskList = {
  id: 'fincen-311', name: 'FinCEN special measures (USA PATRIOT Act section 311 and related authorities)', short: 'FinCEN special measure', asOf: '2026-12-02',
  url: 'https://www.fincen.gov/resources/statutes-and-regulations/special-measures',
  note: 'FinCEN finds a jurisdiction or institution of primary money laundering concern and restricts US correspondent accounts with it. A proposed rule is not yet binding; a final rule or order is.',
};

export const INCSR: RiskList = {
  id: 'incsr', name: 'US State Department major money laundering jurisdictions (INCSR Volume II)', short: 'US major money laundering jurisdiction', asOf: '2025-03-01',
  url: 'https://www.state.gov/international-narcotics-control-strategy-reports/',
  note: 'Countries whose financial institutions handle significant amounts of proceeds of serious crime, from the March 2025 report. The report says this is not an assessment of a country\'s AML laws or cooperation, so it does not shade the map. Taken from a secondary copy of the list (a compliance chart dated 9 September 2025); the State Department site could not be reached to check it, and no 2026 edition was found.',
};

/** INCSR 2025 Volume II major money laundering jurisdictions, as a secondary copy of the list gives them. Shown in the country profile only. */
export const INCSR_MAJOR = new Set([
  'AF', 'AL', 'DZ', 'AG', 'AR', 'AW', 'BS', 'BB', 'BZ', 'BO', 'BR', 'VG', 'MM', 'CV', 'CA', 'KY', 'CN', 'CO', 'CR', 'CW', 'CY', 'DM', 'DO', 'EC', 'SV', 'DE',
  'GH', 'GT', 'GW', 'GY', 'HT', 'HN', 'HK', 'IN', 'ID', 'IR', 'IQ', 'IT', 'JM', 'KZ', 'KE', 'KG', 'LA', 'LR', 'MO', 'MY', 'MX', 'MZ', 'NL', 'NI', 'NG', 'PK',
  'PA', 'PY', 'PE', 'PH', 'SN', 'ZA', 'ES', 'KN', 'LC', 'SX', 'VC', 'SR', 'CH', 'TW', 'TJ', 'TZ', 'TH', 'TT', 'TR', 'TM', 'UA', 'AE', 'GB', 'US', 'UZ', 'VE', 'VN',
]);

/** EU non-cooperative tax jurisdictions, Annex I, after the Council revision of 9 October 2026. */
export const EU_TAX_LIST = new Set(['AS', 'AI', 'GU', 'PW', 'RU', 'TC', 'VI', 'VU']);
/** US State Sponsors of Terrorism since Syria's removal in August 2026. */
export const SST = new Set(['CU', 'IR', 'KP']);
/** FinCEN measures in force against a whole jurisdiction: final rules, with the date. */
export const FINCEN_JURISDICTIONS: Record<string, string> = { MM: '2004-04-12', KP: '2016-11-09', IR: '2019-10-25' };
/** FinCEN measures against an institution, listed under the country where it operates. Rescinded ones are left out, and so are those whose country FinCEN's list does not make clear. */
export const FINCEN_INSTITUTIONS: { cc: string[]; name: string; status: 'final' | 'proposed'; date: string }[] = [
  { cc: ['AE'], name: 'United Bank Limited UAE', status: 'proposed', date: '2026-12-02' },
  { cc: ['AE'], name: 'Banque Misr UAE', status: 'proposed', date: '2026-08-28' },
  { cc: ['CH'], name: 'MBaer Merchant Bank AG', status: 'proposed', date: '2026-02-26' },
  { cc: ['MX'], name: 'Mexican gambling establishments', status: 'proposed', date: '2025-11-13' },
  { cc: ['KH'], name: 'Huione Group', status: 'final', date: '2025-10-15' },
  { cc: ['MX'], name: 'CIBanco S.A.', status: 'final', date: '2025-06-25' },
  { cc: ['MX'], name: 'Intercam Banco', status: 'final', date: '2025-06-25' },
  { cc: ['MX'], name: 'Vector Casa de Bolsa', status: 'final', date: '2025-06-25' },
  { cc: ['RU'], name: 'PM2BTC', status: 'final', date: '2024-09-26' },
  { cc: ['IQ'], name: 'Al-Huda Bank', status: 'final', date: '2024-07-03' },
  { cc: ['HK'], name: 'Bitzlato', status: 'final', date: '2023-01-18' },
  { cc: ['CN'], name: 'Bank of Dandong', status: 'final', date: '2017-11-08' },
  { cc: ['CY', 'TZ'], name: 'FBME Bank Ltd.', status: 'final', date: '2016-03-31' },
  { cc: ['LB'], name: 'Halawi Exchange Co.', status: 'proposed', date: '2013-04-23' },
  { cc: ['LB'], name: 'Kassem Rmeiti & Co. For Exchange', status: 'proposed', date: '2013-04-23' },
  { cc: ['SY'], name: 'Commercial Bank of Syria', status: 'final', date: '2006-03-09' },
];

/** FATF call for action: countermeasures, or enhanced due diligence only. */
export const CALL: Record<string, 'countermeasures' | 'edd'> = { KP: 'countermeasures', IR: 'countermeasures', MM: 'edd' };
export const GREY = new Set(['AO', 'BO', 'BA', 'CM', 'HT', 'IQ', 'KE', 'KW', 'LA', 'LB', 'NP', 'PG', 'SS', 'SY', 'VE', 'VN', 'VG', 'YE']);
export const EU = new Set(['AF', 'DZ', 'AO', 'BO', 'VG', 'CM', 'CI', 'KP', 'CD', 'HT', 'IR', 'KE', 'LA', 'LB', 'MC', 'MM', 'NA', 'NP', 'RU', 'SS', 'SY', 'TT', 'VU', 'VE', 'VN', 'YE']);
export const EU_ADD = new Set(['IQ', 'KW', 'PG']);
export const EU_REMOVE = new Set(['DZ', 'CI', 'CD', 'MC', 'NA']);

/**
 * The strongest rating a country has: 3 FATF countermeasures, 2 FATF call for action (EDD), 1 on
 * another country list (FATF grey, EU high-risk, EU tax, US State Sponsors of Terrorism, a FinCEN
 * measure against the jurisdiction), 0 none. FinCEN measures against a single institution are
 * shown in the country's profile but do not rate the country.
 */
export function riskLevel(cc: string): 0 | 1 | 2 | 3 {
  if (CALL[cc] === 'countermeasures') return 3;
  if (CALL[cc]) return 2;
  return GREY.has(cc) || EU.has(cc) || EU_TAX_LIST.has(cc) || SST.has(cc) || cc in FINCEN_JURISDICTIONS ? 1 : 0;
}

/** The lists a country is on, in plain words, each with its source. */
export function riskEntries(cc: string): { list: RiskList; text: string }[] {
  const out: { list: RiskList; text: string }[] = [];
  if (CALL[cc]) out.push({ list: FATF_CALL, text: CALL[cc] === 'countermeasures' ? 'FATF call for action: countermeasures' : 'FATF call for action: enhanced due diligence' });
  if (GREY.has(cc)) out.push({ list: FATF_GREY, text: 'FATF increased monitoring (grey list)' });
  if (EU.has(cc)) out.push({ list: EU_HIGH_RISK, text: 'EU high-risk third country' });
  if (EU_ADD.has(cc)) out.push({ list: EU_PENDING, text: 'EU high-risk listing adopted, not yet in force' });
  if (EU_REMOVE.has(cc)) out.push({ list: EU_PENDING, text: 'EU removal adopted, not yet in force' });
  if (SST.has(cc)) out.push({ list: US_SST, text: 'US State Sponsor of Terrorism' });
  if (FINCEN_JURISDICTIONS[cc]) out.push({ list: FINCEN_311, text: `FinCEN special measure: the jurisdiction (${FINCEN_JURISDICTIONS[cc].slice(0, 4)})` });
  for (const m of FINCEN_INSTITUTIONS) if (m.cc.includes(cc)) out.push({ list: FINCEN_311, text: `FinCEN ${m.status === 'final' ? 'measure' : 'proposed measure'}: ${m.name} (${m.date.slice(0, 4)})` });
  if (EU_TAX_LIST.has(cc)) out.push({ list: EU_TAX, text: 'EU tax non-cooperative (Annex I)' });
  if (INCSR_MAJOR.has(cc)) out.push({ list: INCSR, text: 'US major money laundering jurisdiction (2025)' });
  return out;
}

export const RISK_LISTS = [FATF_CALL, FATF_GREY, EU_HIGH_RISK, EU_PENDING, US_SST, FINCEN_311, EU_TAX, INCSR];
