import { test } from 'node:test';
import assert from 'node:assert/strict';
import { dobRule, idRule, genderRule, rules, ruleVerdict, caseText } from '../src/second-opinion/case.ts';

test('date of birth: a year-only record agrees with a full date in that year, a different date differs', () => {
  assert.equal(dobRule(['1968-03-14'], ['1968']).outcome, 'agree');
  assert.equal(dobRule(['1968-03-14'], ['1968-03-15']).outcome, 'differ');
  assert.equal(dobRule([], ['1968']).outcome, 'unknown');
});

test('ID numbers agree regardless of spacing; different numbers never clear', () => {
  assert.equal(idRule(['AB 12-3456'], ['ab123456']).outcome, 'agree');
  assert.equal(idRule(['X99999'], ['ab123456']).outcome, 'unknown');
});

test('the rules lean: an ID agreeing wins, a differing date of birth points away, nothing given stays open', () => {
  const c = { name: 'Viktor Dubrovin', datesOfBirth: ['1970-01-01'], identifiers: [] };
  const r = { name: 'Viktor Anatolyevich Dubrovin', list: 'OFAC SDN', datesOfBirth: ['1968-03-14'], identifiers: ['721934567'] };
  assert.equal(ruleVerdict(rules(c, r)).lean, 'different');
  assert.equal(ruleVerdict(rules({ ...c, identifiers: ['721 934 567'] }, r)).lean, 'same');
  assert.equal(ruleVerdict(rules({ name: 'V. Dubrovin' }, { name: 'Viktor Dubrovin', list: 'X' })).lean, 'open');
  assert.equal(genderRule('M', 'FEMALE').outcome, 'differ');
});

test('the case text carries both sides and the fixed rule checks', () => {
  const c = { name: 'Anna Keller', datesOfBirth: ['1984-05-02'], countries: ['DE'] };
  const r = { name: 'Anna Keler', list: 'EU', datesOfBirth: ['1984'], programs: ['RUSSIA'] };
  const t = caseText(c, r, rules(c, r));
  assert.match(t, /CUSTOMER\nName: Anna Keller/);
  assert.match(t, /LIST RECORD \(EU\)/);
  assert.match(t, /- date of birth: agree/);
});
