import { useEffect, useState } from 'react';

/**
 * Live events: regulator notices, enforcement releases and news of suspected breaches that the
 * sieve-events service has seen today, pushed as Server-Sent Events. The lists themselves still
 * change only with the nightly snapshot.
 *
 * Set VITE_EVENTS_URL at build time (for example https://events.sieveaml.org) to turn it on; left
 * empty, the site shows the nightly data only.
 */
export const EVENTS_URL = ((import.meta.env?.VITE_EVENTS_URL as string | undefined) ?? '').replace(/\/$/, '');

/** One item as the service sends it. */
export interface LiveItem {
  id: string;
  type: 'NOTICE' | 'ENFORCEMENT' | 'NEWS';
  /** OFAC, OFSI, FINCEN, DOJ, BIS, or the news site's domain. */
  source: string;
  title: string;
  url: string;
  /** Publication date the publisher gives, if any. */
  published?: string;
  /** When the service first saw it (for news: when the news index did). */
  seenAt: string;
  /** Already there when the service started, so seenAt is not when it appeared. */
  seeded?: boolean;
  /** False for news: what an article says, not what an authority found. */
  verified: boolean;
  programs: string[];
  targets: string[];
  /** News: the picture the article shares as its preview, https only. */
  image?: string;
}

export interface LiveSource { id: string; intervalSeconds: number; lastOk?: string; error?: string; items: number }

interface Snapshot { generatedAt: string; sources: LiveSource[]; items: LiveItem[] }

/** off: not configured; connecting; live: stream open; down: the service can't be reached (retrying). */
export type LiveState = 'off' | 'connecting' | 'live' | 'down';

export interface Live { state: LiveState; items: LiveItem[]; sources: LiveSource[]; since?: string }

/** Follows the service's stream while the page is open. EventSource reconnects by itself. */
export function useLive(): Live {
  const [live, setLive] = useState<Live>({ state: EVENTS_URL ? 'connecting' : 'off', items: [], sources: [] });
  useEffect(() => {
    if (!EVENTS_URL || typeof EventSource === 'undefined') return;
    const es = new EventSource(EVENTS_URL + '/events/stream');
    es.addEventListener('snapshot', ev => {
      try {
        const s = JSON.parse((ev as MessageEvent).data) as Snapshot;
        setLive({ state: 'live', items: s.items, sources: s.sources, since: s.generatedAt });
      } catch { /* a malformed frame is skipped */ }
    });
    es.addEventListener('item', ev => {
      try {
        const it = JSON.parse((ev as MessageEvent).data) as LiveItem;
        setLive(l => (l.items.some(x => x.id === it.id) ? l : { ...l, state: 'live', items: [it, ...l.items] }));
      } catch { /* skipped */ }
    });
    es.onopen = () => setLive(l => (l.state === 'live' ? l : { ...l, state: 'connecting' }));
    es.onerror = () => setLive(l => ({ ...l, state: 'down' }));
    return () => es.close();
  }, []);
  return live;
}

/** "14:20" in the reader's time zone. */
export const clock = (iso: string) => new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
