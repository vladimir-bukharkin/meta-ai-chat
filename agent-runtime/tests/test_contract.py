"""Формат SSE-кадров контракта §5."""

import json

from app.contract import done_frame, error_frame, sse_frame, token_event, usage_event


def test_token_frame():
    frame = token_event("Привет ")
    assert frame.startswith("event: token\n")
    assert frame.endswith("\n\n")
    data = json.loads(frame.split("data: ", 1)[1])
    assert data == {"text": "Привет "}


def test_usage_frame_totals():
    frame = usage_event(100, 40, "GigaChat-2-Max")
    data = json.loads(frame.split("data: ", 1)[1])
    assert data["total"] == 140
    assert data["model"] == "GigaChat-2-Max"


def test_error_and_done():
    err = json.loads(error_frame("UPSTREAM", "x").split("data: ", 1)[1])
    assert err["code"] == "UPSTREAM"
    done = json.loads(done_frame("dlg-1", "budget_exceeded").split("data: ", 1)[1])
    assert done == {"thread_id": "dlg-1", "stop_reason": "budget_exceeded"}


def test_sse_frame_unicode():
    frame = sse_frame("widget", {"type": "table", "payload": {"columns": ["Вариант"]}})
    assert "Вариант" in frame