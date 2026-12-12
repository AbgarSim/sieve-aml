// The case a second opinion is asked about: the customer's facts, the list record's facts, and the checks a rule
// settles before any model is asked. Studies of models on sanctions alerts found they must not decide the date of
// birth or an ID number themselves and that their clearances need human review, so those checks are fixed here.

export interface Side { name: string; type?: string; aliases?: string[]; datesOfBirth?: string[]; placesOfBirth?: string[]; countries?: string[]; identifiers?: string[]; addresses?: string[]; gender?: string }
export interface RecordSide extends Side { list: string; programs?: string[]; topics?: string[]; listingReasons?: string[]; remarks?: string; listedDate?: string }
export type RuleOutcome = 'agree' | 'differ' | 'unknown';
export interface Rule { field: 'date of birth' | 'ID number' | 'country' | 'gender'; outcome: RuleOutcome; detail: string }

const digits = (s: string) => s.replace(/[^0-9A-Za-z]/g, '').toUpperCase();

/** A date of birth agrees when the year and every part both sides state are the same (a list may give only the year). */
export function dobRule(customer?: string[], record?: string[]): Rule {
  const c = (customer ?? []).filter(Boolean), r = (record ?? []).filter(Boolean);
  if (!c.length || !r.length) return { field: 'date of birth', outcome: 'unknown', detail: !c.length ? 'Not given for the customer' : 'The list does not state one' };
  const same = (a: string, b: string) => { const n = Math.min(a.length, b.length); return a.slice(0, n) === b.slice(0, n); };
  const hit = c.find(x => r.some(y => same(x, y)));
  return hit ? { field: 'date of birth', outcome: 'agree', detail: `${hit} agrees with ${r.join(', ')}` } : { field: 'date of birth', outcome: 'differ', detail: `${c.join(', ')} against ${r.join(', ')}` };
}

/** An ID number agrees when one side's number equals the other's, ignoring spaces and punctuation. */
export function idRule(customer?: string[], record?: string[]): Rule {
  const c = (customer ?? []).map(digits).filter(x => x.length >= 4), r = (record ?? []).map(digits).filter(x => x.length >= 4);
  if (!c.length || !r.length) return { field: 'ID number', outcome: 'unknown', detail: !c.length ? 'Not given for the customer' : 'The list does not state one' };
  const hit = c.find(x => r.includes(x));
  return hit ? { field: 'ID number', outcome: 'agree', detail: `${hit} is on the record` } : { field: 'ID number', outcome: 'unknown', detail: 'Different numbers: a person can hold several, so this does not clear' };
}

export function countryRule(customer?: string[], record?: string[]): Rule {
  const c = (customer ?? []).filter(Boolean), r = (record ?? []).filter(Boolean);
  if (!c.length || !r.length) return { field: 'country', outcome: 'unknown', detail: !c.length ? 'Not given for the customer' : 'The list does not state one' };
  const hit = c.find(x => r.includes(x));
  return hit ? { field: 'country', outcome: 'agree', detail: `${hit} is linked to the record` } : { field: 'country', outcome: 'unknown', detail: `${c.join(', ')} against ${r.join(', ')}: people move, so this does not clear` };
}

export function genderRule(customer?: string, record?: string): Rule {
  if (!customer || !record) return { field: 'gender', outcome: 'unknown', detail: !customer ? 'Not given for the customer' : 'The list does not state one' };
  return customer[0].toUpperCase() === record[0].toUpperCase() ? { field: 'gender', outcome: 'agree', detail: 'Same' } : { field: 'gender', outcome: 'differ', detail: `${customer} against ${record}` };
}

export function rules(c: Side, r: RecordSide): Rule[] {
  return [dobRule(c.datesOfBirth, r.datesOfBirth), idRule(c.identifiers, r.identifiers), countryRule(c.countries, r.countries), genderRule(c.gender, r.gender)];
}

/** What the rules alone say, before any model: a differing date of birth or gender points away, an agreeing ID number points to the record. */
export function ruleVerdict(rs: Rule[]): { lean: 'same' | 'different' | 'open'; text: string } {
  if (rs.some(r => r.field === 'ID number' && r.outcome === 'agree')) return { lean: 'same', text: 'An ID number agrees: treat as the listed party unless the list is wrong.' };
  const differ = rs.filter(r => r.outcome === 'differ');
  if (differ.length) return { lean: 'different', text: `The ${differ.map(r => r.field).join(' and ')} differ${differ.length === 1 ? 's' : ''}: by the rules, likely a namesake. A person confirms.` };
  if (rs.some(r => r.field === 'date of birth' && r.outcome === 'agree')) return { lean: 'same', text: 'Name and date of birth agree: treat as a likely match until shown otherwise.' };
  return { lean: 'open', text: 'The rules settle nothing here: the facts given are not enough to tell.' };
}

const line = (k: string, v?: string | string[]) => { const s = Array.isArray(v) ? v.filter(Boolean).join('; ') : v; return s ? `${k}: ${s}\n` : ''; };
const side = (s: Side) => line('Name', s.name) + line('Type', s.type) + line('Other names', s.aliases?.slice(0, 12)) + line('Dates of birth', s.datesOfBirth) + line('Places of birth', s.placesOfBirth) + line('Countries', s.countries) + line('ID numbers', s.identifiers) + line('Addresses', s.addresses?.slice(0, 4)) + line('Gender', s.gender);

/** The case as plain text for the model: both sides, and the rule outcomes it must take as given. */
export function caseText(c: Side, r: RecordSide, rs: Rule[]): string {
  return `CUSTOMER\n${side(c)}\nLIST RECORD (${r.list})\n${side(r)}${line('Programs', r.programs)}${line('Risk topics', r.topics)}${line('Listed', r.listedDate)}${line('Reasons for listing', r.listingReasons?.slice(0, 3))}${line('Remarks', r.remarks?.slice(0, 600))}\nRULE CHECKS (fixed, do not override)\n${rs.map(x => `- ${x.field}: ${x.outcome} (${x.detail})`).join('\n')}\n`;
}
