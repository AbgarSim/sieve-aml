// Maritime places for the Sanctions watch: shipping chokepoints, and sea areas official advisories name
// for ship-to-ship transfers used to hide sanctioned cargo. Kept by hand, each with its source.

export interface Place { id: string; name: string; lon: number; lat: number; note: string; source: { name: string; url: string; asOf: string } }

const EIA = { name: 'US Energy Information Administration, World oil transit chokepoints', url: 'https://www.eia.gov/international/analysis/special-topics/World_Oil_Transit_Chokepoints', asOf: '2026-12-11' };

export const CHOKEPOINTS: Place[] = [
  { id: 'hormuz', name: 'Strait of Hormuz', lon: 56.4, lat: 26.5, note: 'Exit for Gulf oil, including Iranian exports.', source: EIA },
  { id: 'bab-el-mandeb', name: 'Bab el-Mandeb', lon: 43.4, lat: 12.6, note: 'Between the Red Sea and the Gulf of Aden.', source: EIA },
  { id: 'suez', name: 'Suez Canal and SUMED pipeline', lon: 32.35, lat: 30.5, note: 'Link between the Mediterranean and the Red Sea.', source: EIA },
  { id: 'turkish-straits', name: 'Turkish Straits (Bosporus)', lon: 29.05, lat: 41.1, note: 'Exit from the Black Sea, used by tankers from Novorossiysk.', source: EIA },
  { id: 'danish-straits', name: 'Danish Straits', lon: 11.0, lat: 55.5, note: 'Exit from the Baltic, used by tankers from Primorsk and Ust-Luga.', source: EIA },
  { id: 'malacca', name: 'Strait of Malacca', lon: 100.9, lat: 2.6, note: 'Main route from the Indian Ocean to East Asia.', source: EIA },
  { id: 'panama', name: 'Panama Canal', lon: -79.7, lat: 9.1, note: 'Link between the Atlantic and the Pacific.', source: EIA },
  { id: 'gibraltar', name: 'Strait of Gibraltar', lon: -5.6, lat: 35.95, note: 'Entry to the Mediterranean from the Atlantic.', source: EIA },
  { id: 'good-hope', name: 'Cape of Good Hope', lon: 18.5, lat: -34.4, note: 'Route around Africa when the Red Sea is avoided.', source: EIA },
];

export const STS_AREAS: Place[] = [
  {
    id: 'sg-my-opl', name: 'Outer port limits of Malaysia and Singapore', lon: 104.5, lat: 1.35,
    note: 'Named as a high-risk area for ship-to-ship transfers of Iranian oil, with transfers near Nipa in Indonesia\'s Riau Islands and near China.',
    source: { name: 'OFAC, guidance for shipping and maritime stakeholders on Iranian oil sanctions evasion', url: 'https://ofac.treasury.gov/media/934236/download', asOf: '2025-04-16' },
  },
  {
    id: 'korea-waters', name: 'Waters around the Korean peninsula', lon: 124.0, lat: 33.5,
    note: 'Where North Korea-related ship-to-ship transfers of oil and coal take place.',
    source: { name: 'OFAC, State and US Coast Guard, sanctions risks related to North Korea\'s shipping practices', url: 'https://ofac.treasury.gov/system/files/126/dprk_vessel_advisory_02232018.pdf', asOf: '2018-02-23' },
  },
  {
    id: 'greece-cyprus', name: 'International waters near Greece and Cyprus', lon: 24.0, lat: 35.6,
    note: 'Ship-to-ship transfers of Russian oil reported by Ukraine\'s defence intelligence.',
    source: { name: 'Defence Intelligence of Ukraine (War&Sanctions)', url: 'https://gur.gov.ua/en/content/warsanctions-rosiia-zdiisniuie-nezakonnu-perevalku-nafty-u-vidkrytomu-mori-poblyzu-hretsii', asOf: '2025-06-16' },
  },
];
