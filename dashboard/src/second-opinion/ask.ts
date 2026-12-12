// Asks Claude for an advisory second opinion on one hit, from the reader's browser with the reader's own API key.
// Nothing goes through Sieve: the request is sent straight to the Anthropic API.

export interface Opinion {
  assessment: 'likely_same' | 'likely_different' | 'unclear';
  confidence: 'low' | 'medium' | 'high';
  reasons: string[];
  check_next: string[];
}
export const MODEL = 'claude-opus-5-5';

const SYSTEM = `You help a sanctions compliance analyst review one screening hit: is the customer the party on the list record?
Weigh name transliterations and word order, the kind of party, places, addresses, programs and the listing remarks.
The rule checks in the case are settled by code. Never contradict them: a date of birth or gender marked "differ" stays different, an ID number marked "agree" stays agreed.
You are advisory only; a person decides. Do not clear a hit when the facts are thin: say "unclear" and name what to check.
Keep each reason to one short sentence about this case. Write "check_next" as concrete documents or facts to obtain.`;

const SCHEMA = {
  type: 'object',
  additionalProperties: false,
  required: ['assessment', 'confidence', 'reasons', 'check_next'],
  properties: {
    assessment: { type: 'string', enum: ['likely_same', 'likely_different', 'unclear'] },
    confidence: { type: 'string', enum: ['low', 'medium', 'high'] },
    reasons: { type: 'array', items: { type: 'string' } },
    check_next: { type: 'array', items: { type: 'string' } },
  },
};

export async function askClaude(apiKey: string, text: string, signal?: AbortSignal): Promise<{ opinion: Opinion; model: string }> {
  const { default: Anthropic } = await import('@anthropic-ai/sdk');
  const client = new Anthropic({ apiKey, dangerouslyAllowBrowser: true });
  const res = await client.beta.messages.create({
    model: MODEL,
    max_tokens: 4000,
    system: SYSTEM,
    messages: [{ role: 'user', content: text }],
    output_config: { effort: 'medium', format: { type: 'json_schema', schema: SCHEMA } },
    betas: ['server-side-fallback-2026-07-01'],
    fallbacks: 'default',
  }, { signal });
  if (res.stop_reason === 'refusal') throw new Error('The model declined to answer this case.' + (res.stop_details?.explanation ? ' ' + res.stop_details.explanation : ''));
  if (res.stop_reason === 'max_tokens') throw new Error('The answer was cut off. Try again.');
  const out = res.content.map(b => (b.type === 'text' ? b.text : '')).join('');
  return { opinion: JSON.parse(out) as Opinion, model: res.model };
}

const KEY = 'sieve-anthropic-key';
/** The key lives in this tab's session storage unless the reader asks to remember it on this device. */
export const savedKey = () => sessionStorage.getItem(KEY) ?? localStorage.getItem(KEY) ?? '';
export function saveKey(k: string, remember: boolean) {
  sessionStorage.setItem(KEY, k);
  if (remember) localStorage.setItem(KEY, k); else localStorage.removeItem(KEY);
}
export function dropKey() { sessionStorage.removeItem(KEY); localStorage.removeItem(KEY); }
