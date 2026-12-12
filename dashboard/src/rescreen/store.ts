// The customer file and the last check's findings, kept in this browser only (localStorage), never uploaded.
import type { Customer } from './csv';
import type { Scope, Seen } from './run';

const KEY = 'sieve-rescreen';
export interface Stored { customers: Customer[]; file?: string; savedAt: string; last?: { at: string; snapshot?: string; scope: Scope; seen: Seen } }

export function loadStored(): Stored | null {
  try { const s = localStorage.getItem(KEY); return s ? (JSON.parse(s) as Stored) : null; } catch { return null; }
}
export function saveStored(s: Stored): boolean {
  try { localStorage.setItem(KEY, JSON.stringify(s)); return true; } catch { return false; }
}
export const forget = () => localStorage.removeItem(KEY);
