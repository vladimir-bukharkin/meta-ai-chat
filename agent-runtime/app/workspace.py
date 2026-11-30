"""Workspace-резолвер (P3): каталог на диалог, virtual_mode, без execute.

Изоляция: workspace = thread_id (файлы диалога), namespace памяти = user_id (StoreBackend).
"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Any

from deepagents.backends import CompositeBackend, FilesystemBackend, StoreBackend
from deepagents.backends.protocol import BackendFactory, BackendProtocol
from langgraph.store.base import BaseStore

from app.config import Settings

_SAFE_ID = re.compile(r"^[A-Za-z0-9_-]{1,64}$")


def validate_id(value: str) -> str:
    # fullmatch, не match: `$` пропускает завершающий \n, что обходило бы изоляцию workspace/namespace.
    if not _SAFE_ID.fullmatch(value):
        raise ValueError(f"Недопустимый идентификатор: {value!r}")
    return value


def workspace_dir(settings: Settings, thread_id: str) -> Path:
    return Path(settings.workspace_root) / validate_id(thread_id)


def _context_ids(runtime: Any) -> tuple[str, str]:
    ctx = getattr(runtime, "context", None)
    configurable = (getattr(runtime, "config", None) or {}).get("configurable", {})
    thread_id = getattr(ctx, "thread_id", None) or configurable.get("thread_id", "default")
    user_id = getattr(ctx, "user_id", None) or configurable.get("user_id", "anonymous")
    return validate_id(str(thread_id)), validate_id(str(user_id))


def make_backend_factory(settings: Settings, store: BaseStore) -> BackendFactory:
    def factory(runtime: Any) -> BackendProtocol:
        thread_id, user_id = _context_ids(runtime)
        root = workspace_dir(settings, thread_id)
        root.mkdir(parents=True, exist_ok=True)
        fs = FilesystemBackend(root_dir=str(root), virtual_mode=True)
        memory = StoreBackend(
            store=store,
            namespace=lambda rt: (_context_ids(rt)[1], "memory"),
        )
        return CompositeBackend(default=fs, routes={"/memory/": memory})

    return factory