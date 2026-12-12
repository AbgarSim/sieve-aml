import { parsePacs008 } from './iso20022.ts';
import { parseMt103 } from './mt103.ts';
import type { PaymentMessage } from './types.ts';

export type Format = 'auto' | 'pacs.008' | 'MT103';

/** Reads a pasted message: XML is ISO 20022, anything else an MT103. */
export function parseMessage(src: string, format: Format = 'auto'): PaymentMessage[] {
  const s = src.trim();
  if (!s) throw new Error('Paste a message first');
  const f = format === 'auto' ? (s.startsWith('<') ? 'pacs.008' : 'MT103') : format;
  return f === 'pacs.008' ? parsePacs008(s) : [parseMt103(s)];
}
