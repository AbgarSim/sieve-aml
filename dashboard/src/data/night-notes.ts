// Nights written before the change log noted list events (PR 91, 11 Dec 2026) count a list's first
// load, a list's partial download and the records coming back after it as ordinary listings and
// delistings. This fills in the same notes for those nights from history.json's per-list totals,
// with the rules the snapshot now applies: a list with no records the night before is a first
// load; a list that loses more than half its records (at least 100) is suspect; and records added
// to a list within 30 days of it being suspect count as restored, up to the number it lost.

export interface NoteNight {
  date: string; added: number; removed: number;
  bySource?: Record<string, [number, number, number]>;
  firstLoad?: Record<string, number>; restored?: number; suspect?: string[];
  /** True when the notes were inferred here rather than written by the snapshot. */
  inferred?: boolean;
}
export interface HistoryTotals { date: string; bySource?: Record<string, number> }

const SHARE = 0.5, MIN = 100, DAYS = 30;
const days = (a: string, b: string) => (Date.parse(a) - Date.parse(b)) / 86_400_000;

/** Nights oldest first in, the same nights out, with notes and an adjusted `added` where they were missing. */
export function inferNotes<N extends NoteNight>(nights: N[], history: HistoryTotals[]): N[] {
  const hist = [...history].filter(h => h.bySource).sort((a, b) => a.date.localeCompare(b.date));
  const lost: { source: string; date: string; left: number }[] = [];
  return [...nights].sort((a, b) => a.date.localeCompare(b.date)).map(n => {
    if (n.suspect || n.firstLoad || n.restored !== undefined || !n.bySource) {
      for (const s of n.suspect ?? []) lost.push({ source: s, date: n.date, left: n.bySource?.[s]?.[1] ?? 0 });
      return n;
    }
    let prev: Record<string, number> | undefined;
    for (const h of hist) { if (h.date < n.date) prev = h.bySource; else break; }
    if (!prev) return n;
    const firstLoad: Record<string, number> = {}, suspect: string[] = [];
    let restored = 0, skip = 0;
    for (const [s, [a, r]] of Object.entries(n.bySource)) {
      if (a > 0 && !prev[s]) { firstLoad[s] = a; skip += a; continue; }
      if (r >= MIN && prev[s] && r > SHARE * prev[s]) suspect.push(s);
      let got = 0;
      for (const l of lost) if (l.source === s && l.left > 0 && days(n.date, l.date) <= DAYS) {
        const back = Math.min(a - got, l.left);
        if (back <= 0) break;
        l.left -= back; got += back;
      }
      restored += got; skip += got;
    }
    for (const s of suspect) lost.push({ source: s, date: n.date, left: n.bySource[s][1] });
    if (!suspect.length && !Object.keys(firstLoad).length && !restored) return n;
    return { ...n, added: Math.max(0, n.added - skip), firstLoad: Object.keys(firstLoad).length ? firstLoad : undefined, suspect: suspect.length ? suspect : undefined, restored: restored || undefined, inferred: true };
  });
}
