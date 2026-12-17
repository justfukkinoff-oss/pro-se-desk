import { useEffect, useState } from 'react';
import type { CaseRecord, CaseType, Party, Provider, Settings, Tab } from '../types';
import { CASE_TYPES } from '../types';
import { Badge, Button, Card, Field, Icon, Spinner, useToast } from '../components/ui';
import { deleteCase } from '../lib/cases';
import { put, newId } from '../lib/db';
import { useCaseBundle } from '../lib/hooks';
import { daysUntil, formatDate, NOT_LEGAL_ADVICE } from '../lib/legal';
import { DeadlinesTab, ExhibitsTab, IssuesTab, TasksCard, TimelineTab } from './CaseExtras';
import Documents from './Documents';
import Assistant from './Assistant';
import Memory from './Memory';
import Draft from './Draft';

const TABS: { id: Tab; label: string }[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'documents', label: 'Documents' },
  { id: 'assistant', label: 'Assistant' },
  { id: 'memory', label: 'Memory' },
  { id: 'deadlines', label: 'Deadlines' },
  { id: 'timeline', label: 'Timeline' },
  { id: 'issues', label: 'Issues' },
  { id: 'exhibits', label: 'Exhibits' },
  { id: 'draft', label: 'Draft' },
];

export default function CasePage({
  caseId,
  tab,
  docId,
  settings,
  provider,
  onTab,
  onBack,
  onRefresh,
  onOpenDoc,
}: {
  caseId: string;
  tab: Tab;
  docId?: string;
  settings: Settings;
  provider?: Provider;
  onTab: (tab: Tab, docId?: string) => void;
  onBack: () => void;
  onRefresh: () => void;
  onOpenDoc: (docId: string) => void;
}) {
  const toast = useToast();
  const { data, loading, reload } = useCaseBundle(caseId);

  const refreshAll = () => {
    reload();
    onRefresh();
  };

  if (loading && !data.caseRec) {
    return (
      <div className="card" style={{ display: 'flex', gap: 10, alignItems: 'center' }}>
        <Spinner dark /> Loading the case…
      </div>
    );
  }

  if (!data.caseRec) {
    return (
      <Card title="Case not found">
        <p className="hint">This case is not in this browser. It may have been deleted, or it lives in another browser.</p>
        <Button onClick={onBack}>Back to cases</Button>
      </Card>
    );
  }

  const c = data.caseRec;
  const openDeadlines = data.deadlines.filter((d) => !d.done);

  return (
    <>
      <div className="page-head">
        <div style={{ minWidth: 0 }}>
          <button className="btn ghost small" onClick={onBack} style={{ marginBottom: 10 }}>
            ← Cases
          </button>
          <h1 style={{ fontSize: 24 }}>{c.title}</h1>
          <div className="sub" style={{ marginTop: 4 }}>
            {c.court || 'Court not set'}
            {c.caseNumber ? ` · No. ${c.caseNumber}` : ''}
            {c.judge ? ` · ${c.judge}` : ''}
          </div>
        </div>
        <div className="row">
          <Badge tone={c.status === 'active' ? 'ok' : 'plain'}>{c.status}</Badge>
          {openDeadlines[0] ? (
            <Badge tone={daysUntil(openDeadlines[0].dueDate) < 0 ? 'danger' : 'warn'}>
              Next: {formatDate(openDeadlines[0].dueDate)}
            </Badge>
          ) : null}
        </div>
      </div>

      <div className="tabs">
        {TABS.map((t) => (
          <button key={t.id} className={'tab' + (tab === t.id ? ' active' : '')} onClick={() => onTab(t.id)}>
            {t.label}
          </button>
        ))}
      </div>

      {tab === 'overview' ? (
        <Overview
          caseRec={c}
          bundle={data}
          reload={refreshAll}
          onTab={onTab}
          onBack={onBack}
          toast={toast.push}
        />
      ) : null}

      {tab === 'documents' ? (
        <Documents
          caseId={caseId}
          docs={data.docs}
          settings={settings}
          focusDocId={docId}
          onClearFocus={() => onTab('documents')}
          reload={refreshAll}
        />
      ) : null}

      {tab === 'assistant' ? (
        <Assistant
          caseRec={c}
          bundle={data}
          settings={settings}
          provider={provider}
          reload={reload}
          onSettingsChanged={onRefresh}
          onOpenDoc={onOpenDoc}
        />
      ) : null}

      {tab === 'memory' ? (
        <Memory caseRec={c} bundle={data} settings={settings} reload={reload} onOpenDoc={(id) => onOpenDoc(id)} />
      ) : null}

      {tab === 'deadlines' ? <DeadlinesTab caseId={caseId} deadlines={data.deadlines} reload={refreshAll} /> : null}
      {tab === 'timeline' ? <TimelineTab caseId={caseId} events={data.events} reload={refreshAll} /> : null}
      {tab === 'issues' ? <IssuesTab caseId={caseId} issues={data.issues} reload={refreshAll} /> : null}
      {tab === 'exhibits' ? <ExhibitsTab caseId={caseId} exhibits={data.exhibits} reload={refreshAll} /> : null}
      {tab === 'draft' ? <Draft caseRec={c} bundle={data} /> : null}
    </>
  );
}

function Overview({
  caseRec,
  bundle,
  reload,
  onTab,
  onBack,
  toast,
}: {
  caseRec: CaseRecord;
  bundle: ReturnType<typeof useCaseBundle>['data'];
  reload: () => void;
  onTab: (tab: Tab) => void;
  onBack: () => void;
  toast: (message: string) => void;
}) {
  const [form, setForm] = useState<CaseRecord>(caseRec);

  useEffect(() => {
    setForm(caseRec);
  }, [caseRec.id, caseRec.updatedAt]);

  async function save() {
    await put('cases', { ...form, updatedAt: Date.now() });
    toast('Case saved.');
    reload();
  }

  const openDeadlines = bundle.deadlines.filter((d) => !d.done);

  return (
    <div className="grid cols-3" style={{ alignItems: 'start' }}>
      <div style={{ gridColumn: 'span 2' }} className="stack">
        <Card title="Case details" action={<Button size="small" onClick={save}>Save</Button>}>
          <div className="grid cols-2">
            <Field label="Title" style={{ gridColumn: 'span 2' }}>
              <input className="input" value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} />
            </Field>
            <Field label="Court">
              <input className="input" value={form.court} onChange={(e) => setForm({ ...form, court: e.target.value })} />
            </Field>
            <Field label="Case number">
              <input className="input" value={form.caseNumber} onChange={(e) => setForm({ ...form, caseNumber: e.target.value })} />
            </Field>
            <Field label="Judge">
              <input className="input" value={form.judge || ''} onChange={(e) => setForm({ ...form, judge: e.target.value })} />
            </Field>
            <Field label="Case type">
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
            <Field label="Status">
              <select
                className="select"
                value={form.status}
                onChange={(e) => setForm({ ...form, status: e.target.value as CaseRecord['status'] })}
              >
                <option value="active">active</option>
                <option value="stayed">stayed</option>
                <option value="closed">closed</option>
              </select>
            </Field>
            <Field label="Custody">
              <input className="input" value={form.custody || ''} onChange={(e) => setForm({ ...form, custody: e.target.value })} />
            </Field>
            <Field label="Summary" style={{ gridColumn: 'span 2' }}>
              <textarea
                className="textarea"
                value={form.summary}
                onChange={(e) => setForm({ ...form, summary: e.target.value })}
                placeholder="One paragraph: what happened, what you ask for, and where the case stands."
              />
            </Field>
          </div>

          <hr className="divider" />
          <div className="row between" style={{ marginBottom: 8 }}>
            <h3 style={{ fontSize: 14 }}>Parties</h3>
            <Button
              size="small"
              variant="ghost"
              onClick={() => setForm({ ...form, parties: [...form.parties, { role: 'Other', name: '' }] })}
            >
              Add party
            </Button>
          </div>
          <div className="stack">
            {form.parties.map((p, i) => (
              <div key={i} className="row">
                <input
                  className="input"
                  style={{ width: 130 }}
                  value={p.role}
                  onChange={(e) => {
                    const parties = [...form.parties];
                    parties[i] = { ...p, role: e.target.value };
                    setForm({ ...form, parties });
                  }}
                />
                <input
                  className="input"
                  style={{ flex: 1, minWidth: 160 }}
                  value={p.name}
                  onChange={(e) => {
                    const parties = [...form.parties];
                    parties[i] = { ...p, name: e.target.value };
                    setForm({ ...form, parties });
                  }}
                />
                <button
                  className="icon-btn"
                  onClick={() => setForm({ ...form, parties: form.parties.filter((_, idx) => idx !== i) })}
                  aria-label="Remove party"
                >
                  <Icon name="trash" />
                </button>
              </div>
            ))}
            {form.parties.length === 0 ? (
              <Button size="small" variant="ghost" onClick={() => setForm({ ...form, parties: [{ role: 'Petitioner', name: '' }] as Party[] })}>
                Add the first party
              </Button>
            ) : null}
          </div>
        </Card>

        <TasksCard caseId={caseRec.id} tasks={bundle.tasks} reload={reload} />

        <Card title="Recent documents" action={<Button size="small" variant="ghost" onClick={() => onTab('documents')}>Open</Button>}>
          {bundle.docs.length === 0 ? (
            <p className="hint" style={{ margin: 0 }}>
              No documents yet. Add the petition, orders, the answer and letters.
            </p>
          ) : (
            <div className="list">
              {bundle.docs.slice(0, 4).map((d) => (
                <div key={d.id} className="item">
                  <Icon name="doc" />
                  <div className="item-main">
                    <div className="item-title">{d.name}</div>
                    <div className="item-sub">
                      {d.docType} · {d.pageCount} p. · {d.status}
                    </div>
                  </div>
                  <button
                    className="icon-btn"
                    aria-label="Open document"
                    onClick={() => {
                      onTab('documents');
                      window.location.hash = `#/case/${caseRec.id}/documents/${d.id}`;
                    }}
                  >
                    <Icon name="arrow" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>

      <div className="stack">
        <Card title="At a glance">
          <div className="grid cols-2" style={{ gap: 10 }}>
            <div>
              <div className="stat">{bundle.docs.length}</div>
              <div className="stat-label">Documents</div>
            </div>
            <div>
              <div className="stat">{bundle.chunkCount}</div>
              <div className="stat-label">Chunks</div>
            </div>
            <div>
              <div className="stat">{bundle.memories.length}</div>
              <div className="stat-label">Memories</div>
            </div>
            <div>
              <div className="stat">{openDeadlines.length}</div>
              <div className="stat-label">Open dates</div>
            </div>
          </div>
          <hr className="divider" />
          <div className="stack" style={{ gap: 6 }}>
            {openDeadlines.slice(0, 3).map((d) => (
              <div key={d.id} className="row between" style={{ fontSize: 12.5 }}>
                <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{d.title}</span>
                <Badge tone={daysUntil(d.dueDate) < 0 ? 'danger' : 'plain'}>{formatDate(d.dueDate)}</Badge>
              </div>
            ))}
            {openDeadlines.length === 0 ? <p className="hint" style={{ margin: 0 }}>No open deadlines.</p> : null}
          </div>
        </Card>

        <Card title="Quick actions">
          <div className="stack">
            <Button variant="ghost" onClick={() => onTab('documents')}>
              <Icon name="folder" /> Add documents
            </Button>
            <Button variant="ghost" onClick={() => onTab('assistant')}>
              <Icon name="chat" /> Ask about the file
            </Button>
            <Button variant="ghost" onClick={() => onTab('deadlines')}>
              <Icon name="calendar" /> Add a deadline
            </Button>
            <Button variant="ghost" onClick={() => onTab('draft')}>
              <Icon name="doc" /> Draft a filing
            </Button>
          </div>
        </Card>

        <Card title="Danger zone">
          <p className="hint">Deleting a case removes its documents, index and memory from this browser.</p>
          <Button
            variant="danger"
            onClick={async () => {
              if (!confirm(`Delete \"${caseRec.title}\" and all of its records?`)) return;
              await deleteCase(caseRec.id);
              onBack();
            }}
          >
            <Icon name="trash" /> Delete case
          </Button>
        </Card>

        <p className="hint">{NOT_LEGAL_ADVICE}</p>
      </div>
    </div>
  );
}
