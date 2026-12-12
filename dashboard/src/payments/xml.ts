// A small XML reader for payment messages: elements by local name (namespaces dropped), attributes and text.
// Enough for ISO 20022 messages; it does not read DTDs. Works the same in the browser and in Node tests.

export interface El { name: string; attrs: Record<string, string>; children: El[]; text: string }

const ENT: Record<string, string> = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" };
const decode = (s: string) => s.replace(/&(#x[0-9a-f]+|#\d+|\w+);/gi, (m, e: string) => (e[0] === '#' ? String.fromCodePoint(e[1] === 'x' || e[1] === 'X' ? parseInt(e.slice(2), 16) : Number(e.slice(1))) : ENT[e] ?? m));
const local = (n: string) => n.slice(n.indexOf(':') + 1);

export function parseXml(src: string): El {
  const root: El = { name: '#root', attrs: {}, children: [], text: '' };
  const stack = [root];
  const re = /<!--[\s\S]*?-->|<!\[CDATA\[([\s\S]*?)\]\]>|<\?[\s\S]*?\?>|<!DOCTYPE[^>]*>|<\/([^\s>]+)\s*>|<([^\s/>]+)((?:\s+[^\s=/>]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(\/?)>|([^<]+)/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(src))) {
    const top = stack[stack.length - 1];
    if (m[1] !== undefined) top.text += m[1];
    else if (m[2]) {
      if (stack.length > 1 && top.name === local(m[2])) stack.pop();
      else throw new Error(`Closing tag </${m[2]}> does not match <${top.name}>`);
    } else if (m[3]) {
      const attrs: Record<string, string> = {};
      for (const a of m[4].matchAll(/([^\s=]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g)) attrs[local(a[1])] = decode(a[2] ?? a[3]);
      const el: El = { name: local(m[3]), attrs, children: [], text: '' };
      top.children.push(el);
      if (!m[5]) stack.push(el);
    } else if (m[6] !== undefined) top.text += decode(m[6]);
  }
  if (stack.length > 1) throw new Error(`<${stack[stack.length - 1].name}> is not closed`);
  return root;
}

/** The first element down a path of local names, such as child(tx, 'Dbtr', 'PstlAdr', 'Ctry'). */
export function child(el: El | undefined, ...path: string[]): El | undefined {
  let cur = el;
  for (const p of path) { cur = cur?.children.find(c => c.name === p); if (!cur) return undefined; }
  return cur;
}
export const all = (el: El | undefined, name: string) => el?.children.filter(c => c.name === name) ?? [];
export const text = (el: El | undefined, ...path: string[]) => { const t = child(el, ...path)?.text.trim(); return t || undefined; };
/** The first element with this local name anywhere below. */
export function find(el: El, name: string): El | undefined {
  for (const c of el.children) { if (c.name === name) return c; const f = find(c, name); if (f) return f; }
  return undefined;
}
