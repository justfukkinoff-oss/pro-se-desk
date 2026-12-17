export type ID = string;

export type CaseType =
  | 'habeas-2254'
  | 'habeas-2241'
  | 'motion-2255'
  | 'criminal'
  | 'appeal'
  | 'post-conviction'
  | 'civil'
  | 'other';

export const CASE_TYPES: { value: CaseType; label: string }[] = [
  { value: 'habeas-2254', label: 'Habeas — 28 U.S.C. § 2254 (state custody)' },
  { value: 'habeas-2241', label: 'Habeas — 28 U.S.C. § 2241 (federal custody)' },
  { value: 'motion-2255', label: 'Motion to vacate — 28 U.S.C. § 2255' },
  { value: 'criminal', label: 'Criminal trial court' },
  { value: 'appeal', label: 'Direct appeal' },
  { value: 'post-conviction', label: 'State post-conviction' },
  { value: 'civil', label: 'Civil' },
  { value: 'other', label: 'Other' },
];

export interface Party {
  role: string;
  name: string;
}

export interface CaseRecord {
  id: ID;
  title: string;
  court: string;
  caseNumber: string;
  judge?: string;
  parties: Party[];
  opposingCounsel?: string;
  caseType: CaseType;
  status: 'active' | 'closed' | 'stayed';
  custody?: string;
  summary: string;
  notes?: string;
  createdAt: number;
  updatedAt: number;
}

export type DocKind = 'pdf' | 'docx' | 'txt' | 'md' | 'html' | 'image' | 'paste';
export type DocStatus =
  | 'queued'
  | 'extracting'
  | 'ocr'
  | 'cleaning'
  | 'chunking'
  | 'embedding'
  | 'ready'
  | 'error';

export interface PageRecord {
  page: number;
  text: string;
  source: 'text' | 'ocr' | 'none';
  confidence?: number;
  charCount: number;
  lowConfidence?: boolean;
}

export interface DocumentRecord {
  id: ID;
  caseId: ID;
  name: string;
  kind: DocKind;
  mime: string;
  bytes: number;
  addedAt: number;
  status: DocStatus;
  progress: number;
  error?: string;
  docType: string;
  docDate?: string;
  pageCount: number;
  charCount: number;
  ocrPages: number;
  lowConfidencePages: number[];
  pages: PageRecord[];
  text: string;
  checksum: string;
}

export interface AssetRecord {
  id: ID;
  docId: ID;
  kind: 'original' | 'page';
  page?: number;
  blob: Blob;
  mime: string;
}

export type ChunkKind = 'text' | 'caption' | 'quote' | 'heading';

export interface ChunkRecord {
  id: ID;
  caseId: ID;
  docId: ID;
  docName: string;
  page: number;
  order: number;
  section: string;
  text: string;
  charStart: number;
  charEnd: number;
  citations: string[];
  paragraph?: string;
  kind: ChunkKind;
  vec?: Float32Array;
}

export interface SearchHit {
  chunk: ChunkRecord;
  score: number;
  keyword: number;
  vector: number;
}

export interface Source {
  docId: ID;
  docName: string;
  page: number;
  chunkId: ID;
  snippet: string;
}

export interface DeadlineRecord {
  id: ID;
  caseId: ID;
  title: string;
  dueDate: string;
  trigger?: string;
  ruleId?: string;
  notes?: string;
  kind: 'court' | 'internal' | 'statute';
  done: boolean;
}

export interface TaskRecord {
  id: ID;
  caseId: ID;
  title: string;
  done: boolean;
  due?: string;
  priority: 'low' | 'normal' | 'high';
}

export interface TimelineEvent {
  id: ID;
  caseId: ID;
  date: string;
  title: string;
  detail?: string;
  docId?: ID;
}

export type IssueStatus = 'open' | 'researched' | 'exhausted' | 'defaulted' | 'resolved';

export interface IssueRecord {
  id: ID;
  caseId: ID;
  title: string;
  status: IssueStatus;
  notes: string;
  authorities: string[];
}

export interface ExhibitRecord {
  id: ID;
  caseId: ID;
  label: string;
  description: string;
  docId?: ID;
  bates?: string;
  admitted: boolean;
}

export type MemoryKind = 'fact' | 'holding' | 'deadline' | 'party' | 'strategy' | 'note';

export interface MemoryRecord {
  id: ID;
  caseId: ID;
  text: string;
  kind: MemoryKind;
  importance: number;
  sourceDocId?: ID;
  sourcePage?: number;
  createdAt: number;
  decayAt?: number;
}

export interface ChatMessage {
  id: ID;
  caseId: ID;
  role: 'user' | 'assistant' | 'system' | 'tool';
  content: string;
  sources?: Source[];
  skillId?: string;
  toolTrace?: string;
  createdAt: number;
}

export interface Provider {
  id: ID;
  name: string;
  baseUrl: string;
  apiKey: string;
  chatModels: string[];
  embedModel?: string;
  notes?: string;
}

export interface McpServer {
  id: ID;
  name: string;
  url: string;
  headers?: Record<string, string>;
  enabled: boolean;
  /** Optional relay for servers that block browser requests. Use {url} as the placeholder for the server URL. */
  proxyUrl?: string;
  /** 'auto' tries Streamable HTTP, then legacy HTTP+SSE. */
  transport?: 'auto' | 'http' | 'sse';
  lastTools?: string[];
  lastError?: string;
  lastProtocol?: string;
}

export interface Settings {
  id: 'app';
  providerId?: string;
  model?: string;
  temperature: number;
  embedProviderId?: string;
  embedModel?: string;
  skills: string[];
  includeMemories: boolean;
  useMcp: boolean;
}

export const DEFAULT_SETTINGS: Settings = {
  id: 'app',
  temperature: 0.2,
  skills: ['habeas-intake'],
  includeMemories: true,
  useMcp: true,
};

export type Tab = 'overview' | 'documents' | 'assistant' | 'memory' | 'deadlines' | 'timeline' | 'issues' | 'exhibits' | 'draft';
