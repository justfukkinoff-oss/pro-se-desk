import type { Provider } from '../types';

export interface ChatMsg {
  role: 'system' | 'user' | 'assistant' | 'tool';
  content: string;
  tool_call_id?: string;
  tool_calls?: ToolCall[];
  name?: string;
}

export interface ToolCall {
  id: string;
  type: 'function';
  function: { name: string; arguments: string };
}

export interface ToolDef {
  type: 'function';
  function: { name: string; description: string; parameters: Record<string, unknown> };
}

export const PROVIDER_PRESETS: { name: string; baseUrl: string; models: string[]; note?: string }[] = [
  {
    name: 'OpenRouter',
    baseUrl: 'https://openrouter.ai/api/v1',
    models: ['openai/gpt-4o-mini', 'anthropic/claude-sonnet-4', 'google/gemini-2.0-flash-001', 'meta-llama/llama-3.3-70b-instruct'],
    note: 'Many models behind one key. Good default.',
  },
  {
    name: 'NVIDIA NIM',
    baseUrl: 'https://integrate.api.nvidia.com/v1',
    models: ['meta/llama-3.3-70b-instruct', 'nvidia/llama-3.1-nemotron-70b-instruct'],
  },
  {
    name: 'Groq',
    baseUrl: 'https://api.groq.com/openai/v1',
    models: ['llama-3.3-70b-versatile', 'llama-3.1-8b-instant', 'openai/gpt-oss-120b'],
    note: 'Very fast. Check the current model list.',
  },
  { name: 'OpenAI', baseUrl: 'https://api.openai.com/v1', models: ['gpt-4o-mini', 'gpt-4o'] },
  { name: 'Together', baseUrl: 'https://api.together.xyz/v1', models: ['meta-llama/Llama-3.3-70B-Instruct-Turbo'] },
  { name: 'Fireworks', baseUrl: 'https://api.fireworks.ai/inference/v1', models: ['accounts/fireworks/models/llama-v3p3-70b-instruct'] },
  { name: 'Ollama (this network)', baseUrl: 'http://localhost:11434/v1', models: ['llama3.1', 'qwen2.5:14b'] },
  { name: 'LM Studio (this network)', baseUrl: 'http://localhost:1234/v1', models: ['local-model'] },
  { name: 'Custom (OpenAI compatible)', baseUrl: '', models: [] },
];

export function headersFor(provider: Provider): Record<string, string> {
  const h: Record<string, string> = { 'Content-Type': 'application/json' };
  if (provider.apiKey) h.Authorization = `Bearer ${provider.apiKey}`;
  if (/openrouter\.ai/.test(provider.baseUrl)) {
    h['HTTP-Referer'] = location.origin;
    h['X-Title'] = 'Pro Se Desk';
  }
  return h;
}

async function errorText(res: Response): Promise<string> {
  const raw = await res.text().catch(() => '');
  try {
    const json = JSON.parse(raw);
    return json.error?.message || json.message || raw.slice(0, 400) || `HTTP ${res.status}`;
  } catch {
    return raw.slice(0, 400) || `HTTP ${res.status} ${res.statusText}`;
  }
}

export async function listModels(provider: Provider): Promise<string[]> {
  const res = await fetch(provider.baseUrl.replace(/\/$/, '') + '/models', { headers: headersFor(provider) });
  if (!res.ok) throw new Error(await errorText(res));
  const json = await res.json();
  const data: { id: string }[] = json.data ?? json.models ?? [];
  return data.map((m) => m.id).filter(Boolean).sort();
}

export async function testProvider(provider: Provider, model: string): Promise<string> {
  const res = await fetch(provider.baseUrl.replace(/\/$/, '') + '/chat/completions', {
    method: 'POST',
    headers: headersFor(provider),
    body: JSON.stringify({
      model,
      messages: [{ role: 'user', content: 'Reply with the single word: ready' }],
      max_tokens: 12,
      temperature: 0,
    }),
  });
  if (!res.ok) throw new Error(await errorText(res));
  const json = await res.json();
  return json.choices?.[0]?.message?.content?.trim() || 'Connected.';
}

export interface ChatOptions {
  provider: Provider;
  model: string;
  messages: ChatMsg[];
  temperature?: number;
  maxTokens?: number;
  tools?: ToolDef[];
  signal?: AbortSignal;
}

export async function completeChat(opts: ChatOptions): Promise<{ content: string; toolCalls: ToolCall[] }> {
  const body: Record<string, unknown> = {
    model: opts.model,
    messages: opts.messages,
    temperature: opts.temperature ?? 0.2,
  };
  if (opts.maxTokens) body.max_tokens = opts.maxTokens;
  if (opts.tools?.length) {
    body.tools = opts.tools;
    body.tool_choice = 'auto';
  }
  const res = await fetch(opts.provider.baseUrl.replace(/\/$/, '') + '/chat/completions', {
    method: 'POST',
    headers: headersFor(opts.provider),
    body: JSON.stringify(body),
    signal: opts.signal,
  });
  if (!res.ok) throw new Error(await errorText(res));
  const json = await res.json();
  const message = json.choices?.[0]?.message;
  return { content: message?.content || '', toolCalls: message?.tool_calls || [] };
}

export async function streamChat(
  opts: ChatOptions,
  onDelta: (text: string) => void
): Promise<{ content: string; toolCalls: ToolCall[] }> {
  const body: Record<string, unknown> = {
    model: opts.model,
    messages: opts.messages,
    temperature: opts.temperature ?? 0.2,
    stream: true,
  };
  if (opts.maxTokens) body.max_tokens = opts.maxTokens;
  if (opts.tools?.length) {
    body.tools = opts.tools;
    body.tool_choice = 'auto';
  }

  const res = await fetch(opts.provider.baseUrl.replace(/\/$/, '') + '/chat/completions', {
    method: 'POST',
    headers: headersFor(opts.provider),
    body: JSON.stringify(body),
    signal: opts.signal,
  });
  if (!res.ok) throw new Error(await errorText(res));
  if (!res.body) throw new Error('This browser cannot read the response stream.');

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let content = '';
  const toolCalls: ToolCall[] = [];

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const lines = buffer.split('\n');
    buffer = lines.pop() || '';
    for (const raw of lines) {
      const line = raw.trim();
      if (!line || !line.startsWith('data:')) continue;
      const data = line.slice(5).trim();
      if (data === '[DONE]') continue;
      try {
        const json = JSON.parse(data);
        const delta = json.choices?.[0]?.delta;
        if (!delta) continue;
        if (typeof delta.content === 'string' && delta.content) {
          content += delta.content;
          onDelta(delta.content);
        }
        if (Array.isArray(delta.tool_calls)) {
          for (const tc of delta.tool_calls) {
            const idx = tc.index ?? 0;
            if (!toolCalls[idx]) {
              toolCalls[idx] = { id: tc.id || `call_${idx}`, type: 'function', function: { name: '', arguments: '' } };
            }
            if (tc.id) toolCalls[idx].id = tc.id;
            if (tc.function?.name) toolCalls[idx].function.name += tc.function.name;
            if (tc.function?.arguments) toolCalls[idx].function.arguments += tc.function.arguments;
          }
        }
      } catch {
        // Keep reading: a provider may send keep-alive text.
      }
    }
  }
  return { content, toolCalls: toolCalls.filter(Boolean) };
}
