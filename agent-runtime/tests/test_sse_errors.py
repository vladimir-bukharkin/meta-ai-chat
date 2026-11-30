"""Классификация ошибок агента: по статусу/типу, а не подстрокам сообщения."""

import httpx

from app.sse import _classify_error


def test_plain_message_not_misclassified_as_rate_limit():
    # "generate" содержит "rate" — подстрочный матч давал ложный RATE_LIMITED.
    code, _ = _classify_error(Exception("Failed to generate response"))
    assert code == "UPSTREAM"


def test_plain_message_not_misclassified_as_invalid_key():
    # "14013" содержит "401" — подстрочный матч давал ложное «недействительный ключ».
    code, message = _classify_error(Exception("request 14013 failed"))
    assert code == "UPSTREAM"
    assert "недействителен" not in message


def _status_error(status: int) -> httpx.HTTPStatusError:
    request = httpx.Request("POST", "https://gigachat.example/chat")
    response = httpx.Response(status, request=request)
    return httpx.HTTPStatusError("error", request=request, response=response)


def test_http_429_maps_to_rate_limited():
    code, _ = _classify_error(_status_error(429))
    assert code == "RATE_LIMITED"


def test_http_401_maps_to_invalid_key():
    code, message = _classify_error(_status_error(401))
    assert code == "UPSTREAM"
    assert "недействителен" in message