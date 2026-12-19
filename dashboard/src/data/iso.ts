// ISO 3166-1 alpha-2 to numeric codes. The world map geometry (world-atlas) is keyed by numeric code.
const PACKED =
  'AD020AE784AF004AG028AI660AL008AM051AO024AQ010AR032AS016AT040AU036AW533AX248AZ031BA070BB052BD050BE056' +
  'BF854BG100BH048BI108BJ204BL652BM060BN096BO068BQ535BR076BS044BT064BV074BW072BY112BZ084CA124CC166CD180' +
  'CF140CG178CH756CI384CK184CL152CM120CN156CO170CR188CU192CV132CW531CX162CY196CZ203DE276DJ262DK208DM212' +
  'DO214DZ012EC218EE233EG818EH732ER232ES724ET231FI246FJ242FK238FM583FO234FR250GA266GB826GD308GE268GF254' +
  'GG831GH288GI292GL304GM270GN324GP312GQ226GR300GS239GT320GU316GW624GY328HK344HM334HN340HR191HT332HU348' +
  'ID360IE372IL376IM833IN356IO086IQ368IR364IS352IT380JE832JM388JO400JP392KE404KG417KH116KI296KM174KN659' +
  'KP408KR410KW414KY136KZ398LA418LB422LC662LI438LK144LR430LS426LT440LU442LV428LY434MA504MC492MD498ME499' +
  'MF663MG450MH584MK807ML466MM104MN496MO446MP580MQ474MR478MS500MT470MU480MV462MW454MX484MY458MZ508NA516' +
  'NC540NE562NF574NG566NI558NL528NO578NP524NR520NU570NZ554OM512PA591PE604PF258PG598PH608PK586PL616PM666' +
  'PN612PR630PS275PT620PW585PY600QA634RE638RO642RS688RU643RW646SA682SB090SC690SD729SE752SG702SH654SI705' +
  'SJ744SK703SL694SM674SN686SO706SR740SS728ST678SV222SX534SY760SZ748TC796TD148TF260TG768TH764TJ762TK772' +
  'TL626TM795TN788TO776TR792TT780TV798TW158TZ834UA804UG800UM581US840UY858UZ860VA336VC670VE862VG092VI850' +
  'VN704VU548WF876WS882XK983YE887YT175ZA710ZM894ZW716';

/** Numeric code by alpha-2 code, plus Kosovo, which has no numeric code. */
export const ISO_NUMERIC: Record<string, string> = { XK: 'XK' };
for (let i = 0; i < PACKED.length; i += 5) ISO_NUMERIC[PACKED.slice(i, i + 2)] = PACKED.slice(i + 2, i + 5);

/** Map features without a numeric id, keyed by their name in the geometry file. */
export const UNNUMBERED_FEATURES: Record<string, string> = { Kosovo: 'XK' };

/** EU member states, where every EU list applies. */
export const EU_MEMBERS = ['AT','BE','BG','HR','CY','CZ','DK','EE','FI','FR','DE','GR','HU','IE','IT','LV','LT','LU','MT','NL','PL','PT','RO','SK','SI','ES','SE'];

const displayNames = typeof Intl !== 'undefined' && 'DisplayNames' in Intl ? new Intl.DisplayNames(['en'], { type: 'region' }) : null;

/** English name of a country or jurisdiction code. */
export function countryName(code: string): string {
  const c = code.toUpperCase();
  if (c === 'EU') return 'European Union';
  if (c === 'UN') return 'United Nations';
  if (c === 'WB') return 'World Bank Group';
  if (c === 'IA') return 'Inter-American Development Bank';
  if (c === 'IP') return 'INTERPOL';
  if (c === 'AB') return 'Asian Development Bank';
  if (c === 'FB') return 'African Development Bank';
  if (c === 'EB') return 'European Bank for Reconstruction and Development';
  if (c === 'XP') return 'Paris MoU on Port State Control';
  if (c === 'XT') return 'Tokyo MoU on Port State Control';
  if (c === 'XB') return 'Black Sea MoU on Port State Control';
  if (c === 'WD') return 'Wikidata';
  if (c === 'LE') return 'Global Legal Entity Identifier Foundation';
  if (c === 'XK') return 'Kosovo';
  try { return displayNames?.of(c) ?? c; } catch { return c; }
}
