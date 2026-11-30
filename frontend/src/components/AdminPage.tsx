import { useCallback, useEffect, useState } from 'react';
import { api } from '../api';

interface McpServer { id: string; name: string; transport: string; url: string; enabled: boolean }
interface Skill { name: string; description: string; taskType: string; version: number; content: string }
interface AuditEntry { id: number; userId: string; action: string; payload: Record<string, unknown>; ts: string }

export default function AdminPage() {
  const [mcp, setMcp] = useState<McpServer[]>([]);
  const [skills, setSkills] = useState<Skill[]>([]);
  const [audit, setAudit] = useState<AuditEntry[]>([]);
  const [error, setError] = useState('');
  const [mcpForm, setMcpForm] = useState({ name: '', transport: 'http', url: '', allowlist: '' });
  const [skillForm, setSkillForm] = useState({ name: '', description: '', taskType: 'general', content: '---\nname: \ndescription: \n---\n# Шаги\n' });
  const [quotaForm, setQuotaForm] = useState({ userId: '', dailyTokens: 200000, monthlyTokens: 3000000, maxConcurrent: 2 });

  const refresh = useCallback(() => {
    api.admin.mcpList().then((v) => setMcp(v as McpServer[])).catch((e) => setError(String(e)));
    api.admin.skills().then((v) => setSkills(v as Skill[])).catch(() => {});
    api.admin.audit(50).then((v) => setAudit(v as AuditEntry[])).catch(() => {});
  }, []);

  useEffect(refresh, [refresh]);

  const run = async (fn: () => Promise<unknown>) => {
    setError('');
    try {
      await fn();
      refresh();
    } catch (e) {
      setError(String(e));
    }
  };

  return (
    <div className="admin">
      {error && <div className="error">{error}</div>}

      <section>
        <h3>MCP-реестр (каркас F8)</h3>
        <table>
          <thead><tr><th>Имя</th><th>Transport</th><th>URL</th><th>Вкл</th><th></th></tr></thead>
          <tbody>
            {mcp.map((s) => (
              <tr key={s.id}>
                <td>{s.name}</td><td>{s.transport}</td><td>{s.url}</td><td>{s.enabled ? 'да' : 'нет'}</td>
                <td><button onClick={() => run(() => api.admin.mcpDelete(s.id))}>удалить</button></td>
              </tr>
            ))}
          </tbody>
        </table>
        <div className="form-row">
          <input placeholder="jira" value={mcpForm.name} onChange={(e) => setMcpForm({ ...mcpForm, name: e.target.value })} />
          <select value={mcpForm.transport} onChange={(e) => setMcpForm({ ...mcpForm, transport: e.target.value })}>
            <option value="http">http</option><option value="sse">sse</option><option value="stdio">stdio</option>
          </select>
          <input placeholder="http://mcp-jira:9000/mcp" value={mcpForm.url} onChange={(e) => setMcpForm({ ...mcpForm, url: e.target.value })} />
          <input placeholder="read-only allowlist: jira_search,jira_get_issue" value={mcpForm.allowlist} onChange={(e) => setMcpForm({ ...mcpForm, allowlist: e.target.value })} />
          <button onClick={() => run(() => api.admin.mcpRegister({
            name: mcpForm.name, transport: mcpForm.transport, url: mcpForm.url,
            config: { read_only_allowlist: mcpForm.allowlist.split(',').map((s) => s.trim()).filter(Boolean) },
          }))}>Добавить</button>
        </div>
      </section>

      <section>
        <h3>Скиллы (§6.2)</h3>
        <ul>
          {skills.map((s) => (
            <li key={s.name}>
              {s.name} v{s.version} [{s.taskType}] — {s.description}
              <button onClick={() => run(() => api.admin.skillDelete(s.name))}>удалить</button>
            </li>
          ))}
        </ul>
        <div className="form-col">
          <input placeholder="adr-writing" value={skillForm.name} onChange={(e) => setSkillForm({ ...skillForm, name: e.target.value })} />
          <input placeholder="Описание" value={skillForm.description} onChange={(e) => setSkillForm({ ...skillForm, description: e.target.value })} />
          <textarea rows={6} value={skillForm.content} onChange={(e) => setSkillForm({ ...skillForm, content: e.target.value })} />
          <button onClick={() => run(() => api.admin.skillUpload(skillForm))}>Загрузить скилл</button>
        </div>
      </section>

      <section>
        <h3>Квоты</h3>
        <div className="form-row">
          <input placeholder="userId" value={quotaForm.userId} onChange={(e) => setQuotaForm({ ...quotaForm, userId: e.target.value })} />
          <input type="number" value={quotaForm.dailyTokens} onChange={(e) => setQuotaForm({ ...quotaForm, dailyTokens: Number(e.target.value) })} />
          <input type="number" value={quotaForm.monthlyTokens} onChange={(e) => setQuotaForm({ ...quotaForm, monthlyTokens: Number(e.target.value) })} />
          <input type="number" value={quotaForm.maxConcurrent} onChange={(e) => setQuotaForm({ ...quotaForm, maxConcurrent: Number(e.target.value) })} />
          <button onClick={() => run(() => api.admin.setQuota(quotaForm.userId, quotaForm))}>Применить</button>
        </div>
      </section>

      <section>
        <h3>Аудит (последние 50)</h3>
        <table>
          <thead><tr><th>ts</th><th>user</th><th>action</th><th>payload</th></tr></thead>
          <tbody>
            {audit.map((a) => (
              <tr key={a.id}>
                <td>{new Date(a.ts).toLocaleString('ru')}</td><td>{a.userId}</td><td>{a.action}</td>
                <td className="payload">{JSON.stringify(a.payload)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>
    </div>
  );
}