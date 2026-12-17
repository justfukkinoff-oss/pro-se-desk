import type { ChunkRecord, DocumentRecord, PageRecord } from '../../types';
import { bulkPut, newId, put } from '../db';
import { embedTexts, type EmbedConfig } from '../embed';
import { extractCitations, extractDates } from '../legal';
import { invalidateCase } from '../search';
import { cleanPageText, needsOcr, normalizeWhitespace, stripRunningLines } from './clean';
import { chunkDocument } from './chunk';
import { extractFile, detectKind } from './extract';
import { ocrBlob, ocrPdfPages, pageImageBlob } from './ocr';

export type Stage = 'queued' | 'extracting' | 'ocr' | 'cleaning' | 'chunking' | 'embedding' | 'ready' | 'error';

export interface IngestProgress {
  docId: string;
  stage: Stage;
  pct: number;
  message: string;
}

export interface IngestOptions {
  caseId: string;
  file?: File;
  pasteText?: string;
  name?: string;
  docType?: string;
  embed?: EmbedConfig;
  onProgress?: (p: IngestProgress) => void;
}

const LOW_CONFIDENCE = 70;

export function guessDocType(name: string, text: string): string {
  const s = (name + ' ' + text.slice(0, 600)).toLowerCase();
  if (/2254|petition for writ of habeas/.test(s)) return 'Habeas petition';
  if (/2255|motion to vacate/.test(s)) return '§ 2255 motion';
  if (/notice of appeal/.test(s)) return 'Notice of appeal';
  if (/motion to proceed in forma pauperis|ifp/.test(s)) return 'IFP motion';
  if (/order|judgment/.test(s)) return 'Order / judgment';
  if (/transcript/.test(s)) return 'Transcript';
  if (/affidavit|declaration/.test(s)) return 'Affidavit / declaration';
  if (/exhibit/.test(s)) return 'Exhibit';
  if (/brief/.test(s)) return 'Brief';
  if (/motion/.test(s)) return 'Motion';
  if (/notice/.test(s)) return 'Notice';
  if (/letter|correspondence/.test(s)) return 'Correspondence';
  if (/docket/.test(s)) return 'Docket sheet';
  return 'Document';
}

function checksum(text: string): string {
  let h = 0x811c9dc5;
  for (let i = 0; i < text.length; i++) {
    h ^= text.charCodeAt(i);
    h = Math.imul(h, 0x01000193);
  }
  return (h >>> 0).toString(16);
}

export async function ingest(opts: IngestOptions): Promise<DocumentRecord> {
  const docId = newId();
  const emit = (stage: Stage, pct: number, message: string) =>
    opts.onProgress?.({ docId, stage, pct, message });

  const kind = opts.file ? detectKind(opts.file.name, opts.file.type) : 'paste';
  const name = opts.name || opts.file?.name || 'Pasted text';
  const bytes = opts.file?.size ?? (opts.pasteText?.length ?? 0);

  const doc: DocumentRecord = {
    id: docId,
    caseId: opts.caseId,
    name,
    kind,
    mime: opts.file?.type || 'text/plain',
    bytes,
    addedAt: Date.now(),
    status: 'queued',
    progress: 0,
    docType: opts.docType || 'Document',
    pageCount: 0,
    charCount: 0,
    ocrPages: 0,
    lowConfidencePages: [],
    pages: [],
    text: '',
    checksum: '',
  };

  const save = async (patch: Partial<DocumentRecord>) => {
    Object.assign(doc, patch);
    await put('documents', doc);
  };

  try {
    emit('extracting', 6, 'Reading file');
    await save({ status: 'extracting', progress: 6 });

    let rawPages: PageRecord[] = [];
    let warnings: string[] = [];

    if (opts.file) {
      await put('assets', {
        id: newId(),
        docId,
        kind: 'original',
        blob: opts.file,
        mime: opts.file.type || 'application/octet-stream',
      });
      const extracted = await extractFile(opts.file);
      warnings = extracted.warnings;
      rawPages = extracted.pages.map((p) => ({
        page: p.page,
        text: p.text,
        source: p.source,
        charCount: p.text.length,
      }));
      doc.pageCount = extracted.pageCount;

      if (extracted.ocrCandidates.length) {
        emit('ocr', 16, `OCR on ${extracted.ocrCandidates.length} page${extracted.ocrCandidates.length > 1 ? 's' : ''}`);
        await save({ status: 'ocr', progress: 16, pageCount: extracted.pageCount });

        if (extracted.kind === 'pdf') {
          const buf = await opts.file.arrayBuffer();
          await ocrPdfPages(
            buf,
            extracted.ocrCandidates,
            async (pageNumber, text, confidence, image) => {
              const target = rawPages.find((p) => p.page === pageNumber);
              if (target) {
                target.text = text;
                target.source = 'ocr';
                target.confidence = confidence;
                target.charCount = text.length;
                target.lowConfidence = confidence < LOW_CONFIDENCE;
              }
              await put('assets', {
                id: newId(),
                docId,
                kind: 'page',
                page: pageNumber,
                blob: image,
                mime: 'image/png',
              });
            },
            (done, total, pct) =>
              emit('ocr', 16 + Math.round((done / Math.max(1, total)) * 34), `OCR page ${Math.min(done + 1, total)} of ${total} (${pct}%)`)
          );
        } else {
          const { text, confidence } = await ocrBlob(opts.file, (pct) => emit('ocr', 16 + Math.round(pct * 0.34), `OCR ${pct}%`));
          rawPages = [
            {
              page: 1,
              text,
              source: 'ocr',
              confidence,
              charCount: text.length,
              lowConfidence: confidence < LOW_CONFIDENCE,
            },
          ];
          await put('assets', {
            id: newId(),
            docId,
            kind: 'page',
            page: 1,
            blob: opts.file,
            mime: opts.file.type || 'image/png',
          });
        }
      }
    } else {
      rawPages = [
        {
          page: 1,
          text: opts.pasteText || '',
          source: 'text',
          charCount: (opts.pasteText || '').length,
        },
      ];
    }

    emit('cleaning', 56, 'Cleaning text');
    await save({ status: 'cleaning', progress: 56 });

    const cleanedPages = rawPages.map((p) => cleanPageText(p.text).text);
    const stripped = stripRunningLines(cleanedPages);
    const pages: PageRecord[] = rawPages.map((p, i) => {
      const text = stripped.pages[i] || '';
      return {
        ...p,
        text,
        charCount: text.length,
        source: p.source === 'none' && needsOcr(text) ? 'none' : p.source,
      };
    });

    const fullText = normalizeWhitespace(
      pages.map((p) => (pages.length > 1 ? `\n\n[Page ${p.page}]\n` : '') + p.text).join('\n')
    );

    const ocrPages = pages.filter((p) => p.source === 'ocr').length;
    const lowConfidencePages = pages.filter((p) => p.lowConfidence).map((p) => p.page);
    if (!fullText.trim()) warnings.push('No text found. If this is a scan, OCR may have failed — try a clearer image.');

    const docType = opts.docType || guessDocType(name, fullText);
    const date = extractDates(fullText)[0];

    await save({
      status: 'chunking',
      progress: 66,
      pages,
      text: fullText,
      pageCount: pages.length,
      charCount: fullText.length,
      ocrPages,
      lowConfidencePages,
      docType,
      docDate: date,
      checksum: checksum(fullText),
      error: warnings.length ? warnings.join(' ') : undefined,
    });

    emit('chunking', 68, 'Building legal chunks');
    const drafts = chunkDocument({
      docId,
      caseId: opts.caseId,
      docName: name,
      pages: pages.map((p) => ({ page: p.page, text: p.text })),
      citations: extractCitations,
    });

    if (!drafts.length) {
      await save({ status: 'ready', progress: 100, error: 'No indexable text in this document.' });
      emit('ready', 100, 'No text to index');
      return doc;
    }

    emit('embedding', 76, `Embedding ${drafts.length} chunks`);
    await save({ status: 'embedding', progress: 76 });

    const BATCH = 16;
    const chunks: ChunkRecord[] = [];
    for (let i = 0; i < drafts.length; i += BATCH) {
      const slice = drafts.slice(i, i + BATCH);
      const vectors = await embedTexts(
        slice.map((d) => `${d.section}\n${d.text}`),
        opts.embed
      );
      slice.forEach((draft, j) => {
        chunks.push({
          id: newId(),
          caseId: opts.caseId,
          docId,
          docName: name,
          page: draft.page,
          order: draft.order,
          section: draft.section,
          text: draft.text,
          charStart: draft.charStart,
          charEnd: draft.charEnd,
          citations: draft.citations,
          paragraph: draft.paragraph,
          kind: draft.kind,
          vec: vectors[j],
        });
      });
      emit('embedding', 76 + Math.round(((i + slice.length) / drafts.length) * 22), `Embedding ${Math.min(i + BATCH, drafts.length)} of ${drafts.length}`);
    }

    await bulkPut('chunks', chunks);
    invalidateCase(opts.caseId);
    await save({
      status: 'ready',
      progress: 100,
      error: warnings.length ? warnings.join(' ') : undefined,
    });
    emit('ready', 100, `Ready — ${chunks.length} chunks`);
    return doc;
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err);
    await save({ status: 'error', progress: 100, error: message });
    emit('error', 100, message);
    return doc;
  }
}

export async function reOcrDocument(doc: DocumentRecord, page: number): Promise<PageRecord | null> {
  // Re-run OCR from the stored page image at full size.
  const assets = await import('../db').then((m) =>
    m.byCase<{ id: string; docId: string; kind: string; page?: number; blob: Blob }>('assets', doc.caseId)
  );
  const asset = assets.find((a) => a.docId === doc.id && (a.kind === 'original' || a.page === page));
  if (!asset) return null;
  const { text, confidence } = await ocrBlob(asset.blob);
  return { page, text, source: 'ocr', confidence, charCount: text.length, lowConfidence: confidence < LOW_CONFIDENCE };
}

export { pageImageBlob };
