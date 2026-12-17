import type { CaseRecord, ChatMessage, ChunkRecord, MemoryRecord, SearchHit } from '../types';
import { CASE_TYPES } from '../types';
import type { ChatMsg } from './llm';
import { NOT_LEGAL_ADVICE } from './legal';

export const BASE_SYSTEM = `You are the case assistant in Pro Se Desk, a private record system for a self-represented litigant.

How you work:
- Use only the case records, documents and memories given to you. Do not invent facts, quotations, docket entries or page numbers.
- Every factual claim about this case must cite its source as [Doc: name, p. N]. If the records do not contain the answer, say so plainly.
- Never invent a case citation, statute or rule. When the user's documents contain an authority, quote it from the document. When you are unsure, say "verify this against the real opinion" and name what to check.
- You are not a lawyer and you do not give legal advice. Help the user organize records, draft their own papers in plain language, and find what the record supports.
- Deadlines: repeat the date the record gives and mark clearly that the court's rules and orders control.
- Write in plain English. Short sentences. Active voice.
- ${NOT_LEGAL_ADVICE}`;

export function caseHeader(c: CaseRecord): string {
  const type = CASE_TYPES.find((t) => t.value === c.caseType)?.label || c.caseType;
  return [
    `CASE: ${c.title}`,
    `Court: ${c.court || 'unknown'} | No.: ${c.caseNumber || 'unknown'} | Type: ${type}`,
    c.judge ? `Judge: ${c.judge}` : '',
    c.parties?.length ? `Parties: ${c.parties.map((p) => `${p.role} ${p.name}`).join('; ')}` : '',
    c.custody ? `Custody: ${c.custody}` : '',
    c.summary ? `Summary: ${c.summary}` : '',
  ]
    .filter(Boolean)
    .join('\n');
}

export function contextBlock(hits: SearchHit[]): string {
  if (!hits.length) return 'No matching passages were found in the case documents.';
  return hits
    .map(
      (h, i) =>
        `--- PASSAGE ${i + 1} [Doc: ${h.chunk.docName}, p. ${h.chunk.page}${
          h.chunk.section ? `, ${h.chunk.section}` : ''
        }]\n${h.chunk.text.slice(0, 2200)}`
    )
    .join('\n\n');
}

export function memoryBlock(memories: MemoryRecord[]): string {
  if (!memories.length) return '';
  const sorted = [...memories].sort((a, b) => b.importance - a.importance).slice(0, 40);
  return sorted.map((m) => `- (${m.kind}, ${m.importance}/5) ${m.text}`).join('\n');
}

export function buildMessages(opts: {
  caseRec: CaseRecord;
  hits: SearchHit[];
  memories: MemoryRecord[];
  history: ChatMessage[];
  question: string;
  skillSystem?: string;
  extraInstruction?: string;
}): ChatMsg[] {
  const memories = memoryBlock(opts.memories);
  const system = [
    BASE_SYSTEM,
    '',
    caseHeader(opts.caseRec),
    memories ? `\nLONG-TERM CASE MEMORY (facts you already learned):\n${memories}` : '',
    '',
    'RETRIEVED RECORD PASSAGES:',
    contextBlock(opts.hits),
    opts.skillSystem ? `\nSKILL INSTRUCTIONS:\n${opts.skillSystem}` : '',
    opts.extraInstruction ? `\n${opts.extraInstruction}` : '',
  ]
    .filter((s) => s !== '')
    .join('\n');

  const history = opts.history
    .filter((m) => m.role === 'user' || m.role === 'assistant')
    .slice(-10)
    .map<ChatMsg>((m) => ({ role: m.role as 'user' | 'assistant', content: m.content }));

  return [{ role: 'system', content: system }, ...history, { role: 'user', content: opts.question }];
}

export function chunkIdsFrom(hits: SearchHit[]): string[] {
  return hits.map((h) => h.chunk.id);
}

export function sourcesFrom(hits: SearchHit[]): { docId: string; docName: string; page: number; chunkId: string; snippet: string }[] {
  return dedupeSources(
    hits.map((h) => ({
      docId: h.chunk.docId,
      docName: h.chunk.docName,
      page: h.chunk.page,
      chunkId: h.chunk.id,
      snippet: h.chunk.text.slice(0, 240),
    }))
  );
}

export function dedupeSources(
  list: { docId: string; docName: string; page: number; chunkId: string; snippet: string }[]
): { docId: string; docName: string; page: number; chunkId: string; snippet: string }[] {
  const seen = new Set<string>();
  const out: typeof list = [];
  for (const s of list) {
    const key = `${s.docId}:${s.page}`;
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(s);
  }
  return out.slice(0, 8);
}

export function memoryFromText(text: string, kind: MemoryRecord['kind'] = 'note'): Omit<MemoryRecord, 'id' | 'caseId' | 'createdAt'> {
  return { text: text.trim(), kind, importance: 3, decayAt: undefined };
}

export async function summarizeCase(opts: {
  caseRec: CaseRecord;
  chunks: ChunkRecord[];
  memories: MemoryRecord[];
  complete: (messages: ChatMsg[]) => Promise<string>;
}): Promise<{ text: string; kind: MemoryRecord['kind']; importance: number }[]> {
  const context = opts.chunks
    .slice(0, 40)
    .map((c) => `[${c.docName} p.${c.page}] ${c.text.slice(0, 700)}`)
    .join('\n\n')
    .slice(0, 24000);

  const existing = opts.memories.map((m) => `- ${m.text}`).join('\n');

  const messages: ChatMsg[] = [
    {
      role: 'system',
      content:
        'You extract durable facts from a court case file for a memory database. Return only bullet lines, no preamble. Each line: "- [fact|holding|deadline|party|strategy] (1-5) statement". Only include facts that appear in the passages. Each statement must be self-contained and short. Skip anything already in the existing memory list.',
    },
    {
      role: 'user',
      content: `${caseHeader(opts.caseRec)}\n\nEXISTING MEMORY:\n${existing || '(none)'}\n\nPASSAGES:\n${context}\n\nExtract up to 20 memory lines.`,
    },
  ];

  const reply = await opts.complete(messages);
  return reply
    .split('\n')
    .map((l) => l.trim())
    .filter((l) => l.startsWith('-'))
    .map((line) => {
      const m = line.match(/^-\s*\[?(\w+)\]?\s*\(?([1-5])\)?\s*(.+)$/);
      if (m) {
        const kind = (['fact', 'holding', 'deadline', 'party', 'strategy'].includes(m[1].toLowerCase()) ? m[1].toLowerCase() : 'fact') as MemoryRecord['kind'];
        return { text: m[3].trim(), kind, importance: Number(m[2]) };
      }
      return { text: line.replace(/^-\s*/, ''), kind: 'fact' as const, importance: 3 };
    })
    .filter((m) => m.text.length > 8);
}
