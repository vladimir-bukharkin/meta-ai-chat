"""Детерминированная fake-модель для dev/тестов без ключа GigaChat (MOCK_MODEL=1).

Отдаёт канонический ответ с fenced-блоками, чтобы проверять ContentRouter Java и рендер SPA.
"""

from __future__ import annotations

from collections.abc import AsyncIterator, Iterator
from typing import Any

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import AIMessage, AIMessageChunk, BaseMessage
from langchain_core.outputs import ChatGeneration, ChatGenerationChunk, ChatResult

MOCK_ANSWER = """Предлагаю модульный монолит с выделенным agent-runtime.

```mermaid
flowchart LR
    SPA --> API[Java монолит]
    API --> RT[agent-runtime]
    RT --> GIGA[GigaChat]
```

Сравнение вариантов:

```table+json
{"columns": ["Вариант", "Latency", "Сложность"], "rows": [["Монолит", "низкая", "низкая"], ["Микросервисы", "средняя", "высокая"]]}
```

Итог: для 100 пользователей модульный монолит достаточен.
"""

_USAGE = {"input_tokens": 120, "output_tokens": 80, "total_tokens": 200}


class MockGigaChat(BaseChatModel):
    """Минимальная модель: один канонический ответ, usage_metadata как у GigaChat."""

    @property
    def _llm_type(self) -> str:
        return "gigachat"

    def bind_tools(self, tools: Any, **kwargs: Any) -> MockGigaChat:
        return self

    def _generate(
        self,
        messages: list[BaseMessage],
        stop: list[str] | None = None,
        run_manager: Any = None,
        **kwargs: Any,
    ) -> ChatResult:
        msg = AIMessage(content=MOCK_ANSWER, usage_metadata=dict(_USAGE))
        return ChatResult(generations=[ChatGeneration(message=msg)])

    def _stream(
        self,
        messages: list[BaseMessage],
        stop: list[str] | None = None,
        run_manager: Any = None,
        **kwargs: Any,
    ) -> Iterator[ChatGenerationChunk]:
        words = MOCK_ANSWER.split(" ")
        for i, word in enumerate(words):
            text = word if i == len(words) - 1 else word + " "
            chunk = AIMessageChunk(content=text)
            if run_manager:
                run_manager.on_llm_new_token(text)
            yield ChatGenerationChunk(message=chunk)
        yield ChatGenerationChunk(message=AIMessageChunk(content="", usage_metadata=dict(_USAGE)))

    async def _astream(
        self,
        messages: list[BaseMessage],
        stop: list[str] | None = None,
        run_manager: Any = None,
        **kwargs: Any,
    ) -> AsyncIterator[ChatGenerationChunk]:
        for chunk in self._stream(messages, stop, run_manager, **kwargs):
            yield chunk