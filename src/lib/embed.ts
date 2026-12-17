import type { Provider } from '../types';
import { all } from './db';

export const LOCAL_DIM = 384;

function fnv1a(str: string): number {
  let h = 0x811c9dc5;
  for (let i = 0; i < str.length; i++) {
    h ^= str.charCodeAt(i);
    h = Math.imul(h, 0x01000193);
  }
  return h >>> 0;
}

const STOP = new Set(
  ('a an the and or but if then than that this these those of in on at to for from by with without as is are was were be been being it its ' +
    'he she they them his her their we you i not no any all such may might must shall will would can could do does did have has had ' +
    'which who whom whose what when where why how there here about into over under more most other some only also')
    .split(' ')
);

export function tokenize(text: string): string[] {
  return (text.toLowerCase().match(/[a-z0-9§.]+/g) || []).filter((t) => t.length > 1 && !STOP.has(t));
}

/**
 * Deterministic local embedding: hashed word and character n-grams.
 * It runs offline and needs no model download. It is lexical, not semantic.
 * Add an embedding model in Settings for true semantic vectors.
 */
export function hashEmbed(text: string, dim = LOCAL_DIM): Float32Array {
  const vec = new Float32Array(dim);
  const words = tokenize(text);
  for (let i = 0; i < words.length; i++) {
    const w = words[i];
    const weight = 1 + Math.min(w.length, 12) / 24;
    vec[fnv1a(w) % dim] += weight;
    if (i + 1 < words.length) vec[fnv1a(w + '_' + words[i + 1]) % dim] += weight * 0.6;
    if (w.length >= 5) {
      for (let j = 0; j + 3 <= w.length; j += 2) {
        vec[fnv1a(w.slice(j, j + 3)) % dim] += 0.25;
      }
    }
  }
  return normalize(vec);
}

export function normalize(v: Float32Array): Float32Array {
  let n = 0;
  for (let i = 0; i < v.length; i++) n += v[i] * v[i];
  n = Math.sqrt(n) || 1;
  for (let i = 0; i < v.length; i++) v[i] /= n;
  return v;
}

export function cosine(a: Float32Array | number[], b: Float32Array | number[]): number {
  if (!a || !b || a.length !== b.length) return 0;
  let dot = 0;
  let na = 0;
  let nb = 0;
  for (let i = 0; i < a.length; i++) {
    dot += a[i] * b[i];
    na += a[i] * a[i];
    nb += b[i] * b[i];
  }
  if (!na || !nb) return 0;
  return dot / (Math.sqrt(na) * Math.sqrt(nb));
}

export interface EmbedConfig {
  provider?: Provider;
  model?: string;
}

/**
 * One place decides which embedding source is used, so ingest and search
 * always produce vectors of the same size.
 */
export async function resolveEmbedConfig(settings: { embedProviderId?: string; embedModel?: string }): Promise<EmbedConfig> {
  if (!settings.embedProviderId) return { model: undefined };
  try {
    const providers = await all<Provider>('providers');
    const provider = providers.find((p) => p.id === settings.embedProviderId);
    if (!provider || !provider.baseUrl) return { model: undefined };
    return { provider, model: settings.embedModel || provider.embedModel };
  } catch {
    return { model: undefined };
  }
}

export async function embedTexts(texts: string[], cfg?: EmbedConfig): Promise<Float32Array[]> {
  if (!texts.length) return [];
  const provider = cfg?.provider;
  const model = cfg?.model;
  if (provider && provider.baseUrl && model) {
    try {
      const res = await fetch(provider.baseUrl.replace(/\/$/, '') + '/embeddings', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          ...(provider.apiKey ? { Authorization: `Bearer ${provider.apiKey}` } : {}),
        },
        body: JSON.stringify({ model, input: texts }),
      });
      if (!res.ok) throw new Error(`Embedding endpoint returned ${res.status}`);
      const json = await res.json();
      const data: { embedding: number[] }[] = json.data ?? [];
      if (data.length !== texts.length) throw new Error('Embedding count mismatch');
      return data.map((d) => normalize(Float32Array.from(d.embedding)));
    } catch (err) {
      console.warn('API embeddings failed, using local vectors:', err);
    }
  }
  return texts.map((t) => hashEmbed(t));
}
