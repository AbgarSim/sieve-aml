// Settings and the screening address, shared by the background worker and the popup.
export const DEFAULTS = { site: 'https://sieveaml.org/', window: true, recent: [] };
export const MAX_NAME = 200;
export const MAX_RECENT = 8;

export async function settings() {
  return { ...DEFAULTS, ...(await chrome.storage.sync.get(['site', 'window'])), ...(await chrome.storage.local.get(['recent'])) };
}

/** A name as selected on a page: one line, trimmed, without quotes or a trailing comma, at most 200 characters. */
export function cleanName(text) {
  return String(text ?? '').replace(/\s+/g, ' ').replace(/^[\s"'“”‘’«»(\[]+|[\s"'“”‘’«»)\],.;:]+$/g, '').slice(0, MAX_NAME).trim();
}

/** The Sieve search page for a name on the given site (sieveaml.org or a self-hosted dashboard). */
export function screenUrl(site, name) {
  const base = /^https?:\/\//i.test(site) ? site : 'https://' + site;
  const u = new URL(base.endsWith('/') ? base : base + '/');
  u.hash = `/search?q=${encodeURIComponent(name)}`;
  return u.toString();
}

/** Opens the search: a small window beside the page, or a tab. Remembers the name in this browser only. */
export async function screen(name, opts = {}) {
  const q = cleanName(name);
  if (!q) return;
  const s = await settings();
  const url = screenUrl(s.site, q);
  if (opts.window ?? s.window) await chrome.windows.create({ url, type: 'popup', width: 520, height: 760, focused: true });
  else await chrome.tabs.create({ url, index: opts.index });
  const recent = [q, ...s.recent.filter(r => r.toLowerCase() !== q.toLowerCase())].slice(0, MAX_RECENT);
  await chrome.storage.local.set({ recent });
}
