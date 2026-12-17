import { useEffect, useRef, useState } from 'react';
import type { CaseRecord, ChatMessage, McpServer, Provider, SearchHit, Settings } from '../types';
import { Badge, Button, Card, Field, Icon, ModelPicker, useToast } from '../components/ui';
import { all, newId, put } from '../lib/db';
import { resolveEmbedConfig } from '../lib/embed';
import { completeChat, streamChat, type ChatMsg, type ToolDef } from '../lib/llm';
import { buildMessages, dedupeSources, summarizeCase } from '../lib/memory';
import { mcpCall, mcpConnect } from '../lib/mcp';
import { searchChunks, snippet } from '../lib/search';
import { SKILLS } from '../lib/skills';
import type { CaseBundle } from '../lib/hooks';
import { NOT_LEGAL_ADVICE } from '../lib/legal';
import { saveSettingsPatch } from '../lib/settings';

export default function Assistant({
  caseRec,
  bundle,
  settings,
  provider,
  reload,
  onSettingsChanged,
  onOpenDoc,
}: {
  caseRec: CaseRecord;
  bundle: CaseBundle;
  settings: Settings;
  provider?: Provider;
  reload: () => void;
  onSettingsChanged: () => void;
  onOpenDoc: (id: string) => void;
}) {
  const toast = useToast();
  const [question, setQuestion] = useState('');
  const [busy, setBusy] = useState(false);
  const [skillId, setSkillId] = useState(settings.skills[0] || '');
  const [hits, setHits] = useState<SearchHit[]>([]);
  const [stream, setStream] = useState('');
  const [error, setError] = useState('');
  const [pending, setPending] = useState<string>('');
  const abortRef = useRef<AbortController | null>(null);
  const logRef = useRef<HTMLDivElement>(null);

  const model = settings.model || provider?.chatModels[0];
  const ready = Boolean(provider && provider.baseUrl && model);

  useEffect(() => {
    logRef.current?.scrollTo({ top: logRef.current.scrollHeight, behavior: 'smooth' });
  }, [bundle.messages.length, stream, pending]);

  async function loadMcpTools(): Promise<{
    tools: ToolDef[];
    map: Map<string, { server: McpServer; tool: string }>;
    errors: string[];
  }> {
    const map = new Map<string, { server: McpServer; tool: string }>();
    const tools: ToolDef[] = [];
    const errors: string[] = [];
    if (!settings.useMcp) return { tools, map, errors };
    const servers = (await all<McpServer>('servers')).filter((s) => s.enabled && s.url);
    for (const server of servers) {
      try {
        const { tools: list } = await mcpConnect(server);
        for (const t of list) {
          // Use a safe alias: OpenAI tool names allow only letters, digits, _ and -.
          const fn = `mcp_${tools.length}`;
          map.set(fn, { server, tool: t.name });
          tools.push({
            type: 'function',
            function: {
              name: fn,
              description: `${t.description || t.name} (MCP server: ${server.name})`.slice(0, 900),
              parameters: (t.inputSchema as Record<string, unknown>) || { type: 'object', properties: {} },
            },
          });
        }
      } catch (err) {
        const message = err instanceof Error ? err.message : String(err);
        errors.push(`${server.name}: ${message}`);
        console.warn('MCP connect failed', server.name, err);
      }
    }
    return { tools, map, errors };
  }

  async function pickModel(next: string) {
    if (!next.trim()) return;
    await saveSettingsPatch({ model: next.trim() });
    if (provider && !provider.chatModels.includes(next.trim())) {
      await put('providers', { ...provider, chatModels: [...provider.chatModels, next.trim()] });
    }
    onSettingsChanged();
  }

  async function ask(text?: string) {
    const q = (text ?? question).trim();
    if (!q || busy) return;
    if (!ready || !provider || !model) {
      toast.push('Add a provider and model in Settings first.');
      return;
    }
    setBusy(true);
    setError('');
    setPending(q);
    setQuestion('');
    const userMessage: ChatMessage = {
      id: newId(),
      caseId: caseRec.id,
      role: 'user',
      content: q,
      createdAt: Date.now(),
    };
    await put('messages', userMessage);

    const cfg = await resolveEmbedConfig(settings);
    let found: SearchHit[] = [];
    try {
      found = await searchChunks(caseRec.id, q, { limit: 7, embed: cfg });
    } catch (err) {
      console.warn('retrieval failed', err);
    }
    setHits(found);

    const skill = settings.skills.includes(skillId) ? SKILLS.find((s) => s.id === skillId) : undefined;
    const baseMessages = buildMessages({
      caseRec,
      hits: found,
      memories: settings.includeMemories ? bundle.memories : [],
      history: bundle.messages,
      question: q,
      skillSystem: skill?.system,
    });

    const controller = new AbortController();
    abortRef.current = controller;
    let answer = '';
    let trace = '';

    try {
      const { tools, map, errors } = await loadMcpTools();
      if (errors.length) {
        trace += errors.map((e) => `MCP unavailable — ${e}`).join('\n') + '\n';
        if (!tools.length) toast.push(errors[0]);
      }
      if (tools.length) {
        const convo: ChatMsg[] = [...baseMessages];
        for (let round = 0; round < 3; round++) {
          const res = await completeChat({
            provider,
            model,
            messages: convo,
            temperature: settings.temperature,
            tools,
            signal: controller.signal,
          });
          if (!res.toolCalls.length) {
            answer = res.content;
            break;
          }
          convo.push({ role: 'assistant', content: res.content || '', tool_calls: res.toolCalls });
          for (const call of res.toolCalls) {
            const target = map.get(call.function.name);
            let result = 'Tool not found.';
            if (target) {
              try {
                const args = call.function.arguments ? JSON.parse(call.function.arguments) : {};
                result = await mcpCall(target.server, target.tool, args);
                trace += `Called ${target.server.name} → ${target.tool} (${result.length} chars)\n`;
              } catch (err) {
                result = 'Tool error: ' + (err instanceof Error ? err.message : String(err));
              }
            }
            convo.push({ role: 'tool', tool_call_id: call.id, content: result.slice(0, 8000) });
          }
          answer = res.content;
        }
        if (!answer) {
          const final = await completeChat({
            provider,
            model,
            messages: [...convo, { role: 'user', content: 'Now give your final answer from the record.' }],
            temperature: settings.temperature,
            signal: controller.signal,
          });
          answer = final.content;
        }
        setStream(answer);
      } else {
        const res = await streamChat(
          {
            provider,
            model,
            messages: baseMessages,
            temperature: settings.temperature,
            signal: controller.signal,
          },
          (delta) => {
            answer += delta;
            setStream(answer);
          }
        );
        if (res.content && res.content !== answer) answer = res.content;
      }

      if (!answer.trim()) answer = 'The model returned an empty answer. Try again, or pick another model.';

      await put<ChatMessage>('messages', {
        id: newId(),
        caseId: caseRec.id,
        role: 'assistant',
        content: answer,
        sources: dedupeSources(
          found.map((h) => ({
            docId: h.chunk.docId,
            docName: h.chunk.docName,
            page: h.chunk.page,
            chunkId: h.chunk.id,
            snippet: snippet(h.chunk.text, q, 200),
          }))
        ),
        skillId: skill?.id,
        toolTrace: trace || undefined,
        createdAt: Date.now(),
      });
      setPending('');
      setStream('');
      reload();
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      setError(message.includes('abort') ? 'Stopped.' : message);
      setStream('');
    } finally {
      setBusy(false);
      abortRef.current = null;
    }
  }

  async function summarize() {
    if (!provider || !model) {
      toast.push('Add a provider and model in Settings first.');
      return;
    }
    setBusy(true);
    try {
      const chunkRows = await import('../lib/db').then((m) => m.byCase<import('../types').ChunkRecord>('chunks', caseRec.id));
      const items = await summarizeCase({
        caseRec,
        chunks: chunkRows,
        memories: bundle.memories,
        complete: async (messages) => (await completeChat({ provider, model, messages, temperature: 0.1 })).content,
      });
      for (const item of items) {
        await put('memories', {
          id: newId(),
          caseId: caseRec.id,
          text: item.text,
          kind: item.kind,
          importance: item.importance,
          createdAt: Date.now(),
        });
      }
      toast.push(`Added ${items.length} memories.`);
      reload();
    } catch (err) {
      toast.push(err instanceof Error ? err.message : 'Summarize failed.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="grid cols-3" style={{ alignItems: 'start' }}>
      <div style={{ gridColumn: 'span 2' }}>
        <div className="card" style={{ paddingBottom: 12 }}>
          <div className="chat-wrap">
            <div className="chat-log" ref={logRef}>
              {bundle.messages.length === 0 && !pending ? (
                <div className="notice">
                  Ask about your case. Answers use your documents and cite the page. Add a provider in Settings to start.
                </div>
              ) : null}

              {bundle.messages.map((m) => (
                <div key={m.id} className={`msg ${m.role}`}>
                  {m.content}
                  {m.toolTrace ? <div className="msg-tools">{m.toolTrace}</div> : null}
                  {m.role === 'assistant' && m.sources?.length ? (
                    <div className="sources">
                      {m.sources.map((s) => (
                        <button key={s.chunkId} className="source" onClick={() => onOpenDoc(s.docId)}>
                          <b>
                            {s.docName} · p. {s.page}
                          </b>
                          <div style={{ marginTop: 2, color: 'var(--ink-3)' }}>{s.snippet}</div>
                        </button>
                      ))}
                    </div>
                  ) : null}
                  {m.role === 'assistant' ? (
                    <div className="row" style={{ marginTop: 8 }}>
                      <Button
                        variant="ghost"
                        size="small"
                        onClick={async () => {
                          await put('memories', {
                            id: newId(),
                            caseId: caseRec.id,
                            text: m.content.slice(0, 600),
                            kind: 'note',
                            importance: 4,
                            createdAt: Date.now(),
                          });
                          toast.push('Saved to case memory.');
                          reload();
                        }}
                      >
                        Save to memory
                      </Button>
                    </div>
                  ) : null}
                </div>
              ))}

              {pending ? <div className="msg user">{pending}</div> : null}
              {stream ? <div className="msg assistant">{stream}</div> : busy && !stream ? (
                <div className="msg assistant">
                  <span className="spinner dark" /> Reading the record…
                </div>
              ) : null}
              {error ? <div className="msg system">⚠ {error}</div> : null}
            </div>

            <div className="composer">
              <textarea
                className="textarea"
                style={{ minHeight: 52, maxHeight: 160 }}
                value={question}
                placeholder="Ask about this case…"
                onChange={(e) => setQuestion(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault();
                    void ask();
                  }
                }}
              />
              {busy ? (
                <Button variant="ghost" onClick={() => abortRef.current?.abort()}>
                  Stop
                </Button>
              ) : (
                <Button onClick={() => ask()} disabled={!question.trim()}>
                  <Icon name="arrow" /> Send
                </Button>
              )}
            </div>
          </div>
        </div>
        <p className="hint" style={{ marginTop: 8 }}>
          {NOT_LEGAL_ADVICE}
        </p>
      </div>

      <div className="stack">
        <Card title="Assistant setup">
          <div className="stack">
            <Field
              label="Model"
              hint={provider ? `Provider: ${provider.name}. Pick a model for chat.` : 'Add a provider in Settings first.'}
            >
              <ModelPicker
                value={model}
                options={provider?.chatModels || []}
                onChange={(m) => void pickModel(m)}
                placeholder="Choose a model"
                allowCustom
                disabled={!provider}
                emptyHint="No models loaded. Type a model name, or click Fetch models in Settings."
              />
            </Field>
            <div className="row between">
              <span className="hint">MCP tools</span>
              <Badge tone={settings.useMcp ? 'ok' : 'plain'}>{settings.useMcp ? 'on' : 'off'}</Badge>
            </div>
            <div className="row between">
              <span className="hint">Case memory</span>
              <Badge tone={settings.includeMemories ? 'ok' : 'plain'}>{settings.includeMemories ? 'on' : 'off'}</Badge>
            </div>
            {!ready ? <div className="notice warn">Open Settings and add a provider, key and model.</div> : null}
          </div>
        </Card>

        <Card title="Skill">
          <select className="select" value={skillId} onChange={(e) => setSkillId(e.target.value)}>
            <option value="">None (plain case assistant)</option>
            {SKILLS.filter((s) => settings.skills.includes(s.id)).map((s) => (
              <option key={s.id} value={s.id}>
                {s.name}
              </option>
            ))}
          </select>
          <p className="hint" style={{ marginTop: 8 }}>
            {SKILLS.find((s) => s.id === skillId)?.description || 'Choose a skill to change how the assistant works.'}
          </p>
          {SKILLS.find((s) => s.id === skillId)?.starter ? (
            <Button variant="ghost" size="small" onClick={() => ask(SKILLS.find((s) => s.id === skillId)?.starter)} disabled={busy}>
              Run skill starter
            </Button>
          ) : null}
        </Card>

        <Card title="Retrieved this turn">
          {hits.length === 0 ? (
            <p className="hint" style={{ margin: 0 }}>
              Passages that matched your last question appear here.
            </p>
          ) : (
            <div className="stack" style={{ gap: 6 }}>
              {hits.slice(0, 6).map((h) => (
                <button key={h.chunk.id} className="source" onClick={() => onOpenDoc(h.chunk.docId)}>
                  <b>
                    {h.chunk.docName} · p. {h.chunk.page}
                  </b>
                  <div style={{ color: 'var(--ink-3)', marginTop: 2 }}>{h.chunk.text.slice(0, 100).replace(/\s+/g, ' ')}…</div>
                </button>
              ))}
            </div>
          )}
        </Card>

        <Card title="Memory builder">
          <p className="hint">
            Read the documents and write short durable facts into cold memory. Facts carry a source, and chat reuses them.
          </p>
          <Button variant="ghost" onClick={summarize} loading={busy} disabled={!ready}>
            <Icon name="spark" /> Summarize case
          </Button>
        </Card>
      </div>
    </div>
  );
}
