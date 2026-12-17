import { useState } from 'react';
import type {
  DeadlineRecord,
  ExhibitRecord,
  IssueRecord,
  IssueStatus,
  TaskRecord,
  TimelineEvent,
} from '../types';
import { Badge, Button, Card, EmptyState, Field, Icon, useToast } from '../components/ui';
import { newId, put, remove } from '../lib/db';
import {
  DEADLINE_PRESETS,
  computeDue,
  daysUntil,
  formatDate,
  NOT_LEGAL_ADVICE,
  todayISO,
} from '../lib/legal';

export function DeadlinesTab({
  caseId,
  deadlines,
  reload,
}: {
  caseId: string;
  deadlines: DeadlineRecord[];
  reload: () => void;
}) {
  const toast = useToast();
  const [presetId, setPresetId] = useState(DEADLINE_PRESETS[0].id);
  const [trigger, setTrigger] = useState(todayISO());
  const [title, setTitle] = useState(DEADLINE_PRESETS[0].label);
  const [due, setDue] = useState(computeDue(todayISO(), DEADLINE_PRESETS[0]));
  const [notes, setNotes] = useState('');

  const preset = DEADLINE_PRESETS.find((p) => p.id === presetId) || DEADLINE_PRESETS[0];

  function choosePreset(id: string) {
    const next = DEADLINE_PRESETS.find((p) => p.id === id) || DEADLINE_PRESETS[0];
    setPresetId(id);
    setTitle(next.label);
    setDue(computeDue(trigger, next));
    setNotes(next.note);
  }

  async function add() {
    if (!title.trim() || !due) return;
    await put<DeadlineRecord>('deadlines', {
      id: newId(),
      caseId,
      title: title.trim(),
      dueDate: due,
      trigger: trigger || undefined,
      ruleId: preset.id,
      notes: notes.trim() || undefined,
      kind: preset.kind,
      done: false,
    });
    toast.push('Deadline added.');
    reload();
  }

  const sorted = [...deadlines].sort((a, b) => a.dueDate.localeCompare(b.dueDate));

  return (
    <div className="grid cols-3">
      <div style={{ gridColumn: 'span 2' }} className="stack">
        <Card title="Deadlines" action={<Badge tone="plain">{deadlines.filter((d) => !d.done).length} open</Badge>}>
          {sorted.length === 0 ? (
            <EmptyState title="No deadlines yet">
              Add a date from an order or a rule. Mark the trigger, and the calculator counts forward.
            </EmptyState>
          ) : (
            <div className="list">
              {sorted.map((d) => {
                const days = daysUntil(d.dueDate);
                return (
                  <div key={d.id} className="item" style={{ alignItems: 'flex-start' }}>
                    <button
                      className="icon-btn"
                      title={d.done ? 'Mark open' : 'Mark done'}
                      onClick={async () => {
                        await put('deadlines', { ...d, done: !d.done });
                        reload();
                      }}
                      style={d.done ? { background: 'var(--ok-soft)', borderColor: '#c5ddcf', color: 'var(--ok)' } : undefined}
                    >
                      <Icon name="check" />
                    </button>
                    <div className="item-main" style={{ whiteSpace: 'normal' }}>
                      <div className="item-title" style={{ whiteSpace: 'normal', textDecoration: d.done ? 'line-through' : undefined }}>
                        {d.title}
                      </div>
                      <div className="item-sub" style={{ whiteSpace: 'normal' }}>
                        {formatDate(d.dueDate)}
                        {d.trigger ? ` · from ${formatDate(d.trigger)}` : ''}
                        {d.kind ? ` · ${d.kind}` : ''}
                      </div>
                      {d.notes ? (
                        <div className="hint" style={{ marginTop: 4 }}>
                          {d.notes}
                        </div>
                      ) : null}
                    </div>
                    {!d.done ? (
                      <Badge tone={days < 0 ? 'danger' : days <= 7 ? 'warn' : 'plain'}>
                        {days < 0 ? `${Math.abs(days)}d late` : days === 0 ? 'today' : `${days}d`}
                      </Badge>
                    ) : (
                      <Badge tone="ok">done</Badge>
                    )}
                    <button
                      className="icon-btn"
                      onClick={async () => {
                        await remove('deadlines', d.id);
                        reload();
                      }}
                      aria-label="Delete deadline"
                    >
                      <Icon name="trash" />
                    </button>
                  </div>
                );
              })}
            </div>
          )}
        </Card>
        <div className="notice warn">{NOT_LEGAL_ADVICE}</div>
      </div>

      <Card title="Add a deadline">
        <div className="stack">
          <Field label="Rule or template">
            <select className="select" value={presetId} onChange={(e) => choosePreset(e.target.value)}>
              {DEADLINE_PRESETS.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.label}
                </option>
              ))}
            </select>
          </Field>
          <Field label="Trigger date" hint="The date the clock starts.">
            <input
              type="date"
              className="input"
              value={trigger}
              onChange={(e) => {
                setTrigger(e.target.value);
                setDue(computeDue(e.target.value, preset));
              }}
            />
          </Field>
          <Field label="Due date" hint="Edit this if the order gives a different date.">
            <input type="date" className="input" value={due} onChange={(e) => setDue(e.target.value)} />
          </Field>
          <Field label="Title">
            <input className="input" value={title} onChange={(e) => setTitle(e.target.value)} />
          </Field>
          <Field label="Note">
            <textarea className="textarea" value={notes} onChange={(e) => setNotes(e.target.value)} />
          </Field>
          <Button onClick={add}>
            <Icon name="plus" /> Add deadline
          </Button>
        </div>
      </Card>
    </div>
  );
}

export function TimelineTab({
  caseId,
  events,
  reload,
}: {
  caseId: string;
  events: TimelineEvent[];
  reload: () => void;
}) {
  const [date, setDate] = useState(todayISO());
  const [title, setTitle] = useState('');
  const [detail, setDetail] = useState('');

  async function add() {
    if (!title.trim()) return;
    await put<TimelineEvent>('events', {
      id: newId(),
      caseId,
      date,
      title: title.trim(),
      detail: detail.trim() || undefined,
    });
    setTitle('');
    setDetail('');
    reload();
  }

  return (
    <div className="grid cols-3">
      <div style={{ gridColumn: 'span 2' }}>
        <Card title="Chronology" action={<Badge tone="plain">{events.length} events</Badge>}>
          {events.length === 0 ? (
            <EmptyState title="No events yet">
              Add the dates that matter: judgment, appeal, denial, filing, service.
            </EmptyState>
          ) : (
            <div className="list">
              {events.map((e) => (
                <div key={e.id} className="item" style={{ alignItems: 'flex-start' }}>
                  <div style={{ minWidth: 86, color: 'var(--accent-ink)', fontWeight: 600, fontSize: 12.5 }}>{formatDate(e.date)}</div>
                  <div className="item-main" style={{ whiteSpace: 'normal' }}>
                    <div className="item-title" style={{ whiteSpace: 'normal' }}>
                      {e.title}
                    </div>
                    {e.detail ? <div className="hint">{e.detail}</div> : null}
                  </div>
                  <button
                    className="icon-btn"
                    onClick={async () => {
                      await remove('events', e.id);
                      reload();
                    }}
                    aria-label="Delete event"
                  >
                    <Icon name="trash" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>
      <Card title="Add event">
        <div className="stack">
          <Field label="Date">
            <input type="date" className="input" value={date} onChange={(e) => setDate(e.target.value)} />
          </Field>
          <Field label="What happened">
            <input className="input" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="Court denied certiorari" />
          </Field>
          <Field label="Detail">
            <textarea className="textarea" value={detail} onChange={(e) => setDetail(e.target.value)} />
          </Field>
          <Button onClick={add}>
            <Icon name="plus" /> Add event
          </Button>
        </div>
      </Card>
    </div>
  );
}

const ISSUE_STATUSES: IssueStatus[] = ['open', 'researched', 'exhausted', 'defaulted', 'resolved'];

export function IssuesTab({
  caseId,
  issues,
  reload,
}: {
  caseId: string;
  issues: IssueRecord[];
  reload: () => void;
}) {
  const [title, setTitle] = useState('');
  const [notes, setNotes] = useState('');
  const [authorities, setAuthorities] = useState('');

  async function add() {
    if (!title.trim()) return;
    await put<IssueRecord>('issues', {
      id: newId(),
      caseId,
      title: title.trim(),
      status: 'open',
      notes: notes.trim(),
      authorities: authorities
        .split(',')
        .map((a) => a.trim())
        .filter(Boolean),
    });
    setTitle('');
    setNotes('');
    setAuthorities('');
    reload();
  }

  return (
    <div className="grid cols-3">
      <div style={{ gridColumn: 'span 2' }} className="stack">
        <Card title="Claims and issues" action={<Badge tone="plain">{issues.length}</Badge>}>
          {issues.length === 0 ? (
            <EmptyState title="No issues yet">
              One entry per claim. Track whether the record shows exhaustion and whether the claim faces a default risk.
            </EmptyState>
          ) : (
            <div className="list">
              {issues.map((issue) => (
                <div key={issue.id} className="item" style={{ alignItems: 'flex-start' }}>
                  <div className="item-main" style={{ whiteSpace: 'normal' }}>
                    <div className="item-title" style={{ whiteSpace: 'normal' }}>
                      {issue.title}
                    </div>
                    {issue.notes ? (
                      <div className="hint" style={{ marginTop: 3 }}>
                        {issue.notes}
                      </div>
                    ) : null}
                    {issue.authorities?.length ? (
                      <div className="row" style={{ marginTop: 6 }}>
                        {issue.authorities.map((a) => (
                          <span key={a} className="mono" style={{ color: 'var(--accent-ink)' }}>
                            {a}
                          </span>
                        ))}
                      </div>
                    ) : null}
                  </div>
                  <select
                    className="select"
                    style={{ width: 130 }}
                    value={issue.status}
                    onChange={async (e) => {
                      await put('issues', { ...issue, status: e.target.value as IssueStatus });
                      reload();
                    }}
                  >
                    {ISSUE_STATUSES.map((s) => (
                      <option key={s} value={s}>
                        {s}
                      </option>
                    ))}
                  </select>
                  <button
                    className="icon-btn"
                    onClick={async () => {
                      await remove('issues', issue.id);
                      reload();
                    }}
                    aria-label="Delete issue"
                  >
                    <Icon name="trash" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>
      <Card title="Add issue">
        <div className="stack">
          <Field label="Claim">
            <input className="input" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="Ground one — unrecorded statement" />
          </Field>
          <Field label="Notes">
            <textarea className="textarea" value={notes} onChange={(e) => setNotes(e.target.value)} />
          </Field>
          <Field label="Authorities" hint="Comma separated. Check each one before you rely on it.">
            <input className="input" value={authorities} onChange={(e) => setAuthorities(e.target.value)} />
          </Field>
          <Button onClick={add}>
            <Icon name="plus" /> Add issue
          </Button>
        </div>
      </Card>
    </div>
  );
}

export function ExhibitsTab({
  caseId,
  exhibits,
  reload,
}: {
  caseId: string;
  exhibits: ExhibitRecord[];
  reload: () => void;
}) {
  const [label, setLabel] = useState('');
  const [description, setDescription] = useState('');
  const [bates, setBates] = useState('');

  async function add() {
    if (!label.trim() || !description.trim()) return;
    await put<ExhibitRecord>('exhibits', {
      id: newId(),
      caseId,
      label: label.trim(),
      description: description.trim(),
      bates: bates.trim() || undefined,
      admitted: false,
    });
    setLabel('');
    setDescription('');
    setBates('');
    reload();
  }

  return (
    <div className="grid cols-3">
      <div style={{ gridColumn: 'span 2' }}>
        <Card title="Exhibit list" action={<Badge tone="plain">{exhibits.length}</Badge>}>
          {exhibits.length === 0 ? (
            <EmptyState title="No exhibits yet">
              Add each exhibit with a label and one line of description. The draft builder makes an index from this list.
            </EmptyState>
          ) : (
            <div className="list">
              {exhibits.map((ex) => (
                <div key={ex.id} className="item">
                  <Badge tone="plain">{ex.label}</Badge>
                  <div className="item-main" style={{ whiteSpace: 'normal' }}>
                    <div className="item-title" style={{ whiteSpace: 'normal' }}>
                      {ex.description}
                    </div>
                    {ex.bates ? <div className="item-sub mono">{ex.bates}</div> : null}
                  </div>
                  <label className="row" style={{ gap: 5, fontSize: 12, color: 'var(--ink-3)' }}>
                    <input
                      type="checkbox"
                      checked={ex.admitted}
                      onChange={async (e) => {
                        await put('exhibits', { ...ex, admitted: e.target.checked });
                        reload();
                      }}
                    />
                    admitted
                  </label>
                  <button
                    className="icon-btn"
                    onClick={async () => {
                      await remove('exhibits', ex.id);
                      reload();
                    }}
                    aria-label="Delete exhibit"
                  >
                    <Icon name="trash" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>
      <Card title="Add exhibit">
        <div className="stack">
          <Field label="Label">
            <input className="input" value={label} onChange={(e) => setLabel(e.target.value)} placeholder="A" />
          </Field>
          <Field label="Description">
            <textarea className="textarea" value={description} onChange={(e) => setDescription(e.target.value)} />
          </Field>
          <Field label="Bates / page range">
            <input className="input" value={bates} onChange={(e) => setBates(e.target.value)} placeholder="SAMPLE-0001–0012" />
          </Field>
          <Button onClick={add}>
            <Icon name="plus" /> Add exhibit
          </Button>
        </div>
      </Card>
    </div>
  );
}

export function TasksCard({
  caseId,
  tasks,
  reload,
}: {
  caseId: string;
  tasks: TaskRecord[];
  reload: () => void;
}) {
  const [title, setTitle] = useState('');

  async function add() {
    if (!title.trim()) return;
    await put<TaskRecord>('tasks', {
      id: newId(),
      caseId,
      title: title.trim(),
      done: false,
      priority: 'normal',
      due: todayISO(),
    });
    setTitle('');
    reload();
  }

  return (
    <Card title="Tasks" action={<Badge tone="plain">{tasks.filter((t) => !t.done).length} open</Badge>}>
      <div className="stack">
        {tasks.length === 0 ? <p className="hint">No tasks yet.</p> : null}
        {[...tasks].sort((a, b) => Number(a.done) - Number(b.done)).map((t) => (
          <div key={t.id} className="row" style={{ gap: 8 }}>
            <input
              type="checkbox"
              checked={t.done}
              onChange={async (e) => {
                await put('tasks', { ...t, done: e.target.checked });
                reload();
              }}
            />
            <span style={{ flex: 1, fontSize: 13.5, textDecoration: t.done ? 'line-through' : undefined, color: t.done ? 'var(--ink-3)' : undefined }}>
              {t.title}
            </span>
            <button
              className="icon-btn"
              onClick={async () => {
                await remove('tasks', t.id);
                reload();
              }}
              aria-label="Delete task"
            >
              <Icon name="trash" />
            </button>
          </div>
        ))}
        <div className="row" style={{ marginTop: 4 }}>
          <input
            className="input"
            value={title}
            placeholder="Add a task"
            onChange={(e) => setTitle(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && add()}
          />
          <Button variant="ghost" onClick={add}>
            Add
          </Button>
        </div>
      </div>
    </Card>
  );
}
