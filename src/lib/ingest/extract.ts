import * as pdfjs from 'pdfjs-dist';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import mammoth from 'mammoth';
import type { ExtractOutput } from './types';
import { needsOcr } from './clean';

pdfjs.GlobalWorkerOptions.workerSrc = workerUrl;

export function detectKind(name: string, mime: string): ExtractOutput['kind'] {
  const lower = name.toLowerCase();
  if (mime === 'application/pdf' || lower.endsWith('.pdf')) return 'pdf';
  if (lower.endsWith('.docx') || mime.includes('wordprocessingml')) return 'docx';
  if (lower.endsWith('.md') || lower.endsWith('.markdown')) return 'md';
  if (lower.endsWith('.html') || lower.endsWith('.htm') || mime === 'text/html') return 'html';
  if (mime.startsWith('image/') || /\.(png|jpe?g|webp|gif|bmp|tiff?)$/.test(lower)) return 'image';
  return 'txt';
}

export async function readPdf(buf: ArrayBuffer): Promise<ExtractOutput> {
  const doc = await pdfjs.getDocument({ data: new Uint8Array(buf), isEvalSupported: false }).promise;
  const pages: ExtractOutput['pages'] = [];
  const ocrCandidates: number[] = [];
  const warnings: string[] = [];

  for (let i = 1; i <= doc.numPages; i++) {
    const page = await doc.getPage(i);
    const content = await page.getTextContent();
    let text = '';
    for (const item of content.items as { str?: string; hasEOL?: boolean }[]) {
      if (typeof item.str !== 'string') continue;
      text += item.str + (item.hasEOL ? '\n' : ' ');
    }
    text = text.replace(/[ \t]+\n/g, '\n').trim();
    if (needsOcr(text)) {
      ocrCandidates.push(i);
      pages.push({ page: i, text, source: 'none' });
    } else {
      pages.push({ page: i, text, source: 'text' });
    }
  }
  if (ocrCandidates.length) {
    warnings.push(`${ocrCandidates.length} of ${doc.numPages} pages have no usable text layer and need OCR.`);
  }
  await doc.destroy();
  return { pages, kind: 'pdf', pageCount: doc.numPages, ocrCandidates, warnings };
}

export async function readDocx(buf: ArrayBuffer): Promise<ExtractOutput> {
  const result = await mammoth.extractRawText({ arrayBuffer: buf });
  const text = result.value.replace(/\r\n?/g, '\n').trim();
  return {
    pages: [{ page: 1, text, source: 'text' }],
    kind: 'docx',
    pageCount: 1,
    ocrCandidates: [],
    warnings: ['DOCX has no fixed page layout here. Citations use the document’s own page numbers.'],
  };
}

export function stripHtml(html: string): string {
  const doc = new DOMParser().parseFromString(html, 'text/html');
  doc.querySelectorAll('script,style,nav,footer').forEach((el) => el.remove());
  return (doc.body?.innerText || doc.body?.textContent || '').replace(/\n{3,}/g, '\n\n').trim();
}

export async function extractFile(file: File): Promise<ExtractOutput> {
  const kind = detectKind(file.name, file.type);
  if (kind === 'pdf') return readPdf(await file.arrayBuffer());
  if (kind === 'docx') return readDocx(await file.arrayBuffer());
  if (kind === 'image') {
    return {
      pages: [{ page: 1, text: '', source: 'none' }],
      kind: 'image',
      pageCount: 1,
      ocrCandidates: [1],
      warnings: ['Image file: text comes from OCR.'],
    };
  }
  const raw = await file.text();
  const text = kind === 'html' ? stripHtml(raw) : raw;
  return {
    pages: [{ page: 1, text: text.trim(), source: 'text' }],
    kind,
    pageCount: 1,
    ocrCandidates: [],
    warnings: [],
  };
}
