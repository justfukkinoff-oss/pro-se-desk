import { useState } from 'react';
import type { CaseBundle } from '../lib/hooks';
import type { CaseRecord, ChunkRecord, MemoryKind, MemoryRecord, Provider, SearchHit, Settings } from '../types';
import { Badge, Button, Card, EmptyState, Field, Icon, useToast } from '../components/ui';
import { newId, put, remove } from '../lib/db';
import { resolveEmbedConfig } from '../lib/embed';
import { caseCitationIndex, searchChunks } from '../lib/search';
import { useAsync } from '../lib/hooks';
import { formatDate } from '../lib/legal';

const KINDS: MemoryKind[] = ['fact', 'holding', 'deadline', 'party', 'strategy', 'note'];

export default function Memory({
  caseRec,
  bundle,
  settings,
  reload,
  onOpenDoc,
}: {
  caseRec: CaseRecord;
  bundle: CaseBundle;
  settings: Settings;
  reload: () => void;
  onOpenDoc: (id: string, page?: number) => void;
}) {
  const toast = useToast();
  const [query, setQuery] = useState('');
  const [hits, setHits] = useState<SearchHit[]>([]);
  const [searching, setSearching] = useState(false);
  const [text, setText] = useState('');
  const [kind, setKind] = useState<MemoryKind>('fact');
  const [importance, setImportance] = useState(3);

  const citations = useAsync(
    () => caseCitationIndex(caseRec.id),
    [caseRec.id, bundle.chunkCount],
    [] as { citation: string; chunks: ChunkRecord[] }[]
  );

  async function search() {
    if (!query.trim()) return;
    setSearching(true);
    const embed = await resolveEmbedConfig(settings);
    setHits(await searchChunks(caseRec.id, query, { limit: 12, embed }));
    setSearching(false);
  }

  async function addMemory() {
    if (!text.trim()) return;
    await put<MemoryRecord>('memories', {
      id: newId(),
      caseId: caseRec.id,
      text: text.trim(),
      kind,
      importance,
      createdAt: Date.now(),
    });
    setText('');
    toast.push('Memory saved.');
    reload();
  }

  return (
    <div className="grid cols-3" style={{ alignItems: 'start' }}>
      <div style={{ gridColumn: 'span 2' }} className="stack">
        <Card title="Search the record">
          <div className="row">
            <input
              className="input"
              value={query}
              placeholder="e.g. tolling while state habeas pending"
              onChange={(e) => setQuery(e.target.value)}
              onKeyDown={(e) => e.key === 'Enter' && search()}
            />
            <Button onClick={search} loading={searching}>
              <Icon name="search" /> Search
            </Button>
          </div>
          {hits.length ? (
            <div className="list" style={{ marginTop: 12 }}>
              {hits.map((h) => (
                <button key={h.chunk.id} className="item" style={{ textAlign: 'left', cursor: 'pointer' }} onClick={() => onOpenDoc(h.chunk.docId, h.chunk.page)}>
                  <div className="item-main" style={{ whiteSpace: 'normal' }}>
                    <div className="item-title" style={{ whiteSpace: 'normal', fontSize: 13 }}>
                      {h.chunk.docName} · p. {h.chunk.page}
                      {h.chunk.section ? ` · ${h.chunk.section}` : ''}
                    </div>
                    <div className="hint" style={{ marginTop: 2 }}>
                      {h.chunk.text.slice(0, 220).replace(/\s+/g, ' ')}…
                    </div>
                  </div>
                  <Badge tone="plain">{h.score.toFixed(2)}</Badge>
                </button>
              ))}
            </div>
          ) : (
            <p className="hint" style={{ marginTop: 10 }}>
              Hybrid search: rare words weigh more, and the vector score finds related passages.
            </p>
          )}
        </Card>

        <Card title="Cold memory" action={<Badge tone="plain">{bundle.memories.length}</Badge>}>
          {bundle.memories.length === 0 ? (
            <EmptyState title="No memories yet">
              Save facts here: dates, holdings, party details, strategy notes. Chat sees the important ones.
            </EmptyState>
          ) : (
            <div className="list">
              {bundle.memories.map((m) => (
                <div key={m.id} className="item" style={{ alignItems: 'flex-start' }}>
                  <Badge tone="blue">{m.kind}</Badge>
                  <div className="item-main" style={{ whiteSpace: 'normal' }}>
                    <div style={{ fontSize: 13.5 }}>{m.text}</div>
                    <div className="item-sub">{formatDate(new Date(m.createdAt).toISOString().slice(0, 10))}</div>
                  </div>
                  <div className="row" style={{ gap: 4 }}>
                    <select
                      className="select"
                      style={{ width: 66, padding: '5px 6px' }}
                      value={m.importance}
                      onChange={async (e) => {
                        await put('memories', { ...m, importance: Number(e.target.value) });
                        reload();
                      }}
                    >
                      {[1, 2, 3, 4, 5].map((n) => (
                        <option key={n} value={n}>
                          {n}/5
                        </option>
                      ))}
                    </select>
                    <button
                      className="icon-btn"
                      onClick={async () => {
                        await remove('memories', m.id);
                        reload();
                      }}
                      aria-label="Delete memory"
                    >
                      <Icon name="trash" />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </Card>

        <Card title="Authorities seen in this file" action={<Badge tone="plain">{citations.data.length}</Badge>}>
          {citations.data.length === 0 ? (
            <p className="hint" style={{ margin: 0 }}>
              Add documents first. Every case, statute and rule is tallied here with the pages that use it.
            </p>
          ) : (
            <div className="scroll-x">
              <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 12.5 }}>
                <thead>
                  <tr style={{ textAlign: 'left', color: 'var(--ink-3)' }}>
                    <th style={{ padding: '6px 8px' }}>Authority</th>
                    <th style={{ padding: '6px 8px' }}>Uses</th>
                    <th style={{ padding: '6px 8px' }}>Pages</th>
                  </tr>
                </thead>
                <tbody>
                  {citations.data.slice(0, 60).map((row) => (
                    <tr key={row.citation} style={{ borderTop: '1px solid var(--line)' }}>
                      <td className="mono" style={{ padding: '6px 8px' }}>{row.citation}</td>
                      <td style={{ padding: '6px 8px' }}>{row.chunks.length}</td>
                      <td style={{ padding: '6px 8px', color: 'var(--ink-3)' }}>
                        {Array.from(new Set(row.chunks.map((c) => `${c.docName} p.${c.page}`))).slice(0, 3).join('; ')}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <p className="hint" style={{ marginTop: 8 }}>
            A citation in your file is not proof the case exists or says this. Check each one in a real database.
          </p>
        </Card>
      </div>

      <div className="stack">
        <Card title="Add a memory">
          <div className="stack">
            <Field label="Fact">
              <textarea className="textarea" value={text} onChange={(e) => setText(e.target.value)} placeholder="State habeas filed 2022-09-14; still pending." />
            </Field>
            <Field label="Kind">
              <select className="select" value={kind} onChange={(e) => setKind(e.target.value as MemoryKind)}>
                {KINDS.map((k) => (
                  <option key={k} value={k}>
                    {k}
                  </option>
                ))}
              </select>
            </Field>
            <Field label={`Importance — ${importance}/5`}>
              <input type="range" min={1} max={5} value={importance} onChange={(e) => setImportance(Number(e.target.value))} />
            </Field>
            <Button onClick={addMemory}>
              <Icon name="plus" /> Save memory
            </Button>
          </div>
        </Card>

        <Card title="How memory works">
          <ul style={{ margin: 0, paddingLeft: 18, fontSize: 13, color: 'var(--ink-2)', lineHeight: 1.65 }}>
            <li>
              <b>Hot</b> — the current conversation.
            </li>
            <li>
              <b>Warm</b> — passages pulled from your documents each turn.
            </li>
            <li>
              <b>Cold</b> — the saved facts on this page. The top 40 by importance go into every chat.
            </li>
          </ul>
          <hr className="divider" />
          <p className="hint" style={{ margin: 0 }}>
            Memory is stored as text in this browser. It is not a model fine-tune. Delete a memory and chat stops seeing it.
          </p>
        </Card>
      </div>
    </div>
  );
}
