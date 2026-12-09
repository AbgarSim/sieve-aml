// Reads the machine-readable zone (MRZ) of passports and ID cards, as ICAO Doc 9303 lays it out:
// TD3 (passports, 2 lines of 44), TD2 (2 of 36) and TD1 (ID cards, 3 of 30). Every field with a
// check digit is verified, and common OCR confusions (O for 0, I for 1...) are undone where the
// field type makes the right character certain. No imports, so node --test can load this file.

export type MrzFormat = 'TD1' | 'TD2' | 'TD3';

export interface MrzCheck { field: string; ok: boolean }

export interface MrzResult {
  format: MrzFormat;
  /** Document type code, such as P for passport, I or ID for identity card. */
  documentType: string;
  /** Issuing state, ICAO three-letter code. */
  issuer: string;
  surname: string;
  givenNames: string;
  documentNumber: string;
  /** Nationality, ICAO three-letter code, and ISO alpha-2 when it maps to one. */
  nationality: string;
  nationalityIso?: string;
  issuerIso?: string;
  /** YYYY-MM-DD; the century is inferred. */
  dateOfBirth?: string;
  expiryDate?: string;
  sex?: 'M' | 'F' | 'O';
  optional: string;
  checks: MrzCheck[];
  /** True when every check digit agrees. */
  valid: boolean;
  /** The lines as read, after cleaning. */
  lines: string[];
}

const LENGTH: Record<MrzFormat, [number, number]> = { TD1: [3, 30], TD2: [2, 36], TD3: [2, 44] };

/** ICAO 9303 check digit: weights 7, 3, 1; digits as themselves, A-Z as 10-35, filler as 0. */
export function checkDigit(s: string): number {
  const w = [7, 3, 1];
  let sum = 0;
  for (let i = 0; i < s.length; i++) {
    const c = s.charCodeAt(i);
    const v = c >= 48 && c <= 57 ? c - 48 : c >= 65 && c <= 90 ? c - 55 : 0;
    sum += v * w[i % 3];
  }
  return sum % 10;
}

const TO_DIGIT: Record<string, string> = { O: '0', Q: '0', D: '0', U: '0', I: '1', L: '1', T: '1', Z: '2', B: '8', S: '5', G: '6', A: '4' };
const TO_LETTER: Record<string, string> = { '0': 'O', '1': 'I', '2': 'Z', '5': 'S', '8': 'B', '6': 'G', '4': 'A' };
const digits = (s: string) => s.replace(/[^0-9<]/g, c => TO_DIGIT[c] ?? c);
const letters = (s: string) => s.replace(/[0-9]/g, c => TO_LETTER[c] ?? c);

/** Cleans OCR text into candidate MRZ lines: upper case, no spaces, other marks read as filler. */
export function cleanLines(text: string): string[] {
  return text.split(/\r?\n/)
    .map(l => l.toUpperCase().replace(/\s+/g, '').replace(/[«‹(\[{]/g, '<').replace(/[^A-Z0-9<]/g, ''))
    .filter(l => l.length >= 25 && (l.includes('<') || /^[A-Z0-9]{25,}$/.test(l)));
}

/** Finds and parses an MRZ in OCR text, or in already split lines; undefined when none is found. */
export function findMrz(text: string): MrzResult | undefined {
  const lines = cleanLines(text);
  let best: MrzResult | undefined;
  const consider = (r: MrzResult | undefined) => {
    if (!r) return;
    const score = (x: MrzResult) => x.checks.filter(c => c.ok).length * 10 - x.checks.length + (x.valid ? 100 : 0);
    if (!best || score(r) > score(best)) best = r;
  };
  for (const f of ['TD3', 'TD2', 'TD1'] as MrzFormat[]) {
    const [n, len] = LENGTH[f];
    for (let i = 0; i + n <= lines.length; i++) {
      const group = lines.slice(i, i + n);
      // Allow OCR to drop or add a few characters; fillers at the end are padded or trimmed
      if (group.every(l => Math.abs(l.length - len) <= 3)) consider(parse(group.map(l => fit(l, len)), f));
    }
  }
  return best;
}

const fit = (l: string, len: number) => (l.length >= len ? l.slice(0, len) : l + '<'.repeat(len - l.length));

/** Parses lines of a known format; they must already have the format's length. */
export function parse(lines: string[], format: MrzFormat): MrzResult | undefined {
  const [n, len] = LENGTH[format];
  if (lines.length !== n || lines.some(l => l.length !== len)) return undefined;
  const checks: MrzCheck[] = [];
  const check = (field: string, value: string, digit: string) => { checks.push({ field, ok: digit === '<' ? /^<*$/.test(value) : checkDigit(value) === +digit }); };
  const cd = (c: string) => digits(c);
  let documentType: string, issuer: string, names: string, docField: string, docCd: string, nat: string, dob: string, dobCd: string, sex: string, exp: string, expCd: string, optional: string, composite: string, compositeCd: string;
  if (format === 'TD3' || format === 'TD2') {
    const [a, b] = lines;
    documentType = a.slice(0, 2); issuer = letters(a.slice(2, 5)); names = letters(a.slice(5));
    docField = b.slice(0, 9); docCd = cd(b[9]); nat = letters(b.slice(10, 13)); dob = digits(b.slice(13, 19)); dobCd = cd(b[19]); sex = b[20]; exp = digits(b.slice(21, 27)); expCd = cd(b[27]);
    const head = docField + docCd + dob + dobCd + exp + expCd;
    if (format === 'TD3') {
      optional = b.slice(28, 42); const optCd = cd(b[42]); compositeCd = cd(b[43]);
      if (optCd !== '<' || /[^<]/.test(optional)) check('personal number', optional, optCd);
      composite = head + optional + optCd;
    } else { optional = b.slice(28, 35); compositeCd = cd(b[35]); composite = head + optional; }
  } else {
    const [a, b, c] = lines;
    documentType = a.slice(0, 2); issuer = letters(a.slice(2, 5)); docField = a.slice(5, 14); docCd = cd(a[14]);
    dob = digits(b.slice(0, 6)); dobCd = cd(b[6]); sex = b[7]; exp = digits(b.slice(8, 14)); expCd = cd(b[14]); nat = letters(b.slice(15, 18)); compositeCd = cd(b[29]);
    optional = a.slice(15, 30) + b.slice(18, 29);
    names = letters(c);
    composite = a.slice(5, 14) + docCd + a.slice(15, 30) + dob + dobCd + exp + expCd + b.slice(18, 29);
    // A document number longer than 9 continues in the optional field; its check digit ends that part
    if (docCd === '<') { const rest = a.slice(15, 30), end = rest.indexOf('<'); if (end > 0) { docField += rest.slice(0, end - 1); docCd = cd(rest[end - 1]); } }
  }
  check('document number', docField, docCd);
  check('date of birth', dob, dobCd);
  check('expiry date', exp, expCd);
  check('composite', composite, compositeCd);
  const docNo = docField.replace(/</g, '');
  const [surname, given = ''] = names.split('<<');
  const name = (s: string) => s.replace(/<+/g, ' ').trim();
  const s = sex === 'M' || sex === 'F' ? sex : sex === 'X' || sex === '<' ? 'O' : undefined;
  return {
    format, documentType: documentType.replace(/</g, ''), issuer: issuer.replace(/</g, ''), surname: name(surname), givenNames: name(given),
    documentNumber: docNo, nationality: nat.replace(/</g, ''), nationalityIso: alpha2(nat), issuerIso: alpha2(issuer),
    dateOfBirth: date(dob, false), expiryDate: date(exp, true), sex: s, optional: optional.replace(/<+/g, ' ').trim(),
    checks, valid: checks.every(c => c.ok), lines,
  };
}

/** YYMMDD to YYYY-MM-DD. Birth dates take the latest century not in the future; expiry dates are this century. */
function date(v: string, expiry: boolean): string | undefined {
  if (!/^\d{6}$/.test(v)) return undefined;
  const yy = +v.slice(0, 2), mm = +v.slice(2, 4), dd = +v.slice(4, 6);
  if (mm < 1 || mm > 12 || dd < 1 || dd > 31) return undefined;
  const now = new Date().getUTCFullYear() % 100;
  const year = expiry ? (yy >= 70 ? 1900 : 2000) + yy : (yy > now ? 1900 : 2000) + yy;
  return `${year}-${v.slice(2, 4)}-${v.slice(4, 6)}`;
}

// ISO 3166-1 alpha-3 to alpha-2, packed as 5-character pairs (data from i18n-iso-countries, MIT)
const PACKED = 'ABWAWAFGAFAGOAOAIAAIALAAXALBALANDADAREAEARGARARMAMASMASATAAQATFTFATGAGAUSAUAUTATAZEAZBDIBIBELBEBENBJBESBQBFABFBGDBDBGRBGBHRBHBHSBSBIHBABLMBLBLRBYBLZBZBMUBMBOLBOBRABRBRBBBBRNBNBTNBTBVTBVBWABWCAFCFCANCACCKCCCHECHCHLCLCHNCNCIVCICMRCMCODCDCOGCGCOKCKCOLCOCOMKMCPVCVCRICRCUBCUCUWCWCXRCXCYMKYCYPCYCZECZDEUDEDJIDJDMADMDNKDKDOMDODZADZECUECEGYEGERIERESHEHESPESESTEEETHETFINFIFJIFJFLKFKFRAFRFROFOFSMFMGABGAGBRGBGEOGEGGYGGGHAGHGIBGIGINGNGLPGPGMBGMGNBGWGNQGQGRCGRGRDGDGRLGLGTMGTGUFGFGUMGUGUYGYHKGHKHMDHMHNDHNHRVHRHTIHTHUNHUIDNIDIMNIMINDINIOTIOIRLIEIRNIRIRQIQISLISISRILITAITJAMJMJEYJEJORJOJPNJPKAZKZKENKEKGZKGKHMKHKIRKIKNAKNKORKRKWTKWLAOLALBNLBLBRLRLBYLYLCALCLIELILKALKLSOLSLTULTLUXLULVALVMACMOMAFMFMARMAMCOMCMDAMDMDGMGMDVMVMEXMXMHLMHMKDMKMLIMLMLTMTMMRMMMNEMEMNGMNMNPMPMOZMZMRTMRMSRMSMTQMQMUSMUMWIMWMYSMYMYTYTNAMNANCLNCNERNENFKNFNGANGNICNINIUNUNLDNLNORNONPLNPNRUNRNZLNZOMNOMPAKPKPANPAPCNPNPERPEPHLPHPLWPWPNGPGPOLPLPRIPRPRKKPPRTPTPRYPYPSEPSPYFPFQATQAREUREROURORUSRURWARWSAUSASDNSDSENSNSGPSGSGSGSSHNSHSJMSJSLBSBSLESLSLVSVSMRSMSOMSOSPMPMSRBRSSSDSSSTPSTSURSRSVKSKSVNSISWESESWZSZSXMSXSYCSCSYRSYTCATCTCDTDTGOTGTHATHTJKTJTKLTKTKMTMTLSTLTONTOTTOTTTUNTNTURTRTUVTVTWNTWTZATZUGAUGUKRUAUMIUMURYUYUSAUSUZBUZVATVAVCTVCVENVEVGBVGVIRVIVNMVNVUTVUWLFWFWSMWSXKKXKYEMYEZAFZAZMBZMZWEZW';
const A3: Record<string, string> = { D: 'DE', GBD: 'GB', GBN: 'GB', GBO: 'GB', GBP: 'GB', GBS: 'GB', RKS: 'XK' };
for (let i = 0; i < PACKED.length; i += 5) A3[PACKED.slice(i, i + 3)] = PACKED.slice(i + 3, i + 5);

/** ISO alpha-2 for an ICAO three-letter code; undefined for codes such as UNO or XXA (stateless). */
export const alpha2 = (code: string) => A3[code.replace(/</g, '')];
