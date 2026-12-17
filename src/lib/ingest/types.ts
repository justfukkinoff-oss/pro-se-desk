import type { ChunkKind } from '../../types';

export interface ChunkDraft {
  docId: string;
  caseId: string;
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
}

export interface ExtractOutput {
  pages: { page: number; text: string; source: 'text' | 'ocr' | 'none'; confidence?: number }[];
  kind: 'pdf' | 'docx' | 'txt' | 'md' | 'html' | 'image';
  pageCount: number;
  ocrCandidates: number[];
  warnings: string[];
}
