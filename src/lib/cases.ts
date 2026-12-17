import type { CaseRecord, CaseType, Party } from '../types';
import { newId, put, remove, removeByCase, byCase } from './db';
import { invalidateCase } from './search';
import { todayISO } from './legal';

export interface NewCaseInput {
  title: string;
  court: string;
  caseNumber: string;
  judge?: string;
  caseType: CaseType;
  parties: Party[];
  summary?: string;
  custody?: string;
}

export async function createCase(input: NewCaseInput): Promise<CaseRecord> {
  const now = Date.now();
  const record: CaseRecord = {
    id: newId(),
    title: input.title.trim() || 'Untitled case',
    court: input.court.trim(),
    caseNumber: input.caseNumber.trim(),
    judge: input.judge?.trim(),
    parties: input.parties.filter((p) => p.name.trim()),
    caseType: input.caseType,
    status: 'active',
    custody: input.custody?.trim(),
    summary: input.summary?.trim() || '',
    createdAt: now,
    updatedAt: now,
  };
  await put('cases', record);
  return record;
}

export async function deleteCase(caseId: string): Promise<void> {
  const docs = await byCase<{ id: string }>('documents', caseId);
  for (const doc of docs) {
    const assets = await byCase<{ id: string; docId: string }>('assets', caseId).catch(() => []);
    void assets;
  }
  const allAssets = await import('./db').then((m) => m.all<{ id: string; docId: string }>('assets'));
  const docIds = new Set(docs.map((d) => d.id));
  for (const asset of allAssets) {
    if (docIds.has(asset.docId)) await remove('assets', asset.id);
  }
  for (const store of ['documents', 'chunks', 'deadlines', 'tasks', 'events', 'issues', 'exhibits', 'memories', 'messages'] as const) {
    await removeByCase(store, caseId);
  }
  await remove('cases', caseId);
  invalidateCase(caseId);
}

const DEMO_TEXT = `IN THE UNITED STATES DISTRICT COURT
FOR THE NORTHERN DISTRICT OF GEORGIA
ATLANTA DIVISION

JOHN Q. SAMPLE,
Petitioner,
v.
WARDEN, GEORGIA DEPARTMENT OF CORRECTIONS,
Respondent.

Case No. 1:24-cv-01234-ABC

PETITION FOR WRIT OF HABEAS CORPUS UNDER 28 U.S.C. § 2254

I. INTRODUCTION

1. Petitioner John Q. Sample is a state prisoner in custody at the Georgia State Prison. He was convicted after a jury trial in the Superior Court of Fulton County on March 3, 2019. He challenges his conviction on two grounds: the trial court admitted an unrecorded custodial statement, and his trial counsel failed to call an alibi witness.

II. BACKGROUND

2. The conviction and sentence were entered on March 3, 2019. The Superior Court denied Petitioner's motion for a new trial on June 12, 2021. The Georgia Court of Appeals affirmed on February 8, 2022. The Supreme Court of Georgia denied certiorari on May 2, 2022.

3. On September 14, 2022, Petitioner filed a state habeas petition in the Superior Court of Butts County. That petition remains pending.

4. Respondent served an answer and a motion to dismiss on October 4, 2024. Respondent argues that the petition is time-barred under 28 U.S.C. § 2244(d).

III. ARGUMENT

A. The one-year period was tolled.

5. Under 28 U.S.C. § 2244(d)(2), time does not count while a properly filed state post-conviction application is pending. Petitioner's state habeas petition was filed on September 14, 2022, well within one year of the May 2, 2022 state certiorari denial.

B. Claim two was not exhausted.

6. Petitioner did not raise the ineffective assistance of counsel claim in the state habeas petition. The record at Doc 3, page 4 shows that the claim appears only in the motion for a new trial.

IV. PRAYER FOR RELIEF

WHEREFORE, Petitioner asks the Court to grant the petition, vacate the conviction, or in the alternative stay these proceedings during exhaustion.

Respectfully submitted,
/s/ John Q. Sample
John Q. Sample, pro se
ID #123456
Georgia State Prison`;

export async function seedDemoCase(): Promise<CaseRecord> {
  const record = await createCase({
    title: 'Sample v. Warden — § 2254 petition',
    court: 'United States District Court, Northern District of Georgia, Atlanta Division',
    caseNumber: '1:24-cv-01234-ABC',
    judge: 'Hon. Ada Bennett',
    caseType: 'habeas-2254',
    parties: [
      { role: 'Petitioner', name: 'John Q. Sample' },
      { role: 'Respondent', name: 'Warden, Georgia Department of Corrections' },
    ],
    summary:
      'Demo file. Two grounds: an unrecorded custodial statement and ineffective assistance of trial counsel. Respondent moved to dismiss on a timeliness theory.',
    custody: 'State custody — Georgia State Prison',
  });

  const { ingest } = await import('./ingest/pipeline');
  await ingest({
    caseId: record.id,
    name: 'Petition for Writ of Habeas Corpus.pdf',
    docType: 'Habeas petition',
    pasteText: DEMO_TEXT,
  });

  await put('deadlines', {
    id: newId(),
    caseId: record.id,
    title: 'Response to motion to dismiss',
    dueDate: '2026-12-24',
    trigger: 'Service of motion (2026-10-04)',
    kind: 'court',
    done: false,
    notes: 'Demo entry. Confirm the date in the order and the local rule.',
  });

  await put('memories', {
    id: newId(),
    caseId: record.id,
    text: 'State habeas petition filed 2022-09-14 and still pending, so the AEDPA clock is tolled while it is pending (§ 2244(d)(2)).',
    kind: 'holding',
    importance: 5,
    createdAt: Date.now(),
  });

  await put('issues', {
    id: newId(),
    caseId: record.id,
    title: 'Claim 2 — ineffective assistance (alibi witness) not raised in state habeas',
    status: 'open',
    notes: 'Exhaustion risk. Check whether the claim was raised in the motion for a new trial and on appeal.',
    authorities: ['28 U.S.C. § 2254(b)(1)'],
  });

  await put('events', {
    id: newId(),
    caseId: record.id,
    date: '2019-03-03',
    title: 'Judgment and sentence entered',
    detail: 'Superior Court of Fulton County.',
  });

  await put('tasks', {
    id: newId(),
    caseId: record.id,
    title: 'Pull the trial transcript pages for the custodial statement',
    done: false,
    priority: 'high',
    due: todayISO(),
  });

  return record;
}
