# MetaChat — ИИ-чат для ИТ-архитекторов

Реализация по [ARCHITECTURE.md](ARCHITECTURE.md) (v1.4). Контракт Java ↔ Python ↔ SPA зафиксирован в [docs/contract.md](docs/contract.md) (v1.0.0) + JSON-схемы в `docs/schemas/`.

## Структура mono-repo

| Каталог | Стек | Содержимое |
|---|---|---|
| `backend/` | Java 21, Spring Boot 4.2, Spring Modulith 2.2, Maven | Модульный монолит `com.metachat`: `identity`, `dialog`, `agentgateway`, `quota`, `artifact`, `audit`, `harnessx`, `shared` + composition-слой `web` |
| `agent-runtime/` | Python 3.12+, FastAPI, deepagents 0.6.10 + deepagents-gigachat 0.0.4, uv | Тонкий исполнитель: SSE `/internal/chat`, сессии, workspace, TokenBudgetMiddleware, ToolProxy, EndpointAdapter |
| `frontend/` | React 19, Vite 7, TypeScript | SPA: чат со стримингом, типизированные виджеты (Mermaid strict / Vega-Lite inline / таблицы / код / карточки), артефакты, счётчик токенов, админка |
| `deploy/` | Docker Compose, nginx, Keycloak, PostgreSQL 16 | Прод-контур по §15: наружу только 443 |
| `docs/` | — | Контракт и JSON-схемы событий |

## Быстрый старт (dev-контур без Docker)

Dev-профили: Java — H2 (PostgreSQL-режим) + mock-auth; Python — SQLite + mock-модель по умолчанию при отсутствии ключа.

```bat
:: 1. agent-runtime (порт 8000)
cd agent-runtime
:: для живой модели: вписать GIGACHAT_CREDENTIALS и MOCK_MODEL=0
copy .env.example .env
python -m uv sync
python -m uv run uvicorn app.main:app --port 8000

:: 2. backend (порт 8080) — нужен JDK 21 (JAVA_HOME) и Maven
cd backend
mvn spring-boot:run
:: локальный Maven (tools/ — тулчейн автора, в git не входит; на чистой машине установите Maven 3.9+):
:: ..\tools\apache-maven-3.9.16\bin\mvn.cmd

:: 3. frontend (порт 5173, прокси /api → 8080)
cd frontend
npm install
npm run dev
```

Вход в dev-режиме: «Войти как архитектор» / «Войти как админ» (mock-auth `Bearer dev-architect|dev-admin`).
Swagger UI: `http://localhost:8080/swagger-ui.html`.

## Проверка

```bat
:: тесты runtime (SSE-контракт, бюджет, workspace, файлы)
cd agent-runtime && python -m uv run pytest -q
:: Modulith verify(), ContentRouter, IDOR, сквозной сценарий со stub-runtime
cd backend && mvn test
:: type-check + сборка SPA
cd frontend && npm run build
```

Группа `docker` исключена локально (`excludedGroups` в pom); Testcontainers-тесты (Postgres/Keycloak) ещё не написаны — запланированы для CI с Docker.

## Прод-контур (§15)

```bat
cd deploy
:: заполнить секреты: DB_PASSWORD, SERVICE_TOKEN, GIGACHAT_CREDENTIALS, KEYCLOAK_ADMIN_PASSWORD
copy .env.example .env
:: TLS: положить tls.crt/tls.key в volume certs; CA Минцифры для GigaChat — ca-bundle.pem в volume certs
docker compose up -d --build
```

- Схемы БД: модульные (`identity`, `dialog`, `quota`, `artifact`, `audit`, `harnessx`) — Flyway backend; `langgraph` — runtime; `keycloak` — отдельная БД.
- Keycloak: realm `metachat`, клиент `metachat-spa` (PKCE), роли `architect`/`admin`, тестовые пользователи в `deploy/keycloak/realm-metachat.json` (пароли временные — сменить).
- SPA в prod: `VITE_OIDC_ISSUER=http://<host>/auth/realms/metachat`, `VITE_OIDC_CLIENT_ID=metachat-spa`.
- Масштабирование runtime: `docker compose up -d --scale agent-runtime=2` (состояние в Postgres, sticky не нужен).

## Проверено (30.11.2026)

- `agent-runtime`: pytest — контракт SSE, бюджет, изоляция workspace, файлы, история/удаление тредов (SQLite, mock-модель).
- `backend`: `mvn test` — `ApplicationModules.verify()` зелёный, ContentRouter (включая fallback и нормализацию), IDOR, сквозной сценарий со stub-runtime (SSE, история, квоты, отсечение).
- `frontend`: `npm run build` (tsc + vite) — зелёный.
- Живой E2E на личном ключе GigaChat-2-Max (1 поток): SPA-клиент → Java → runtime → GigaChat: token-стриминг, виджеты `table`/`diagram`, usage → квота, история. Скрипты: `agent-runtime/scripts/smoke_live.py`, `agent-runtime/scripts/e2e_full.py`.
- Прод-контур (Compose/Keycloak/Postgres) написан по §15, но локально не поднимался (нет Docker); группа `docker` исключена, Testcontainers-тесты ещё не написаны.

## Статус реализации MVP

- F1–F7 реализованы в каркасе; F8 — реестр MCP + ToolGateway (JSON-RPC over HTTP, read-only allowlist), источники подключаются конфигурацией (§11.5).
- Классификатор темы (Java, GigaChat Lite) включается `metachat.gigachat.classifier-enabled` (prod); в dev выключен.
- HITL (`approval_required`), субагенты, вариант C с ИИ-классификатором — после MVP (кнопка «структурировать» делает детерминированную типизацию последнего ответа).
- Фаза 0 (cloud.ru): профиль `GIGACHAT__ACTIVE=cloudru` + `model_map` в конфиге runtime; endpoint уточняется по договору.

## Безопасность (ключевое)

- `execute` у агента отсутствует (FilesystemBackend, `virtual_mode=True`); workspace изолирован per-dialog, память — namespace per-user.
- Виджеты: без сырых HTML/JS, Mermaid `securityLevel: strict`, Vega-Lite только inline-данные, лимит payload 64 КБ, невалидное → fallback code.
- Секреты только в env/`.env` (gitignored); внутренний `/internal/*` — service-token; наружу через nginx только 443.