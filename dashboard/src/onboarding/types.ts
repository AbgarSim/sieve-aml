// The onboarding scan's data model and its plug-in points. The page talks only to these
// interfaces, so a document reader, a face checker or a screening backend can be swapped for
// another one (an identity vendor's SDK, a Sieve server) without touching the page.

/** What was read from an identity document. */
export interface DocumentReading {
  /** How it was read: the machine-readable zone, a licence barcode, or typed by hand. */
  method: 'mrz' | 'barcode' | 'manual' | string;
  documentType?: string;
  surname?: string;
  givenNames?: string;
  documentNumber?: string;
  /** ISO alpha-2. */
  nationality?: string;
  issuer?: string;
  dateOfBirth?: string;
  expiryDate?: string;
  sex?: 'M' | 'F' | 'O';
  address?: string;
  /** Data integrity checks the document itself carries, such as MRZ check digits. */
  checks: { label: string; ok: boolean }[];
  /** The raw text the reading was made from, for the case record. */
  raw?: string;
}

/** A face found in an image, with the descriptor used to compare faces. */
export interface FaceSample {
  descriptor: Float32Array;
  /** Detector confidence, 0 to 1. */
  score: number;
  /** A small crop of the face as a data URL, for display only. */
  crop?: string;
}

export interface FaceComparison {
  /** Distance between descriptors; lower is more alike. */
  distance: number;
  /** 0 to 1, derived from the distance, for display. */
  similarity: number;
  outcome: 'same' | 'unsure' | 'different';
}

export interface LivenessResult {
  passed: boolean;
  /** What was asked and seen, in plain words. */
  steps: { label: string; ok: boolean }[];
  /** The frontal frame taken when the check finished. */
  face?: FaceSample;
  /** Which check ran, for example "head-turn challenge (basic)". */
  method: string;
}

/**
 * Reads identity documents and compares faces. The built-in provider runs entirely in the browser;
 * a vendor's SDK can implement the same methods.
 */
export interface IdentityProvider {
  id: string;
  label: string;
  /** Where images go: "browser" when nothing leaves the device. */
  processing: 'browser' | 'remote';
  readDocument(image: HTMLCanvasElement, onProgress?: (msg: string) => void): Promise<DocumentReading | undefined>;
  detectFace(image: HTMLCanvasElement | HTMLVideoElement, opts?: { small?: boolean }): Promise<FaceSample | undefined>;
  compareFaces(a: FaceSample, b: FaceSample): FaceComparison;
  /** Runs a liveness check on a live camera; resolves when it passes, fails or is cancelled. */
  checkLiveness(video: HTMLVideoElement, onPrompt: (prompt: string, progress: number) => void, signal: AbortSignal): Promise<LivenessResult>;
}

export type PartyRole = 'customer' | 'owner' | 'director' | 'signatory' | 'representative';

export interface Party {
  role: PartyRole;
  type: 'person' | 'company';
  name: string;
  aliases?: string[];
  dateOfBirth?: string;
  /** ISO alpha-2. */
  country?: string;
  identifiers?: string[];
  address?: string;
  gender?: 'M' | 'F' | 'O';
  /** Share owned, for owners, in percent. */
  ownership?: number;
}

/** Everything the scan screens: the customer, the people and companies behind it, and its wallets. */
export interface CustomerProfile {
  customer: Party;
  relatedParties: Party[];
  wallets: string[];
}

export type Verdict = 'clear' | 'review' | 'match';

export interface ScreeningHit {
  key: string;
  name: string;
  source: string;
  sourceName: string;
  topics: string[];
  type: string;
  score: number;
  nameScore?: number;
  /** How each fact beyond the name compared with the record. */
  evidence: { field: string; outcome: string; value: string }[];
  /** Why this hit counts as a match or needs review. */
  reason: string;
  strong: boolean;
}

export interface PartyResult {
  party: Party | { role: 'wallet'; name: string };
  hits: ScreeningHit[];
  verdict: Verdict;
  /** Notes such as "screened on the name alone". */
  notes: string[];
}

/** A selfie that resembles a photo a list publishes: an unverified hint for a reviewer, never a match. */
export interface FaceHint {
  key: string;
  name: string;
  source: string;
  imageUrl: string;
  similarity: number;
}

export interface ScreeningOutcome {
  /** The case id a server stored the scan under, when it keeps cases. */
  caseId?: string;
  verdict: Verdict;
  reasons: string[];
  parties: PartyResult[];
  faceHints: FaceHint[];
  /** Data the screening ran against. */
  dataset: { label: string; date?: string; lists: number; records: number };
  threshold: number;
}

/** Screens a profile: against the site's nightly snapshot in the browser, or a Sieve server. */
export interface ScreeningProvider {
  id: string;
  label: string;
  screen(profile: CustomerProfile, opts: { threshold: number; face?: FaceSample }): Promise<ScreeningOutcome>;
}

/** The record of one onboarding scan, kept by the caller for audit. Images are never included. */
export interface CaseRecord {
  caseId: string;
  createdAt: string;
  identityProvider: string;
  screeningProvider: string;
  profile: CustomerProfile;
  document?: DocumentReading;
  documentFace?: { score: number };
  faceMatch?: FaceComparison;
  liveness?: Omit<LivenessResult, 'face'>;
  screening: ScreeningOutcome;
  /** The overall result: screening verdict, raised to review when an identity check did not pass. */
  outcome: Verdict;
  outcomeReasons: string[];
}
