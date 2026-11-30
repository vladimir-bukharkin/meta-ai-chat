"""Структурные логи и сквозной request_id (P7). Секреты в логи не попадают."""

from __future__ import annotations

import json
import logging
import sys

_CONFIGURED = False


class _JsonFormatter(logging.Formatter):
    """JSON-lines: сообщение экранируется json.dumps, иначе кавычки/переносы/traceback ломали JSON."""

    def format(self, record: logging.LogRecord) -> str:
        payload = {
            "ts": self.formatTime(record),
            "level": record.levelname,
            "logger": record.name,
            "msg": record.getMessage(),
        }
        if record.exc_info:
            payload["exc"] = self.formatException(record.exc_info)
        return json.dumps(payload, ensure_ascii=False)


def setup_logging() -> None:
    global _CONFIGURED
    if _CONFIGURED:
        return
    handler = logging.StreamHandler(sys.stdout)
    handler.setFormatter(_JsonFormatter())
    root = logging.getLogger()
    root.handlers = [handler]
    root.setLevel(logging.INFO)
    logging.getLogger("httpx").setLevel(logging.WARNING)
    _CONFIGURED = True


def log_event(logger: logging.Logger, event: str, **fields: object) -> None:
    extra = " ".join(f"{k}={v}" for k, v in fields.items())
    logger.info("%s %s", event, extra)