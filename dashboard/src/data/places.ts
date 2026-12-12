// Listed records placed at the cities of their published addresses (places/<cc>.json, written nightly by
// scripts/places.mjs from the GeoNames gazetteer). A city centre, never a street position.
import { fetchJson } from './snapshot';

/** One party at a city: name, type code (I person, E entity, V vessel, A aircraft, O other), and its [list, id] records. */
export type PlaceRow = [name: string, type: string, records: [string, string][]];
/** A city: name, latitude, longitude, parties, people among them, and the parties. */
export type CityPlace = [name: string, lat: number, lon: number, parties: number, people: number, rows: PlaceRow[]];
export interface RawPlaces { formatVersion: number; cc: string; records: number; placed: number; places: CityPlace[]; sample?: boolean }

const pending = new Map<string, Promise<RawPlaces | null>>();

/** A country's places, or null when it has none (no address placed, or a snapshot written before the files existed). */
export function loadPlaces(cc: string): Promise<RawPlaces | null> {
  let p = pending.get(cc);
  if (!p) pending.set(cc, (p = fetchJson<RawPlaces>(`places/${cc}.json`).catch(() => null)));
  return p;
}

export const TYPE_LABEL: Record<string, string> = { I: 'Person', E: 'Company or organisation', V: 'Vessel', A: 'Aircraft', O: 'Other' };
