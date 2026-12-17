import type { ChunkDraft } from './types';

const ROMAN_HEADING = /^(?:[IVXLC]{1,6})\.\s+\S/;
const LETTER_HEADING = /^[A-Z]\.\s+\S/;
const NUMBER_HEADING = /^\d{1,2}\.\s+[A-Z]/;
const COMMON_HEADINGS =
  /^(?:introduction|background|statement of (?:the )?(?:facts|case)|procedural history|standard of review|argument|discussion|legal standard|conclusion|prayer for relief|relief requested|memorandum of law|certificate of service|verification|exhibit[s]?|appendix|table of contents|table of authorities|summary of (?:the )?argument|facts|issues presented|questions presented)\b/i;

function isHeading(block: string): boolean {
  const first = block.split('\n')[0].trim();
  if (!first || first.length > 95) return false;
  // A caption line such as "JOHN Q. SAMPLE," is a party name, not a heading.
  if (/[,"]$/.test(first) && first.split(/\s+/).length <= 8) return false;
  if (/^\d+\.\s/.test(first) && first.length > 8 && /[.;]$/.test(first)) return false;
  const wordCount = first.split(/\s+/).length;
  if (COMMON_HEADINGS.test(first)) return true;
  if (ROMAN_HEADING.test(first) && wordCount <= 9) return true;
  if (LETTER_HEADING.test(first) && wordCount <= 4 && (!first.endsWith('.') || first.endsWith('.'))) {
    const letters = first.replace(/[^A-Z]/g, '');
    if (letters.length <= 1) return true;
  }
  if (NUMBER_HEADING.test(first) && first.length < 70 && !/[.;]$/.test(first)) return true;
  const letters = first.replace(/[^A-Za-z]/g, '');
  const upper = first.replace(/[^A-Z]/g, '');
  if (letters.length > 3 && upper.length / letters.length > 0.92 && wordCount <= 10) return true;
  return false;
}

function detectKind(block: string): ChunkDraft['kind'] {
  const t = block.trim();
  if (/^[“"]/.test(t) && t.length > 60) return 'quote';
  return 'text';
}

function paragraphMarker(block: string): string | undefined {
  const m = block.match(/^\s*(?:¶\s*)?(\d{1,3})\.\s/) || block.match(/^\s*¶\s*(\d{1,3})/);
  return m ? m[1] : undefined;
}

export function chunkDocument(input: {
  docId: string;
  caseId: string;
  docName: string;
  pages: { page: number; text: string }[];
  citations: (text: string) => string[];
}): ChunkDraft[] {
  const out: ChunkDraft[] = [];
  let order = 0;
  let offset = 0;
  const sectionPath: string[] = [];

  const push = (draft: Omit<ChunkDraft, 'order' | 'docId' | 'citations'>) => {
    const text = draft.text.trim();
    if (text.length < 25) return;
    out.push({
      ...draft,
      docId: input.docId,
      order: order++,
      text,
      citations: input.citations(text),
    });
  };

  // Caption block: court, parties, case number, title.
  const firstPages = input.pages.slice(0, 2).map((p) => p.text).join('\n');
  const head = firstPages.slice(0, 2400);
  const captionMatch = head.match(
    /(?:IN THE|UNITED STATES DISTRICT COURT|SUPERIOR COURT|CIRCUIT COURT|COURT OF|DISTRICT COURT)[\s\S]{20,1600}?(?:Case No\.?|No\.?)\s*[:.]?\s*[\w:\-.]+/i
  );
  let captionText = '';
  if (captionMatch) {
    captionText = captionMatch[0].trim();
    push({
      caseId: input.caseId,
      docName: input.docName,
      page: 1,
      section: 'Caption',
      text: captionText,
      charStart: 0,
      charEnd: captionText.length,
      kind: 'caption',
      paragraph: undefined,
    });
    offset = captionText.length;
  }

  const MAX = 1050;
  const MIN = 240;
  let buffer = '';
  let bufferPage = 1;
  let bufferStart = offset;
  let bufferKind: ChunkDraft['kind'] = 'text';
  let bufferParagraph: string | undefined;
  let bufferSection = '';

  const flush = () => {
    if (buffer.trim().length < 25) {
      buffer = '';
      return;
    }
    push({
      caseId: input.caseId,
      docName: input.docName,
      page: bufferPage,
      section: bufferSection,
      text: buffer,
      charStart: bufferStart,
      charEnd: bufferStart + buffer.length,
      kind: bufferKind,
      paragraph: bufferParagraph,
    });
    offset = bufferStart + buffer.length;
    buffer = '';
  };

  for (const page of input.pages) {
    const pageText = page.text;
    const blocks = pageText.split(/\n{2,}/).map((b) => b.trim()).filter(Boolean);
    for (const block of blocks) {
      if (captionText && block.startsWith(captionText.slice(0, 60))) continue;

      if (isHeading(block)) {
        flush();
        const heading = block.split('\n')[0].trim();
        // Roman headings are top level. Letter headings sit under the last roman heading.
        if (/^[IVXLC]{1,6}\.\s/.test(heading)) {
          sectionPath.length = 0;
        } else if (/^[A-Z]\.\s/.test(heading)) {
          sectionPath.splice(1);
        } else {
          sectionPath.length = 0;
        }
        sectionPath.push(heading);
        push({
          caseId: input.caseId,
          docName: input.docName,
          page: page.page,
          section: sectionPath.join(' > '),
          text: heading,
          charStart: 0,
          charEnd: heading.length,
          kind: 'heading',
        });
        bufferSection = sectionPath.join(' > ');
        continue;
      }

      if (!buffer) {
        bufferPage = page.page;
        bufferStart = offset;
        bufferKind = detectKind(block);
        bufferParagraph = paragraphMarker(block);
        if (!bufferSection) bufferSection = sectionPath.join(' > ') || 'Body';
      }

      const addition = (buffer ? '\n\n' : '') + block;
      if (buffer.length + addition.length > MAX && buffer.length >= MIN) {
        flush();
        bufferPage = page.page;
        bufferStart = offset;
        bufferKind = detectKind(block);
        bufferParagraph = paragraphMarker(block);
      }
      buffer += addition;
    }
    offset += pageText.length;
    if (buffer.length > MAX * 1.35) flush();
  }
  flush();
  return out;
}
