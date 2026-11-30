"""Маппинг astream_events → SSE-контракт §5 (P1): token/tool/artifact/usage/done/error + heartbeat."""

from __future__ import annotations

import asyncio
import contextlib
import logging
import mimetypes
from collections.abc import AsyncIterator
from typing import Any

import httpx

from app.config import Settings
from app.contract import (
    ChatRequest,
    RunContext,
    done_frame,
    error_frame,
    sse_frame,
    token_event,
    usage_event,
)
from app.workspace import workspace_dir

logger = logging.getLogger(__name__)

_FILE_TOOLS = {"write_file", "edit_file"}
_PREVIEW_LIMIT = 2048


def _text_of(content: Any) -> str:
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        parts = []
        for block in content:
            if isinstance(block, str):
                parts.append(block)
            elif isinstance(block, dict) and block.get("type") == "text":
                parts.append(block.get("text", ""))
        return "".join(parts)
    return ""


def _error_status(exc: Exception) -> int | None:
    if isinstance(exc, httpx.HTTPStatusError):
        return exc.response.status_code
    response = getattr(exc, "response", None)
    status = getattr(response, "status_code", None)
    if isinstance(status, int):
        return status
    status = getattr(exc, "status_code", None)
    return status if isinstance(status, int) else None


def _classify_error(exc: Exception) -> tuple[str, str]:
    # Классифицируем по статусу/типу, а не подстрокам сообщения: "generate" содержит "rate",
    # "14013" содержит "401" — подстроки давали ложные RATE_LIMITED и «недействительный ключ».
    status = _error_status(exc)
    if status == 429:
        return "RATE_LIMITED", "Превышен лимит потоков GigaChat, повторите позже."
    if status in (401, 403):
        return "UPSTREAM", "Ключ GigaChat недействителен или модель недоступна (см. /internal/models)."
    return "UPSTREAM", f"Ошибка исполнения агента: {str(exc)[:500]}"


def _artifact_frame(settings: Settings, req: ChatRequest, tool_input: dict) -> str | None:
    path = tool_input.get("file_path") or tool_input.get("path")
    if not path or not isinstance(path, str):
        return None
    rel = path.lstrip("/")
    disk = workspace_dir(settings, req.thread_id) / rel
    if not disk.is_file():
        return None
    mime = mimetypes.guess_type(disk.name)[0] or "application/octet-stream"
    return sse_frame("artifact", {"path": rel, "mime": mime, "size": disk.stat().st_size})


async def _produce(agent: Any, req: ChatRequest, settings: Settings, queue: asyncio.Queue) -> None:
    used_total = 0
    try:
        config = {"configurable": {"thread_id": req.thread_id}, "recursion_limit": 100}
        ctx = RunContext(
            thread_id=req.thread_id,
            user_id=req.user_id,
            request_id=req.request_id,
            budget_tokens=req.budget_tokens,
            model=req.model,
        )
        async for ev in agent.astream_events(
            {"messages": [{"role": "user", "content": req.message}]},
            config=config,
            context=ctx,
            version="v2",
        ):
            kind = ev.get("event")
            data = ev.get("data", {})
            if kind == "on_chat_model_stream":
                text = _text_of(getattr(data.get("chunk"), "content", ""))
                if text:
                    await queue.put(token_event(text))
            elif kind == "on_chat_model_end":
                output = data.get("output")
                usage = getattr(output, "usage_metadata", None)
                if usage:
                    inp = int(usage.get("input_tokens", 0))
                    out = int(usage.get("output_tokens", 0))
                    used_total += int(usage.get("total_tokens", inp + out))
                    await queue.put(usage_event(inp, out, req.model))
            elif kind == "on_tool_start":
                await queue.put(
                    sse_frame(
                        "tool_call",
                        {
                            "name": ev.get("name", ""),
                            "args": data.get("input", {}) or {},
                            "call_id": ev.get("run_id", ""),
                        },
                    )
                )
            elif kind == "on_tool_end":
                output = data.get("output")
                ok = getattr(output, "status", "success") != "error"
                preview = _text_of(getattr(output, "content", output))[:_PREVIEW_LIMIT]
                await queue.put(
                    sse_frame(
                        "tool_result",
                        {
                            "name": ev.get("name", ""),
                            "ok": ok,
                            "call_id": ev.get("run_id", ""),
                            "preview": preview,
                        },
                    )
                )
                if ok and ev.get("name") in _FILE_TOOLS:
                    frame = _artifact_frame(settings, req, data.get("input", {}) or {})
                    if frame:
                        await queue.put(frame)
        stop_reason = "budget_exceeded" if used_total >= req.budget_tokens else "complete"
        await queue.put(done_frame(req.thread_id, stop_reason))
    except asyncio.CancelledError:
        raise
    except Exception as exc:  # noqa: BLE001 — контракт: любая ошибка → event:error
        logger.exception("agent_run_failed request_id=%s", req.request_id)
        code, message = _classify_error(exc)
        await queue.put(error_frame(code, message))
    finally:
        await queue.put(None)


async def stream_chat(agent: Any, req: ChatRequest, settings: Settings) -> AsyncIterator[str]:
    queue: asyncio.Queue = asyncio.Queue()
    producer = asyncio.create_task(_produce(agent, req, settings, queue))
    try:
        while True:
            try:
                frame = await asyncio.wait_for(queue.get(), timeout=settings.heartbeat_seconds)
            except TimeoutError:
                yield ": hb\n\n"
                continue
            if frame is None:
                break
            yield frame
            if frame.startswith("event: done") or frame.startswith("event: error"):
                break
    finally:
        producer.cancel()
        with contextlib.suppress(asyncio.CancelledError, Exception):
            await producer