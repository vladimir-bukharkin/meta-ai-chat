"""Сборка графа агента: один compiled graph на все диалоги (§9.1).

Harness deepagents-gigachat регистрируется автоматически (entry point gigachat/giga).
Кастомного кода минимум: TokenBudgetMiddleware + выбор модели на ход + render-инструкции (P9).
"""

from __future__ import annotations

import asyncio
import logging
from collections.abc import Callable
from typing import Any

from deepagents import create_deep_agent
from langchain.agents.middleware import AgentMiddleware
from langchain_core.language_models import BaseChatModel

from app.budget import TokenBudgetMiddleware
from app.config import Settings
from app.contract import RunContext
from app.endpoints import EndpointConfigError, build_chat_model
from app.storage import Storage
from app.tools_proxy import build_proxy_tools, fetch_manifest
from app.workspace import make_backend_factory

logger = logging.getLogger(__name__)

# P9: render-инструкции fenced-протокола (§5.4, вариант A). Валидация — в Java ContentRouter.
RENDER_INSTRUCTIONS = """Ты — ассистент ИТ-архитектора. Отвечай по-русски, архитектурные термины можно оставлять на английском.

Формат ответа (важно для рендеринга в UI):
- Диаграммы: fenced-блок ```mermaid (flowchart/sequenceDiagram/erDiagram). СТРОГИЕ правила синтаксиса: идентификаторы узлов — одно слово БЕЗ пробелов (латиница или кириллица), подписи с пробелами — только в скобках: `API[Пользовательский интерфейс] --> DB[(База данных)]. Стрелки только прямые `-->` (не используй `<--`), каждое ребро целиком на одной строке (не переноси цель стрелки на новую строку). Не используй click-строки и HTML внутри.
- Графики: fenced-блок ```vega-lite с валидным Vega-Lite JSON spec; данные ТОЛЬКО inline (values), без внешних url.
- Таблицы сравнения: fenced-блок ```table+json {"columns": ["Критерий", "Вариант А"], "rows": [["...", "..."]]}. columns — массив СТРОК, rows — массив массивов строк.
- Карточки (риски, tradeoffs, резюме ADR): fenced-блок ```cards+json {"title": "...", "items": [{"title": "...", "text": "..."}]}.
- Код и конфиги: обычные fenced-блоки с указанием языка (```yaml, ```java, ...).
- Не используй сырой HTML/JS. JSON в блоках должен быть валидным.
- Файлы (спецификации, ADR, схемы) сохраняй инструментом write_file в workspace диалога.
"""


class RunModelMiddleware(AgentMiddleware):
    """Выбор модели на ход: request.model из Java (Lite/Max роутинг, §8)."""

    def __init__(self, settings: Settings, model_ready: Callable[[], bool] | None = None) -> None:
        self._settings = settings
        self._model_ready = model_ready or (lambda: True)
        # Кэш моделей по имени: иначе каждый вызов строит новый GigaChat-клиент и делает fresh OAuth.
        self._models: dict[str, BaseChatModel] = {}

    def _model_for(self, runtime: Any) -> BaseChatModel | None:
        ctx = getattr(runtime, "context", None)
        name = getattr(ctx, "model", None)
        if not name or name == self._settings.default_model or self._settings.mock_model:
            return None
        if not self._model_ready():
            # Keyless mock-fallback: реальную модель не строим (EndpointConfigError), используем default графа.
            return None
        if name not in self._models:
            self._models[name] = build_chat_model(self._settings, name)
        return self._models[name]

    def wrap_model_call(self, request: Any, handler: Callable[[Any], Any]) -> Any:
        model = self._model_for(request.runtime)
        if model is not None:
            request = request.override(model=model)
        return handler(request)

    async def awrap_model_call(self, request: Any, handler: Callable[[Any], Any]) -> Any:
        model = self._model_for(request.runtime)
        if model is not None:
            request = request.override(model=model)
        return await handler(request)


class AgentHolder:
    """Держит compiled graph; пересобирает при смене версии манифеста инструментов (pitfall 19)."""

    def __init__(self, settings: Settings, storage: Storage) -> None:
        self._settings = settings
        self._storage = storage
        self._lock = asyncio.Lock()
        self._manifest_version = -1
        self.graph: Any = None
        self.model_ready = False

    def _build_model(self) -> BaseChatModel:
        try:
            model = build_chat_model(self._settings, self._settings.default_model)
            self.model_ready = True
            return model
        except EndpointConfigError as exc:
            if self._settings.storage_backend != "sqlite":
                raise
            logger.warning("gigachat_key_missing fallback=mock error=%s", exc)
            from app.mock_model import MockGigaChat

            self.model_ready = False
            return MockGigaChat()

    async def rebuild(self, manifest: dict[str, Any] | None = None) -> None:
        if manifest is None:
            # Startup терпит недоступный Java: пустой манифест (агент без MCP), не падение.
            manifest = await fetch_manifest(self._settings) or {"version": 0, "tools": []}
        tools = build_proxy_tools(manifest, self._settings)
        graph = create_deep_agent(
            model=self._build_model(),
            tools=tools,
            middleware=[
                TokenBudgetMiddleware(),
                RunModelMiddleware(self._settings, model_ready=lambda: self.model_ready),
            ],
            backend=make_backend_factory(self._settings, self._storage.store),
            checkpointer=self._storage.checkpointer,
            store=self._storage.store,
            skills=["skills"],
            memory=["/memory/AGENTS.md"],
            context_schema=RunContext,
            system_prompt=RENDER_INSTRUCTIONS,
        )
        async with self._lock:
            self.graph = graph
            self._manifest_version = int(manifest.get("version", 0))
        logger.info(
            "agent_graph_built tools=%s manifest_version=%s", len(tools), self._manifest_version
        )

    async def refresh_if_changed(self) -> None:
        manifest = await fetch_manifest(self._settings)
        if manifest is None:
            # Transient-сбой fetch ≠ смена версии: не пересобираем граф без инструментов на каждый блип.
            return
        if int(manifest.get("version", 0)) != self._manifest_version:
            await self.rebuild(manifest)