# ИИ-чат для ИТ-архитекторов — архитектура решения

**Версия:** 1.4 · **Дата:** 30.11.2026 · **Статус:** проект (MVP не реализован, локальный стенд deepagents-gigachat развёрнут и проверен)

**Стек:** Java 21, Spring Boot 4, Spring Modulith 2.x, PostgreSQL, Keycloak, Lombok, Maven · Python 3.12+ (FastAPI, deepagents + deepagents-gigachat) · SPA React/Vite · Docker Compose на корпоративной VM

**Изменение v1.1:** зафиксирован модульный монолит с путём разделения на микросервисы после MVP (§3.2, §4.4–4.5).
**Изменение v1.2:** типизация контента ответа — Java определяет тип виджета (таблица/график/диаграмма/…), фронтенд рендерит после стриминга (§5.4).
**Изменение v1.3:** детализирована модель исполнения agent-runtime — общий stateless-сервис, изоляция состоянием, а не процессами на пользователя (§9).
**Изменение v1.4:** модуль `harnessx` (harness-extension) в Java — MCP-хост, ToolGateway, классификатор, скиллы, ContentRouter; Python сведён к тонкому исполнителю (§4.4, §11). Сборка контекста и скиллы (§6.1–6.2), пример подключения Jira через MCP (§11.5).

---

## 1. Резюме

Продукт — корпоративный ИИ-чат, в котором ~100 ИТ-архитекторов одновременно ведут диалоги по архитектуре: вопросы, проектирование, поиск информации, генерация схем с отрисовкой в UI. «Мозг» агента — Python-библиотека `deepagents` с плагином `deepagents-gigachat` (промпты, инструменты и middleware, заточенные под GigaChat; 89.2% на бенчмарке harness-bench против 71% у стокового deepagents).

**Ключевое решение:** **модульный монолит** на Java 21 / Spring Boot 4 (Spring Modulith 2.x) владеет всей бизнес-логикой; границы доменных модулей = границы будущих микросервисов, разделение после MVP заложено в архитектуру (§4.4–4.5). Python-процесс («agent runtime») — внутренний вычислительный компонент без бизнес-логики, общается с монолитом по внутреннему REST/SSE и де-факто уже является первым выделенным сервисом. Polyglot вынужден: deepagents-gigachat существует только на Python.

**Главный внешний риск:** корпоративный GigaChat API ООО «СалютДевайсы» прекращает обработку запросов после 30.11.2026, доступ мигрирует на cloud.ru; личный ключ физлица даёт лишь 1 поток. Решение — адаптер на два endpoint и фаза 0 плана (корпоративный доступ).

---

## 2. Цели, пользователи, границы

### 2.1 Пользователи и нагрузка
- ~100 ИТ-архитекторов, одновременная работа (пик — все 100 в сети, активных генераций одновременно — единицы/десятки, ограничено потоками GigaChat).
- Роли: `architect` (диалоги, инструменты), `admin` (квоты, MCP-реестр, аудит, модели).

### 2.2 Функции MVP

| # | Функция | Описание |
|---|---|---|
| F1 | Диалоги по архитектуре | Вопросы/проектирование с агентом GigaChat, стриминг ответа |
| F2 | Типизированные виджеты в UI | Ответ агента размечается по типам: диаграммы (Mermaid), графики (Vega-Lite), таблицы, код, карточки, артефакты; Java типизирует (§5.4), SPA рендерит после стриминга |
| F3 | Артефакты | Файлы, созданные агентом (спецификации, ADR, схемы), скачивание из UI |
| F4 | История и сессии | Список диалогов, возобновление, хранение контекста |
| F5 | Фильтр темы | Запрос не по архитектуре → вежливый отказ до дорогого вызова |
| F6 | Квоты и прозрачность | Лимиты токенов на пользователя, счётчик потребления в UI |
| F7 | Долговременная память | Контекст архитектора (проекты, стек, предпочтения) между диалогами |
| F8 | MCP-каркас | Реестр MCP-серверов в админке; подключение источников — после MVP |

### 2.3 Не входит в MVP (осознанно)
- Shell-инструмент агента (`execute`) — отключён ради безопасности.
- Конкретные MCP-источники (Confluence, Git, CMDB) — только каркас.
- Субагенты-«исполнители» с автономными длинными задачами — включаются позже, с отдельными бюджетами.
- Multi-tenant, SSO-федерация с другими IdP, мобильные клиенты.
- Выделение модулей в отдельные микросервисы — после MVP; архитектура к этому готова (§4.5).

---

## 3. Ключевое архитектурное решение

### 3.1 Почему не чистая Java
`deepagents-gigachat` — Python-плагин к Python-фреймворку deepagents (LangChain/LangGraph). JVM не может его импортировать. Существуют Java-интеграции GigaChat (`chat.giga:spring-ai-gigachat`, `langchain4j-gigachat`), но они дают только вызов модели/function calling — без агентного цикла, планирования, файловых инструментов, суммаризации и GigaChat-специфичных middleware, ради которых выбран deepagents.

### 3.2 Почему модульный монолит + runtime, а не микросервисы сразу
- Python-runtime **не владеет бизнес-данными**: ни пользователей, ни диалогов, ни квот. Он получает `thread_id` + сообщение и возвращает поток событий. Это «вычислительный движок», а не сервис предметной области.
- Одна команда, один релизный цикл продукта, один репозиторий (mono-repo: `backend/`, `agent-runtime/`, `frontend/`, `deploy/`).
- **Модульность вместо распределённости:** доменные модули (`identity`, `dialog`, `agentgateway`, `quota`, `artifact`, `audit`, `harnessx`) изолированы Spring Modulith 2.x; кросс-модульные вызовы — только через публичные API и доменные события. Это даёт главные выгоды микросервисов (границы, независимая эволюция, готовность к выносу) без распределённых транзакций и сетевых сбоев на этапе MVP.
- **Путь к разделению заложен заранее:** каждый модуль владеет своей схемой БД и сериализуемыми DTO-контрактами; после MVP модуль извлекается в сервис заменой in-process событий на outbox+брокер, а API-вызовов — на REST (§4.5). Доменная логика при этом не переписывается.

### 3.3 Рассмотренные альтернативы

| Вариант | Плюсы | Минусы | Вердикт |
|---|---|---|---|
| Чистая Java (spring-ai-gigachat) | Один стек, проще деплой | Нет harness deepagents; агентность строить самим | Отклонён: теряется главная ценность |
| Модульный монолит Java + Python-runtime (выбран) | Полный harness, границы модулей, дешёвый путь к микросервисам | 2 процесса, дисциплина границ (Modulith verify в CI) | **Принят** |
| Микросервисы сразу | Независимое масштабирование с первого дня | Оверкилл для 100 пользователей: распределённые транзакции, брокер, трассировка | Отклонён до MVP; модули готовы к извлечению (§4.5) |
| Python в JVM (GraalPy/JEP) | «Один процесс» | Хрупко, тяжело отлаживать | Отклонён |

---

## 4. Слои архитектуры и зоны ответственности

### 4.1 Общая схема

```mermaid
flowchart LR
    U["👤 Архитекторы (100)"] --> SPA["SPA React/Vite<br/>(nginx)"]
    SPA -->|"REST + SSE /api"| JAVA["Java монолит<br/>Spring Boot 4 / Java 21"]
    JAVA -->|"OIDC/JWKS"| KC["Keycloak"]
    JAVA -->|"SQL app-схема"| PG[("PostgreSQL")]
    JAVA -->|"внутренний REST/SSE<br/>/internal/*"| PY["Python agent-runtime<br/>FastAPI + deepagents"]
    PY -->|"checkpoints, store"| PG
    PY -->|"HTTPS + CA Минцифры"| GIGA["GigaChat API<br/>адаптер: Сбер / cloud.ru"]
    PY -.->|"MCP (после MVP)"| MCP["Корп. источники<br/>wiki / Git / CMDB"]
    KC -->|"своя схема"| PG
```

### 4.2 Слои и ответственность

| Слой | Технологии | Отвечает за | НЕ отвечает за |
|---|---|---|---|
| **Frontend** | React, Vite, mermaid.js, vega-embed, OIDC PKCE | UI чата, рендеринг типизированных виджетов (§5.4), стриминг, артефакты | Бизнес-правила, квоты, определение типов |
| **API-слой** | Spring MVC, виртуальные потоки Java 21, SseEmitter, OpenAPI | Эндпоинты `/api/*`, валидация DTO, SSE-проксирование | Агентная логика |
| **Security** | Spring Security 7, Keycloak OIDC, JWT | AuthN/AuthZ, роли, CORS, аудит доступа | Песочница агента (это runtime) |
| **Доменные модули** | Spring Modulith 2.x, Lombok, Maven | `identity`, `dialog`, `agentgateway` (транспорт/очередь), `quota`, `artifact`, `audit`, `harnessx` (harness-extension: MCP, скиллы, типизация) — у каждого свой API, события и схема БД (§4.4) | Промпты, инструменты агента, чужие таблицы |
| **Agent Gateway** | RestClient (SSE), WebClient | Вызов runtime, маппинг событий, таймауты, ретраи | Хранение состояния агента |
| **Agent Runtime** | FastAPI, uvicorn, deepagents 0.6.10 + плагин 0.0.4 | Исполнение агента, сессии (checkpointer), контекст/память, middleware, ToolProxy | Пользователи, квоты, авторизация, классификация темы и MCP-клиенты (это Java harnessx) |
| **Harness** | deepagents-gigachat | Промпты под GigaChat, описания инструментов, ShellSafety, ContextWindowGuard, LoopBreaker и др. | Секьюрити-песочница (даёт инфраструктура) |
| **Данные** | PostgreSQL 16+ | app-схема (продукт), langgraph-схема (состояние агента), keycloak-схема | — |
| **Внешние** | GigaChat API, MCP-серверы | Генерация, корпоративные данные | — |

### 4.3 Внутреннее устройство компонентов

```mermaid
flowchart TB
    subgraph JAVA["Java монолит (Spring Boot 4)"]
        CTRL["REST controllers<br/>/api/dialogs, /api/chat, /api/admin"]
        SEC["Spring Security<br/>JWT resource server"]
        DLG["DialogService<br/>история, метаданные"]
        TOPIC["TopicClassifier (harnessx)<br/>GigaChat Lite, до хода"]
        QUOTA["QuotaService<br/>лимиты, usage-агрегация"]
        QUEUE["GigaChatQueue<br/>семафор потоков, очередь"]
        AUDIT["AuditService"]
        ART["ArtifactService<br/>файлы агента"]
        MCPREG["McpRegistryService<br/>(каркас)"]
        MCPHOST["McpHost / ToolGateway<br/>(harnessx)"]
        GW["AgentGateway<br/>SSE-прокси"]
        CTRL --> SEC --> DLG
        DLG --> TOPIC --> QUOTA --> QUEUE --> GW
        DLG --> AUDIT
        GW --> ART
        MCPREG --> MCPHOST
    end
    subgraph PY["Python agent-runtime (FastAPI)"]
        API["/internal/chat (SSE)<br/>/internal/threads/*"]
        SESS["SessionManager<br/>AsyncPostgresSaver"]
        WS["WorkspaceManager<br/>каталог на диалог"]
        BUD["TokenBudgetMiddleware"]
        AGENT["create_deep_agent<br/>+ harness gigachat"]
        MEM["StoreBackend + Memory<br/>namespace = user"]
        PROXY["ToolProxy<br/>универсальные MCP-инструменты"]
        ADAPT["EndpointAdapter<br/>Сбер / cloud.ru"]
        API --> BUD --> AGENT
        AGENT --> SESS
        AGENT --> WS
        AGENT --> MEM
        AGENT --> PROXY
        AGENT --> ADAPT
    end
    GW -->|"SSE"| API
    PROXY -->|"/internal/tools"| MCPHOST
    SESS --> PG[("PostgreSQL<br/>langgraph-схема")]
    MEM --> PG
    DLG --> PG2[("PostgreSQL<br/>app-схема")]
    QUOTA --> PG2
```

### 4.4 Модульная структура Java-монолита

Базовый пакет `com.metachat`. Каждый модуль — пакет верхнего уровня с публичным `api` и скрытым `internal`; Spring Modulith проверяет границы тестом `ApplicationModules.verify()` в CI.

```
metachat/
  identity/      api: Users, Roles          internal: Keycloak-адаптер, JWKS
  dialog/        api: Dialogs, Messages     internal: история, владение, title
  agentgateway/  api: AgentRuns             internal: SSE-прокси, очередь/семафор GigaChat
  quota/         api: TokenBudgets          internal: usage-агрегация, дневные/месячные лимиты
  artifact/      api: Artifacts             internal: файлы workspace, mime-контроль
  audit/         api: AuditTrail            internal: журнал действий и инструментов
  harnessx/      api: ToolManifest, Skills, ContentTypes
                 internal: McpHost, ToolGateway, TopicClassifier, SkillRegistry, ContentRouter
  shared/        value-объекты (UserId, DialogId), без доменной логики
```

**Правила границ (обязательны с первого дня):**
1. Доступ к модулю — только через его `api`-пакет; `internal` невидим для других модулей (проверяется Modulith).
2. Кросс-модульные побочные эффекты — через доменные события (`ApplicationEventPublisher`): `TokensConsumed`, `MessageAppended`, `ArtifactCreated`, `ToolCalled`, `DialogCompleted`. `quota` и `audit` — потребители событий, а не прямые вызываемые.
3. Каждый модуль владеет своими таблицами (schema-per-module в одном Postgres); ссылки на чужие сущности — только по ID, без cross-module JOIN.
4. Синхронные вызовы — только по ацикличному графу зависимостей (ниже); циклы запрещены и ломают CI.
5. DTO на границах модулей сериализуемы — это будущие REST-пейлоады при выносе.
6. События сразу пишутся в outbox-таблицу (Spring Modulith Event Publication Registry) — готовность к externalization без переделки.

```mermaid
flowchart TB
    API["REST controllers<br/>(composition layer)"]
    ID["identity"]
    DLG["dialog"]
    GW["agentgateway<br/>SSE-прокси + очередь"]
    QUOTA["quota"]
    ART["artifact"]
    AUD["audit"]
    HX["harnessx<br/>MCP-host · classifier · skills · ContentRouter"]
    API --> ID
    API --> DLG
    API --> GW
    API --> ART
    API --> HX
    DLG --> ID
    GW --> HX
    GW --> ART
    DLG -.->|"MessageAppended"| QUOTA
    GW -.->|"TokensConsumed / ToolCalled"| QUOTA
    GW -.->|"ToolCalled"| AUD
    DLG -.->|"DialogCompleted"| AUD
    GW -.->|"ArtifactCreated"| ART
```

Сплошные стрелки — синхронные вызовы публичных API; пунктирные — доменные события (асинхронно, через outbox). Модули не знают о транспорте друг друга — это и делает вынос дешёвым.

### 4.5 Путь к микросервисам (после MVP)

**Кандидаты на извлечение и триггеры:**

| Модуль | Когда выносить | Что заменяется при выносе |
|---|---|---|
| agent-runtime (Python) | Уже отдельный процесс; независимо масштабируется первым | Ничего — контракт §5 уже сетевой |
| quota → billing-сервис | Появление биллинга/финансовых отчётов, рост нагрузки на агрегацию | События → outbox+брокер (Kafka/RabbitMQ); API → REST |
| artifact → storage-сервис | Переход на S3-совместимое хранилище / несколько нод | API → REST; volume → объектное хранилище |
| audit → audit-сервис | Требования compliance, append-only поток большой объём | События → брокер; схема → отдельная БД |
| harnessx (McpHost) → integration-сервис | Много источников, отдельные политики доступа к ним | API → REST; секреты источников → свой vault |
| dialog + identity | Ядро продукта — остаются в монолите дольше всех | — |

**Шаги извлечения модуля (типовой плейбук):**
1. `ApplicationModules.verify()` зелёный — границы уже чистые.
2. Включить Event Externalization для событий модуля (outbox уже пишется) → брокер.
3. Деплоить модуль как отдельное Boot-приложение из того же кода (Maven-профиль).
4. Заменить in-process вызовы его `api` на REST-клиенты (DTO-контракты готовы).
5. Отделить схему модуля в свою БД (миграции уже schema-per-module).
6. Добавить контейнер в Compose/K8s, маршрутизацию его эндпоинтов — на nginx.

**Чего НЕ делаем на этапе MVP (цена преждевременной распределённости):** отдельные инстансы БД, брокер сообщений, саги/распределённые транзакции, service mesh, независимые CI/CD-пайплайны на модуль. Всё это включается по триггерам выше, а не «на всякий случай».

---

## 5. Контракт Java ↔ Python

Внутренний API (сеть Docker, наружу не публикуется). Аутентификация: статический service-token в заголовке + mTLS опционально; Python доверяет `user_id`/`thread_id` от монолита.

### 5.1 Эндпоинты

| Метод | Путь | Назначение |
|---|---|---|
| POST | `/internal/chat` | Запуск хода агента, ответ — SSE-поток |
| GET | `/internal/threads/{thread_id}/history` | Рабочее состояние диалога (из checkpointer) |
| DELETE | `/internal/threads/{thread_id}` | Сброс состояния агента |
| GET | `/internal/models` | Список моделей, доступных по ключу (диагностика 401) |
| GET | `/health`, `/ready` | Проверки для оркестратора |

### 5.2 Запрос и события

```json
POST /internal/chat
{
  "thread_id": "dlg-7f3a",
  "user_id": "kc-uuid-123",
  "message": "Спроектируй интеграцию CRM и ERP",
  "budget_tokens": 60000,
  "model": "GigaChat-2-Max",
  "mcp_servers": [],
  "request_id": "req-9d2c"
}
```

SSE-события (транслируются монолитом в `/api/chat/stream` для SPA):

```
event: token        data: {"text": "Предлагаю "}
event: tool_call    data: {"name": "write_file", "args": {"path": "adr-001.md"}}
event: tool_result  data: {"name": "write_file", "ok": true}
event: artifact     data: {"path": "adr-001.md", "mime": "text/markdown", "size": 4210}
event: widget       data: {"id": "w1", "type": "chart", "renderer": "vega-lite", "payload": {"...": "spec"}, "anchor": "blk-3"}
event: usage        data: {"input": 1830, "output": 240, "total": 2070}
event: done         data: {"thread_id": "dlg-7f3a", "stop_reason": "complete"}
event: error        data: {"code": "BUDGET_EXCEEDED|OFF_TOPIC|RATE_LIMITED|UPSTREAM", "message": "..."}
```

Правила: один `thread_id` — строго последовательные ходы (монолит сериализует); `usage` приходит после каждого вызова модели (из `usage_metadata`); heartbeat каждые 15 с против idle-таймаутов прокси.

### 5.3 Сквозной сценарий

```mermaid
sequenceDiagram
    participant SPA as SPA (React)
    participant J as Java монолит
    participant KC as Keycloak
    participant Q as Очередь/семафор
    participant P as Python runtime
    participant G as GigaChat

    SPA->>J: POST /api/chat (JWT, dialogId, message)
    J->>KC: валидация JWT (JWKS, кэш)
    J->>J: QuotaService: лимит пользователя?
    J->>J: сохранение сообщения (app-схема)
    J->>J: harnessx TopicClassifier (Lite): по архитектуре?
    alt офф-топик
        J-->>SPA: event: error OFF_TOPIC (без вызова runtime/Max)
    else по теме
        J->>Q: занять слот потока GigaChat
        Q-->>J: слот (или ожидание → SSE event: queued)
        J->>P: POST /internal/chat (thread_id, budget)
        P->>G: ход агента (инструменты, файлы, память)
        G-->>P: токены + usage
        P-->>J: SSE token/tool/usage/artifact
        J->>J: ContentRouter: типизация блоков<br/>(fenced-протокол / render-tool / эвристики)
        J-->>SPA: SSE token + widget {type, payload}
        J->>J: запись usage в квоту
        P-->>J: event: done
        J->>J: финальный ответ в историю, аудит
        J-->>SPA: event: done
        SPA->>SPA: после стриминга — рендер виджетов:<br/>Mermaid / Vega-Lite / таблицы / код
    end
    J->>Q: освободить слот
```

### 5.4 Типизация контента: Java определяет, что рисовать фронтенду

Ответ агента — не просто текст: Java (`ContentRouter` в модуле `harnessx`) размечает его на **типизированные блоки**, SPA после стриминга рендерит каждый своим рендерером.

**Каталог типов (MVP):**

| Тип | Payload | Рендерер в SPA | Пример в ответе архитектора |
|---|---|---|---|
| `markdown` | текст | markdown-it | рассуждения, пояснения |
| `diagram` | Mermaid-исходник | mermaid.js | C4-схема, sequence, ER |
| `chart` | Vega-Lite spec (JSON) | vega-embed | сравнение latency вариантов, динамика нагрузки |
| `table` | `{columns[], rows[][]}` | таблица с сортировкой | сравнительная матрица технологий |
| `code` | `{lang, source}` | подсветка синтаксиса | конфиги, фрагменты IaC |
| `cards` | `{title, items[]}` | карточки/аккордеон | tradeoffs, риски, ADR-резюме |
| `artifact` | ссылка на файл (§5.2) | превью + скачивание | спецификация, полный ADR |

**Варианты определения типа (рассмотрены):**

| Вариант | Механизм | Плюсы | Минусы |
|---|---|---|---|
| A. Render-протокол (детерминированный) | Модель по инструкции (промпт/skill) выдаёт fenced-блоки ` ```mermaid `, ` ```vega-lite `, ` ```table+json `, ` ```cards+json `; Java парсит поток | 0 доп. вызовов ИИ, работает в стриме, предсказуемо | Модель может сломать формат → fallback; фиксированный каталог |
| B. Render-инструменты | Tool `render_widget(type, payload)` с JSON Schema аргументов; `tool_call` = готовый виджет | Function calling надёжнее текста; payload валидируется | +раундтрип модели (токены/латентность) |
| C. Пост-классификатор (ИИ) | После ответа GigaChat Lite возвращает манифест блоков `{type, data}` | Понимает произвольную прозу | +1 вызов (~1–2 с) на ответ |
| D. Эвристики | Pipe-таблицы Markdown, код-блоки, файловые ссылки распознаются парсером | Бесплатно, мгновенно | Только очевидные структуры |

**Принято: гибрид A+D (база) + B (сложные виджеты) + C (по требованию).**
- База A+D не стоит ничего и покрывает 90% случаев: диаграммы, графики, таблицы, код.
- B — для интерактивных/составных виджетов и когда важна гарантия структуры (аргументы tool проверяются JSON Schema на стороне Python до отправки).
- C — кнопка «структурировать ответ» в UI: классификатор вызывается по требованию, а не на каждый ответ.

**Поток обработки в ContentRouter:**
1. Во время стриминга `token`-события транслируются в SPA как есть (текст виден сразу).
2. Закрытый fenced-блок с известным языком-маркером → парсинг payload → валидация (JSON Schema, лимит размера ≤ 64 КБ, allowlist типов) → событие `widget` с `anchor` (позиция блока в тексте).
3. `tool_call` с именем `render_*` → тот же путь валидации → `widget`.
4. Невалидный/сломанный блок → fallback: отдаётся как `code`/`markdown` (ничего не теряется, пользователь видит исходник).
5. После `done` SPA заменяет текстовые якоря отрендеренными виджетами (до `done` — сырой текст/плейсхолдер, чтобы не дёргать UI).

**Безопасность рендеринга:** никаких сырых HTML/JS от модели; Mermaid `securityLevel: strict`; Vega-Lite spec без внешних data-URL (данные только inline); size/rate-лимиты на виджеты; все payload логируются в аудит для разбора инцидентов.

---

## 6. Данные: PostgreSQL

Один инстанс, три схемы/БД: `app` (продукт), `langgraph` (checkpoints + store), `keycloak`.

```mermaid
erDiagram
    USERS ||--o{ DIALOGS : owns
    DIALOGS ||--o{ MESSAGES : contains
    DIALOGS ||--o{ ARTIFACTS : produces
    USERS ||--o{ TOKEN_USAGE : consumes
    USERS ||--o| QUOTAS : limited_by
    DIALOGS ||--o{ AUDIT_LOG : traced
    MCP_SERVERS ||--o{ DIALOG_MCP : enabled_in
    DIALOGS ||--o{ DIALOG_MCP : uses

    USERS {
        uuid id PK "keycloak subject"
        text username
        text role "architect|admin"
        timestamptz created_at
    }
    DIALOGS {
        uuid id PK "= thread_id агента"
        uuid user_id FK
        text title
        text model
        text status
        timestamptz created_at
    }
    MESSAGES {
        bigint id PK
        uuid dialog_id FK
        text role "user|assistant|tool"
        text content
        jsonb meta "usage, tools"
        timestamptz created_at
    }
    TOKEN_USAGE {
        bigint id PK
        uuid user_id FK
        uuid dialog_id FK
        int input_tokens
        int output_tokens
        text model
        timestamptz ts
    }
    QUOTAS {
        uuid user_id PK
        bigint daily_tokens
        bigint monthly_tokens
        int max_concurrent
    }
    ARTIFACTS {
        uuid id PK
        uuid dialog_id FK
        text path
        text mime
        bigint size
        text storage_ref
    }
    AUDIT_LOG {
        bigint id PK
        uuid user_id FK
        text action
        jsonb payload
        timestamptz ts
    }
    MCP_SERVERS {
        uuid id PK
        text name
        text transport "stdio|sse|http"
        jsonb config
        boolean enabled
    }
    DIALOG_MCP {
        uuid dialog_id FK
        uuid server_id FK
    }
```

Разделение истории: `app.messages` — продуктовая история (аудит, поиск, UI); `langgraph.checkpoints` — рабочее состояние агента (контекст модели, суммаризация). Дублирование осознанное: разные владельцы и жизненные циклы. Retention: checkpoints — чистка завершённых диалогов старше N дней job'ом; артефакты — файловое хранилище (volume) + метаданные в БД.

**Сессии и история (F4) — жизненный цикл:** «Новый диалог» в UI → Java создаёт запись `dialogs` с новым UUID = `thread_id` → состояние агента начинается с нуля (checkpoints пуст), но **долговременная память архитектора (namespace=user) сохраняется между сессиями**. Возобновление диалога → Java передаёт тот же `thread_id` → checkpointer поднимает полное состояние (включая суммаризацию). Удаление диалога → Java удаляет продуктовую историю и шлёт `DELETE /internal/threads/{id}` (очистка checkpoints/workspace). Список диалогов, переименование, поиск — целиком в Java (`dialog`), Python о них не знает.

### 6.1 Как собирается контекст для конкретной задачи

Контекст = слои, каждый со своим владельцем и хранилищем; сборка происходит автоматически на каждый ход агента:

| Слой | Что даёт | Где хранится | Кто подключает |
|---|---|---|---|
| 1. Системный промпт harness | Поведение агента, заточенное под GigaChat | Плагин deepagents-gigachat (код) | Автоматически при регистрации профиля |
| 2. Скиллы задачи | Инструкции «как делать ADR / C4 / сравнение технологий» | Файлы скиллов; реестр и версии — Java (§6.2) | SkillsMiddleware (встроен) |
| 3. Память архитектора | Проекты, стек, предпочтения, прошлые решения | Postgres store, namespace = `user_id` | MemoryMiddleware + StoreBackend (встроены) |
| 4. История диалога | Предыдущие сообщения и выводы | Postgres checkpointer, `thread_id` | LangGraph + SummarizationMiddleware (сжатие при 85% окна) |
| 5. Файлы задачи (workspace) | Загруженные документы, созданные спецификации/ADR | Каталог на диалог (или Postgres store) | FilesystemMiddleware, `virtual_mode` |
| 6. Корпоративные данные | Jira-задачи, wiki-страницы, CMDB | Внешние системы через MCP | ToolGateway (Java) по запросу модели |

**Порядок сборки на запрос:** Java передаёт `thread_id`, `user_id`, `task_type`, бюджет → Python-конфиг резолвит workspace и набор скиллов под задачу → middleware инжектит промпт/память/список скиллов → checkpointer поднимает историю → модель при необходимости дёргает MCP-инструменты и файлы. Слои 1–5 детерминированы и бесплатны; слой 6 — по требованию (платные вызовы только когда данные реально нужны).

### 6.2 Скиллы: формат, загрузка, управление

Скилл в deepagents — папка с `SKILL.md` (frontmatter: имя/описание) и опциональными ресурсами. `SkillsMiddleware` инжектит в промпт список доступных скиллов; модель читает нужный файл, когда задача совпадает с описанием (progressive disclosure — не раздувает контекст заранее).

```
skills/adr-writing/SKILL.md
---
name: adr-writing
description: Написание Architecture Decision Record по корпоративному шаблону
---
# Шаги
1. Уточни контекст и драйверы решения...
2. Сравни минимум 2 альтернативы (таблица tradeoffs)...
3. Оформи ADR по шаблону templates/adr.md, сохрани в workspace...
```

**Загрузка под конкретные задачи — управление в Java (`harnessx.SkillRegistry`):**
1. Админ/архитектор загружает скилл (zip/папка с SKILL.md) через UI → валидация формата → версионирование в БД.
2. Назначение: скилл привязывается к `task_type` (проектирование, ревью, оценка нагрузки) и/или роли.
3. На старте хода Java материализует выбранные скиллы в каталог runtime (shared volume или sync-эндпоинт) и передаёт путь в конфиге запроса.
4. Python: встроенный SkillsMiddleware читает каталог — **своего кода загрузки не нужно**.

Так «что загружать и кому» — продуктовая логика Java, а «как исполнять» — уже реализовано в harness.

---

## 7. Безопасность

### 7.1 Уровни защиты

```mermaid
flowchart TB
    subgraph L1["Уровень 1 — Периметр и доступ"]
        A1["Keycloak OIDC: SSO, MFA (корп. политика)"]
        A2["SPA: Authorization Code + PKCE"]
        A3["Spring Security: JWT resource server, роли architect/admin"]
        A4["nginx: TLS, CORS, security headers"]
    end
    subgraph L2["Уровень 2 — Приложение"]
        B1["Rate-limit per user (Bucket4j)"]
        B2["Квоты токенов: день/месяц"]
        B3["Очередь и семафор потоков GigaChat"]
        B4["Валидация DTO, лимит размера сообщения"]
        B5["Аудит действий и usage"]
        B6["Python-runtime только во внутренней сети Docker + service-token"]
    end
    subgraph L3["Уровень 3 — Harness и агент"]
        C1["execute ОТКЛЮЧЁН в MVP (backend без shell)"]
        C2["FilesystemPermission: allow/deny/interrupt"]
        C3["virtual_mode=True: workspace = песочница диалога"]
        C4["TopicClassifier: отсечение офф-топика"]
        C5["TokenBudgetMiddleware + ModelCallLimit"]
        C6["MCP allowlist, контент источников = недоверенный"]
    end
    subgraph L4["Уровень 4 — Инфраструктура"]
        D1["Контейнер runtime: non-root, read-only FS, без лишних caps"]
        D2["Сеть: только GigaChat/MCP наружу из runtime"]
        D3["Секреты в env/secret-файлах, не в образах и логах"]
        D4["TLS к GigaChat: CA-bundle Минцифры, verify=ON"]
        D5["Бэкапы Postgres, retention checkpoints"]
    end
    L1 --> L2 --> L3 --> L4
```

### 7.2 Приложение (Java)
- **AuthN/AuthZ:** Keycloak — единственный источник пользователей; монолит — resource server (валидация JWT по JWKS). Роли в токене; админ-эндпоинты `/api/admin/*` только `admin`. Проверка владения диалогом на каждый запрос (IDOR).
- **Секреты:** `GIGACHAT_CREDENTIALS`, service-token, пароли БД — только в env/secret-файлах Compose; в логи не попадают (маскирование).
- **Сеть:** порт Python-runtime не публикуется наружу; доступ только из контейнера монолита. SPA ↔ монолит — HTTPS.
- **Аудит:** кто, когда, какой диалог, сколько токенов, какие инструменты вызваны (события `tool_call` пишутся в `audit_log`).

### 7.3 Harness (Python)
- **Shell:** в MVP backend без `execute` вообще (`FilesystemBackend` вместо `LocalShellBackend`). Важно: `ShellSafetyMiddleware` плагина блокирует unsafe-паттерны сериализации команд, но **не является секьюрити-песочницей** — полагаться на него как на защиту нельзя.
- **Файлы:** workspace-каталог на диалог, `virtual_mode=True` (корень workspace = `/`, выход наружу невозможен на уровне инструментов); `FilesystemPermission` — правила allow/deny/interrupt; `interrupt` = пауза хода и ручное подтверждение в UI (HITL) для опасных операций.
- **Изоляция пользователей:** namespace памяти = `user_id` (StoreBackend), workspace = `dialog_id`; cross-user доступ исключён конструктивно.
- **Prompt injection:** контент MCP-источников и загруженных документов маркируется как недоверенный в промпте; секреты никогда не кладутся в workspace/контекст; опасные действия — через interrupt; офф-топик и деструктивные инструкции отсекаются классификатором и правилами.
- **Стоимость как безопасность:** бюджет токенов на ход + `ModelCallLimitMiddleware` — защита от «сжигания» квоты автономным циклом.

### 7.4 Модель угроз (сокращённо)

| Угроза | Митигация |
|---|---|
| Несанкционированный доступ | OIDC + JWT, MFA корпоративная, роли |
| IDOR (чужой диалог) | Проверка владения в каждом сервисном методе |
| RCE через агент | execute отключён; non-root контейнер; read-only FS |
| Утечка данных между пользователями | workspace/namespace изоляция, authz-проверки |
| Prompt injection через MCP/документы | маркировка недоверенного контента, allowlist, HITL, без секретов в контексте |
| DoS / сжигание токенов | rate-limit, квоты, семафор, budget middleware |
| MITM к GigaChat | TLS с CA-bundle Минцифры, verify=ON |
| Утечка секретов | env-секреты, маскирование логов, образы без ключей |

---

## 8. План потребления токенов

| Механизм | Где | Статус |
|---|---|---|
| Точный учёт: `usage_metadata` (input/output/total, cache) с каждого вызова, включая стриминг | langchain-gigachat | ✅ есть |
| Сжатие контекста: триггеры `tokens/messages/fraction` (сейчас 85% от 261 120), урезка аргументов инструментов | SummarizationMiddleware + ContextWindowGuard плагина | ✅ есть, настроить |
| Лимиты вызовов: `thread_limit`/`run_limit`, лимиты инструментов | ModelCallLimitMiddleware, ToolCallLimitMiddleware | ✅ есть, настроить |
| Пре-оценка запроса: `POST /tokens/count` | GigaChat SDK `tokens_count()` | ✅ есть |
| Бюджет на ход/диалог с graceful-остановкой | **TokenBudgetMiddleware (написать)** | 🔨 Python |
| Квоты пользователя (день/месяц), агрегация, дашборд | **QuotaService (написать)** | 🔨 Java |
| Роутинг моделей: классификация/простое → Lite, проектирование → Max (цена ~10×) | TopicClassifier + конфиг | 🔨 Python/Java |

Подводные камни: агент автономен → план = прогноз + жёсткий потолок + мониторинг; субагенты множат вызовы (отдельные бюджеты); суммаризация сама потребляет токены (тюнинг триггера).

---

## 9. Конкурентность и масштабирование (100 пользователей)

### 9.1 Принцип: общий stateless-runtime, а не процесс на пользователя

Отдельный agent-runtime на каждого пользователя **не нужен**. Изоляция пользователей достигается **состоянием**, а не процессами: runtime — общий stateless-сервис.

- **Один процесс обслуживает всех.** FastAPI асинхронный: пока запрос пользователя А ждёт ответа GigaChat (~95% времени — сетевое ожидание), event loop того же процесса обслуживает Б, В, Г… 100 пользователей = 100 concurrent-запросов, а не 100 процессов.
- **Граф агента компилируется один раз.** `create_deep_agent(...)` возвращает compiled graph — собирается при старте сервиса и переиспользуется; разные диалоги — разные вызовы одного графа с разным `thread_id`:

```python
agent = create_deep_agent(model=..., checkpointer=postgres_saver,
                          backend=workspace_factory, store=postgres_store)  # один раз при старте

# на каждый запрос:
await agent.astream_events(
    {"messages": [...]},
    config={"configurable": {"thread_id": "dlg-123", "user_id": "u-456"}},
)
```

- **Жизненный цикл запроса:** пришёл запрос → загрузили состояние треда из Postgres → отработали ход (стримим события) → сохранили состояние → освободили всё. Долгоживущих объектов «на пользователя» в памяти нет; любую реплику можно перезапустить без потери сессий.

### 9.2 Что изолировано per-user / per-dialog

| Сущность | Гранулярность | Где живёт |
|---|---|---|
| Состояние диалога (история, суммаризация) | `thread_id` | Postgres checkpointer — загружается на ход, сохраняется после |
| Файлы агента | каталог на диалог | workspace на диске; `virtual_mode=True` не даёт выйти наружу; `BackendFactory` резолвит workspace per-request из конфига |
| Долговременная память | namespace = `user_id` | Postgres store |
| Бюджет токенов хода | per-request | передаётся из Java в теле запроса |

### 9.3 Масштабирование и лимиты

- **Java:** Spring MVC + виртуальные потоки Java 21 (`spring.threads.virtual.enabled=true`) — SSE-проксирование дешёвое, тысячи открытых соединений не проблема.
- **Очередь к GigaChat:** семафор по числу оплаченных потоков (личный ключ = 1, корп. тариф = N). Запрос ждёт слот → SPA получает `event: queued` с позицией. Per-user `max_concurrent` (например, 2 хода). Очередь стоит в Java *перед* runtime — реплики не простаивают в ожидании 429.
- **Python:** FastAPI async (`astream_events`), 2–N одинаковых реплик uvicorn, Java балансирует между ними. Sticky-сессии не нужны: состояние в Postgres (AsyncPostgresSaver + PostgresStore), любой тред обработает любая реплика (в рамках одного стрима соединение остаётся на своей реплике).
- **Сериализация ходов:** один `thread_id` — один активный ход (лок в монолите), иначе состояние агента перемешается.
- **Реальный лимит — потоки GigaChat, не CPU.** Сколько бы реплик ни подняли, одновременно генерировать можно столько, сколько разрешает тариф.
- **Сайзинг MVP:** VM 8 vCPU / 16 GB: монолит 2–4 GB, runtime 2×2 GB (одна реплика — HA-запас), Postgres 4 GB, Keycloak 1–2 GB, nginx/SPA — минимум. Для 100 архитекторов достаточно с большим запасом; активных генераций одновременно — единицы/десятки.

### 9.4 Когда отдельные процессы действительно нужны

| Случай | Что изолировать |
|---|---|
| Shell/недоверенный код агента (`execute` после MVP) | *Исполнение инструментов* — контейнер/microVM на сессию; сам agent-runtime остаётся общим |
| Жёсткий compliance (данные разных подразделений нельзя обрабатывать одним процессом) | Отдельный deployment на tenant — уже другая архитектура |
| Noisy neighbor по CPU (тяжёлые локальные инструменты: рендеринг, парсинг) | Отдельный worker-пул инструментов, не размножение runtime |

Для MVP (shell отключён, файлы в песочнице диалога, память в namespace пользователя) общий stateless-runtime + Postgres — правильный и достаточный вариант.

---

## 10. GigaChat: адаптер на два endpoint

**Контекст риска (проверено по офиц. документации 29.11.2026):** физлица — 1 поток; корп. сервис ООО «СалютДевайсы» не обрабатывает запросы после 30.11.2026; новые корп. подключения закрыты с 01.11.2026; платный доступ переезжает на cloud.ru (Evolution AI Factory / Foundation Models). Freemium физлиц продолжается (365 млн токенов/12 мес, Max — 25 млн).

**Решение:** `EndpointAdapter` в runtime — конфигурируемый профиль подключения:

```yaml
gigachat:
  active: sber            # sber | cloudru
  sber:
    base_url: https://gigachat.devices.sberbank.ru/api/v1
    auth_url: https://ngw.devices.sberbank.ru:9443/api/v2/oauth
    credentials_env: GIGACHAT_CREDENTIALS
    ca_bundle: /certs/ca-bundle.pem
  cloudru:
    base_url: <уточняется в фазе 0>
    auth: <oauth2/api-key — уточняется>
    model_map: { "GigaChat-2-Max": "<id на cloud.ru>" }
```

Задачи фазы 0: договор/доступ cloud.ru; проверка протокола (OpenAI-compatible или нативный GigaChat); проверка, что harness-профиль плагина применяется к новому endpoint (при необходимости — явная регистрация профиля/обёртка модели); smoke-тесты tool calling и стриминга. До переключения — разработка и демо на текущем ключе (1 поток, очередь).

---

## 11. Что умеет deepagents-gigachat и что уже сделано

### 11.1 Возможности harness (проверено по коду установленных пакетов)

**Плагин deepagents-gigachat 0.0.4:**

| Компонент | Что делает |
|---|---|
| HarnessProfile (entry point `gigachat`/`giga`) | Авторегистрация при установке; провайдерные промпты (variant native_fs) |
| Переопределение описаний инструментов | ls/read_file/write_file/glob/grep/edit_file/execute под tool-calling GigaChat |
| ThinkToolMiddleware | Инструмент «подумать» для структурированного рассуждения |
| ShellSafetyMiddleware | Блокировка unsafe-паттернов shell-команд (НЕ песочница) |
| PathNormalizerMiddleware | Относительные пути в virtual_mode |
| ContextWindowGuardMiddleware | Окно 261 120 токенов для известных моделей; маппинг 422 CONTEXT_TOO_LONG → сжатие и retry |
| DeterministicOutputMiddleware | Стабильность структурированных выводов |
| SpecificationAuditMiddleware | Аудит выполнения спецификации задачи |
| MemoryTaskMiddleware | Подсказки по работе с памятью |
| LoopBreakerMiddleware | Разрыв зацикливаний агента |
| ToolContractMiddleware (опц.) | Контракты вызова инструментов |

**SDK deepagents 0.6.10:**

| Компонент | Что делает |
|---|---|
| FilesystemMiddleware + FilesystemPermission | Файловые инструменты; права allow/deny/interrupt (HITL) |
| SummarizationMiddleware | Сжатие истории по триггерам tokens/messages/fraction |
| SubAgentMiddleware / AsyncSubAgentMiddleware | Субагенты с изолированным контекстом |
| SkillsMiddleware | Папки-инструкции «как делать задачу» |
| MemoryMiddleware | Долговременная память файлами |
| RubricMiddleware | Оценка ответа по критериям (грейдер) |
| Backends: State/Filesystem/LocalShell/Store/Composite/ContextHub | Хранилища: память, ФС, shell, cross-thread store (Postgres), комбинации |
| checkpointer / store в create_deep_agent | Сессии по thread_id, персистентная память |
| Экосистема LangChain | ModelCallLimit/ToolCallLimit/HITL middleware; langchain-mcp-adapters для MCP |

### 11.2 Уже сделано (локальный стенд, 29.11.2026)
- Репозиторий клонирован, `uv sync` (70 пакетов), тесты **37/37**, регистрация профиля проверена.
- Живой end-to-end запуск: агент вызвал инструмент и решил задачу (21+21=42) на `GigaChat-2-Max`.
- TLS без отключения проверки: `certs/ca-bundle.pem` (certifi + CA Минцифры с gu-st.ru).
- `.env` с ключом (gitignored), моделью и путём к bundle; безопасный раннер `run_local_agent.py`.
- Диагностированы: 401 на недоступной модели (`GigaChat-3-Ultra` нет в списке ключа), лимит 1 поток, миграция API.
- Отчёт о развёртывании: `deepagents-gigachat/SETUP_REPORT.md`.

### 11.3 Что требуется дописать на Python (agent-runtime) — принцип минимума

**Всё, что можно сделать вокруг harness, делает Java (модуль `harnessx`).** Python — тонкий исполнитель: транспорт, исполнение графа и минимум клеющего кода. Классификатор темы, MCP-клиенты, валидация виджетов и управление скиллами вынесены в Java (§11.4, J11); из кастомного Python-кода остаются только транспорт, ToolProxy и один небольшой middleware.

| # | Компонент | Содержание | Приоритет |
|---|---|---|---|
| P1 | FastAPI + SSE | `/internal/chat`, маппинг `astream_events` в контракт §5, heartbeat, request_id | MVP |
| P2 | Session wiring | AsyncPostgresSaver / PostgresStore — конфигурация встроенных компонентов, без своей логики | MVP |
| P3 | Workspace-резолвер | BackendFactory: каталог на диалог из конфига запроса, virtual_mode, без execute | MVP |
| P4 | TokenBudgetMiddleware | Единственный кастомный middleware (~50 строк): остановка хода при исчерпании бюджета (mid-run stopping невозможен из Java) | MVP |
| P5 | ToolProxy | Универсальные proxy-инструменты из манифеста Java ToolGateway; вызовы → `POST /internal/tools/{name}` (§11.5) | MVP |
| P6 | EndpointAdapter | Конфиг-профили Сбер/cloud.ru, model_map, проверка профиля harness | MVP (фаза 0) |
| P7 | Observability | Структурные логи, usage-события, x-request-id, метрики | MVP |
| P8 | Memory/Skills wiring | Конфигурация встроенных MemoryMiddleware/SkillsMiddleware; пути и namespace из конфига Java | MVP |
| P9 | Render-инструкции | Только текст промпта/skill для fenced-протокола (§5.4) — конфигурация, не код; валидация в Java | MVP |
| P10 | HITL-мост | interrupt → событие `approval_required` → resume по команде Java | После MVP |
| P11 | Субагенты | Конфигурация встроенного SubAgentMiddleware + отдельные бюджеты | После MVP |

### 11.4 Что требуется на Java

| # | Компонент | Содержание |
|---|---|---|
| J1 | Keycloak-интеграция | OIDC resource server, роли, JWKS-кэш, PKCE для SPA |
| J2 | DialogService | CRUD диалогов/сообщений, владение, история для UI |
| J3 | AgentGateway | RestClient SSE, проксирование в SseEmitter, таймауты, ретраи только идемпотентные |
| J4 | GigaChatQueue | Семафор потоков, очередь с позицией, per-user concurrent limit |
| J5 | QuotaService | Агрегация usage-событий, дневные/месячные лимиты, отсечение до вызова |
| J6 | ArtifactService | Приём файлов из workspace runtime, хранение, скачивание, mime-контроль |
| J7 | AuditService | Аудит действий/инструментов/usage |
| J8 | McpRegistryService | CRUD реестра MCP (admin), выдача конфигурации runtime |
| J9 | OpenAPI + тесты | Контракты, Testcontainers (Postgres/Keycloak), интеграционные тесты |
| J10 | ContentRouter | Типизация блоков ответа: парсинг fenced-протокола, render-tool событий, эвристики; JSON Schema-валидация, fallback, события `widget` (§5.4) |
| J11 | harnessx-сервисы | McpHost (MCP-клиенты, креды в vault, allowlist), ToolGateway (`/internal/tools/*` для Python), TopicClassifier (вызов GigaChat Lite до хода), SkillRegistry (загрузка/версии/назначение скиллов, §6.2) |

Привязка к модулям (§4.4): J1→`identity`, J2→`dialog`, J3+J4→`agentgateway`, J5→`quota`, J6→`artifact`, J7→`audit`, J8+J10+J11→`harnessx`; J9 — общий composition-слой. В CI обязателен `ApplicationModules.verify()` и тесты доменных событий.

### 11.5 Подключение MCP после каркаса: пример Jira

Каркас MVP (реестр + ToolGateway) позволяет подключать источники **конфигурацией, без нового кода**. Пример — корпоративная Jira через MCP-сервер `mcp-atlassian`:

**Шаг 1.** Развернуть MCP-сервер (контейнер в app-сети Compose):

```yaml
# deploy/docker-compose.yml (фрагмент; образ/команда — по документации сервера)
mcp-jira:
  image: ghcr.io/sooperset/mcp-atlassian:latest
  command: ["--transport", "sse", "--port", "9000"]
  environment:
    JIRA_URL: https://jira.company.ru
    JIRA_USERNAME: svc-archchat
    JIRA_API_TOKEN: ${JIRA_API_TOKEN}   # секрет живет только в Java-контуре
```

**Шаг 2.** Админ в UI: «Добавить MCP-сервер» → `{name: jira, transport: sse, url: http://mcp-jira:9000/sse, roles: [architect]}`.
**Шаг 3.** Java `McpHost` подключается → `tools/list` → манифест (`jira_search`, `jira_get_issue`, `jira_create_issue`, …) → allowlist: на старте только read-only инструменты.
**Шаг 4.** Манифест передаётся runtime (или Python забирает `GET /internal/tools/manifest`) → `ToolProxy` строит инструменты агента с теми же именами/схемами.
**Шаг 5.** Модель вызывает `jira_search` → Python `POST /internal/tools/jira_search` → Java валидирует (JSON Schema, allowlist, права роли) → `McpHost` → Jira REST → результат обратно в агента как ToolMessage.
**Шаг 6.** Write-инструменты (`jira_create_issue`) — через HITL interrupt: подтверждение архитектором в UI до исполнения.

Секреты Jira не попадают в Python; аудит всех tool-вызовов — в Java; отключение источника — один переключатель в реестре. Так же подключаются Confluence, Git, CMDB — любой MCP-совместимый сервер.

---

## 12. Pitfalls и митигации

| # | Pitfall | Вероятность/ущерб | Митигация |
|---|---|---|---|
| 1 | GigaChat API Сбера отключается после 30.11.2026 | Высокая/критический | Фаза 0: cloud.ru-доступ; EndpointAdapter; не запускать прод на старом endpoint |
| 2 | Личный ключ = 1 поток → 429 при параллельных запросах | Высокая/высокий | Очередь+семафор; личный ключ только для разработки; корп. тариф для прода |
| 3 | 401 на недоступной модели (GigaChat-3-Ultra) | Средняя/средний | `/internal/models` при старте, валидация конфига моделей, понятная ошибка в UI |
| 4 | TLS: CA Минцифры не в доверенных | Высокая/средний | ca-bundle.pem в образе runtime, verify=ON (готово на стенде) |
| 5 | Автономный агент сжигает токены в цикле | Средняя/высокий | TokenBudgetMiddleware + ModelCallLimit + LoopBreaker (есть) + мониторинг usage |
| 6 | Prompt injection через MCP/документы | Средняя/высокий | Недоверенная маркировка контента, allowlist MCP, execute off, HITL interrupt, без секретов в контексте |
| 7 | SSE рвётся прокси/балансировщиком | Средняя/средний | Heartbeat 15 с, таймауты nginx ≥ таймаута генерации, reconnect на SPA |
| 8 | Раздувание checkpoints/store в Postgres | Средняя/средний | Retention-job, чистка завершённых тредов, мониторинг размера |
| 9 | Регрессии при обновлении deepagents/плагина | Средняя/высокий | Пин версий (uv.lock), прогон 37 тестов плагина + свои smoke-тесты tool calling в CI |
| 10 | Windows-разработка vs Linux-прод (пути, shell) | Средняя/средний | Docker dev-контур, virtual_mode, относительные пути, CI на Linux |
| 11 | Суммаризация сама стоит токенов | Низкая/средний | Тюнинг триггера (0.85 → эксперимент), учёт usage суммаризации |
| 12 | Субагенты множат расход и latency | Средняя/средний | Отдельные бюджеты/лимиты субагентам, включение после MVP |
| 13 | Протухание JWT во время длинного SSE | Средняя/низкий | Ход агента ≤ таймаута токена; refresh на SPA; reconnect |
| 14 | Параллельные ходы в один thread портят состояние | Средняя/высокий | Лок per-thread в монолите, очередь |
| 15 | Утечка ключа через логи/репозиторий | Низкая/критический | .gitignore, маскирование, секреты только в env, ротация |
| 16 | Модель ломает формат виджета (невалидный JSON/spec) | Средняя/низкий | JSON Schema-валидация в ContentRouter, fallback в code/markdown, deterministic-инструкции плагина, мониторинг доли fallback |
| 17 | XSS/инъекция через рендеринг контента модели | Средняя/высокий | Запрет сырых HTML/JS, Mermaid securityLevel=strict, Vega-Lite только inline-данные, allowlist типов, лимиты размера (§5.4) |
| 18 | Лишний хоп tool-вызова через Java ToolGateway (латентность) | Средняя/низкий | Keep-alive соединения, Java и runtime в одной app-сети; MCP-вызовы и так сетевые — оверхед мал относительно них |
| 19 | Рассинхрон манифеста инструментов (MCP-сервер обновился/отвалился) | Средняя/средний | Версионирование манифеста, обновление при reconnect, health-проверки McpHost, graceful-ошибка инструмента агенту |

---

## 13. Tradeoffs (осознанные компромиссы)

| Решение | Альтернатива | Почему так | Цена компромисса |
|---|---|---|---|
| Модульный монолит Java + Python-runtime | Чистая Java / микросервисы сразу | Harness deepagents только на Python; домен один; границы модулей готовы к выносу (§4.5) | 2 процесса, внутренний контракт, polyglot-команда |
| SSE для стриминга | WebSocket | Односторонний поток, проще через прокси, стандартный RestClient/SseEmitter | Нет двунаправленности (команды — обычным REST) |
| Postgres для checkpoints/store | Redis / отдельная БД | Один инстанс, транзакционность, бэкапы; AsyncPostgresSaver официальный | Нагрузка на общий Postgres; следим за размером |
| SPA React/Vite | Thymeleaf+HTMX | Выбор команды; богатый UI (Mermaid, артефакты) | +1 технология, отдельная сборка, OIDC PKCE |
| Mermaid-рендеринг на клиенте | PlantUML-сервер | Нет серверного компонента, безопасно (рендер в браузере) | Сложные UML-диаграммы ограниченны; PlantUML позже |
| Классификатор темы на Lite-модели | Правила/ключевые слова / основная модель | Дёшево (~10× дешевле Max), семантика лучше правил | +1 вызов на запрос (~1–2 с); кэш решений |
| Очередь в Java | Очередь в Python | Монолит владеет квотами и приоритетами пользователей | Python должен быть stateless по очередям |
| execute отключён в MVP | Shell в песочнице | Архитекторам не нужен shell; RCE-риск снят | Часть агентных сценариев (код-эксперименты) недоступна до песочницы |
| Двойная история (app + checkpoints) | Одна история | Разные владельцы/жизненные циклы | Дублирование, синхронизация retention |
| Модульный монолит (Spring Modulith 2.x) | Микросервисы сразу | Границы и независимая эволюция без распределённых сбоев; извлечение модуля — проектная задача, а не переписывание | Дисциплина границ с первого дня (verify в CI) |
| Общий Postgres, schema-per-module | Отдельная БД на модуль | Один инстанс, простые транзакции и бэкапы; схемы готовы к выносу | Общий ресурс — мониторим; разделение при извлечении |
| In-process события + outbox-готовность | Брокер (Kafka) сразу | Нет инфраструктурного оверкилла для 100 пользователей; externalization включается при выносе | Доставка внутри процесса; при выносе — outbox+брокер |
| Один Maven-проект + Modulith | Maven multi-module сразу | Проще сборка и рефакторинг; границы проверяются тестами, а не pom | Компиляционная изоляция слабее — компенсируем verify в CI |
| Гибрид: fenced-протокол + render-tools, классификатор по требованию | Пост-классификатор на каждый ответ | 0 доп. стоимости в базе; структура гарантирована там, где важна | Модель иногда ломает формат → fallback в code/markdown |
| Vega-Lite для графиков | ECharts / Chart.js сразу | Декларативный JSON-spec легко генерировать и валидировать моделью | Меньше интерактивности «из коробки»; ECharts можно добавить позже |
| Общий stateless-runtime | Процесс на пользователя / tenant | Изоляция состоянием (thread_id, workspace, namespace); дёшево, просто, горизонтально масштабируется | Строгая изоляция — только песочница инструментов или отдельный deployment (§9.4) |
| MCP-хост в Java (ToolGateway) | Python подключает MCP напрямую (langchain-mcp-adapters) | Креды/allowlist/аудит централизованы в Java; Python тоньше; источники переиспользуются другими сервисами | +1 внутренний хоп на tool-вызов; манифест нужно синхронизировать |
| Тонкий Python-исполнитель | Полноценный runtime со своей логикой | Меньше кода на втором языке; вся продуктовая логика в одном стеке | Контракт §5 должен быть стабильным; mid-run лимиты всё равно в Python (P4) |

---

## 14. План реализации

Оценка трудоёмкости — ориентировочная (чел.-дни), даты на диаграмме условные (старт 01.12.2026).

```mermaid
gantt
    dateFormat YYYY-MM-DD
    title План реализации (даты условные)
    section Фаза 0 Доступ
    Корп. доступ cloud.ru, договор        :f0a, 2026-12-01, 7d
    Проверка endpoint + плагина, smoke    :f0b, after f0a, 3d
    section Фаза 1 Python runtime
    FastAPI + SSE + SessionManager        :f1a, after f0b, 5d
    Workspace + Budget + Classifier       :f1b, after f1a, 5d
    EndpointAdapter + observability       :f1c, after f1b, 3d
    section Фаза 2 Java монолит
    Keycloak + DialogService              :f2a, after f0b, 5d
    Gateway + Queue + Quota               :f2b, after f2a, 6d
    Artifacts + Audit + OpenAPI           :f2c, after f2b, 4d
    section Фаза 3 SPA UI
    Чат + SSE + Mermaid + артефакты       :f3a, after f2a, 8d
    section Фаза 4 MCP и память
    MCP-каркас + реестр                   :f4a, after f2c, 4d
    Memory/Skills                         :f4b, after f4a, 4d
    section Фаза 5 Hardening
    Секьюрити-тесты, нагрузка 100 польз.  :f5a, after f3a, 5d
    Observability, бэкапы, retention      :f5b, after f5a, 3d
    section Фаза 6 Прод
    Переключение cloud.ru, пилот          :f6a, after f5b, 4d
```

| Фаза | Результат (acceptance) |
|---|---|
| **0. Доступ** | Корп. доступ к GigaChat (cloud.ru) оформлен; smoke-тест: tool calling + стриминг через плагин на новом endpoint; список моделей валиден |
| **1. Runtime** | `/internal/chat` стримит события контракта §5; сессии переживают рестарт (Postgres); бюджет и классификатор работают; execute отсутствует |
| **2. Монолит** | Логин через Keycloak; диалоги/история; очередь и квоты режут нагрузку; usage агрегируется; аудит пишется; OpenAPI опубликован; `ApplicationModules.verify()` зелёный, кросс-модульные связи только через API/события, outbox пишется |
| **3. UI** | Архитектор логинится, ведёт диалог со стримингом, видит Mermaid-схемы, скачивает артефакты, видит счётчик токенов |
| **4. MCP/память** | Админ регистрирует MCP-сервер; агент использует его инструменты; память архитектора живёт между диалогами |
| **5. Hardening** | Нагрузочный тест 100 пользователей пройден; секьюрити-чеклист §7 закрыт; бэкапы/retention настроены |
| **6. Прод** | Переключение на cloud.ru-профиль, пилотная группа, обучение, документация |

Порядок работ внутри фаз можно параллелить: Java (J1–J2) и Python (P1–P3) стартуют одновременно после фазы 0; контракт §5 фиксируется первым артефактом.

---

## 15. Деплой (Docker Compose на VM)

```mermaid
flowchart TB
    subgraph VM["Корпоративная VM (8 vCPU / 16 GB)"]
        subgraph EDGE["edge-сеть"]
            NGINX["nginx + SPA static<br/>443/TLS"]
        end
        subgraph APP["app-сеть (внутренняя)"]
            JAVA["java-monolith<br/>:8080"]
            PY1["agent-runtime #1<br/>:8000"]
            PY2["agent-runtime #2<br/>:8000"]
            KC["keycloak<br/>:8081"]
            PG[("postgres<br/>app | langgraph | keycloak")]
        end
        VOL["volumes: pgdata, artifacts, certs, secrets"]
    end
    USER["Браузер архитектора"] -->|"HTTPS"| NGINX
    NGINX -->|"/api"| JAVA
    NGINX -->|"/auth"| KC
    JAVA --> PY1
    JAVA --> PY2
    JAVA --> PG
    KC --> PG
    PY1 --> PG
    PY2 --> PG
    PY1 -->|"HTTPS + CA"| GIGA["GigaChat / cloud.ru"]
    PY2 -->|"HTTPS + CA"| GIGA
```

- Наружу публикуются только 443 (nginx). Runtime, Postgres, Keycloak-админка — во внутренней сети.
- Образ runtime: python:3.12-slim, non-root, read-only FS + writable volumes (workspaces, certs), `uv sync --frozen` по lock-файлу.
- Образ монолита: eclipse-temurin:21-jre, layered jar; SPA собирается отдельно и кладётся в nginx-образ.
- Секреты: `.env`/secret-файлы Compose (не в образах); ротация ключа GigaChat без пересборки.
- Бэкапы: pg_dump по расписанию + volume artifacts; проверка восстановления.
- Готовность к росту: при извлечении модуля (§4.5) добавляется его контейнер, схема БД отделяется в свой инстанс, nginx маршрутизирует его эндпоинты; Compose-файл расширяется без перестройки остальных сервисов.

---

## 16. Локальная среда разработки (уже развёрнута)

- `D:\Data\meta-ai-chat\deepagents-gigachat` — клон плагина, `.venv` (Python 3.14.6, deepagents 0.6.10, langchain-gigachat 0.5.1), тесты 37/37.
- `run_local_agent.py` — безопасный раннер (TLS verify ON через `certs/ca-bundle.pem`), модель `GigaChat-2-Max` в `.env`.
- Запуск: `python -m uv run python run_local_agent.py` (uv не в PATH → `python -m uv`).
- Отчёт о развёртывании и troubleshooting: `deepagents-gigachat/SETUP_REPORT.md`.
- Для продуктовой разработки: mono-repo `backend/` (Maven), `agent-runtime/` (uv), `frontend/` (Vite), `deploy/` (Compose); dev-контур в Docker (Linux) против Windows-специфики.

---

## 17. Открытые вопросы

1. **cloud.ru:** точный протокол/endpoint GigaChat на cloud.ru, тариф и число потоков; совместимость harness-профиля плагина (фаза 0).
2. **Keycloak:** существующий корпоративный realm/IdP или поднимаем свой? MFA-политика?
3. **Хранение артефактов:** только volume VM или корпоративное S3-совместимое хранилище?
4. **Модель по умолчанию:** GigaChat-2-Max (доступна на текущем ключе) vs GigaChat-3-Ultra/Pro на cloud.ru — после фазы 0.
5. **Retention:** сроки хранения диалогов/checkpoints/аудита по корпоративной политике.
6. **Язык промптов/скиллов:** русский по умолчанию; нужны ли англоязычные архитектурные термины без перевода.
7. **Именование:** базовый пакет и Maven groupId (в документе условно `com.company.archchat`), имя продукта и репозитория.

---

*Документ подготовлен на основе проверки кода deepagents 0.6.10 / deepagents-gigachat 0.0.4 и официальной документации GigaChat API (developers.sber.ru, 29.11.2026).*
