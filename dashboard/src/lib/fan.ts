/** Positions of a city's parties around its centre, in screen pixels: a sunflower, so any number fans out evenly. */
export function fanOf(n: number, gap = 9): [number, number][] {
  const out: [number, number][] = [];
  for (let i = 0; i < n; i++) {
    const a = i * 2.399963, r = gap * (1.6 + Math.sqrt(i + 1));
    out.push([Math.cos(a) * r, Math.sin(a) * r]);
  }
  return out;
}
