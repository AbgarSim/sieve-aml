// The plug-in points of the onboarding scan. The built-in providers run in the browser; others
// can be added at run time, before or after the page loads:
//
//   window.SieveOnboarding.registerIdentityProvider(myVendorProvider)
//   window.SieveOnboarding.registerScreeningProvider(myServerProvider)
//
// A Sieve server is used for screening when the page is opened with ?api=https://host.
import { localIdentity } from './local-identity';
import { faceHints, localScreening, outcome } from './local-screening';
import type { CustomerProfile, IdentityProvider, ScreeningOutcome, ScreeningProvider } from './types';

type Listener = () => void;
const identity: IdentityProvider[] = [localIdentity];
const screening: ScreeningProvider[] = [localScreening];
const listeners = new Set<Listener>();
const changed = () => listeners.forEach(l => l());

export function registerIdentityProvider(p: IdentityProvider): void { if (!identity.some(x => x.id === p.id)) { identity.push(p); changed(); } }
export function registerScreeningProvider(p: ScreeningProvider): void { if (!screening.some(x => x.id === p.id)) { screening.push(p); changed(); } }
export const identityProviders = () => [...identity];
export const screeningProviders = () => [...screening];
export function onProvidersChanged(l: Listener): () => void { listeners.add(l); return () => listeners.delete(l); }

/**
 * Screens on a Sieve server: POST {api}/api/v1/onboarding/screen with the profile, answered with a
 * ScreeningOutcome. Faces are not sent: the look-alike hint is still worked out in this browser.
 */
export function serverScreening(api: string): ScreeningProvider {
  const base = api.replace(/\/+$/, '');
  return {
    id: `sieve-server:${base}`,
    label: `Sieve server at ${new URL(base).host}`,
    async screen(profile: CustomerProfile, { threshold, face }) {
      const r = await fetch(`${base}/api/v1/onboarding/screen`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...profile, threshold }) });
      if (!r.ok) throw new Error(`Sieve server answered HTTP ${r.status}`);
      const s = (await r.json()) as ScreeningOutcome;
      const hints = face ? await faceHints(face) : [];
      if (!hints.length) return s;
      // Add the hint to the server's verdict and reasons, as the in-browser screening does
      const withHint = outcome([], hints, s.threshold, s.dataset);
      return { ...s, faceHints: hints, verdict: s.verdict === 'clear' ? 'review' : s.verdict, reasons: [...s.reasons.filter(x => !x.startsWith('No party or wallet')), ...withHint.reasons] };
    },
  };
}

declare global {
  interface Window { SieveOnboarding?: { registerIdentityProvider: typeof registerIdentityProvider; registerScreeningProvider: typeof registerScreeningProvider; ready?: () => void } }
}

/** Exposes the registry to scripts on the host page; calls a ready() hook a host may have set first. */
export function exposeRegistry(): void {
  const prev = window.SieveOnboarding;
  window.SieveOnboarding = { registerIdentityProvider, registerScreeningProvider };
  prev?.ready?.();
}
