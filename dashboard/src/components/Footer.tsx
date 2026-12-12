import { Link } from 'react-router-dom';
import { SIEVE } from '../data/snapshot';

/** Accounts the nightly post goes to, set at build time; a network without one is left out. */
const FOLLOW: [string, string | undefined][] = [
  ['Bluesky', import.meta.env?.VITE_BLUESKY_URL as string | undefined],
  ['Mastodon', import.meta.env?.VITE_MASTODON_URL as string | undefined],
  ['Telegram', import.meta.env?.VITE_TELEGRAM_URL as string | undefined],
];

export function Footer() {
  const S = SIEVE.snapshot;
  return (
    <footer className="ftr"><div className="wrap ftr-in">
      {S.commit && <a className="num" href={`https://github.com/AbgarSim/sieve-aml/commit/${S.commit}`} target="_blank" rel="noopener">commit {S.commit}</a>}<span>MIT licence</span>
      <a href="https://github.com/AbgarSim/sieve-aml" target="_blank" rel="noopener">GitHub</a><Link to="/downloads">Download the data</Link><Link to="/components">Component sheet</Link>
      <a href="feeds/all.xml">RSS</a>{FOLLOW.filter(([, u]) => u).map(([n, u]) => <a key={n} href={u} target="_blank" rel="me noopener">{n}</a>)}
      <span className="dis">Sieve is a screening tool, not legal advice. Official lists are authoritative.</span>
    </div></footer>
  );
}
