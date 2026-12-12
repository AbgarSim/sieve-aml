import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseCsv, readCustomers, EXAMPLE_CSV } from '../src/rescreen/csv.ts';

test('parses quoted fields, doubled quotes, line breaks and semicolons', () => {
  assert.deepEqual(parseCsv('a;b\n"x;1";"he said ""hi"""\n"two\nlines";z\n'), [['a', 'b'], ['x;1', 'he said "hi"'], ['two\nlines', 'z']]);
  assert.deepEqual(parseCsv('﻿name\tcountry\r\nAnna\tDE\r\n'), [['name', 'country'], ['Anna', 'DE']]);
});

test('finds columns by name and infers companies from legal forms', () => {
  const r = readCustomers('Customer ID,Full Name,DOB,Nationality,Passport\n7,Anna Keller,31.12.1970,de,X123\n8,Acme Trading LLC,,US,\n9,,,,\n');
  assert.equal(r.customers.length, 2);
  assert.equal(r.skipped, 1);
  assert.deepEqual(r.customers[0], { ref: '7', type: 'person', name: 'Anna Keller', aliases: [], dateOfBirth: '1970-12-31', country: 'DE', identifiers: ['X123'], address: undefined });
  assert.equal(r.customers[1].type, 'company');
});

test('an explicit type wins, and a file without a name column is refused', () => {
  assert.equal(readCustomers('name,type\nNorth Star,company\n').customers[0].type, 'company');
  assert.equal(readCustomers('name,type\nAcme Ltd,individual\n').customers[0].type, 'person');
  assert.throws(() => readCustomers('id,country\n1,DE\n'), /No name column/);
});

test('the example file reads in full', () => {
  const r = readCustomers(EXAMPLE_CSV);
  assert.equal(r.customers.length, 8);
  assert.equal(r.customers.filter(c => c.type === 'company').length, 3);
});

test('a bare "id" column is the customer reference, not an ID number', () => {
  const [c] = readCustomers('id,name,id number\nC-1,Anna Keller,P123\n').customers;
  assert.equal(c.ref, 'C-1');
  assert.deepEqual(c.identifiers, ['P123']);
});
