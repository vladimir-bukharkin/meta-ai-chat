"""Изоляция workspace: каталог на диалог, virtual_mode, запрет traversal."""

from types import SimpleNamespace

import pytest

from app.config import Settings
from app.workspace import make_backend_factory, validate_id, workspace_dir


def test_validate_id_rejects_traversal():
    # "abc\n": `$` (без fullmatch) пропускал завершающий перенос — обход изоляции workspace/namespace.
    for bad in ["../etc", "a/b", "..", "a b", "", "abc\n", "dlg-1\n"]:
        with pytest.raises(ValueError):
            validate_id(bad)
    assert validate_id("dlg-7f3a") == "dlg-7f3a"


def test_workspace_per_dialog(tmp_path):
    settings = Settings(data_dir=str(tmp_path))
    assert workspace_dir(settings, "dlg-1") != workspace_dir(settings, "dlg-2")


def test_backend_factory_isolation(tmp_path):
    from langgraph.store.memory import InMemoryStore

    settings = Settings(data_dir=str(tmp_path))
    factory = make_backend_factory(settings, InMemoryStore())
    rt1 = SimpleNamespace(context=SimpleNamespace(thread_id="dlg-1", user_id="u-1"), config={})
    rt2 = SimpleNamespace(context=SimpleNamespace(thread_id="dlg-2", user_id="u-2"), config={})
    b1 = factory(rt1)
    b2 = factory(rt2)
    b1.write("/secret.txt", "data-1")
    assert b2.read("/secret.txt") is None or "data-1" not in str(b2.read("/secret.txt"))
    assert (tmp_path / "workspaces" / "dlg-1" / "secret.txt").is_file()


def test_virtual_mode_blocks_escape(tmp_path):
    from deepagents.backends import FilesystemBackend

    backend = FilesystemBackend(root_dir=str(tmp_path), virtual_mode=True)
    with pytest.raises(ValueError):
        backend._resolve_path("../../outside.txt")