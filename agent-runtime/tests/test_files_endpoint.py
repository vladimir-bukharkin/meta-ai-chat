"""Выдача файлов workspace для ArtifactService Java: путь, traversal, 404."""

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
    monkeypatch.setenv("JAVA_BASE_URL", "http://127.0.0.1:1")
    import app.main as main_mod

    monkeypatch.setattr(main_mod, "get_settings", lambda: Settings())
    with TestClient(app) as c:
        yield c, tmp_path


def test_file_download_and_traversal(client):
    c, tmp_path = client
    headers = {"X-Service-Token": "test-token"}
    ws = tmp_path / "workspaces" / "dlg-f"
    ws.mkdir(parents=True)
    (ws / "adr-001.md").write_text("# ADR", encoding="utf-8")

    ok = c.get("/internal/threads/dlg-f/files", params={"path": "adr-001.md"}, headers=headers)
    assert ok.status_code == 200
    assert ok.text == "# ADR"

    missing = c.get("/internal/threads/dlg-f/files", params={"path": "nope.md"}, headers=headers)
    assert missing.status_code == 404

    escape = c.get(
        "/internal/threads/dlg-f/files", params={"path": "../../runtime.sqlite3"}, headers=headers
    )
    assert escape.status_code == 404