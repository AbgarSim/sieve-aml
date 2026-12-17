import { fetchJson } from './snapshot';

/**
 * An owner of a listed UK company, as the Companies House register of people with significant control names it
 * (owners.json, written by OwnersStep in sieve-cli). Only the name, kind, country and control are published: the
 * register's birth month and year, nationality and address are not.
 */
export interface Owner {
  id: string;
  /** person, company, legal-person (a government or other body) or protected (details withheld by Companies House) */
  k: string;
  n?: string;
  c?: string;
  ctl: string;
  sh?: number;
  since?: string;
  /** The owner's own record key when it is listed too */
  l?: string;
}

/** owners.json: the owners per listed record key. */
export interface RawOwners {
  formatVersion: number;
  generatedAt?: string;
  records?: Record<string, { company: string; owners: Owner[] }>;
}

let pending: Promise<RawOwners> | null = null;

/** Loads owners.json once. A snapshot written before the file existed, or a night the register was not read, has none. */
export function loadOwners(): Promise<RawOwners> {
  pending ??= fetchJson<RawOwners>('owners.json')
    .catch(e => { if (String(e).includes('HTTP 404')) return { formatVersion: 1 } as RawOwners; throw e; })
    .catch(e => { pending = null; throw e; });
  return pending;
}

/** Companies House's public page for a UK company. */
export const companyPage = (n: string) => `https://find-and-update.company-information.service.gov.uk/company/${encodeURIComponent(n)}/persons-with-significant-control`;
