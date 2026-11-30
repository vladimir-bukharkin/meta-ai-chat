"""Живой smoke против запущенного runtime (ключ GigaChat из .env).

Запуск: python -m uv run python scripts/smoke_live.py [--message "..."]
Требует: uvicorn app.main:app --port 8000, MOCK_MODEL=0, GIGACHAT_CREDENTIALS в .env.
"""

from __future__ import annotations

import argparse
import json
import os
import uuid

import httpx
from dotenv import load_dotenv


def main() -> None:
    load_dotenv()
    parser = argparse.ArgumentParser()
    parser.add_argument("--message", default="Сравни монолит и микросервисы для 100 пользователей, дай таблицу tradeoffs")
    parser.add_argument("--url", default="http://localhost:8000")
    args = parser.parse_args()

    token = os.getenv("SERVICE_TOKEN", "dev-service-token")
    payload = {
        "thread_id": "smoke-" + uuid.uuid4().hex[:8],
        "user_id": "smoke-user",
        "message": args.message,
        "budget_tokens": 30000,
        "model": os.getenv("GIGACHAT_MODEL", "GigaChat-2-Max"),
        "request_id": "smoke-" + uuid.uuid4().hex[:8],
    }
    events: dict[str, int] = {}
    text_parts: list[str] = []
    with httpx.Client(timeout=600) as client:
        with client.stream(
            "POST",
            f"{args.url}/internal/chat",
            json=payload,
            headers={"X-Service-Token": token},
        ) as resp:
            resp.raise_for_status()
            event = None
            for line in resp.iter_lines():
                if line.startswith("event: "):
                    event = line[7:].strip()
                elif line.startswith("data: ") and event:
                    data = json.loads(line[6:])
                    events[event] = events.get(event, 0) + 1
                    if event == "token":
                        text_parts.append(data.get("text", ""))
                    elif event in ("usage", "done", "error", "artifact"):
                        print(f"[{event}] {data}")
                    event = None
    print("=== События ===", events)
    print("=== Ответ (первые 800 символов) ===")
    print("".join(text_parts)[:800])
    assert "done" in events or "error" in events, "Стрим не завершился"


if __name__ == "__main__":
    main()