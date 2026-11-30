"""FastAPI-транспорт runtime (P1): /internal/* по контракту §5, наружу не публикуется."""

from __future__ import annotations

import asyncio
import logging
import secrets
import shutil
from contextlib import AsyncExitStack, asynccontextmanager

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request
from fastapi.responses import FileResponse, JSONResponse, StreamingResponse

from app.agent import AgentHolder
from app.config import Settings, get_settings
from app.contract import ChatRequest
from app.endpoints import EndpointConfigError, list_models
from app.observability import setup_logging
from app.sse import _text_of, stream_chat
from app.storage import Storage, create_storage
from app.workspace import validate_id, workspace_dir

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    setup_logging()
    settings = get_settings()
    async with AsyncExitStack() as stack:
        storage = await create_storage(settings, stack)
        holder = AgentHolder(settings, storage)
        await holder.rebuild()
        app.state.settings = settings
        app.state.storage = storage
        app.state.holder = holder

        async def _refresh_loop() -> None:
            while True:
                await asyncio.sleep(settings.tool_manifest_refresh_seconds)
                try:
                    await holder.refresh_if_changed()
                except Exception:  # noqa: BLE001 — фоновое обновление не должно ронять сервис
                    logger.exception("manifest_refresh_failed")

        refresher = asyncio.create_task(_refresh_loop())
        try:
            yield
        finally:
            refresher.cancel()


app = FastAPI(title="MetaChat agent-runtime", version="0.1.0", lifespan=lifespan)


def require_service_token(
    request: Request, x_service_token: str = Header(default="")
) -> None:
    settings: Settings = request.app.state.settings
    # Fail-closed: пустой секрет (unset SERVICE_TOKEN в compose) не аутентифицирует даже пустой заголовок.
    if not settings.service_token or not secrets.compare_digest(
        x_service_token, settings.service_token
    ):
        raise HTTPException(status_code=401, detail="Invalid service token")


def _check_id(value: str) -> None:
    """ValueError из validate_id на HTTP-границе — это 400 (клиентская ошибка), а не 500."""
    try:
        validate_id(value)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@app.get("/health")
async def health() -> dict:
    return {"status": "ok"}


@app.get("/ready")
async def ready(request: Request) -> JSONResponse:
    holder: AgentHolder = request.app.state.holder
    ok = holder.graph is not None
    return JSONResponse(
        {"ready": ok, "model_ready": holder.model_ready}, status_code=200 if ok else 503
    )


@app.post("/internal/chat", dependencies=[Depends(require_service_token)])
async def chat(req: ChatRequest, request: Request) -> StreamingResponse:
    holder: AgentHolder = request.app.state.holder
    settings: Settings = request.app.state.settings
    _check_id(req.thread_id)
    _check_id(req.user_id)
    return StreamingResponse(
        stream_chat(holder.graph, req, settings),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "X-Accel-Buffering": "no",
            "X-Request-Id": req.request_id,
        },
    )


@app.get("/internal/threads/{thread_id}/history", dependencies=[Depends(require_service_token)])
async def thread_history(thread_id: str, request: Request) -> dict:
    _check_id(thread_id)
    holder: AgentHolder = request.app.state.holder
    # aget_state восстанавливает DeltaChannel messages (сырой checkpoint их не содержит)
    state = await holder.graph.aget_state({"configurable": {"thread_id": thread_id}})
    messages = (state.values or {}).get("messages", []) if state else []
    return {
        "thread_id": thread_id,
        "messages": [{"role": m.type, "content": _text_of(m.content)} for m in messages],
    }


@app.delete("/internal/threads/{thread_id}", dependencies=[Depends(require_service_token)])
async def delete_thread(thread_id: str, request: Request) -> dict:
    _check_id(thread_id)
    storage: Storage = request.app.state.storage
    settings: Settings = request.app.state.settings
    await storage.checkpointer.adelete_thread(thread_id)
    # Блокирующий обход дерева — в поток, иначе удаление большого workspace стопорит event loop и все SSE.
    await asyncio.to_thread(shutil.rmtree, workspace_dir(settings, thread_id), ignore_errors=True)
    return {"thread_id": thread_id, "deleted": True}


@app.get("/internal/threads/{thread_id}/files", dependencies=[Depends(require_service_token)])
async def thread_file(thread_id: str, request: Request, path: str = Query(...)) -> FileResponse:
    _check_id(thread_id)
    settings: Settings = request.app.state.settings
    root = workspace_dir(settings, thread_id).resolve()
    target = (root / path.lstrip("/")).resolve()
    if not target.is_relative_to(root) or not target.is_file():
        raise HTTPException(status_code=404, detail="File not found")
    return FileResponse(target, filename=target.name)


@app.get("/internal/models", dependencies=[Depends(require_service_token)])
async def models(request: Request) -> dict:
    settings: Settings = request.app.state.settings
    try:
        return await asyncio.to_thread(list_models, settings)
    except EndpointConfigError as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    except Exception as exc:  # noqa: BLE001 — диагностика 401/сети для UI
        raise HTTPException(status_code=502, detail=f"GigaChat недоступен: {exc}") from exc