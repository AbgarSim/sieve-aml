// Ownership exposure: companies that sanctioned parties own, as the lists' ownership links state it.
// Under OFAC's 50 percent rule (and the EU and UK ownership and control tests) a company owned 50%
// or more, in aggregate, by blocked persons is itself blocked, even when no list names it.
import type { Index } from './search';
import type { Graph } from './relations';

export interface Exposed {
  /** Group key of the owned company. */
  key: string;
  /** Share held by sanctioned owners, summed over the links that state one. */
  share: number;
  /** Sanctioned owners whose share no list states. */
  unknown: number;
  /** Sanctioned owners, by group key. */
  owners: string[];
  /** True when the company is sanctioned itself; false is the case the ownership rules are about. */
  listed: boolean;
  country?: string;
}

const sanctioned = (ix: Index, group: string) => (ix.byGroup.get(group) ?? []).some(i => ix.entries[i].topics.includes('SANCTION'));

/** Every company with at least one sanctioned owner, most exposed first. */
export function exposureOf(ix: Index, g: Graph): Exposed[] {
  const out = new Map<string, Exposed>();
  g.links.forEach(links => {
    for (const l of links) {
      if (l.type !== 'OWNERSHIP' || l.end) continue;
      if (!sanctioned(ix, l.a)) continue;
      let x = out.get(l.b);
      if (!x) {
        const first = ix.byGroup.get(l.b)?.[0];
        out.set(l.b, (x = { key: l.b, share: 0, unknown: 0, owners: [], listed: sanctioned(ix, l.b), country: g.home.get(l.b) ?? (first != null ? ix.entries[first].countries[0] : undefined) }));
      }
      if (x.owners.includes(l.a)) continue; // the same link is held under both ends
      x.owners.push(l.a);
      if (l.share != null) x.share = Math.min(100, x.share + l.share); else x.unknown++;
    }
  });
  return [...out.values()].sort((a, b) => Number(a.listed) - Number(b.listed) || b.share - a.share || b.unknown - a.unknown);
}

/** Owned 50% or more by sanctioned parties, as far as the lists state shares. */
export const atLeastHalf = (x: Exposed) => x.share >= 50;
