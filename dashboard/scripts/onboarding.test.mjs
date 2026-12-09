// Tests for the onboarding document readers (MRZ and AAMVA barcode). Node strips the types.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { checkDigit, findMrz } from '../src/onboarding/mrz.ts';
import { parseAamva } from '../src/onboarding/aamva.ts';

// ICAO Doc 9303 specimens
const TD3 = 'P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<\nL898902C36UTO7408122F1204159ZE184226B<<<<<10';
const TD1 = 'I<UTOD231458907<<<<<<<<<<<<<<<\n7408122F1204159UTO<<<<<<<<<<<6\nERIKSSON<<ANNA<MARIA<<<<<<<<<<';
const TD2 = 'I<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<\nD231458907UTO7408122F1204159<<<<<<<6';

test('check digits follow ICAO 9303', () => {
  assert.equal(checkDigit('L898902C3'), 6);
  assert.equal(checkDigit('740812'), 2);
  assert.equal(checkDigit('120415'), 9);
});

test('reads a passport MRZ', () => {
  const r = findMrz(TD3);
  assert.ok(r);
  assert.equal(r.format, 'TD3');
  assert.equal(r.surname, 'ERIKSSON');
  assert.equal(r.givenNames, 'ANNA MARIA');
  assert.equal(r.documentNumber, 'L898902C3');
  assert.equal(r.nationality, 'UTO');
  assert.equal(r.dateOfBirth, '1974-08-12');
  assert.equal(r.expiryDate, '2012-04-15');
  assert.equal(r.sex, 'F');
  assert.equal(r.valid, true, JSON.stringify(r.checks));
});

test('reads ID card MRZs', () => {
  for (const [text, format] of [[TD1, 'TD1'], [TD2, 'TD2']]) {
    const r = findMrz(text);
    assert.ok(r);
    assert.equal(r.format, format);
    assert.equal(r.documentNumber, 'D23145890');
    assert.equal(r.surname, 'ERIKSSON');
    assert.equal(r.valid, true, format + ' ' + JSON.stringify(r.checks));
  }
});

test('undoes OCR confusions in number fields and tolerates noise lines', () => {
  const noisy = 'PASSPORT\nsome text\nP<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<\nL898902C36UTO74O8122F12O4159ZE184226B<<<<<1O';
  const r = findMrz(noisy);
  assert.ok(r);
  assert.equal(r.dateOfBirth, '1974-08-12');
  assert.equal(r.valid, true, JSON.stringify(r.checks));
});

test('flags a wrong check digit', () => {
  const r = findMrz(TD3.replace('7408122F', '7408123F'));
  assert.ok(r);
  assert.equal(r.valid, false);
  assert.deepEqual(r.checks.filter(c => !c.ok).map(c => c.field).sort(), ['composite', 'date of birth']);
});

test('maps nationality to ISO alpha-2', () => {
  const fra = 'P<FRAERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<\nL898902C36FRA7408122F1204159ZE184226B<<<<<10';
  assert.equal(findMrz(fra)?.nationalityIso, 'FR');
  assert.equal(findMrz(TD3)?.nationalityIso, undefined);
});

test('reads an AAMVA driving licence barcode', () => {
  const data = '@\n\x1e\rANSI 636014090002DL00410278ZC03190008DLDAQD1234567\nDCSPUBLIC\nDACJOHN\nDADQUINCY\nDBB01311970\nDBA01312030\nDBC1\nDAG123 MAIN ST\nDAISACRAMENTO\nDAJCA\nDCGUSA\n\r';
  const r = parseAamva(data);
  assert.ok(r);
  assert.equal(r.surname, 'PUBLIC');
  assert.equal(r.givenNames, 'JOHN QUINCY');
  assert.equal(r.documentNumber, 'D1234567');
  assert.equal(r.dateOfBirth, '1970-01-31');
  assert.equal(r.expiryDate, '2030-01-31');
  assert.equal(r.sex, 'M');
  assert.equal(r.country, 'US');
  assert.equal(r.address, '123 MAIN ST, SACRAMENTO, CA');
});
