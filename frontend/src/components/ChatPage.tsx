import { useCallback, useEffect, useRef, useState } from 'react';
import { api, downloadArtifact, streamChat } from '../api';
import type { Artifact, Dialog, Message, UsageSummary, Widget } from '../types';
import WidgetView, { Markdown } from './Widget';

interface LiveMessage extends Message {
  widgets: Widget[];
  tools: { name: string; callId?: string; ok?: boolean }[];
  streaming?: boolean;
}

// Виджеты персистятся в meta сообщения ассистента — восстанавливаем при открытии истории
const withWidgets = (m: Message): LiveMessage => ({
  ...m,
  widgets: (m.meta?.widgets as Widget[] | undefined) ?? [],
  tools: [],
});

function AssistantBody({ message }: { message: LiveMessage }) {
  if (message.streaming || message.widgets.length === 0) {
    return <Markdown text={message.content} />;
  }
  // После done: текстовые якоря заменяются отрендеренными виджетами (§5.4)
  const parts: React.ReactNode[] = [];
  let pos = 0;
  const sorted = [...message.widgets].sort((a, b) => a.anchor.start - b.anchor.start);
  sorted.forEach((w, i) => {
    if (w.anchor.start > pos) {
      parts.push(<Markdown key={`t${i}`} text={message.content.slice(pos, w.anchor.start)} />);
    }
    parts.push(<WidgetView key={w.id} widget={w} />);
    pos = Math.max(pos, w.anchor.end);
  });
  if (pos < message.content.length) {
    parts.push(<Markdown key="tail" text={message.content.slice(pos)} />);
  }
  return <>{parts}</>;
}

export default function ChatPage() {
  const [dialogs, setDialogs] = useState<Dialog[]>([]);
  const [active, setActive] = useState<string | null>(null);
  const [messages, setMessages] = useState<LiveMessage[]>([]);
  const [input, setInput] = useState('');
  const [streaming, setStreaming] = useState(false);
  const [queuePos, setQueuePos] = useState<number | null>(null);
  const [usage, setUsage] = useState<UsageSummary | null>(null);
  const [artifacts, setArtifacts] = useState<Artifact[]>([]);
  const [error, setError] = useState('');
  const bottomRef = useRef<HTMLDivElement>(null);
  // Текущий активный диалог для guard'а async-обновлений: иначе ответ устаревшего запроса
  // (после переключения диалога посреди стрима) перезаписывал бы сообщения/артефакты нового.
  const activeRef = useRef<string | null>(null);
  useEffect(() => {
    activeRef.current = active;
  }, [active]);

  const refreshUsage = useCallback(() => api.usage().then(setUsage).catch(() => {}), []);
  const refreshDialogs = useCallback(() => api.dialogs().then(setDialogs).catch(() => {}), []);

  useEffect(() => {
    refreshDialogs();
    refreshUsage();
  }, [refreshDialogs, refreshUsage]);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages]);

  const openDialog = useCallback(async (id: string) => {
    setActive(id);
    setError('');
    try {
      const detail = await api.dialog(id);
      setMessages(detail.messages.map(withWidgets));
      setArtifacts(await api.artifacts(id));
    } catch (e) {
      // 404/403/сеть: не оставляем unhandled rejection и stale-сообщения прошлого диалога.
      setError(String(e));
    }
  }, []);

  const newDialog = useCallback(async () => {
    const dialog = await api.createDialog();
    await refreshDialogs();
    await openDialog(dialog.id);
  }, [refreshDialogs, openDialog]);

  const removeDialog = useCallback(async (id: string) => {
    await api.deleteDialog(id);
    if (active === id) {
      setActive(null);
      setMessages([]);
    }
    refreshDialogs();
  }, [active, refreshDialogs]);

  const send = useCallback(async () => {
    if (!input.trim() || streaming || !active) return;
    const text = input.trim();
    setInput('');
    setError('');
    setStreaming(true);
    setMessages((prev) => [
      ...prev,
      { id: Date.now(), dialogId: active, role: 'user', content: text, meta: {}, createdAt: '', widgets: [], tools: [] },
      { id: Date.now() + 1, dialogId: active, role: 'assistant', content: '', meta: {}, createdAt: '', widgets: [], tools: [], streaming: true },
    ]);
    const patchLive = (patch: (m: LiveMessage) => LiveMessage) =>
      setMessages((prev) => prev.map((m, i) => (i === prev.length - 1 && m.streaming ? patch(m) : m)));
    try {
      await streamChat(active, text, (ev) => {
        switch (ev.event) {
          case 'token':
            patchLive((m) => ({ ...m, content: m.content + String(ev.data.text ?? '') }));
            break;
          case 'widget':
            patchLive((m) => ({ ...m, widgets: [...m.widgets, ev.data as unknown as Widget] }));
            break;
          case 'tool_call':
            patchLive((m) => ({
              ...m,
              tools: [...m.tools, { name: String(ev.data.name), callId: String(ev.data.call_id ?? '') }],
            }));
            break;
          case 'tool_result':
            patchLive((m) => ({
              ...m,
              // Матчим по call_id: одноимённые инструменты иначе получали чужой результат.
              tools: m.tools.map((t) => {
                const byId = ev.data.call_id != null && t.callId === String(ev.data.call_id);
                const byName = ev.data.call_id == null && t.name === ev.data.name;
                return (byId || byName) && t.ok === undefined ? { ...t, ok: Boolean(ev.data.ok) } : t;
              }),
            }));
            break;
          case 'queued':
            setQueuePos(Number(ev.data.position ?? 0));
            break;
          case 'usage':
            refreshUsage();
            break;
          case 'error':
            setError(String(ev.data.message ?? ev.data.code));
            break;
          case 'done':
            setQueuePos(null);
            break;
        }
      });
    } catch (e) {
      setError(String(e));
    } finally {
      patchLive((m) => ({ ...m, streaming: false }));
      setStreaming(false);
      setQueuePos(null);
      refreshUsage();
      // Live-сообщение уже содержит финальный текст и виджеты из событий — НЕ перезапрашиваем историю:
      // это затирало tools и, при переключении диалога посреди стрима, сообщения нового диалога старыми.
      const dialogId = active;
      if (dialogId) {
        api.artifacts(dialogId)
          .then((a) => { if (activeRef.current === dialogId) setArtifacts(a); })
          .catch(() => {});
      }
    }
  }, [input, streaming, active, refreshUsage]);

  return (
    <div className="chat-layout">
      <aside className="sidebar">
        <button className="new-dialog" onClick={newDialog}>+ Новый диалог</button>
        <ul>
          {dialogs.map((d) => (
            <li key={d.id} className={d.id === active ? 'active' : ''}>
              <span onClick={() => openDialog(d.id)}>{d.title}</span>
              <button title="Удалить" onClick={() => removeDialog(d.id)}>×</button>
            </li>
          ))}
        </ul>
        {usage && (
          <div className="usage">
            <div>Токены сегодня: {usage.dailyUsed.toLocaleString('ru')} / {usage.dailyLimit.toLocaleString('ru')}</div>
            <div className="bar"><div style={{ width: `${Math.min(100, (usage.dailyUsed / usage.dailyLimit) * 100)}%` }} /></div>
            <div>За месяц: {usage.monthlyUsed.toLocaleString('ru')} / {usage.monthlyLimit.toLocaleString('ru')}</div>
          </div>
        )}
      </aside>
      <main className="chat-main">
        {!active ? (
          <div className="center">Выберите или создайте диалог</div>
        ) : (
          <>
            <div className="messages">
              {messages.map((m) => (
                <div key={m.id} className={`message ${m.role}`}>
                  {m.role === 'user' ? (
                    <Markdown text={m.content} />
                  ) : (
                    <>
                      {m.tools.length > 0 && (
                        <div className="tools">
                          {m.tools.map((t, i) => (
                            <span key={i} className={t.ok === false ? 'tool-err' : ''}>
                              🔧 {t.name}{t.ok === undefined ? '…' : t.ok ? ' ✓' : ' ✗'}
                            </span>
                          ))}
                        </div>
                      )}
                      <AssistantBody message={m} />
                    </>
                  )}
                </div>
              ))}
              {queuePos !== null && <div className="queued">В очереди к GigaChat: позиция {queuePos}</div>}
              {error && <div className="error">{error}</div>}
              <div ref={bottomRef} />
            </div>
            {artifacts.length > 0 && (
              <div className="artifacts">
                {artifacts.map((a) => (
                  <button key={a.id} onClick={() => downloadArtifact(a.id, a.path.split('/').pop() ?? 'file')}>
                    📄 {a.path} ({a.size} Б)
                  </button>
                ))}
              </div>
            )}
            <div className="composer">
              <textarea
                value={input}
                placeholder="Вопрос по архитектуре…"
                onChange={(e) => setInput(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault();
                    send();
                  }
                }}
                disabled={streaming}
              />
              <button onClick={send} disabled={streaming || !input.trim()}>
                {streaming ? 'Генерация…' : 'Отправить'}
              </button>
            </div>
          </>
        )}
      </main>
    </div>
  );
}