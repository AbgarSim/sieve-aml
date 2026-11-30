// The bulk download files written by `sieve snapshot` into data/downloads/, and their index.
import { useEffect, useState } from 'react';
import { DATA_URL, fetchJson } from './snapshot';

export interface DownloadFile { path: string; format: string; records: number; bytes: number; sha256: string; description: string }
/** One list: whether its terms let Sieve republish it, the licence, the credit to give and how many records the files hold. */
export interface DownloadSource { source: string; displayName: string; authority: string; homepage: string; status: 'OPEN' | 'UNCLEAR' | 'RESTRICTED'; included: boolean; loaded: boolean; licence: string; terms?: string; attribution: string; records: number }
export interface DownloadIndex { formatVersion: number; generatedAt: string; date: string; records: number; columns: { targets: string[]; changes: string[] }; files: DownloadFile[]; sources: DownloadSource[] }

/** The URL of a download file. */
export const downloadUrl = (path: string) => `${DATA_URL}downloads/${path}`;

let pending: Promise<DownloadIndex | null> | null = null;

/** Loads downloads/index.json once. A snapshot written before the files existed has none (null). */
export function loadDownloads(): Promise<DownloadIndex | null> {
  pending ??= fetchJson<DownloadIndex>('downloads/index.json')
    .catch(e => { if (String(e).includes('HTTP 404')) return null; throw e; })
    .catch(e => { pending = null; throw e; });
  return pending;
}

/** The download index, loaded on first use: undefined while loading, null when the snapshot has none. */
export function useDownloads(): { index: DownloadIndex | null | undefined; error: string | null } {
  const [index, setIndex] = useState<DownloadIndex | null | undefined>(undefined);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => { let live = true; loadDownloads().then(i => live && setIndex(i), (e: unknown) => live && setError(e instanceof Error ? e.message : String(e))); return () => { live = false; }; }, []);
  return { index, error };
}

/** A byte count for people: 12.3 MB. */
export function size(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  const units = ['KB', 'MB', 'GB'];
  let v = bytes / 1024, u = 0;
  while (v >= 1024 && u < units.length - 1) { v /= 1024; u++; }
  return `${v < 10 ? v.toFixed(1) : Math.round(v)} ${units[u]}`;
}
