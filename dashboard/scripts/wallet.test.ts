// The dashboard's wallet formats must name the same chains as sieve-core's CryptoAddresses.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { looksLikeWalletAddress, walletFormat } from '../src/data/wallet.ts';

const NANO = 'nano_3t6k35gi95xu6tergt6p69ck76ogmitsa8mnijtpxm9fkcm736xtoncuohr3';

test('a Nano address is Nano, with its explorer page', () => {
  assert.deepEqual(walletFormat(NANO), {
    chain: 'Nano',
    explorer: `https://nanexplorer.com/nano/account/${NANO}`,
  });
  assert.equal(walletFormat(NANO.replace('nano_', 'xrb_'))?.chain, 'Nano');
  assert.equal(looksLikeWalletAddress(NANO), true);
});

test('a malformed Nano address has no format', () => {
  assert.equal(walletFormat(NANO.slice(0, -1)), undefined);
  assert.equal(walletFormat(`${NANO.slice(0, -1)}l`), undefined);
});

test('the existing formats are unchanged', () => {
  assert.equal(walletFormat('15soXrE3NJBMkkQhrccXonTT9bpjpPvE67')?.chain, 'Bitcoin');
  assert.equal(walletFormat('TAHEHY7wQncEfQc9gJq5RWX8RfCrvuNbTC')?.chain, 'Tron');
  assert.equal(walletFormat('John Smith'), undefined);
});
