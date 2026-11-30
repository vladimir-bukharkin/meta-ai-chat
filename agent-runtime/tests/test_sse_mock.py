"""Сквозной SSE-контракт на mock-модели и SQLite (без ключа GigaChat и Docker)."""

import json

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.main import app


@pytest.fixture()
def client(tmp_path, monkeypatch):
    monkeypatch.setenv("MOCK_MODEL", "1")
    monkeypatch.setenv("STORAGE_BACKEND", "sqlite")
    monkeypatch.setenv("DATA_DIR", str(tmp_path))
    monkeypatch.setenv("SERVICE_TOKEN", "test-token")
    monkeypatch.setenv("JAVA_BASE_URL", "http://127.0.0.1:1")  # ToolGateway недоступен → пустой манифест
    import app.main as main_mod

    monkeypatch.setattr(main_mod, "get_settings", lambda: Settings())
    with TestClient(app) as c:
        yield c


def _events(body: str) -> list[tuple[str, dict]]:
    events = []
    for frame in body.split("\n\n"):
        if not frame.strip() or frame.startswith(":"):
            continue
        lines = frame.splitlines()
        event = lines[0].removeprefix("event: ")
        data = json.loads(lines[1].removeprefix("data: "))
        events.append((event, data))
    return events


def test_chat_stream_contract(client):
    resp = client.post(
        "/internal/chat",
        json={
            "thread_id": "dlg-test",
            "user_id": "u-test",
            "message": "Спроектируй интеграцию",
            "request_id": "req-1",
            "budget_tokens": 10000,
        },
        headers={"X-Service-Token": "test-token"},
    )
    assert resp.status_code == 200
    assert resp.headers["content-type"].startswith("text/event-stream")
    events = _events(resp.text)
    kinds = [e for e, _ in events]
    assert "token" in kinds
    assert "usage" in kinds
    assert kinds[-1] == "done"
    text = "".join(d["text"] for e, d in events if e == "token")
    assert "```mermaid" in text
    assert "```table+json" in text
    done = events[-1][1]
    assert done["thread_id"] == "dlg-test"
    assert done["stop_reason"] == "complete"


def test_budget_exceeded_done_frame(client):
    # mock отдаёт ~200 токенов: budget 100 → done.stop_reason=budget_exceeded (не complete).
    resp = client.post(
        "/internal/chat",
        json={
            "thread_id": "dlg-budget",
            "user_id": "u-test",
            "message": "Спроектируй интеграцию",
            "request_id": "req-b",
            "budget_tokens": 100,
        },
        headers={"X-Service-Token": "test-token"},
    )
    assert resp.status_code == 200
    events = _events(resp.text)
    assert events[-1][0] == "done"
    assert events[-1][1]["stop_reason"] == "budget_exceeded"


def test_chat_requires_service_token(client):
    resp = client.post(
        "/internal/chat",
        json={"thread_id": "t", "user_id": "u", "message": "x", "request_id": "r"},
    )
    assert resp.status_code == 401


def test_history_persists_between_runs(client):
    headers = {"X-Service-Token": "test-token"}
    payload = {
        "thread_id": "dlg-hist",
        "user_id": "u-test",
        "message": "Первый вопрос",
        "request_id": "req-h",
    }
    client.post("/internal/chat", json=payload, headers=headers)
    hist = client.get("/internal/threads/dlg-hist/history", headers=headers).json()
    assert any(m["role"] == "human" for m in hist["messages"])
    assert any(m["role"] == "ai" for m in hist["messages"])

    client.post("/internal/chat", json={**payload, "message": "Второй вопрос"}, headers=headers)
    hist2 = client.get("/internal/threads/dlg-hist/history", headers=headers).json()
    assert len(hist2["messages"]) > len(hist["messages"])


def test_delete_thread_clears_state(client):
    headers = {"X-Service-Token": "test-token"}
    client.post(
        "/internal/chat",
        json={"thread_id": "dlg-del", "user_id": "u", "message": "x", "request_id": "r"},
        headers=headers,
    )
    resp = client.delete("/internal/threads/dlg-del", headers=headers)
    assert resp.status_code == 200
    hist = client.get("/internal/threads/dlg-del/history", headers=headers).json()
    assert hist["messages"] == []


def test_health_ready(client):
    assert client.get("/health").json()["status"] == "ok"
    assert client.get("/ready").status_code == 200