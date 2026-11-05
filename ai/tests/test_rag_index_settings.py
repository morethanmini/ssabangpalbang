"""Report RAG indexing uses its own writer account; chatbot search keeps the reader."""

from __future__ import annotations

import pytest

import app.rag.config as rag_config
from app.rag.config import RagSettings


@pytest.fixture(autouse=True)
def rag_env(monkeypatch):
    monkeypatch.setattr(rag_config, "load_ai_env", lambda: None)
    monkeypatch.setenv("RAG_DB_HOST", "postgres")
    monkeypatch.setenv("RAG_DB_NAME", "app")
    monkeypatch.setenv("RAG_DB_USER", "f104_rag_reader")
    monkeypatch.setenv("RAG_DB_PASSWORD", "reader-pw")
    monkeypatch.delenv("RAG_INDEX_DB_USER", raising=False)
    monkeypatch.delenv("RAG_INDEX_DB_PASSWORD", raising=False)


def test_indexing_uses_writer_account_when_set(monkeypatch):
    monkeypatch.setenv("RAG_INDEX_DB_USER", "f104_rag_indexer")
    monkeypatch.setenv("RAG_INDEX_DB_PASSWORD", "indexer-pw")

    settings = RagSettings.from_env(for_indexing=True)

    assert settings.user == "f104_rag_indexer"
    assert settings.password == "indexer-pw"
    assert settings.host == "postgres" and settings.database == "app"


def test_search_never_uses_writer_account(monkeypatch):
    monkeypatch.setenv("RAG_INDEX_DB_USER", "f104_rag_indexer")
    monkeypatch.setenv("RAG_INDEX_DB_PASSWORD", "indexer-pw")

    settings = RagSettings.from_env()

    assert settings.user == "f104_rag_reader"
    assert settings.password == "reader-pw"


@pytest.mark.parametrize("blank", ["", "   "])
def test_indexing_falls_back_to_rag_account_without_writer(monkeypatch, blank):
    monkeypatch.setenv("RAG_INDEX_DB_USER", blank)

    settings = RagSettings.from_env(for_indexing=True)

    assert settings.user == "f104_rag_reader"
    assert settings.password == "reader-pw"


def test_writer_user_without_password_fails(monkeypatch):
    monkeypatch.setenv("RAG_INDEX_DB_USER", "f104_rag_indexer")

    with pytest.raises(ValueError, match="RAG_INDEX_DB_PASSWORD"):
        RagSettings.from_env(for_indexing=True)


def test_writer_password_is_not_in_repr(monkeypatch):
    monkeypatch.setenv("RAG_INDEX_DB_USER", "f104_rag_indexer")
    monkeypatch.setenv("RAG_INDEX_DB_PASSWORD", "indexer-pw")

    assert "indexer-pw" not in repr(RagSettings.from_env(for_indexing=True))
