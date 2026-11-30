"""Session wiring (P2): конфигурация встроенных checkpointer/store, без своей логики.

prod: AsyncPostgresSaver + AsyncPostgresStore (схема langgraph).
dev:  AsyncSqliteSaver + InMemoryStore (память между рестартами не сохраняется — ограничение dev).
"""

from __future__ import annotations

from contextlib import AsyncExitStack
from dataclasses import dataclass
from pathlib import Path

from langgraph.checkpoint.base import BaseCheckpointSaver
from langgraph.store.base import BaseStore

from app.config import Settings


@dataclass
class Storage:
    checkpointer: BaseCheckpointSaver
    store: BaseStore


async def create_storage(settings: Settings, stack: AsyncExitStack) -> Storage:
    if settings.storage_backend == "postgres":
        from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver
        from langgraph.store.postgres.aio import AsyncPostgresStore

        saver = await stack.enter_async_context(
            AsyncPostgresSaver.from_conn_string(settings.postgres_dsn)
        )
        await saver.setup()
        store = await stack.enter_async_context(
            AsyncPostgresStore.from_conn_string(settings.postgres_dsn)
        )
        await store.setup()
        return Storage(checkpointer=saver, store=store)

    from langgraph.checkpoint.sqlite.aio import AsyncSqliteSaver
    from langgraph.store.memory import InMemoryStore

    Path(settings.data_dir).mkdir(parents=True, exist_ok=True)
    saver = await stack.enter_async_context(
        AsyncSqliteSaver.from_conn_string(settings.sqlite_path)
    )
    await saver.setup()
    return Storage(checkpointer=saver, store=InMemoryStore())