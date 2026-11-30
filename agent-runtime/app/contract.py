"""Модели контракта §5 (docs/contract.md, версия 1.0.0)."""

from __future__ import annotations

import json
from dataclasses import dataclass
from typing import Any

from pydantic import BaseModel, Field


class ChatRequest(BaseModel):
    thread_id: str = Field(min_length=1, max_length=64)
    user_id: str = Field(min_length=1, max_length=64)
    message: str = Field(min_length=1, max_length=32000)
    budget_tokens: int = Field(default=60000, ge=1, le=1_000_000)
    model: str = "GigaChat-2-Max"
    mcp_servers: list[str] = Field(default_factory=list)
    request_id: str = Field(min_length=1, max_length=64)
    task_type: str = "general"
    skills_sources: list[str] = Field(default_factory=list)


@dataclass(frozen=True)
class RunContext:
    """Run-scoped context: передаётся в граф через context=, читается middleware/backend'ами."""

    thread_id: str
    user_id: str
    request_id: str
    budget_tokens: int = 60000
    model: str = "GigaChat-2-Max"


def sse_frame(event: str, data: dict[str, Any]) -> str:
    return f"event: {event}\ndata: {json.dumps(data, ensure_ascii=False)}\n\n"


def token_event(text: str) -> str:
    return sse_frame("token", {"text": text})


def usage_event(input_tokens: int, output_tokens: int, model: str) -> str:
    return sse_frame(
        "usage",
        {
            "input": input_tokens,
            "output": output_tokens,
            "total": input_tokens + output_tokens,
            "model": model,
        },
    )


def error_frame(code: str, message: str) -> str:
    return sse_frame("error", {"code": code, "message": message})


def done_frame(thread_id: str, stop_reason: str = "complete") -> str:
    return sse_frame("done", {"thread_id": thread_id, "stop_reason": stop_reason})