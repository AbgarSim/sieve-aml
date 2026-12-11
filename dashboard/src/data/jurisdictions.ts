// AML country risk lists that compliance teams apply to customers and payments: the FATF's
// public statements and the EU list of high-risk third countries. They change a few times a
// year, so they are kept here by hand, each with its date and official source. Update them after
// every FATF plenary (February, June, October) and every EU delegated act amending 2016/1675.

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

/** FATF call for action: countermeasures, or enhanced due diligence only. */
export const CALL: Record<string, 'countermeasures' | 'edd'> = { KP: 'countermeasures', IR: 'countermeasures', MM: 'edd' };
export const GREY = new Set(['AO', 'BO', 'BA', 'CM', 'HT', 'IQ', 'KE', 'KW', 'LA', 'LB', 'NP', 'PG', 'SS', 'SY', 'VE', 'VN', 'VG', 'YE']);
export const EU = new Set(['AF', 'DZ', 'AO', 'BO', 'VG', 'CM', 'CI', 'KP', 'CD', 'HT', 'IR', 'KE', 'LA', 'LB', 'MC', 'MM', 'NA', 'NP', 'RU', 'SS', 'SY', 'TT', 'VU', 'VE', 'VN', 'YE']);
export const EU_ADD = new Set(['IQ', 'KW', 'PG']);
export const EU_REMOVE = new Set(['DZ', 'CI', 'CD', 'MC', 'NA']);

/** The strongest rating a country has: 3 FATF countermeasures, 2 FATF call for action (EDD), 1 FATF grey or EU list, 0 none. */
export function riskLevel(cc: string): 0 | 1 | 2 | 3 {
  if (CALL[cc] === 'countermeasures') return 3;
  if (CALL[cc]) return 2;
  return GREY.has(cc) || EU.has(cc) ? 1 : 0;
}

/** The lists a country is on, in plain words, each with its source. */
export function riskEntries(cc: string): { list: RiskList; text: string }[] {
  const out: { list: RiskList; text: string }[] = [];
  if (CALL[cc]) out.push({ list: FATF_CALL, text: CALL[cc] === 'countermeasures' ? 'FATF call for action: countermeasures' : 'FATF call for action: enhanced due diligence' });
  if (GREY.has(cc)) out.push({ list: FATF_GREY, text: 'FATF increased monitoring (grey list)' });
  if (EU.has(cc)) out.push({ list: EU_HIGH_RISK, text: 'EU high-risk third country' });
  if (EU_ADD.has(cc)) out.push({ list: EU_PENDING, text: 'EU high-risk listing adopted, not yet in force' });
  if (EU_REMOVE.has(cc)) out.push({ list: EU_PENDING, text: 'EU removal adopted, not yet in force' });
  return out;
}

export const RISK_LISTS = [FATF_CALL, FATF_GREY, EU_HIGH_RISK, EU_PENDING];
