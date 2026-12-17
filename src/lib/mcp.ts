import type { McpServer } from '../types';

export interface McpTool {
  name: string;
  description?: string;
  inputSchema?: Record<string, unknown>;
}

export interface McpConnectResult {
  tools: McpTool[];
  protocolVersion: string;
  sessionId?: string;
  transport: 'http' | 'sse';
  serverInfo?: { name?: string; version?: string };
}

export interface McpPreset {
  name: string;
  url: string;
  note: string;
}

/** Public servers that allow browser (CORS) requests. The app ships no relay. */
export const MCP_PRESETS: McpPreset[] = [
  {
    name: 'DeepWiki (GitHub repo docs)',
    url: 'https://mcp.deepwiki.com/mcp',
    note: 'Answers questions about public GitHub repositories. Works from a browser.',
  },
  {
    name: 'GitMCP (any repo docs)',
    url: 'https://gitmcp.io/docs',
    note: 'Docs search for a GitHub repository. Replace "docs" with "owner/repo". Works from a browser.',
  },
  {
    name: 'Context7 (library docs)',
    url: 'https://mcp.context7.com/mcp',
    note: 'Library documentation lookup. Works from a browser.',
  },
  {
    name: 'Custom server',
    url: '',
    note: 'Any Streamable HTTP or legacy HTTP+SSE MCP server. The server must allow CORS, or you need a relay URL.',
  },
];

const PROTOCOL_VERSION = '2025-06-18';
const CLIENT_INFO = { name: 'pro-se-desk', version: '0.2.0' };
let nextId = 1;

function cleanServer(server: McpServer): McpServer {
  return { ...server, url: server.url.trim(), proxyUrl: (server.proxyUrl || '').trim() || undefined };
}

function target(server: McpServer, url: string): string {
  const relay = (server.proxyUrl || '').trim();
  if (!relay) return url;
  const enc = encodeURIComponent(url);
  if (relay.includes('{url}')) return relay.replace('{url}', enc);
  return relay + (relay.includes('?') ? '&' : '?') + 'url=' + enc;
}

function networkError(server: McpServer, err: unknown): Error {
  const raw = err instanceof Error ? err.message : String(err);
  const timedOut = /abort|timeout/i.test(raw);
  return new Error(
    timedOut
      ? `The MCP server did not answer in time (${server.name || server.url}).`
      : `Cannot reach ${server.name || server.url}. The server may block browser requests (CORS), or the URL is wrong. ` +
          `Try a server that allows browsers (see the presets), or add a relay URL.`
  );
}

function pickSseMessage(raw: string, wantId?: number): any {
  const frames = raw.split(/\r?\n\r?\n/);
  let last: any = null;
  for (const frame of frames) {
    const dataLines = frame
      .split(/\r?\n/)
      .filter((line) => line.startsWith('data:'))
      .map((line) => line.slice(5).replace(/^ /, ''));
    if (!dataLines.length) continue;
    const payload = dataLines.join('\n').trim();
    if (!payload || payload === '[DONE]') continue;
    try {
      const msg = JSON.parse(payload);
      if (wantId !== undefined && msg?.id === wantId) return msg;
      if (msg?.result !== undefined || msg?.error !== undefined) last = msg;
    } catch {
      /* ignore malformed frame (keep-alive text) */
    }
  }
  return last;
}

function parseBody(raw: string, wantId?: number): any {
  const text = raw.trim();
  if (!text) return null;
  if (text.startsWith('{') || text.startsWith('[')) {
    try {
      const parsed = JSON.parse(text);
      if (Array.isArray(parsed)) return parsed.find((m) => m?.id === wantId) || parsed[parsed.length - 1] || null;
      return parsed;
    } catch {
      /* fall through to SSE parser */
    }
  }
  return pickSseMessage(raw, wantId);
}

interface PostResult {
  json: any;
  sessionId?: string;
}

function parseSseFrame(frame: string): any {
  const dataLines = frame
    .split(/\r?\n/)
    .filter((line) => line.startsWith('data:'))
    .map((line) => line.slice(5).replace(/^ /, ''));
  if (!dataLines.length) return null;
  const payload = dataLines.join('\n').trim();
  if (!payload || payload === '[DONE]') return null;
  try {
    return JSON.parse(payload);
  } catch {
    return null;
  }
}

/** Read an SSE reply frame by frame. Some servers keep the stream open after the reply, so stop at the match. */
async function readSseReply(res: Response, wantId: number): Promise<any> {
  if (!res.body) return null;
  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let found: any = null;
  let last: any = null;
  try {
    while (!found) {
      const { done, value } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      let match = /\r?\n\r?\n/.exec(buffer);
      while (match) {
        const frame = buffer.slice(0, match.index);
        buffer = buffer.slice(match.index + match[0].length);
        const msg = parseSseFrame(frame);
        if (msg) {
          if (msg.id === wantId) {
            found = msg;
            break;
          }
          if (msg.result !== undefined || msg.error !== undefined) last = msg;
        }
        match = /\r?\n\r?\n/.exec(buffer);
      }
    }
    if (!found && buffer.trim()) {
      const msg = parseSseFrame(buffer);
      if (msg?.id === wantId) found = msg;
      else if (msg && (msg.result !== undefined || msg.error !== undefined)) last = msg;
    }
  } finally {
    void reader.cancel().catch(() => undefined);
  }
  return found || last;
}

async function rpcPost(
  server: McpServer,
  payload: Record<string, unknown>,
  sessionId?: string,
  protocolVersion?: string
): Promise<PostResult> {
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    Accept: 'application/json, text/event-stream',
    ...(server.headers || {}),
  };
  if (sessionId) headers['mcp-session-id'] = sessionId;
  // Spec: send the negotiated protocol header only on 2025-06-18 and later.
  // Older servers (for example GitMCP on 2025-03-26) reject unknown headers in CORS preflight.
  if (protocolVersion && protocolVersion >= PROTOCOL_VERSION) headers['MCP-Protocol-Version'] = protocolVersion;

  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), 45000);
  try {
    let res: Response;
    try {
      res = await fetch(target(server, server.url), {
        method: 'POST',
        headers,
        body: JSON.stringify(payload),
        signal: controller.signal,
      });
    } catch (err) {
      throw networkError(server, err);
    }

    if (!res.ok) {
      const text = await res.text().catch(() => '');
      throw new Error(`MCP HTTP ${res.status}: ${text.trim().slice(0, 240) || res.statusText}`);
    }

    const newSession = res.headers.get('mcp-session-id') || sessionId;
    if (res.status === 202 || res.status === 204) return { json: null, sessionId: newSession };

    const contentType = (res.headers.get('content-type') || '').toLowerCase();
    const wantId = typeof payload.id === 'number' ? payload.id : undefined;

    if (contentType.includes('text/event-stream')) {
      // Notifications get no reply we need. Do not wait for a stream that may stay open.
      if (wantId === undefined) {
        await res.body?.cancel().catch(() => undefined);
        return { json: null, sessionId: newSession };
      }
      const json = await readSseReply(res, wantId);
      return { json, sessionId: newSession };
    }

    const raw = await res.text();
    return { json: parseBody(raw, wantId), sessionId: newSession };
  } catch (err) {
    if (err instanceof Error && /abort/i.test(err.name + ' ' + err.message)) throw networkError(server, err);
    throw err;
  } finally {
    window.clearTimeout(timer);
  }
}

interface HttpSession {
  sessionId?: string;
  protocolVersion: string;
  serverInfo?: { name?: string; version?: string };
}

async function initHttp(server: McpServer): Promise<HttpSession> {
  const init = await rpcPost(server, {
    jsonrpc: '2.0',
    id: nextId++,
    method: 'initialize',
    params: {
      protocolVersion: PROTOCOL_VERSION,
      capabilities: {},
      clientInfo: CLIENT_INFO,
    },
  });
  if (!init.json) throw new Error('The MCP server returned an empty reply to initialize.');
  if (init.json.error) throw new Error(init.json.error.message || 'MCP initialize failed.');
  const result = init.json.result || {};
  const protocolVersion = typeof result.protocolVersion === 'string' ? result.protocolVersion : PROTOCOL_VERSION;
  const sessionId = init.sessionId;

  await rpcPost(
    server,
    { jsonrpc: '2.0', method: 'notifications/initialized', params: {} },
    sessionId,
    protocolVersion
  ).catch(() => undefined);

  return { sessionId, protocolVersion, serverInfo: result.serverInfo };
}

async function connectHttp(server: McpServer): Promise<McpConnectResult> {
  const session = await initHttp(server);
  const list = await rpcPost(
    server,
    { jsonrpc: '2.0', id: nextId++, method: 'tools/list', params: {} },
    session.sessionId,
    session.protocolVersion
  );
  if (list.json?.error) throw new Error(list.json.error.message || 'MCP tools/list failed.');
  const tools: McpTool[] = Array.isArray(list.json?.result?.tools) ? list.json.result.tools : [];
  return {
    tools,
    protocolVersion: session.protocolVersion,
    sessionId: session.sessionId,
    transport: 'http',
    serverInfo: session.serverInfo,
  };
}

/* ---------------- legacy HTTP+SSE transport ---------------- */

interface LegacySession {
  request: (method: string, params: Record<string, unknown>) => Promise<any>;
  notify: (method: string, params: Record<string, unknown>) => Promise<void>;
  close: () => void;
  protocolVersion: string;
  serverInfo?: { name?: string; version?: string };
}

async function openLegacy(server: McpServer): Promise<LegacySession> {
  const headers: Record<string, string> = { Accept: 'text/event-stream', ...(server.headers || {}) };
  let res: Response;
  try {
    res = await fetch(target(server, server.url), { method: 'GET', headers });
  } catch (err) {
    throw networkError(server, err);
  }
  if (!res.ok || !res.body) {
    throw new Error(`MCP HTTP ${res.status}: the server did not open an event stream at this URL.`);
  }

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let closed = false;
  let endpointReady: ((url: string) => void) | undefined;
  const endpointPromise = new Promise<string>((resolve, reject) => {
    endpointReady = resolve;
    window.setTimeout(() => reject(new Error('The MCP server did not send a POST endpoint within 20 seconds.')), 20000);
  });
  const pending = new Map<number, (msg: any) => void>();

  void (async () => {
    try {
      while (!closed) {
        const { done, value } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true });
        let match = /\r?\n\r?\n/.exec(buffer);
        while (match) {
          const frame = buffer.slice(0, match.index);
          buffer = buffer.slice(match.index + match[0].length);
          let event = 'message';
          const dataLines: string[] = [];
          for (const line of frame.split(/\r?\n/)) {
            if (line.startsWith('event:')) event = line.slice(6).trim();
            else if (line.startsWith('data:')) dataLines.push(line.slice(5).replace(/^ /, ''));
          }
          const payload = dataLines.join('\n').trim();
          if (payload) {
            if (event === 'endpoint') {
              try {
                endpointReady?.(new URL(payload, server.url).toString());
              } catch {
                /* ignore bad endpoint */
              }
            } else {
              try {
                const msg = JSON.parse(payload);
                if (typeof msg?.id === 'number' && pending.has(msg.id)) {
                  pending.get(msg.id)!(msg);
                  pending.delete(msg.id);
                }
              } catch {
                /* ignore malformed frame */
              }
            }
          }
          match = /\r?\n\r?\n/.exec(buffer);
        }
      }
    } catch {
      /* stream closed or aborted */
    }
  })();

  const endpoint = await endpointPromise;
  const postHeaders: Record<string, string> = { 'Content-Type': 'application/json', ...(server.headers || {}) };

  async function request(method: string, params: Record<string, unknown>): Promise<any> {
    const id = nextId++;
    const wait = new Promise<any>((resolve, reject) => {
      pending.set(id, resolve);
      window.setTimeout(() => {
        if (pending.delete(id)) reject(new Error(`MCP request timed out: ${method}`));
      }, 60000);
    });
    let postRes: Response;
    try {
      postRes = await fetch(target(server, endpoint), {
        method: 'POST',
        headers: postHeaders,
        body: JSON.stringify({ jsonrpc: '2.0', id, method, params }),
      });
    } catch (err) {
      pending.delete(id);
      throw networkError(server, err);
    }
    if (!postRes.ok) {
      pending.delete(id);
      const text = await postRes.text().catch(() => '');
      throw new Error(`MCP HTTP ${postRes.status}: ${text.trim().slice(0, 240) || postRes.statusText}`);
    }
    const msg = await wait;
    if (msg.error) throw new Error(msg.error.message || `${method} failed`);
    return msg.result;
  }

  async function notify(method: string, params: Record<string, unknown>): Promise<void> {
    await fetch(target(server, endpoint), {
      method: 'POST',
      headers: postHeaders,
      body: JSON.stringify({ jsonrpc: '2.0', method, params }),
    }).catch(() => undefined);
  }

  return {
    request,
    notify,
    close: () => {
      closed = true;
      void reader.cancel().catch(() => undefined);
    },
    protocolVersion: PROTOCOL_VERSION,
  };
}

async function connectLegacy(server: McpServer): Promise<McpConnectResult> {
  const session = await openLegacy(server);
  try {
    const init = await session.request('initialize', {
      protocolVersion: PROTOCOL_VERSION,
      capabilities: {},
      clientInfo: CLIENT_INFO,
    });
    await session.notify('notifications/initialized', {});
    const list = await session.request('tools/list', {});
    const tools: McpTool[] = Array.isArray(list?.tools) ? list.tools : [];
    return {
      tools,
      protocolVersion: typeof init?.protocolVersion === 'string' ? init.protocolVersion : PROTOCOL_VERSION,
      transport: 'sse',
      serverInfo: init?.serverInfo,
    };
  } finally {
    session.close();
  }
}

function validate(server: McpServer): McpServer {
  const clean = cleanServer(server);
  if (!clean.url) throw new Error('Add a server URL first.');
  if (!/^https?:\/\//i.test(clean.url)) throw new Error('The server URL must start with http:// or https://.');
  return clean;
}

export async function mcpConnect(server: McpServer): Promise<McpConnectResult> {
  const clean = validate(server);
  if (clean.transport === 'sse') return connectLegacy(clean);
  try {
    return await connectHttp(clean);
  } catch (err) {
    const msg = err instanceof Error ? err.message : String(err);
    if (clean.transport !== 'http' && /MCP HTTP (400|404|405|406)\b/.test(msg)) {
      try {
        return await connectLegacy(clean);
      } catch {
        throw err;
      }
    }
    throw err;
  }
}

async function callHttp(server: McpServer, name: string, args: Record<string, unknown>): Promise<any> {
  const session = await initHttp(server);
  const res = await rpcPost(
    server,
    { jsonrpc: '2.0', id: nextId++, method: 'tools/call', params: { name, arguments: args } },
    session.sessionId,
    session.protocolVersion
  );
  if (!res.json) throw new Error('The MCP server returned no reply to the tool call.');
  if (res.json.error) throw new Error(res.json.error.message || 'MCP tool error');
  return res.json.result;
}

async function callLegacy(server: McpServer, name: string, args: Record<string, unknown>): Promise<any> {
  const session = await openLegacy(server);
  try {
    await session.request('initialize', { protocolVersion: PROTOCOL_VERSION, capabilities: {}, clientInfo: CLIENT_INFO });
    await session.notify('notifications/initialized', {});
    return await session.request('tools/call', { name, arguments: args });
  } finally {
    session.close();
  }
}

function formatResult(result: any): string {
  if (!result) return '';
  const content = result.content;
  const errorPrefix = result.isError ? 'Tool reported an error:\n' : '';
  if (Array.isArray(content)) {
    const text = content
      .map((c: any) => {
        if (c?.type === 'text' && typeof c.text === 'string') return c.text;
        if (c?.type === 'resource' && typeof c.resource?.text === 'string') return c.resource.text;
        if (c?.type === 'resource_link' && c.uri) return `[resource] ${c.title || c.name || ''} ${c.uri}`.trim();
        return JSON.stringify(c);
      })
      .join('\n');
    return errorPrefix + text.slice(0, 8000);
  }
  if (result.structuredContent) return errorPrefix + JSON.stringify(result.structuredContent).slice(0, 8000);
  return errorPrefix + JSON.stringify(result).slice(0, 8000);
}

export async function mcpCall(server: McpServer, name: string, args: Record<string, unknown>): Promise<string> {
  const clean = validate(server);
  let result: any;
  if (clean.transport === 'sse') {
    result = await callLegacy(clean, name, args);
  } else {
    try {
      result = await callHttp(clean, name, args);
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      if (clean.transport !== 'http' && /MCP HTTP (400|404|405|406)\b/.test(msg)) {
        result = await callLegacy(clean, name, args);
      } else {
        throw err;
      }
    }
  }
  return formatResult(result);
}
