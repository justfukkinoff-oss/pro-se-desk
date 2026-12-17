const REPORTERS =
  "(?:U\\.S\\.|S\\. ?Ct\\.|L\\. ?Ed\\.(?: ?2d)?|F\\.(?: ?2d| ?3d| ?4th| ?Supp\\.(?: ?2d| ?3d)?| ?App'x)?|So\\.(?: ?2d| ?3d)?|P\\.(?: ?2d| ?3d)?|N\\.(?: ?E| ?W| ?W\\.2d| ?W\\.3d| ?W\\.4th| ?E\\.2d| ?E\\.3d| ?Y| ?J| ?S| ?C| ?D| ?V| ?F| ?R| ?M| ?T| ?A| ?H| ?P| ?L| ?G| ?I| ?Misc\\.(?: ?2d| ?3d)?)\\.?(?: ?2d| ?3d| ?4th| ?5th)?)";

const CASE_CITE = new RegExp(`\\b\\d{1,4}\\s+${REPORTERS}\\s+\\d{1,5}\\b`, 'g');
const STATUTE = /\b\d{1,2}\s+U\.?\s?S\.?\s?C\.?\s*(?:§{1,2}|sec\.?|section)?\s*\d+[A-Za-z0-9()\-.]*/gi;
const CFR = /\b\d{1,2}\s+C\.?\s?F\.?\s?R\.?\s*(?:§{1,2}|sec\.?)?\s*\d+[A-Za-z0-9()\-.]*/gi;
const RULE = /\b(?:Fed\.?\s?R\.?\s?(?:Civ|Crim|App|Evid)\.?\s?P\.?|Habeas\s+Rule|Rule)\s*\d+(?:\.\d+)?(?:\([a-z0-9]+\))*/gi;

function uniq(list: string[]): string[] {
  const seen = new Set<string>();
  const out: string[] = [];
  for (const item of list) {
    const key = item.replace(/\s+/g, ' ').trim();
    if (!key) continue;
    const k = key.toLowerCase();
    if (seen.has(k)) continue;
    seen.add(k);
    out.push(key);
  }
  return out;
}

export function extractCitations(text: string): string[] {
  if (!text) return [];
  const found: string[] = [];
  for (const m of text.matchAll(CASE_CITE)) found.push(m[0]);
  for (const m of text.matchAll(STATUTE)) found.push(m[0]);
  for (const m of text.matchAll(CFR)) found.push(m[0]);
  for (const m of text.matchAll(RULE)) found.push(m[0]);
  return uniq(found).slice(0, 40);
}

export function extractCaseCites(text: string): string[] {
  return uniq(Array.from(text.matchAll(CASE_CITE)).map((m) => m[0])).slice(0, 40);
}

export function extractDates(text: string): string[] {
  const out: string[] = [];
  const months =
    '(January|February|March|April|May|June|July|August|September|October|November|December|Jan\\.?|Feb\\.?|Mar\\.?|Apr\\.?|Jun\\.?|Jul\\.?|Aug\\.?|Sep\\.?|Sept\\.?|Oct\\.?|Nov\\.?|Dec\\.?)';
  const pattern = new RegExp(`(?:${months}\\s+\\d{1,2},\\s+\\d{4})|(?:\\d{1,2}/\\d{1,2}/\\d{2,4})`, 'g');
  for (const m of text.matchAll(pattern)) out.push(m[0]);
  return uniq(out).slice(0, 20);
}

export function toISO(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function todayISO(): string {
  return toISO(new Date());
}

export function parseISO(iso: string): Date {
  const [y, m, d] = iso.split('-').map(Number);
  return new Date(y, (m || 1) - 1, d || 1);
}

export function addDays(iso: string, days: number): string {
  const d = parseISO(iso);
  d.setDate(d.getDate() + days);
  return toISO(d);
}

/** Roll a due date forward off weekends. Holidays are not modelled. */
export function rollForward(iso: string): string {
  let d = parseISO(iso);
  while (d.getDay() === 0 || d.getDay() === 6) {
    d.setDate(d.getDate() + 1);
  }
  return toISO(d);
}

export function daysUntil(iso: string): number {
  const now = parseISO(todayISO()).getTime();
  const due = parseISO(iso).getTime();
  return Math.round((due - now) / 86400000);
}

export function formatDate(iso?: string): string {
  if (!iso) return '—';
  const d = parseISO(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return d.toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' });
}

export interface DeadlinePreset {
  id: string;
  label: string;
  days: number;
  kind: 'court' | 'internal' | 'statute';
  note: string;
  mailRule?: boolean;
  roll?: boolean;
}

export const DEADLINE_PRESETS: DeadlinePreset[] = [
  {
    id: 'aedpa-1yr',
    label: 'AEDPA one-year limitation — § 2244(d)',
    days: 365,
    kind: 'statute',
    note: 'Runs from the latest of the four trigger dates in § 2244(d)(1). Time counts only while no properly filed state post-conviction application is pending. Check statutory and equitable tolling.',
    roll: false,
  },
  {
    id: 'noa-criminal',
    label: 'Notice of appeal — criminal (FRAP 4(b))',
    days: 14,
    kind: 'court',
    note: 'Runs from entry of judgment. Confirm the local rule: the clock may run from the order on a timely motion.',
    roll: true,
  },
  {
    id: 'noa-civil',
    label: 'Notice of appeal — civil (FRAP 4(a)(1))',
    days: 30,
    kind: 'court',
    note: 'Runs from entry of judgment or order. A timely Rule 59 or 60 motion restarts the clock.',
    roll: true,
  },
  {
    id: 'coa',
    label: 'Request certificate of appealability',
    days: 30,
    kind: 'court',
    note: 'Required for a habeas appeal. Show a substantial showing of the denial of a constitutional right (§ 2253(c)(2)).',
    roll: true,
  },
  {
    id: 'response-21',
    label: 'Response or opposition — 21 days',
    days: 21,
    kind: 'court',
    note: 'Default federal response window. Check the order and the local rule; a court order controls.',
    roll: true,
  },
  {
    id: 'reply-14',
    label: 'Reply brief — 14 days',
    days: 14,
    kind: 'court',
    note: 'Check the scheduling order. Some courts give 7 days.',
    roll: true,
  },
  {
    id: 'rr-objections',
    label: 'Objections to report and recommendation — 14 days',
    days: 14,
    kind: 'court',
    note: 'Runs from service of the R&R (28 U.S.C. § 636(b)(1)). Missing it usually waives review.',
    mailRule: true,
    roll: true,
  },
  {
    id: 'state-postconv',
    label: 'State post-conviction petition — check state rule',
    days: 365,
    kind: 'statute',
    note: 'Placeholder. State deadlines vary widely. Confirm the controlling statute before you rely on this date.',
    roll: false,
  },
  {
    id: 'mail-rule',
    label: 'Mail service — add 3 days',
    days: 3,
    kind: 'court',
    note: 'Extra time when a party serves by mail (FRCP 6(d)). Does not apply to every filing.',
    roll: true,
  },
];

export function computeDue(triggerISO: string, preset: DeadlinePreset): string {
  let due = addDays(triggerISO, preset.days);
  if (preset.roll) due = rollForward(due);
  return due;
}

export const NOT_LEGAL_ADVICE =
  'Not legal advice. This tool organizes your own records. Check every deadline against your court’s rules and orders, and check every citation against the real opinion before you file.';
