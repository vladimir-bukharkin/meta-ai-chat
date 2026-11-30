"""ToolProxy (P5): универсальные proxy-инструменты из манифеста Java ToolGateway (§11.5).

Секреты источников и allowlist — в Java; runtime только проксирует вызов.
"""

from __future__ import annotations

import logging
from typing import Any

import httpx
from langchain_core.tools import BaseTool, StructuredTool
from langgraph.prebuilt import ToolRuntime
from pydantic import Field, create_model

from app.config import Settings

logger = logging.getLogger(__name__)

_JSON_TYPE_MAP: dict[str, type] = {
    "string": str,
    "integer": int,
    "number": float,
    "boolean": bool,
    "array": list,
    "object": dict,
}


def _args_model(tool_name: str, schema: dict[str, Any]) -> type:
    props = schema.get("properties", {}) or {}
    required = set(schema.get("required", []) or [])
    fields: dict[str, Any] = {}
    for name, prop in props.items():
        py_type = _JSON_TYPE_MAP.get(prop.get("type", "string"), str)
        desc = prop.get("description", "")
        if name in required:
            fields[name] = (py_type, Field(description=desc))
        else:
            fields[name] = (py_type | None, Field(default=None, description=desc))
    return create_model(f"{tool_name}_Args", **fields)


async def fetch_manifest(settings: Settings) -> dict[str, Any] | None:
    """Манифест инструментов с Java ToolGateway. None при недоступности — чтобы отличать сбой от пустого манифеста."""
    try:
        async with httpx.AsyncClient(timeout=10) as client:
            resp = await client.get(
                f"{settings.java_base_url}/internal/tools/manifest",
                headers={"X-Service-Token": settings.service_token},
            )
            resp.raise_for_status()
            return resp.json()
    except (httpx.HTTPError, ValueError) as exc:
        logger.warning("tool_manifest_unavailable error=%s", exc)
        return None


def build_proxy_tools(manifest: dict[str, Any], settings: Settings) -> list[BaseTool]:
    tools: list[BaseTool] = []
    for desc in manifest.get("tools", []):
        name = desc["name"]
        args_model = _args_model(name, desc.get("input_schema", {}))

        # Аннотация ToolRuntime (не Any): langchain инжектит runtime по типу, иначе TypeError на каждый вызов.
        async def _call(runtime: ToolRuntime, _name: str = name, **kwargs: Any) -> str:
            ctx = getattr(runtime, "context", None)
            payload = {
                "args": {k: v for k, v in kwargs.items() if v is not None},
                "thread_id": getattr(ctx, "thread_id", ""),
                "user_id": getattr(ctx, "user_id", ""),
                "request_id": getattr(ctx, "request_id", ""),
            }
            async with httpx.AsyncClient(timeout=120) as client:
                resp = await client.post(
                    f"{settings.java_base_url}/internal/tools/{_name}",
                    json=payload,
                    headers={"X-Service-Token": settings.service_token},
                )
            if resp.status_code != 200:
                return f"Инструмент {_name} недоступен: HTTP {resp.status_code}"
            body = resp.json()
            if not body.get("ok"):
                return f"Ошибка инструмента {_name}: {body.get('error', 'unknown')}"
            return str(body.get("content", ""))

        tools.append(
            StructuredTool.from_function(
                coroutine=_call,
                name=name,
                description=desc.get("description", ""),
                args_schema=args_model,
            )
        )
    return tools