import { test } from 'node:test';
import assert from 'node:assert/strict';
import { countryOf, gazetteerOf, placeOf, placesOf } from './places.mjs';
import { fanOf } from '../src/lib/fan.ts';

// GeoNames dump rows: id, name, ascii, alternates, lat, lon, class, code, cc, cc2, admin1-4, population
const row = (name, alt, lat, lon, cc, pop) => [1, name, name, alt, lat, lon, 'P', 'PPL', cc, '', '', '', '', '', pop].join('\t');
const GAZ = gazetteerOf([
  row('Tehran', 'Teheran,Tehrān', 35.6944, 51.4215, 'IR', 7153309),
  row('Isfahan', 'Esfahan,Eşfahān', 32.6525, 51.6746, 'IR', 1547164),
  row('Kish', 'Kish Island', 26.5578, 54.0194, 'IR', 20922),
  row('Culiacán', 'Culiacan', 24.8021, -107.3942, 'MX', 808416),
  row('Sinaloa de Leyva', 'Sinaloa', 25.8235, -108.2208, 'MX', 4000),
  row('Moscow', 'Moskva', 55.7522, 37.6156, 'RU', 10381222),
  row('Saint Petersburg', 'St. Petersburg,Sankt-Peterburg', 59.9386, 30.3141, 'RU', 5351935),
  row('Hong Kong', 'Xianggang', 22.2783, 114.1747, 'HK', 7012738),
  row('Dubai', 'Dubayy', 25.0772, 55.3093, 'AE', 3790000),
].join('\n'));

test('address countries are normalised however the lists write them', () => {
  for (const s of ['IR', 'Iran', 'IRAN (ISLAMIC REPUBLIC OF)', 'Iran, Islamic Republic of']) assert.equal(countryOf(s), 'IR', s);
  assert.equal(countryOf('UAE'), 'AE');
  assert.equal(countryOf('DPRK'), 'KP');
  assert.equal(countryOf('Türkiye'), 'TR');
  assert.equal(countryOf('Russian Federation'), 'RU');
  assert.equal(countryOf('in'), null);
  assert.equal(countryOf(''), null);
});

test('the city field wins, then the largest place a part of the line names', () => {
  assert.equal(placeOf(GAZ, { city: 'Teheran', country: 'IRAN (ISLAMIC REPUBLIC OF)' })[1][0], 'Tehran');
  assert.equal(placeOf(GAZ, { fullAddress: 'Esfahan, Iran' })[1][0], 'Isfahan');
  // A state named like a village does not beat the city
  assert.equal(placeOf(GAZ, { fullAddress: 'Culiacán, Sinaloa, Mexico' })[1][0], 'Culiacán');
  // Street parts and postcodes are skipped
  assert.equal(placeOf(GAZ, { fullAddress: 'Rublevskoye sh. 42, Moscow, 121609, Russia' })[1][0], 'Moscow');
  assert.equal(placeOf(GAZ, { fullAddress: 'ul. Lenina 118, St. Petersburg, 190000, Russia' })[1][0], 'Saint Petersburg');
  assert.equal(placeOf(GAZ, { street: 'Free Zone Building 4, Kish Island', country: 'IR' })[1][0], 'Kish');
});

test('Hong Kong counts with China on the map; an address with no known city or country is counted or skipped', () => {
  const [cc, p] = placeOf(GAZ, { fullAddress: 'Hong Kong, China' });
  assert.equal(cc, 'CN'); assert.equal(p[0], 'Hong Kong');
  assert.deepEqual(placeOf(GAZ, { fullAddress: 'Somewhere, Iran' }), ['IR', null]);
  assert.equal(placeOf(GAZ, { fullAddress: 'Nowhere' }), null);
});

test('records fold into parties per city, people counted', () => {
  const e = (id, src, name, type, ...addresses) => ({ id, listSource: src, entityType: type, primaryName: { fullName: name }, addresses });
  const c = placesOf(GAZ, [[
    e('1', 'OFAC_SDN', 'Pars Trading Co', 'ENTITY', { city: 'Tehran', country: 'IR' }),
    e('9', 'UK_HMT', 'PARS TRADING CO.', 'ENTITY', { fullAddress: 'Tehran, Iran' }),
    e('2', 'OFAC_SDN', 'Ali Moradi', 'INDIVIDUAL', { city: 'Tehran', country: 'Iran' }, { city: 'Tehran', country: 'Iran' }),
    e('3', 'EU_CONSOLIDATED', 'Kish Shipping', 'ENTITY', { city: 'Kish', country: 'IR' }),
    e('4', 'OFAC_SDN', 'No City Ltd', 'ENTITY', { fullAddress: 'Somewhere, Iran' }),
    e('5', 'OFAC_SDN', 'No Address', 'ENTITY'),
  ]]).IR;
  assert.equal(c.records, 5); assert.equal(c.placed, 4);
  const [tehran, kish] = c.places;
  assert.equal(tehran[0], 'Tehran'); assert.equal(tehran[3], 2); assert.equal(tehran[4], 1);
  assert.deepEqual(tehran[5][0][2], [['OFAC_SDN', '1'], ['UK_HMT', '9']]);
  assert.equal(kish[0], 'Kish'); assert.equal(kish[3], 1);
});

test('a fan spreads any number of parties without two on one spot', () => {
  const pts = fanOf(60);
  assert.equal(pts.length, 60);
  for (let i = 0; i < pts.length; i++) for (let j = i + 1; j < pts.length; j++)
    assert.ok(Math.hypot(pts[i][0] - pts[j][0], pts[i][1] - pts[j][1]) > 5, `${i} ${j}`);
});
