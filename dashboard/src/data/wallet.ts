/**
 * Crypto wallet address formats, as sieve-core's CryptoAddresses knows them: which chain an address
 * looks like, and a public block explorer page for it. The format is a hint, not a fact about the
 * wallet: an Ethereum-style address is valid on every EVM chain.
 */
const B58 = '[1-9A-HJ-NP-Za-km-z]';

const FORMATS: [RegExp, string, (a: string) => string][] = [
  [/^0x[0-9a-fA-F]{40}$/, 'EVM (Ethereum, BSC, Polygon and others)', a => `https://etherscan.io/address/${a}`],
  [/^bc1[ac-hj-np-z02-9]{6,90}$/i, 'Bitcoin', a => `https://mempool.space/address/${a}`],
  [new RegExp(`^[13]${B58}{25,34}$`), 'Bitcoin', a => `https://mempool.space/address/${a}`],
  [new RegExp(`^T${B58}{33}$`), 'Tron', a => `https://tronscan.org/#/address/${a}`],
  [/^ltc1[ac-hj-np-z02-9]{6,90}$/i, 'Litecoin', a => `https://litecoinspace.org/address/${a}`],
  [new RegExp(`^[LM]${B58}{26,33}$`), 'Litecoin', a => `https://litecoinspace.org/address/${a}`],
  [new RegExp(`^D${B58}{33}$`), 'Dogecoin', a => `https://blockchair.com/dogecoin/address/${a}`],
  [new RegExp(`^r${B58}{24,34}$`), 'XRP Ledger', a => `https://xrpscan.com/account/${a}`],
  [/^(?:nano|xrb)_[13][13-9a-km-uw-z]{59}$/, 'Nano', a => `https://nanexplorer.com/nano/account/${a}`],
];

/** The address part of a value, without an exchange tag such as "(Address tag 123)". */
export const bareAddress = (v: string) => v.replace(/\s*\(.*$/, '').trim();

/** The chain an address looks like, or undefined for an exchange account number or an unknown format. */
export function walletFormat(v: string): { chain: string; explorer: string } | undefined {
  const a = bareAddress(v);
  const f = FORMATS.find(([re]) => re.test(a));
  return f && { chain: f[1], explorer: f[2](a) };
}

/** Whether a search term has the format of a wallet address rather than a name. */
export function looksLikeWalletAddress(q: string): boolean {
  const s = q.trim();
  return !!s && !/\s/.test(s) && !!walletFormat(s);
}
