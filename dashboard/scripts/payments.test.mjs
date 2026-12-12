import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseMessage } from '../src/payments/index.ts';
import { EXAMPLES } from '../src/payments/examples.ts';
import { parseXml } from '../src/payments/xml.ts';

const ex = id => EXAMPLES.find(e => e.id === id).text;
const role = (m, r) => m.parties.find(p => p.role === r);

test('reads a pacs.008: amount, date, parties, agents and countries', () => {
  const [m] = parseMessage(ex('clean'));
  assert.equal(m.format, 'pacs.008');
  assert.equal(m.amount, 18450);
  assert.equal(m.currency, 'EUR');
  assert.equal(m.date, '2026-12-14');
  assert.equal(m.reference, '0f4a6d2e-7b1c-4f7e-9a3d-2c8e5b1f6a90');
  const d = role(m, 'debtor');
  assert.equal(d.name, 'Hollmann Werkzeugbau GmbH');
  assert.equal(d.type, 'company');
  assert.equal(d.country, 'DE');
  assert.equal(d.address, 'Industriestrasse 12, 70565 Stuttgart');
  assert.deepEqual(d.identifiers, ['LEI 5299000EXAMPLE000001']);
  assert.equal(d.account, 'DE89370400440532013000');
  assert.equal(role(m, 'creditorAgent').bic, 'BNPAFRPPXXX');
  assert.equal(role(m, 'creditorAgent').country, 'FR');
  assert.equal(role(m, 'creditorAgent').countryFrom, 'bic');
  assert.equal(m.remittance, 'Invoice 2026-0412 tooling parts');
  assert.deepEqual(m.warnings, []);
});

test('reads intermediary banks by name, BIC or address', () => {
  const [m] = parseMessage(ex('listed'));
  assert.equal(role(m, 'intermediaryAgent1').bic, 'MELIIRTH');
  assert.equal(role(m, 'intermediaryAgent1').country, 'IR');
  assert.equal(role(m, 'creditorAgent').name, 'Sovcombank');
  assert.equal(role(m, 'creditorAgent').country, 'RU');
});

test('reads an MT103 with a structured 50F ordering customer', () => {
  const [m] = parseMessage(ex('near'));
  assert.equal(m.format, 'MT103');
  assert.equal(m.reference, 'REF-2026-77311');
  assert.equal(m.amount, 25000);
  assert.equal(m.currency, 'GBP');
  assert.equal(m.date, '2026-12-14');
  const d = role(m, 'debtor');
  assert.equal(d.name, 'Peter Ivanov');
  assert.equal(d.type, 'person');
  assert.equal(d.dateOfBirth, '1971-03-02');
  assert.equal(d.placeOfBirth, 'Moscow, RU');
  assert.equal(d.country, 'GB');
  assert.equal(d.account, 'GB29NWBK60161331926819');
  const c = role(m, 'creditor');
  assert.equal(c.name, 'Ivan Petrov');
  assert.equal(c.address, 'Bahnhofstrasse 1, 8001 Zurich');
  assert.equal(c.country, 'CH');
  assert.equal(c.countryFrom, 'iban');
  assert.equal(role(m, 'creditorAgent').bic, 'EXAMCHZZ');
  assert.equal(role(m, 'instructedAgent'), undefined, 'the receiver is the payee bank, listed once');
  assert.equal(m.parties.length, 4);
  assert.equal(m.remittance, 'Family support');
});

test('reads MT103 fields without the blocks, options A and K', () => {
  const [m] = parseMessage(':20:X1\n:32A:261201USD1000,5\n:50K:/12345\nACME TRADING LTD\nPO BOX 1\nLIMASSOL\n:56A:MELIIRTH\n:59A:/998877\nBKCHCNBJ\n:70:/INV/77\n');
  assert.equal(m.amount, 1000.5);
  assert.equal(role(m, 'debtor').name, 'ACME TRADING LTD');
  assert.equal(role(m, 'debtor').address, 'PO BOX 1, LIMASSOL');
  assert.equal(role(m, 'intermediaryAgent1').bic, 'MELIIRTH');
  assert.equal(role(m, 'creditor').bic, 'BKCHCNBJ');
  assert.equal(role(m, 'creditor').country, 'CN');
});

test('says what is missing or wrong', () => {
  assert.throws(() => parseMessage(''), /Paste a message/);
  assert.throws(() => parseMessage('<Document><Foo/></Document>'), /Not a pacs.008/);
  assert.throws(() => parseXml('<a><b></a>'), /does not match/);
  const [m] = parseMessage(':20:X\n:32A:bad\n');
  assert.ok(m.warnings.some(w => /32A/.test(w)));
  assert.ok(m.warnings.some(w => /field 50/.test(w)));
});
