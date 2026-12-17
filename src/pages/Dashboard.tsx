import { useState } from 'react';
import type { CaseRecord, CaseType, DeadlineRecord } from '../types';
import { CASE_TYPES } from '../types';
import { Badge, Button, Card, EmptyState, Field, Icon, Modal, useToast } from '../components/ui';
import { createCase, seedDemoCase } from '../lib/cases';
import { daysUntil, formatDate, NOT_LEGAL_ADVICE } from '../lib/legal';

export default function Dashboard({
  cases,
  deadlines,
  docCount,
  onOpen,
  onChanged,
}: {
  cases: CaseRecord[];
  deadlines: DeadlineRecord[];
  docCount: number;
  onOpen: (id: string) => void;
  onChanged: () => void;
}) {
  const toast = useToast();
  const [adding, setAdding] = useState(false);
  const [seeding, setSeeding] = useState(false);
  const [form, setForm] = useState({
    title: '',
    court: '',
    caseNumber: '',
    judge: '',
    caseType: 'habeas-2254' as CaseType,
    petitioner: '',
    respondent: '',
    summary: '',
    custody: '',
  });

  const open = deadlines.filter((d) => !d.done);
  const overdue = open.filter((d) => daysUntil(d.dueDate) < 0);
  const soon = open.filter((d) => daysUntil(d.dueDate) >= 0 && daysUntil(d.dueDate) <= 30);
  const caseTitle = (id: string) => cases.find((c) => c.id === id)?.title || 'Case';

  async function saveCase() {
    if (!form.title.trim()) {
      toast.push('Give the case a title.');
      return;
    }
    const record = await createCase({
      title: form.title,
      court: form.court,
      caseNumber: form.caseNumber,
      judge: form.judge,
      caseType: form.caseType,
      parties: [
        { role: 'Petitioner', name: form.petitioner },
        { role: 'Respondent', name: form.respondent },
      ],
      summary: form.summary,
      custody: form.custody,
    });
    setAdding(false);
    setForm({ ...form, title: '', court: '', caseNumber: '', judge: '', petitioner: '', respondent: '', summary: '', custody: '' });
    onChanged();
    onOpen(record.id);
  }

  async function loadDemo() {
    setSeeding(true);
    try {
      const record = await seedDemoCase();
      onChanged();
      onOpen(record.id);
    } catch (err) {
      toast.push(err instanceof Error ? err.message : 'Could not load the demo case.');
    } finally {
      setSeeding(false);
    }
  }

  return (
    <>
      <div className="page-head">
        <div>
          <div className="eyebrow">Pro Se Desk</div>
          <h1>Your cases</h1>
          <p className="sub">Case files, documents, deadlines and memory. Everything stays on this device.</p>
        </div>
        <div className="row">
          <Button variant="ghost" onClick={loadDemo} loading={seeding}>
            <Icon name="spark" /> Demo case
          </Button>
          <Button onClick={() => setAdding(true)}>
            <Icon name="plus" /> New case
          </Button>
        </div>
      </div>

      <div className="grid cols-4" style={{ marginBottom: 16 }}>
        <Card tight>
          <div className="stat">{cases.filter((c) => c.status === 'active').length}</div>
          <div className="stat-label">Active cases</div>
        </Card>
        <Card tight>
          <div className="stat">{docCount}</div>
          <div className="stat-label">Documents</div>
        </Card>
        <Card tight>
          <div className="stat" style={{ color: soon.length ? 'var(--accent-ink)' : undefined }}>
            {soon.length}
          </div>
          <div className="stat-label">Due in 30 days</div>
        </Card>
        <Card tight>
          <div className="stat" style={{ color: overdue.length ? 'var(--danger)' : undefined }}>
            {overdue.length}
          </div>
          <div className="stat-label">Overdue</div>
        </Card>
      </div>

      <div className="grid cols-3">
        <div style={{ gridColumn: 'span 2' }}>
          {cases.length === 0 ? (
            <Card title="Start here">
              <EmptyState title="No cases yet">
                <p style={{ margin: '6px 0 14px' }}>
                  Make a case, then add the filings, orders and letters you already have. Pro Se Desk reads them, finds the text,
                  runs OCR when a scan has no text, and keeps a searchable memory of the file.
                </p>
                <div className="row" style={{ justifyContent: 'center' }}>
                  <Button onClick={() => setAdding(true)}>
                    <Icon name="plus" /> New case
                  </Button>
                  <Button variant="ghost" onClick={loadDemo} loading={seeding}>
                    Open the demo case
                  </Button>
                </div>
              </EmptyState>
            </Card>
          ) : (
            <div className="grid cols-2">
              {cases.map((c) => {
                const next = open.find((d) => d.caseId === c.id);
                return (
                  <button key={c.id} className="card case-card" onClick={() => onOpen(c.id)}>
                    <div className="row between" style={{ marginBottom: 6 }}>
                      <Badge tone={c.status === 'active' ? 'ok' : 'plain'}>{c.status}</Badge>
                      <Icon name="arrow" />
                    </div>
                    <h3>{c.title}</h3>
                    <div className="item-sub">{c.court || 'Court not set'}</div>
                    <div className="item-sub mono" style={{ marginTop: 3 }}>
                      {c.caseNumber || 'No. —'}
                    </div>
                    <div style={{ marginTop: 10 }}>
                      {next ? (
                        <span className="hint">
                          Next: {next.title} · {formatDate(next.dueDate)}
                        </span>
                      ) : (
                        <span className="hint">No open deadlines</span>
                      )}
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </div>

        <div className="stack">
          <Card title="Next deadlines" action={<Icon name="calendar" />}>
            {open.length === 0 ? (
              <p className="hint" style={{ margin: 0 }}>
                No open deadlines. Add them inside a case. The court’s rules and orders control the real date.
              </p>
            ) : (
              <div className="list">
                {open.slice(0, 6).map((d) => {
                  const days = daysUntil(d.dueDate);
                  return (
                    <div key={d.id} className="item" style={{ padding: '8px 10px' }}>
                      <div className="item-main">
                        <div className="item-title" style={{ fontSize: 13.5 }}>
                          {d.title}
                        </div>
                        <div className="item-sub">{caseTitle(d.caseId)}</div>
                      </div>
                      <Badge tone={days < 0 ? 'danger' : days <= 7 ? 'warn' : 'plain'}>
                        {days < 0 ? `${Math.abs(days)}d late` : days === 0 ? 'today' : `${days}d`}
                      </Badge>
                    </div>
                  );
                })}
              </div>
            )}
          </Card>

          <Card title="How this works">
            <ol style={{ margin: 0, paddingLeft: 18, fontSize: 13, color: 'var(--ink-2)', lineHeight: 1.6 }}>
              <li>Add a case and your documents.</li>
              <li>Each file is read. Scans go through OCR.</li>
              <li>Text is cleaned, split into legal chunks, and indexed.</li>
              <li>You ask questions. Answers cite the page.</li>
            </ol>
            <hr className="divider" />
            <p className="hint" style={{ margin: 0 }}>
              {NOT_LEGAL_ADVICE}
            </p>
          </Card>
        </div>
      </div>

      {adding ? (
        <Modal
          title="New case"
          onClose={() => setAdding(false)}
          footer={
            <>
              <Button variant="ghost" onClick={() => setAdding(false)}>
                Cancel
              </Button>
              <Button onClick={saveCase}>Create case</Button>
            </>
          }
        >
          <div className="grid cols-2">
            <Field label="Case title" style={{ gridColumn: 'span 2' }}>
              <input
                className="input"
                value={form.title}
                onChange={(e) => setForm({ ...form, title: e.target.value })}
                placeholder="Smith v. Warden"
              />
            </Field>
            <Field label="Court">
              <input
                className="input"
                value={form.court}
                onChange={(e) => setForm({ ...form, court: e.target.value })}
                placeholder="U.S. District Court, N.D. Ga."
              />
            </Field>
            <Field label="Case number">
              <input
                className="input"
                value={form.caseNumber}
                onChange={(e) => setForm({ ...form, caseNumber: e.target.value })}
                placeholder="1:24-cv-01234"
              />
            </Field>
            <Field label="Case type" style={{ gridColumn: 'span 2' }}>
              <select
                className="select"
                value={form.caseType}
                onChange={(e) => setForm({ ...form, caseType: e.target.value as CaseType })}
              >
                {CASE_TYPES.map((t) => (
                  <option key={t.value} value={t.value}>
                    {t.label}
                  </option>
                ))}
              </select>
            </Field>
            <Field label="You (petitioner)">
              <input
                className="input"
                value={form.petitioner}
                onChange={(e) => setForm({ ...form, petitioner: e.target.value })}
                placeholder="Your name"
              />
            </Field>
            <Field label="Respondent">
              <input
                className="input"
                value={form.respondent}
                onChange={(e) => setForm({ ...form, respondent: e.target.value })}
                placeholder="Warden / State / United States"
              />
            </Field>
            <Field label="Judge">
              <input
                className="input"
                value={form.judge}
                onChange={(e) => setForm({ ...form, judge: e.target.value })}
              />
            </Field>
            <Field label="Custody">
              <input
                className="input"
                value={form.custody}
                onChange={(e) => setForm({ ...form, custody: e.target.value })}
                placeholder="Facility, or release status"
              />
            </Field>
            <Field label="Short summary" style={{ gridColumn: 'span 2' }}>
              <textarea
                className="textarea"
                value={form.summary}
                onChange={(e) => setForm({ ...form, summary: e.target.value })}
                placeholder="What this case is about, in your own words."
              />
            </Field>
          </div>
        </Modal>
      ) : null}
    </>
  );
}
