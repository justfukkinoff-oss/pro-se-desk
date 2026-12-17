import { useEffect, useState } from 'react';
import type { McpServer, Provider, Settings } from '../types';
import { Badge, Button, Card, EmptyState, Field, Icon, ModelPicker, useToast } from '../components/ui';
import { STORES, all, bulkPut, clearStore, newId, put, remove } from '../lib/db';
import { estimateStorage, requestPersistence } from '../lib/db';
import { PROVIDER_PRESETS, listModels, testProvider } from '../lib/llm';
import { MCP_PRESETS, mcpConnect } from '../lib/mcp';
import { saveSettingsPatch } from '../lib/settings';
import { SKILLS } from '../lib/skills';
import { useAsync } from '../lib/hooks';
import { downloadBlob } from '../lib/docxExport';

export default function SettingsPage({
  settings,
  onChanged,
}: {
  settings: Settings;
  onChanged: () => void;
}) {
  const toast = useToast();
  const providersQ = useAsync(() => all<Provider>('providers'), [], [] as Provider[]);
  const serversQ = useAsync(() => all<McpServer>('servers'), [], [] as McpServer[]);
  const storageQ = useAsync(() => estimateStorage(), [], { usage: 0, quota: 0 });
  const [preset, setPreset] = useState(PROVIDER_PRESETS[0].baseUrl);
  const [mcpPreset, setMcpPreset] = useState(MCP_PRESETS[0].url);

  const providers = providersQ.data;
  const selectedProvider = providers.find((p) => p.id === settings.providerId) || providers[0];
  const enabledServers = serversQ.data.filter((s) => s.enabled);

  async function saveSettings(patch: Partial<Settings>) {
    await saveSettingsPatch(patch);
    onChanged();
  }

  async function addProvider() {
    const p = PROVIDER_PRESETS.find((x) => x.baseUrl === preset) || PROVIDER_PRESETS[0];
    const record: Provider = {
      id: newId(),
      name: p.name === 'Custom (OpenAI compatible)' ? 'Custom provider' : p.name,
      baseUrl: p.baseUrl,
      apiKey: '',
      chatModels: p.models,
    };
    await put('providers', record);
    await saveSettings({ providerId: record.id, model: record.chatModels[0] });
    providersQ.reload();
    toast.push('Provider added. Paste your key, then fetch models.');
  }

  async function chooseModel(model: string | undefined) {
    const clean = model?.trim() || undefined;
    await saveSettingsPatch({ model: clean });
    if (clean && selectedProvider && !selectedProvider.chatModels.includes(clean)) {
      await put('providers', { ...selectedProvider, chatModels: [...selectedProvider.chatModels, clean] });
      providersQ.reload();
    }
    onChanged();
  }

  async function makeDefault(p: Provider) {
    const keep = settings.model && p.chatModels.includes(settings.model) ? settings.model : undefined;
    await saveSettings({ providerId: p.id, model: keep || p.chatModels[0] });
  }

  async function addServer() {
    const p = MCP_PRESETS.find((x) => x.url === mcpPreset) || MCP_PRESETS[0];
    await put<McpServer>('servers', {
      id: newId(),
      name: p.name.replace(/\s*\(.*\)$/, '') === 'Custom server' ? 'New MCP server' : p.name.replace(/\s*\(.*\)$/, ''),
      url: p.url,
      enabled: Boolean(p.url),
      transport: 'auto',
    });
    if (p.url) await saveSettings({ useMcp: true });
    serversQ.reload();
    toast.push(p.url ? 'Server added and enabled. Click Test connection.' : 'Server added. Fill in the URL.');
  }

  async function exportAll() {
    const data: Record<string, unknown[]> = {};
    for (const store of STORES) {
      if (store === 'assets') continue;
      data[store] = await all(store);
    }
    const payload = JSON.stringify({ app: 'pro-se-desk', version: 1, exportedAt: new Date().toISOString(), data }, null, 2);
    downloadBlob(new Blob([payload], { type: 'application/json' }), 'pro-se-desk-backup.json');
    toast.push('Backup exported. File contents are not in the backup.');
  }

  async function importAll(file: File) {
    try {
      const json = JSON.parse(await file.text());
      if (json?.app !== 'pro-se-desk' || !json.data) throw new Error('This is not a Pro Se Desk backup.');
      let total = 0;
      for (const store of STORES) {
        if (store === 'assets') continue;
        const rows = json.data[store];
        if (Array.isArray(rows) && rows.length) {
          await bulkPut(store, rows);
          total += rows.length;
        }
      }
      toast.push(`Restored ${total} records.`);
      onChanged();
      providersQ.reload();
      serversQ.reload();
    } catch (err) {
      toast.push(err instanceof Error ? err.message : 'Import failed.');
    }
  }

  async function wipe() {
    if (!confirm('Delete every case, document index and memory in this browser?')) return;
    if (!confirm('This cannot be undone. Export a backup first. Delete everything now?')) return;
    for (const store of STORES) await clearStore(store);
    onChanged();
    providersQ.reload();
    serversQ.reload();
    toast.push('All local data deleted.');
  }

  return (
    <div className="stack" style={{ maxWidth: 980 }}>
      <div className="page-head">
        <div>
          <div className="eyebrow">Settings</div>
          <h1>Providers, tools and data</h1>
          <p className="sub">Keys stay in this browser. The app sends them only to the endpoint you name.</p>
        </div>
      </div>

      <Card
        title="Model providers"
        action={
          <div className="row">
            <select className="select" style={{ width: 220 }} value={preset} onChange={(e) => setPreset(e.target.value)}>
              {PROVIDER_PRESETS.map((p) => (
                <option key={p.name} value={p.baseUrl}>
                  {p.name}
                </option>
              ))}
            </select>
            <Button size="small" onClick={addProvider}>
              <Icon name="plus" /> Add
            </Button>
          </div>
        }
      >
        {providers.length === 0 ? (
          <EmptyState title="No provider yet">
            Add OpenRouter, NVIDIA NIM, Groq, OpenAI or any OpenAI-compatible endpoint. You bring the key.
          </EmptyState>
        ) : (
          <div className="stack">
            {providers.map((p) => (
              <ProviderCard
                key={p.id}
                provider={p}
                isDefault={selectedProvider?.id === p.id}
                activeModel={selectedProvider?.id === p.id ? settings.model || p.chatModels[0] : p.chatModels[0]}
                onSaved={() => {
                  providersQ.reload();
                  onChanged();
                }}
                onModelsFetched={(models) => {
                  if (selectedProvider?.id === p.id && (!settings.model || !models.includes(settings.model))) {
                    void chooseModel(models[0]);
                  }
                }}
                onDeleted={async () => {
                  await remove('providers', p.id);
                  if (settings.providerId === p.id) {
                    const rest = providers.filter((x) => x.id !== p.id);
                    await saveSettings({ providerId: rest[0]?.id, model: rest[0]?.chatModels[0] });
                  }
                  providersQ.reload();
                }}
                onDefault={() => void makeDefault(p)}
              />
            ))}
          </div>
        )}
        <hr className="divider" />
        <div className="grid cols-2">
          <Field
            label="Default model"
            hint={
              selectedProvider
                ? `From ${selectedProvider.name}. Type to search, or enter a model name the endpoint lists.`
                : 'Add a provider first.'
            }
          >
            <ModelPicker
              value={settings.model}
              options={selectedProvider?.chatModels || []}
              onChange={(m) => void chooseModel(m)}
              placeholder="Choose a model"
              allowCustom
              disabled={!selectedProvider}
              emptyHint="No models yet. Click Fetch models in the provider card, or type a model name here."
            />
          </Field>
          <Field label={`Temperature — ${settings.temperature}`} hint="Keep this low for legal work.">
            <input
              type="range"
              min={0}
              max={1}
              step={0.1}
              value={settings.temperature}
              onChange={(e) => void saveSettings({ temperature: Number(e.target.value) })}
            />
          </Field>
        </div>
        <label className="row" style={{ gap: 7, fontSize: 13.5, marginTop: 12 }}>
          <input
            type="checkbox"
            checked={settings.includeMemories}
            onChange={(e) => void saveSettings({ includeMemories: e.target.checked })}
          />
          Send cold memory in chat
        </label>
      </Card>

      <Card title="Embeddings">
        <p className="hint" style={{ marginTop: 0 }}>
          By default the app builds local vectors. They run offline and keep your text on the device. They match words, not
          meaning. Add an embedding model from an OpenAI-compatible endpoint for true semantic search. Re-add documents after
          you change the model, because old vectors keep their old size.
        </p>
        <div className="grid cols-2">
          <Field label="Embedding provider">
            <select
              className="select"
              value={settings.embedProviderId || ''}
              onChange={(e) => void saveSettings({ embedProviderId: e.target.value || undefined })}
            >
              <option value="">Local (offline, no key)</option>
              {providers.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name}
                </option>
              ))}
            </select>
          </Field>
          <Field label="Embedding model">
            <input
              className="input"
              value={settings.embedModel || ''}
              onChange={(e) => void saveSettings({ embedModel: e.target.value || undefined })}
              placeholder="text-embedding-3-small"
              disabled={!settings.embedProviderId}
            />
          </Field>
        </div>
      </Card>

      <Card
        title="MCP servers"
        action={
          <div className="row">
            <select className="select" style={{ width: 210 }} value={mcpPreset} onChange={(e) => setMcpPreset(e.target.value)}>
              {MCP_PRESETS.map((p) => (
                <option key={p.name} value={p.url}>
                  {p.name}
                </option>
              ))}
            </select>
            <Button size="small" variant="ghost" onClick={addServer}>
              <Icon name="plus" /> Add server
            </Button>
          </div>
        }
      >
        <p className="hint" style={{ marginTop: 0 }}>
          Model Context Protocol lets the model call outside tools while it answers. A browser can only reach a server that
          allows cross-origin requests. The presets work in a browser. For other servers, add a relay URL if the server
          blocks browsers. Legacy HTTP+SSE servers work too (pick the transport on the server card).
        </p>
        <label className="row" style={{ gap: 7, fontSize: 13, marginBottom: 10 }}>
          <input type="checkbox" checked={settings.useMcp} onChange={(e) => void saveSettings({ useMcp: e.target.checked })} />
          Use tools in chat
        </label>
        {enabledServers.length > 0 && !settings.useMcp ? (
          <div className="notice warn" style={{ marginBottom: 10 }}>
            {enabledServers.length} server{enabledServers.length > 1 ? 's are' : ' is'} enabled, but tools are off. Turn on
            "Use tools in chat" to let the model call them.
          </div>
        ) : null}
        {serversQ.data.length === 0 ? (
          <EmptyState title="No MCP server">
            Pick a preset above and click Add server. DeepWiki, GitMCP and Context7 allow browser requests.
          </EmptyState>
        ) : null}
        <div className="stack">
          {serversQ.data.map((s) => (
            <ServerCard
              key={s.id}
              server={s}
              onSaved={serversQ.reload}
              onDeleted={async () => {
                await remove('servers', s.id);
                serversQ.reload();
              }}
            />
          ))}
        </div>
      </Card>

      <Card title="Skills">
        <p className="hint" style={{ marginTop: 0 }}>
          A skill is a saved set of instructions you attach to a chat. {SKILLS.length} are built in.
        </p>
        <div className="stack">
          {SKILLS.map((s) => (
            <label key={s.id} className="item" style={{ cursor: 'pointer' }}>
              <input
                type="checkbox"
                checked={settings.skills.includes(s.id)}
                onChange={(e) => {
                  const next = e.target.checked
                    ? [...settings.skills, s.id]
                    : settings.skills.filter((id) => id !== s.id);
                  void saveSettings({ skills: next });
                }}
              />
              <div className="item-main">
                <div className="item-title">{s.name}</div>
                <div className="item-sub" style={{ whiteSpace: 'normal' }}>
                  {s.description}
                </div>
              </div>
            </label>
          ))}
        </div>
      </Card>

      <Card title="Your data">
        <div className="grid cols-3" style={{ marginBottom: 14 }}>
          <div>
            <div className="stat">{(storageQ.data.usage / 1048576).toFixed(1)} MB</div>
            <div className="stat-label">Used on device</div>
          </div>
          <div>
            <div className="stat">{(storageQ.data.quota / 1048576).toFixed(0)} MB</div>
            <div className="stat-label">Browser quota</div>
          </div>
          <div>
            <div className="stat">{providers.length}</div>
            <div className="stat-label">Providers</div>
          </div>
        </div>
        <div className="row">
          <Button variant="ghost" onClick={exportAll}>
            <Icon name="download" /> Export backup
          </Button>
          <label className="btn ghost" style={{ cursor: 'pointer' }}>
            Import backup
            <input
              type="file"
              accept="application/json"
              hidden
              onChange={(e) => {
                const f = e.target.files?.[0];
                e.target.value = '';
                if (f) void importAll(f);
              }}
            />
          </label>
          <Button
            variant="ghost"
            onClick={async () => {
              const ok = await requestPersistence();
              toast.push(ok ? 'The browser will keep this data.' : 'The browser did not grant persistent storage.');
              storageQ.reload();
            }}
          >
            <Icon name="shield" /> Ask for persistent storage
          </Button>
          <Button variant="danger" onClick={wipe}>
            <Icon name="trash" /> Delete all data
          </Button>
        </div>
        <div className="notice warn" style={{ marginTop: 14 }}>
          Browser storage can be cleared by the browser, by a privacy tool, or by you. Export a backup after each filing. File
          contents and API keys are not in the backup.
        </div>
      </Card>

      <Card title="About">
        <div className="stack" style={{ fontSize: 13.5, color: 'var(--ink-2)' }}>
          <p style={{ margin: 0 }}>
            <b>Pro Se Desk</b> keeps your case file on your device. There is no account and no server. Your text leaves the
            device only when you call a model, and then it goes to the endpoint you chose.
          </p>
          <p style={{ margin: 0 }}>
            Install it on Android: open this page in Chrome, then menu → <b>Add to home screen</b>. It then runs like an app.
          </p>
          <p style={{ margin: 0 }}>
            Not legal advice. Not a law firm. No attorney-client relationship. Check every citation, deadline and rule yourself.
          </p>
          <p className="hint" style={{ margin: 0 }}>
            Version 0.2 · local-first build
          </p>
        </div>
      </Card>
    </div>
  );
}

function ProviderCard({
  provider,
  isDefault,
  activeModel,
  onSaved,
  onDeleted,
  onDefault,
  onModelsFetched,
}: {
  provider: Provider;
  isDefault: boolean;
  activeModel?: string;
  onSaved: () => void;
  onDeleted: () => void;
  onDefault: () => void;
  onModelsFetched: (models: string[]) => void;
}) {
  const toast = useToast();
  const [draft, setDraft] = useState<Provider>(provider);
  const [busy, setBusy] = useState<'fetch' | 'test' | null>(null);

  useEffect(() => {
    setDraft(provider);
  }, [provider]);

  async function save() {
    const next: Provider = {
      ...draft,
      name: draft.name.trim() || 'Provider',
      baseUrl: draft.baseUrl.trim().replace(/\/$/, ''),
      chatModels: draft.chatModels,
    };
    await put('providers', next);
    setDraft(next);
    onSaved();
    toast.push('Provider saved.');
  }

  async function fetchModels() {
    if (!draft.baseUrl.trim()) {
      toast.push('Add the base URL first, for example https://api.openai.com/v1.');
      return;
    }
    setBusy('fetch');
    try {
      const models = await listModels({ ...draft, baseUrl: draft.baseUrl.trim().replace(/\/$/, '') });
      const next: Provider = { ...draft, chatModels: models };
      setDraft(next);
      await put('providers', next);
      onModelsFetched(models);
      onSaved();
      toast.push(
        models.length
          ? `Found ${models.length} models. Pick the default model below.`
          : 'The endpoint returned no model names. Pick "Use custom model" in the default model picker.'
      );
    } catch (err) {
      toast.push(err instanceof Error ? err.message : 'Could not list models. Check the base URL and key.');
    } finally {
      setBusy(null);
    }
  }

  async function runTest() {
    if (!activeModel) {
      toast.push('Pick a default model first, or click Fetch models.');
      return;
    }
    setBusy('test');
    try {
      const reply = await testProvider({ ...draft, baseUrl: draft.baseUrl.trim().replace(/\/$/, '') }, activeModel);
      toast.push('Test reply: ' + reply);
    } catch (err) {
      toast.push(err instanceof Error ? err.message : 'Test failed. Check CORS and the key.');
    } finally {
      setBusy(null);
    }
  }

  return (
    <div className="item" style={{ alignItems: 'stretch', flexDirection: 'column', gap: 8 }}>
      <div className="row between">
        <div className="row">
          <input
            className="input"
            style={{ width: 190, fontWeight: 600 }}
            value={draft.name}
            onChange={(e) => setDraft({ ...draft, name: e.target.value })}
          />
          {isDefault ? <Badge tone="ok">default</Badge> : null}
        </div>
        <div className="row">
          {!isDefault ? (
            <Button size="small" variant="ghost" onClick={onDefault}>
              Use as default
            </Button>
          ) : null}
          <Button size="small" variant="ghost" onClick={onDeleted} aria-label="Delete provider">
            <Icon name="trash" />
          </Button>
        </div>
      </div>
      <div className="grid cols-2">
        <Field label="Base URL">
          <input
            className="input"
            value={draft.baseUrl}
            onChange={(e) => setDraft({ ...draft, baseUrl: e.target.value })}
            placeholder="https://api.example.com/v1"
          />
        </Field>
        <Field label="API key" hint="Stored in this browser only.">
          <input
            className="input"
            type="password"
            value={draft.apiKey}
            onChange={(e) => setDraft({ ...draft, apiKey: e.target.value })}
            placeholder="sk-…"
          />
        </Field>
      </div>
      <div className="row between">
        <span className="hint">
          {draft.chatModels.length
            ? `${draft.chatModels.length} model${draft.chatModels.length > 1 ? 's' : ''} loaded. Choose the default model in the picker below.`
            : 'No model list yet. Click Fetch models to load it from the endpoint.'}
        </span>
        <div className="row">
          <Button size="small" onClick={save} disabled={busy !== null}>
            Save
          </Button>
          <Button size="small" variant="ghost" loading={busy === 'fetch'} disabled={busy !== null} onClick={fetchModels}>
            Fetch models
          </Button>
          <Button size="small" variant="ghost" loading={busy === 'test'} disabled={busy !== null} onClick={runTest}>
            Test
          </Button>
        </div>
      </div>
    </div>
  );
}

function ServerCard({
  server,
  onSaved,
  onDeleted,
}: {
  server: McpServer;
  onSaved: () => void;
  onDeleted: () => void;
}) {
  const toast = useToast();
  const [draft, setDraft] = useState<McpServer>(server);
  const [headersText, setHeadersText] = useState(
    server.headers && Object.keys(server.headers).length ? JSON.stringify(server.headers, null, 2) : ''
  );
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    setDraft(server);
  }, [server]);

  async function save() {
    let headers: Record<string, string> | undefined;
    if (headersText.trim()) {
      try {
        headers = JSON.parse(headersText);
      } catch {
        toast.push('Headers must be JSON, for example {"Authorization": "Bearer …"}.');
        return;
      }
    }
    const next: McpServer = {
      ...draft,
      name: draft.name.trim() || 'MCP server',
      url: draft.url.trim(),
      headers,
      proxyUrl: draft.proxyUrl?.trim() || undefined,
    };
    await put('servers', next);
    setDraft(next);
    onSaved();
    toast.push('Server saved.');
  }

  async function test() {
    const candidate: McpServer = {
      ...draft,
      name: draft.name.trim() || 'MCP server',
      url: draft.url.trim(),
      proxyUrl: draft.proxyUrl?.trim() || undefined,
    };
    if (!candidate.url) {
      toast.push('Add the server URL first.');
      return;
    }
    let headers: Record<string, string> | undefined;
    if (headersText.trim()) {
      try {
        headers = JSON.parse(headersText);
        candidate.headers = headers;
      } catch {
        toast.push('Headers must be JSON, for example {"Authorization": "Bearer …"}.');
        return;
      }
    }
    setBusy(true);
    try {
      const conn = await mcpConnect({ ...candidate, headers });
      const next: McpServer = {
        ...candidate,
        headers,
        lastTools: conn.tools.map((t) => t.name),
        lastProtocol: `${conn.transport} · ${conn.protocolVersion}`,
        lastError: undefined,
      };
      await put('servers', next);
      setDraft(next);
      onSaved();
      toast.push(`Connected. ${conn.tools.length} tool${conn.tools.length === 1 ? '' : 's'} available.`);
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Connection failed. The server may block browsers.';
      const next: McpServer = { ...candidate, headers, lastError: message };
      await put('servers', next);
      setDraft(next);
      onSaved();
      toast.push(message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="item" style={{ alignItems: 'stretch', flexDirection: 'column', gap: 8 }}>
      <div className="row between">
        <div className="row">
          <input
            className="input"
            style={{ width: 190, fontWeight: 600 }}
            value={draft.name}
            onChange={(e) => setDraft({ ...draft, name: e.target.value })}
          />
          <label className="row" style={{ gap: 6, fontSize: 12.5 }}>
            <input
              type="checkbox"
              checked={draft.enabled}
              onChange={(e) => {
                const next = { ...draft, enabled: e.target.checked };
                setDraft(next);
                void put('servers', next).then(onSaved);
              }}
            />
            enabled
          </label>
        </div>
        <Button size="small" variant="ghost" onClick={onDeleted} aria-label="Delete server">
          <Icon name="trash" />
        </Button>
      </div>
      <div className="grid cols-2">
        <Field label="Server URL">
          <input
            className="input"
            value={draft.url}
            onChange={(e) => setDraft({ ...draft, url: e.target.value })}
            placeholder="https://mcp.example.com/mcp"
          />
        </Field>
        <Field label="Transport">
          <select
            className="select"
            value={draft.transport || 'auto'}
            onChange={(e) => {
              const next = { ...draft, transport: e.target.value as McpServer['transport'] };
              setDraft(next);
            }}
          >
            <option value="auto">Auto (HTTP, then SSE)</option>
            <option value="http">Streamable HTTP</option>
            <option value="sse">Legacy HTTP+SSE</option>
          </select>
        </Field>
      </div>
      <Field
        label="Relay URL (optional)"
        hint="Only for servers that block browsers (CORS). Use {url} where the server URL goes, or it is added as ?url=."
      >
        <input
          className="input"
          value={draft.proxyUrl || ''}
          onChange={(e) => setDraft({ ...draft, proxyUrl: e.target.value })}
          placeholder="https://your-relay.example/?url={url}"
        />
      </Field>
      <Field label="Headers (JSON, optional)">
        <textarea
          className="textarea"
          style={{ minHeight: 56 }}
          value={headersText}
          onChange={(e) => setHeadersText(e.target.value)}
          placeholder='{"Authorization": "Bearer …"}'
        />
      </Field>
      {draft.lastError ? (
        <div className="notice danger">
          <b>Last test failed:</b> {draft.lastError}
        </div>
      ) : null}
      {draft.lastTools?.length ? (
        <div className="notice">
          <div style={{ marginBottom: 4 }}>
            <b>{draft.lastTools.length} tools</b>
            {draft.lastProtocol ? <span className="hint"> · {draft.lastProtocol}</span> : null}
          </div>
          <div className="tool-chips">
            {draft.lastTools.map((t) => (
              <span key={t} className="badge plain" style={{ textTransform: 'none', letterSpacing: 0 }}>
                {t}
              </span>
            ))}
          </div>
        </div>
      ) : null}
      <div className="row">
        <Button size="small" onClick={save} disabled={busy}>
          Save
        </Button>
        <Button size="small" variant="ghost" loading={busy} disabled={busy} onClick={test}>
          Test connection
        </Button>
      </div>
    </div>
  );
}
