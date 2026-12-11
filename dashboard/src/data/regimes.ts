// Sanctions regimes, so one program can be followed across lists that each name it their own way:
// OFAC writes RUSSIA-EO14024 or UKRAINE-EO13662, the EU and UK write "Russia", the UN "DPRK (1718)".
// The patterns mirror SanctionsPrograms in sieve-ingest, which tags enforcement actions, notices
// and news the same way, plus the list codes those labels don't cover.

export interface Regime { id: string; label: string; cc?: string; re: RegExp }

const r = (id: string, label: string, re: RegExp, cc?: string): Regime => ({ id, label, re, cc });

export const REGIMES: Regime[] = [
  r('russia', 'Russia', /\bRussia|\bUKRAINE[- ]?(EO|TERRITORIAL|related|\/)|Ukraine[- ]?\/?[- ]?Russia|\bCrimea|\bRUSHAR|\bCAATSA - RUSSIA/i, 'RU'),
  r('belarus', 'Belarus', /\bBelarus/i, 'BY'),
  r('iran', 'Iran', /\bIran|\bIFSR\b|\bIRGC\b|\bISA\b/i, 'IR'),
  r('north-korea', 'North Korea', /North Korea|\bDPRK|\bNKSPEA\b|Democratic People.s Republic of Korea/i, 'KP'),
  r('syria', 'Syria', /\bSyria|\bCAESAR\b/i, 'SY'),
  r('cuba', 'Cuba', /\bCuba/i, 'CU'),
  r('venezuela', 'Venezuela', /\bVenezuela/i, 'VE'),
  r('burma', 'Burma', /\bBurm(a|ese)|\bMyanmar/i, 'MM'),
  r('south-sudan', 'South Sudan', /\bSouth Sudan/i, 'SS'),
  r('sudan', 'Sudan', /(?<!South[ -])\bSudan(?!.*South)/i, 'SD'),
  r('iraq', 'Iraq', /\bIraq/i, 'IQ'),
  r('libya', 'Libya', /\bLibya/i, 'LY'),
  r('yemen', 'Yemen', /\bYemen/i, 'YE'),
  r('afghanistan', 'Afghanistan', /\bAfghanistan|\bTaliban/i, 'AF'),
  r('lebanon', 'Lebanon', /\bLebanon/i, 'LB'),
  r('nicaragua', 'Nicaragua', /\bNicaragua/i, 'NI'),
  r('mali', 'Mali', /\bMali\b/i, 'ML'),
  r('somalia', 'Somalia', /\bSomali/i, 'SO'),
  r('dr-congo', 'DR Congo', /Democratic Republic of (the )?Congo|\bDRC\b/i, 'CD'),
  r('car', 'Central African Republic', /Central African Republic|\bCAR\b/, 'CF'),
  r('zimbabwe', 'Zimbabwe', /\bZimbabwe/i, 'ZW'),
  r('balkans', 'Western Balkans', /\bBalkans|\bYugoslavia|\bKosovo|\bSerbia/i, 'RS'),
  r('terrorism', 'Terrorism', /terroris|\bSDGT\b|\bSDT\b|\bFTO\b|\bISIL\b|Da.esh|Al-Qa.?ida|\b1267\b|\b1988\b|Hizballah|Hezbollah|\bHamas\b/i),
  r('proliferation', 'Proliferation', /proliferation|\bNPWMD\b|\bWMD\b|weapons of mass destruction/i),
  r('cyber', 'Cyber', /\bcyber/i),
  r('narcotics', 'Narcotics', /narcotic|kingpin|\bSDNTK?\b|ILLICIT-DRUGS|drug traffick/i),
  r('human-rights', 'Human rights', /Magnitsky|GLOMAG|human rights/i),
  r('crime', 'Transnational crime', /transnational crim|\bTCO\b/i),
];

export const REGIME_BY_ID: Record<string, Regime> = Object.fromEntries(REGIMES.map(x => [x.id, x]));

/** The regimes a set of program codes or labels names, without repeats. */
export function regimesOf(programs: readonly string[] | undefined): string[] {
  if (!programs?.length) return [];
  const out = new Set<string>();
  for (const p of programs) for (const g of REGIMES) if (g.re.test(p)) out.add(g.id);
  return [...out];
}
