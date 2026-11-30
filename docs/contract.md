# Контракт Java ↔ Python ↔ SPA (фиксируется первым артефактом, §5 ARCHITECTURE.md)

Версия контракта: **1.0.0** (соответствует ARCHITECTURE.md v1.4).
Любое изменение — через bump версии и синхронное обновление `docs/schemas/`, Java DTO и Python-моделей.

## 1. Внутренний API runtime (сеть Docker, наружу не публикуется)

Аутентификация: заголовок `X-Service-Token: <static token>` (env `SERVICE_TOKEN`).
Python доверяет `user_id`/`thread_id` от монолита. Трассировка: `X-Request-Id` сквозной.

| Метод | Путь | Назначение |
|---|---|---|
| POST | `/internal/chat` | Запуск хода агента, ответ — SSE-поток |
| GET | `/internal/threads/{thread_id}/history` | Рабочее состояние диалога (из checkpointer) |
| DELETE | `/internal/threads/{thread_id}` | Сброс состояния агента + workspace |
| GET | `/internal/threads/{thread_id}/files?path=...` | Скачивание файла workspace (для ArtifactService Java) |
| GET | `/internal/models` | Список моделей, доступных по ключу (диагностика 401) |
| GET | `/health`, `/ready` | Проверки для оркестратора |

### 1.1 POST /internal/chat — запрос

```json
{
  "thread_id": "dlg-7f3a",
  "user_id": "kc-uuid-123",
  "message": "Спроектируй интеграцию CRM и ERP",
  "budget_tokens": 60000,
  "model": "GigaChat-2-Max",
  "mcp_servers": ["jira"],
  "request_id": "req-9d2c",
  "task_type": "design",
  "skills_sources": ["skills"]
}
```

- `thread_id` = UUID диалога в Java; один thread — строго последовательные ходы (лок в монолите).
- `budget_tokens` — жёсткий потолок хода (TokenBudgetMiddleware).
- `skills_sources` — POSIX-пути относительно корня workspace, куда Java материализовала скиллы.
- `mcp_servers` — имена включённых серверов; манифест инструментов runtime забирает у Java (см. §3).

### 1.2 SSE-события

Формат: `event: <type>\ndata: <json>\n\n`. Heartbeat — комментарий `: hb\n\n` каждые 15 с.

| event | data | Комментарий |
|---|---|---|
| `token` | `{"text": "..."}` | дельта текста ответа |
| `tool_call` | `{"name": "...", "args": {...}, "call_id": "..."}` | начало вызова инструмента |
| `tool_result` | `{"name": "...", "ok": true, "call_id": "...", "preview": "..."}` | результат (preview ≤ 2048 символов, усечение по символам) |
| `artifact` | `{"path": "adr-001.md", "mime": "text/markdown", "size": 4210}` | файл создан/изменён в workspace |
| `widget` | `{"id": "w1", "type": "chart", "renderer": "vega-lite", "payload": {...}, "anchor": {"start": 120, "end": 480}}` | типизированный блок (§5.4); `anchor` — символьные offsets в накопленном тексте ответа |
| `usage` | `{"input": 1830, "output": 240, "total": 2070, "model": "GigaChat-2-Max"}` | после каждого вызова модели |
| `queued` | `{"position": 2}` | только Java → SPA: ожидание слота GigaChat |
| `done` | `{"thread_id": "...", "stop_reason": "complete|budget_exceeded"}` | ход завершён |
| `error` | `{"code": "BUDGET_EXCEEDED|OFF_TOPIC|RATE_LIMITED|UPSTREAM|QUOTA_EXCEEDED", "message": "..."}` | ошибка; после неё стрим закрывается |

`widget` генерирует **Java ContentRouter** (runtime шлёт только сырые `token`/`tool_*`);
`queued` генерирует Java-очередь. Runtime события `widget`/`queued` не шлёт.

### 1.3 GET /internal/threads/{id}/files

Query `path` — виртуальный путь внутри workspace (`virtual_mode`). Ответ — байты файла,
`Content-Type` по расширению, `Content-Disposition: attachment`. 404 если файла нет.
Path traversal невозможен (корень workspace = `/`).

## 2. Публичный API монолита для SPA (`/api/*`, JWT Keycloak)

| Метод | Путь | Назначение |
|---|---|---|
| GET | `/api/me` | профиль пользователя + роли |
| GET | `/api/usage/me` | счётчик токенов: день/месяц, лимиты |
| GET | `/api/dialogs` | список диалогов пользователя |
| POST | `/api/dialogs` | создать диалог `{title?, model?}` |
| GET | `/api/dialogs/{id}` | диалог + сообщения |
| PATCH | `/api/dialogs/{id}` | переименовать `{title}` |
| DELETE | `/api/dialogs/{id}` | удалить (история + checkpoints + workspace) |
| POST | `/api/chat` | `{dialogId, message}` → SSE-поток событий §1.2 (+`queued`) |
| GET | `/api/dialogs/{id}/artifacts` | список артефактов диалога |
| GET | `/api/artifacts/{id}/download` | скачивание артефакта |
| POST | `/api/dialogs/{id}/structure` | «структурировать ответ» (вариант C, по требованию) |
| GET | `/api/admin/mcp` / POST / PATCH / DELETE | реестр MCP-серверов (роль `admin`) |
| GET | `/api/admin/quotas` / PUT `/api/admin/quotas/{userId}` | квоты (admin) |
| GET | `/api/admin/audit` | журнал (admin) |
| GET | `/api/admin/skills` / POST / DELETE | реестр скиллов (admin) |
| GET | `/api/models` | доступные модели (прокси `/internal/models`) |

Владение диалогом проверяется на каждый запрос (IDOR). `/api/admin/*` — только `admin`.

## 3. ToolGateway: Java → инструменты для Python (§11.5)

Python обращается к монолиту с тем же `X-Service-Token`:

| Метод | Путь (на Java) | Назначение |
|---|---|---|
| GET | `/internal/tools/manifest` | манифест: `{"version": 3, "tools": [{"name", "description", "input_schema", "server", "read_only"}]}` |
| POST | `/internal/tools/{name}` | вызов: `{"args": {...}, "thread_id", "user_id", "request_id"}` → `{"ok": true, "content": "..."}` |

Java валидирует args (JSON Schema), allowlist, права роли; секреты источников — только в Java.
Write-инструменты в MVP отключены allowlist'ом (read-only), HITL — после MVP.

## 4. Типы виджетов (MVP, §5.4)

`markdown` (текст), `diagram` (Mermaid-исходник), `chart` (Vega-Lite spec, только inline-данные),
`table` (`{columns[], rows[][]}`), `code` (`{lang, source}`), `cards` (`{title, items[]}`),
`artifact` (ссылка на файл). Лимит payload ≤ 64 КБ, allowlist типов, невалидное → fallback `code`/`markdown`.
Рендеринг: Mermaid `securityLevel: strict`, без сырых HTML/JS.

## 5. Dev-профили (без Docker)

- Java: профиль `dev` — H2 (PostgreSQL-режим), mock-auth (`Authorization: Bearer dev-architect|dev-admin`),
  классификатор темы выключен по умолчанию. Прод-профиль `prod` — Postgres + Keycloak JWKS.
- Python: `STORAGE_BACKEND=sqlite` (checkpointer/store локально), `STORAGE_BACKEND=postgres` — прод.
  Модель `MOCK_MODEL=1` — детерминированный fake-модель для тестов без ключа GigaChat.
- Ключ GigaChat для живых smoke-тестов: `agent-runtime/.env` (gitignored), образец `.env.example`.