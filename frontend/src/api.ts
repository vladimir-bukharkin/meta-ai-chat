// REST + SSE-клиент. SSE через fetch-стрим (POST /api/chat), парсинг кадров §5.
import { getToken } from './auth';
import type { Artifact, Dialog, Me, Message, StreamEvent, UsageSummary, Widget } from './types';

async function headers(json = true): Promise<Record<string, string>> {
  const token = await getToken();
  const h: Record<string, string> = {};
  if (token) h.Authorization = `Bearer ${token}`;
  if (json) h['Content-Type'] = 'application/json';
  return h;
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const resp = await fetch(path, { ...init, headers: { ...(await headers()), ...(init.headers ?? {}) } });
  if (!resp.ok) {
    const body = await resp.text();
    throw new Error(`${resp.status}: ${body}`);
  }
  if (resp.status === 204 || resp.headers.get('content-length') === '0') return undefined as T;
  return (await resp.json()) as T;
}

export const api = {
  me: () => request<Me>('/api/me'),
  usage: () => request<UsageSummary>('/api/usage/me'),
  dialogs: () => request<Dialog[]>('/api/dialogs'),
  createDialog: (title?: string) => request<Dialog>('/api/dialogs', { method: 'POST', body: JSON.stringify({ title }) }),
  dialog: (id: string) => request<{ dialog: Dialog; messages: Message[] }>(`/api/dialogs/${id}`),
  renameDialog: (id: string, title: string) => request<Dialog>(`/api/dialogs/${id}`, { method: 'PATCH', body: JSON.stringify({ title }) }),
  deleteDialog: (id: string) => request<void>(`/api/dialogs/${id}`, { method: 'DELETE' }),
  artifacts: (dialogId: string) => request<Artifact[]>(`/api/dialogs/${dialogId}/artifacts`),
  structure: (dialogId: string) => request<Widget[]>(`/api/dialogs/${dialogId}/structure`, { method: 'POST' }),
  artifactDownloadUrl: (id: string) => `/api/artifacts/${id}/download`,
  admin: {
    mcpList: () => request<unknown[]>('/api/admin/mcp'),
    mcpRegister: (body: unknown) => request<unknown>('/api/admin/mcp', { method: 'POST', body: JSON.stringify(body) }),
    mcpDelete: (id: string) => request<void>(`/api/admin/mcp/${id}`, { method: 'DELETE' }),
    skills: () => request<unknown[]>('/api/admin/skills'),
    skillUpload: (body: unknown) => request<unknown>('/api/admin/skills', { method: 'POST', body: JSON.stringify(body) }),
    skillDelete: (name: string) => request<void>(`/api/admin/skills/${name}`, { method: 'DELETE' }),
    audit: (limit = 100) => request<unknown[]>(`/api/admin/audit?limit=${limit}`),
    setQuota: (userId: string, body: unknown) => request<void>(`/api/admin/quotas/${userId}`, { method: 'PUT', body: JSON.stringify(body) }),
  },
};

export async function downloadArtifact(id: string, filename: string): Promise<void> {
  const resp = await fetch(api.artifactDownloadUrl(id), { headers: await headers(false) });
  if (!resp.ok) throw new Error(`Скачивание не удалось: ${resp.status}`);
  const blob = await resp.blob();
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

/** Стрим хода агента: onEvent вызывается на каждое SSE-событие; resolve — после done/error. */
export async function streamChat(
  dialogId: string,
  message: string,
  onEvent: (ev: StreamEvent) => void,
  signal?: AbortSignal,
): Promise<void> {
  const resp = await fetch('/api/chat', {
    method: 'POST',
    headers: { ...(await headers()), Accept: 'text/event-stream' },
    body: JSON.stringify({ dialogId, message }),
    signal,
  });
  if (!resp.ok || !resp.body) throw new Error(`chat: ${resp.status}`);
  const reader = resp.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let idx: number;
    while ((idx = buffer.indexOf('\n\n')) !== -1) {
      const frame = buffer.slice(0, idx);
      buffer = buffer.slice(idx + 2);
      if (!frame.trim() || frame.startsWith(':')) continue;
      let event = 'message';
      let data = '';
      for (const line of frame.split('\n')) {
        if (line.startsWith('event:')) event = line.slice(6).trim();
        else if (line.startsWith('data:')) data += line.slice(5).trim();
      }
      if (data) onEvent({ event, data: JSON.parse(data) });
    }
  }
}