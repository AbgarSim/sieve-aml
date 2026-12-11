// Shapes of the files written by `sieve snapshot` (see SnapshotWriter in sieve-cli).
// Empty collections and nulls are omitted from the JSON, so most fields are optional.

export type RawType = 'INDIVIDUAL' | 'ENTITY' | 'VESSEL' | 'AIRCRAFT' | 'COMPANY' | 'ORGANIZATION' | 'CRYPTO_WALLET' | 'SECURITY';
export type RawStatus = 'LOADED' | 'EMPTY' | 'FAILED' | 'STALE' | 'NEEDS_KEY' | 'SKIPPED';

interface Header { formatVersion: number; generatedAt: string }

export interface RawProgramCount { source: string; code: string; name?: string; entities: number }

export interface RawOverview extends Header {
  commit?: string;
  sample?: boolean;
  totalEntities: number;
  totalNames: number;
  sourcesTotal: number;
  sourcesLoaded: number;
  countries: number;
  distinctPrograms: number;
  byType?: Partial<Record<RawType, number>>;
  /** Entities per risk topic across every list, PEP and RCA records included; an entity counts for each of its topics. */
  byTopic?: Record<string, number>;
  namesByScript?: Record<string, number>;
  identifiersByType?: Record<string, number>;
  topPrograms?: RawProgramCount[];
  ingest?: { sumMs: number; longestMs: number };
  /** Cross-list matching of the published records: distinct entities, how many are on several lists, and the time it took. */
  dedup?: { distinctEntities: number; onSeveralLists: number; ms: number };
}

export interface RawCompleteness {
  total: number; withDateOfBirth: number; withNationality: number; withAddress: number; withIdentifiers: number;
  withAliases: number; withProgram: number; withListedDate: number;
}

export interface RawSource {
  source: string; displayName: string; authority: string; jurisdiction: string; format: string; homepage: string;
  /** What the list is and who is on it. */
  description?: string;
  status: RawStatus; error?: string; staleSince?: string; fetchMs?: number; listUri?: string; lastFetched?: string; contentHash?: string; etag?: string;
  entities: number; names?: number; byType?: Partial<Record<RawType, number>>; countries?: number;
  /** Entities whose records are in entities/ and the search index; PEP and RCA records are counted but never written. */
  published?: number; byTopic?: Record<string, number>;
  /** Published records of this list that another list also carries. */
  onOtherLists?: number;
  completeness?: RawCompleteness; topPrograms?: RawProgramCount[];
}
export interface RawSources extends Header { sources: RawSource[] }

export interface RawCountry {
  name: string; entities: number; byNationality?: number; byAddress?: number;
  bySource?: Record<string, number>; byType?: Partial<Record<RawType, number>>;
  /** Entities by the year their list says they were first listed; absent before snapshots counted it. */
  byListedYear?: Record<string, number>;
  /** Listed vessels flying this country's flag. */
  vesselsFlagged?: number;
  /** Entities by risk topic (SANCTION, EXPORT_CONTROL, ...); one entity counts once per topic. */
  byTopic?: Record<string, number>;
}
export interface RawCountries extends Header {
  countries?: Record<string, RawCountry>;
  unresolved?: { occurrences: number; topValues?: Record<string, number> };
}

export interface RawHistoryRow { date: string; totalEntities: number; distinctEntities?: number; totalNames: number; countries: number; bySource?: Record<string, number> }

/**
 * One search index entry: key, name, aliases, type code, source, countries, programs, shard, risk topics (left out
 * for a record that is only sanctioned), and for a record of an entity found on several lists the group's id (the
 * key of its first record in list order).
 */
export interface RawIndexEntry { k: string; n: string; a?: string[]; t: 'I' | 'E' | 'V' | 'A' | 'C' | 'O' | 'W' | 'S'; s: string; c?: string[]; p?: string[]; o?: string[]; f: number; g?: string;
  /** Dates of birth (YYYY-MM-DD; 1 January often stands for a year-only date), places of birth, identifier keys (upper case, letters and digits only), addresses, and gender (M, F or O). */
  b?: string[]; pb?: string[]; i?: string[]; ad?: string[]; x?: 'M' | 'F' | 'O' }
export interface RawIndex extends Header { shardSize: number; entries?: RawIndexEntry[] }

export interface RawName { fullName: string; nameType: string; strength?: string; script?: string }
/** A link to another entity. {@code targetKey} is the key of the target's published record, when there is one. */
export interface RawRelation { type: string; targetId: string; targetKey?: string; role?: string; sharePercentage?: number; startDate?: string; endDate?: string }
/** A link from another published record to this one. */
export interface RawIncoming { key: string; type: string; role?: string; sharePercentage?: number; startDate?: string; endDate?: string }
/** A picture of the entity as its publisher offers it; shown only with its credit and licence. */
export interface RawImage { url: string; thumbnailUrl?: string; pageUrl?: string; credit?: string; licence?: string }
export type RawLinkKind = 'SOURCE_PAGE' | 'LEGAL_ACT' | 'ENCYCLOPEDIA' | 'WEBSITE' | 'NEWS';
/** A page about the entity: its listing page, a legal act that listed it, an article. */
export interface RawLink { url: string; title?: string; kind: RawLinkKind; date?: string }
export interface RawEntity {
  id: string; entityType: RawType; listSource: string; primaryName: RawName; aliases?: RawName[];
  addresses?: { street?: string; city?: string; stateOrProvince?: string; postalCode?: string; country?: string; fullAddress?: string }[];
  identifiers?: { type: string; value: string; issuingCountry?: string; remarks?: string }[];
  nationalities?: string[]; citizenships?: string[]; datesOfBirth?: string[]; placesOfBirth?: string[]; remarks?: string;
  gender?: 'MALE' | 'FEMALE' | 'OTHER'; deceased?: boolean; listingReasons?: string[];
  vessel?: { flag?: string; type?: string; callSign?: string; tonnage?: number; grossRegisteredTonnage?: number };
  programs?: { code: string; name?: string; source?: string }[]; listedDate?: string; lastUpdated?: string;
  /** Risk topics, such as SANCTION, EXPORT_CONTROL or WANTED. */
  topics?: string[]; relations?: RawRelation[]; linkedFrom?: RawIncoming[];
  /** Days (YYYY-MM-DD) Sieve first saw the record, last saw it, and last saw its content change. */
  firstSeen?: string; lastSeen?: string; lastChange?: string;
  /** Pictures the list publishes, such as a wanted person's photo. */
  images?: RawImage[];
  /** Pages about the entity, such as its poster or the legal acts that listed it. */
  links?: RawLink[];
}
