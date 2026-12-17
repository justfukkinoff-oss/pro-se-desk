import type { SearchHit, ChunkRecord } from '../types';
import { byCase } from './db';
import { cosine, embedTexts, tokenize, type EmbedConfig } from './embed';

const cache = new Map<string, ChunkRecord[]>();

export function invalidateCase(caseId: string): void {
  cache.delete(caseId);
}

export function invalidateAll(): void {
  cache.clear();
}

async function chunksFor(caseId: string): Promise<ChunkRecord[]> {
  const hit = cache.get(caseId);
  if (hit) return hit;
  const rows = await byCase<ChunkRecord>('chunks', caseId);
  rows.sort((a, b) => a.docId.localeCompare(b.docId) || a.order - b.order);
  cache.set(caseId, rows);
  return rows;
}

function termFrequency(haystack: string, term: string): number {
  let count = 0;
  let idx = haystack.indexOf(term);
  while (idx !== -1 && count < 40) {
    count++;
    idx = haystack.indexOf(term, idx + term.length);
  }
  return count;
}

/**
 * Hybrid retrieval: lexical scoring (rare terms weigh more) plus vector cosine.
 * Works with local hashed vectors or API embeddings, as long as dimensions match.
 */
export async function searchChunks(
  caseId: string,
  query: string,
  opts: { limit?: number; embed?: EmbedConfig } = {}
): Promise<SearchHit[]> {
  const limit = opts.limit ?? 8;
  const rows = await chunksFor(caseId);
  if (!rows.length) return [];

  const terms = tokenize(query).slice(0, 12);
  const lowered = rows.map((r) => r.text.toLowerCase());
  const phrase = query.trim().toLowerCase();

  const df = new Map<string, number>();
  for (const term of terms) {
    let n = 0;
    for (const text of lowered) if (text.includes(term)) n++;
    df.set(term, n);
  }

  let queryVec: Float32Array | null = null;
  if (opts.embed && rows.some((r) => r.vec && r.vec.length)) {
    try {
      const [v] = await embedTexts([query], opts.embed);
      queryVec = v;
    } catch {
      queryVec = null;
    }
  }

  const hits: SearchHit[] = [];
  for (let i = 0; i < rows.length; i++) {
    const chunk = rows[i];
    const text = lowered[i];
    let kw = 0;
    for (const term of terms) {
      const tf = termFrequency(text, term);
      if (!tf) continue;
      const idf = Math.log(1 + rows.length / (1 + (df.get(term) || 0)));
      kw += (1 + Math.log(tf)) * idf;
    }
    if (phrase.length > 8 && text.includes(phrase)) kw += 3;
    kw = kw / Math.sqrt(1 + text.length / 700);

    let vec = 0;
    if (queryVec && chunk.vec) vec = cosine(queryVec, chunk.vec as Float32Array);

    const score = kw * 0.62 + vec * 6 * 0.38;
    if (score > 0.02) hits.push({ chunk, score, keyword: kw, vector: vec });
  }

  hits.sort((a, b) => b.score - a.score);
  return hits.slice(0, limit);
}

export function snippet(text: string, query: string, len = 190): string {
  const terms = tokenize(query);
  const lower = text.toLowerCase();
  let at = -1;
  for (const t of terms) {
    const i = lower.indexOf(t);
    if (i !== -1 && (at === -1 || i < at)) at = i;
  }
  if (at === -1) at = 0;
  const start = Math.max(0, at - 60);
  const cut = text.slice(start, start + len).replace(/\s+/g, ' ').trim();
  return (start > 0 ? '… ' : '') + cut + (start + len < text.length ? ' …' : '');
}

export async function caseCitationIndex(caseId: string): Promise<{ citation: string; chunks: ChunkRecord[] }[]> {
  const rows = await chunksFor(caseId);
  const map = new Map<string, ChunkRecord[]>();
  for (const row of rows) {
    for (const cite of row.citations || []) {
      const key = cite.toLowerCase();
      const list = map.get(key) || [];
      list.push(row);
      map.set(key, list);
    }
  }
  return Array.from(map.entries())
    .map(([citation, chunks]) => ({ citation, chunks }))
    .sort((a, b) => b.chunks.length - a.chunks.length || a.citation.localeCompare(b.citation));
}
