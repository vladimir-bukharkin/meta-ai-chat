"""Сквозная проверка §5.3: SPA-клиент → Java (8080) → runtime (8000) → GigaChat.

Запуск при поднятых backend и agent-runtime: python -m uv run python scripts/e2e_full.py
"""

from __future__ import annotations

import json
import time

import httpx

BASE = "http://localhost:8080"
H = {"Authorization": "Bearer dev-architect", "Content-Type": "application/json"}


def main() -> None:
    with httpx.Client(timeout=600) as c:
        for _ in range(60):
            try:
                c.get(f"{BASE}/actuator/health").raise_for_status()
                break
            except httpx.HTTPError:
                time.sleep(1)
        me = c.get(f"{BASE}/api/me", headers=H).json()
        print("me:", me)
        dialog = c.post(f"{BASE}/api/dialogs", headers=H, json={"title": "E2E живой"}).json()
        print("dialog:", dialog["id"])
        events: dict[str, int] = {}
        widgets = []
        text = []
        with c.stream(
            "POST",
            f"{BASE}/api/chat",
            headers={**H, "Accept": "text/event-stream"},
            json={"dialogId": dialog["id"], "message": "Сравни монолит и микросервисы для 100 пользователей, дай таблицу tradeoffs и mermaid-схему"},
        ) as resp:
            resp.raise_for_status()
            event = None
            for line in resp.iter_lines():
                if line.startswith("event:"):
                    event = line[6:].strip()
                elif line.startswith("data:") and event:
                    data = json.loads(line[5:])
                    events[event] = events.get(event, 0) + 1
                    if event == "token":
                        text.append(data.get("text", ""))
                    elif event == "widget":
                        widgets.append({"type": data["type"], "renderer": data["renderer"]})
                    elif event in ("usage", "done", "error", "queued", "artifact"):
                        print(f"[{event}] {data}")
                    event = None
        print("events:", events)
        print("widgets:", widgets)
        detail = c.get(f"{BASE}/api/dialogs/{dialog['id']}", headers=H).json()
        roles = [m["role"] for m in detail["messages"]]
        print("history roles:", roles)
        persisted = [w["type"] for m in detail["messages"] if m["role"] == "assistant"
                     for w in (m.get("meta") or {}).get("widgets", [])]
        print("persisted widgets:", persisted)
        usage = c.get(f"{BASE}/api/usage/me", headers=H).json()
        print("usage:", usage)
        full = "".join(text)
        print("answer head:", full[:300].replace("\n", " "))
        assert "done" in events, "нет done"
        assert "token" in events, "нет token-событий"
        assert usage["dailyUsed"] > 0, "квота не агрегировала usage"
        assert "assistant" in roles, "ответ не сохранён в историю"
        assert persisted, "виджеты не сохранены в meta истории"
        print("E2E OK")


if __name__ == "__main__":
    main()