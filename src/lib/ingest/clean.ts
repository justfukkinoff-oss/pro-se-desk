const PAGE_NUMBER = /^\s*(?:page\s*)?(?:\d{1,4}|[ivxlcdm]{1,6})\s*(?:of\s*\d{1,4})?\s*$/i;
const CASE_STAMP = /^\s*(?:case\s*(?:no\.?|number)|no\.)\s*[:.]?\s*[\w:\-]+/i;

export interface CleanStats {
  removedLines: number;
  joinedHyphens: number;
  headers: string[];
}

export function needsOcr(raw: string): boolean {
  const dense = raw.replace(/\s/g, '');
  if (dense.length < 45) return true;
  const alnum = (dense.match(/[A-Za-z0-9]/g) || []).length;
  const ratio = alnum / dense.length;
  const words = (raw.match(/[A-Za-z]{2,}/g) || []).length;
  return ratio < 0.5 || words < 12;
}

export function cleanPageText(raw: string): { text: string; stats: CleanStats } {
  let joinedHyphens = 0;
  let removedLines = 0;
  let text = raw.replace(/\r\n?/g, '\n');

  text = text.replace(/\u00ad/g, '');
  text = text.replace(/([A-Za-z])-\n([a-z])/g, (_m, a, b) => {
    joinedHyphens++;
    return a + b;
  });
  text = text.replace(/[\u2018\u2019]/g, "'").replace(/[\u201c\u201d]/g, '"');
  text = text.replace(/\uFB01/g, 'fi').replace(/\uFB02/g, 'fl');
  text = text.replace(/[ \t]+$/gm, '');
  text = text.replace(/[ \t]{2,}/g, ' ');
  text = text.replace(/\n{3,}/g, '\n\n');

  const lines = text.split('\n');
  const kept: string[] = [];
  for (const line of lines) {
    if (PAGE_NUMBER.test(line) && line.trim().length < 12) {
      removedLines++;
      continue;
    }
    kept.push(line);
  }
  text = kept.join('\n').trim();

  return { text, stats: { removedLines, joinedHyphens, headers: [] } };
}

/** Remove running headers and footers: short lines repeated near page edges. */
export function stripRunningLines(pages: string[]): { pages: string[]; removed: string[] } {
  if (pages.length < 3) return { pages, removed: [] };
  const counts = new Map<string, number>();
  const edges = pages.map((p) => {
    const lines = p.split('\n').filter((l) => l.trim());
    return [...lines.slice(0, 2), ...lines.slice(-2)];
  });
  for (const edge of edges) {
    for (const line of edge) {
      const key = line.trim().toLowerCase();
      if (!key || key.length > 80 || key.length < 4) continue;
      counts.set(key, (counts.get(key) || 0) + 1);
    }
  }
  const threshold = Math.max(3, Math.ceil(pages.length * 0.6));
  const repeated = new Set(
    Array.from(counts.entries())
      .filter(([, n]) => n >= threshold)
      .map(([k]) => k)
  );
  if (!repeated.size) return { pages, removed: [] };

  const cleaned = pages.map((p) => {
    const lines = p.split('\n');
    const keep = lines.filter((l) => {
      const key = l.trim().toLowerCase();
      if (!key) return true;
      if (!repeated.has(key)) return true;
      // Keep a repeated line that holds a case number or a party name block.
      return CASE_STAMP.test(l) || /\bv\.?\s/i.test(l);
    });
    return keep.join('\n');
  });
  return { pages: cleaned, removed: Array.from(repeated) };
}

export function normalizeWhitespace(text: string): string {
  return text
    .replace(/\r\n?/g, '\n')
    .replace(/[ \t]+\n/g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .replace(/[ \t]{2,}/g, ' ')
    .trim();
}
