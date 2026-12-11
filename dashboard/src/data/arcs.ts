// Association arcs for the Sanctions watch: links between listed parties (relations.json) summed per pair of countries.
// No value imports, so the node tests can load it.
import type { RawRelations, RelType } from './relations';

const REL_TYPES: RelType[] = ['OWNERSHIP', 'DIRECTORSHIP', 'FAMILY', 'ASSOCIATE', 'LINKED'];

/** The links between parties placed in two different countries, by kind. a < b. */
export interface Arc { a: string; b: string; n: number; by: Partial<Record<RelType, number>> }

const kind = (r: string): RelType => ((REL_TYPES as string[]).includes(r) ? (r as RelType) : 'LINKED');

/**
 * Sums the links whose two ends are placed in different countries (nationality, else address, else flag),
 * per pair of countries. A link stated by several lists, or both ways, counts once.
 */
export function arcsOf(raw: RawRelations): Arc[] {
  const home = raw.home ?? {};
  const seen = new Set<string>();
  const by = new Map<string, Arc>();
  for (const e of raw.edges ?? []) {
    const x = home[e.f], y = home[e.t];
    if (!x || !y || x === y) continue;
    const t = kind(e.r);
    const id = (e.f < e.t ? e.f + '|' + e.t : e.t + '|' + e.f) + '|' + t;
    if (seen.has(id)) continue;
    seen.add(id);
    const [a, b] = x < y ? [x, y] : [y, x], k = a + '|' + b;
    let arc = by.get(k);
    if (!arc) by.set(k, (arc = { a, b, n: 0, by: {} }));
    arc.n++;
    arc.by[t] = (arc.by[t] ?? 0) + 1;
  }
  return [...by.values()].sort((p, q) => q.n - p.n);
}

/** Only the given kinds, recounted. */
export function arcsOfKinds(arcs: Arc[], kinds: ReadonlySet<RelType>): Arc[] {
  return arcs.map(a => ({ ...a, n: Object.entries(a.by).reduce((s, [t, n]) => s + (kinds.has(t as RelType) ? n! : 0), 0) }))
    .filter(a => a.n > 0).sort((p, q) => q.n - p.n);
}

/** Owners, managers and other parties of listed vessels in one country, linked to vessels flying another country's flag. */
export interface FlagArc { from: string; to: string; n: number }

/**
 * Lines from the country of a vessel's owner, manager or other linked party to the flag the vessel flies,
 * counted once per party and vessel. A party in the flag's own country draws no line.
 */
export function flagArcsOf(raw: RawRelations): FlagArc[] {
  const home = raw.home ?? {}, flags = raw.flags ?? {};
  const seen = new Set<string>();
  const by = new Map<string, FlagArc>();
  for (const e of raw.edges ?? []) {
    for (const [v, p] of [[e.t, e.f], [e.f, e.t]]) {
      const flag = flags[v], at = home[p];
      if (!flag || !at || flags[p] || at === flag) continue;
      const id = p + '|' + v;
      if (seen.has(id)) continue;
      seen.add(id);
      const k = at + '>' + flag;
      let arc = by.get(k);
      if (!arc) by.set(k, (arc = { from: at, to: flag, n: 0 }));
      arc.n++;
    }
  }
  return [...by.values()].sort((x, y) => y.n - x.n);
}
