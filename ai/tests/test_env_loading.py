"""Shared AI environment loading across local and container entrypoints."""

import os

import pytest

import app.config as config
from app.rag.config import RagSettings
from app.rag.settings_chatbot import ChatbotSettings


@pytest.fixture
def shared_env(monkeypatch, tmp_path):
    env_path = tmp_path / "infra" / ".env.local"
    env_path.parent.mkdir()
    monkeypatch.setattr(config, "LOCAL_ENV_FILE", env_path)
    return env_path


@pytest.mark.parametrize("working_dir", [".", "ai", "unrelated"])
def test_shared_settings_load_from_any_working_directory(
    monkeypatch, shared_env, working_dir
):
    values = {
        "POSTGRES_HOST": "127.0.0.1",
        "POSTGRES_PORT": "15432",
        "POSTGRES_DB": "shared_local",
        "POSTGRES_USER": "local_reader",
        "POSTGRES_PASSWORD": "local-test-password",
        "RAG_DB_HOST": "${POSTGRES_HOST}",
        "RAG_DB_PORT": "${POSTGRES_PORT}",
        "RAG_DB_NAME": "${POSTGRES_DB}",
        "RAG_DB_USER": "${POSTGRES_USER}",
        "RAG_DB_PASSWORD": "${POSTGRES_PASSWORD}",
        "CHATBOT_TOP_K": "17",
    }
    for name in values:
        monkeypatch.delenv(name, raising=False)
    shared_env.write_text(
        "\n".join(f"{name}={value}" for name, value in values.items()),
        encoding="utf-8",
    )
    cwd = shared_env.parent.parent / working_dir
    cwd.mkdir(exist_ok=True)
    monkeypatch.chdir(cwd)

    rag = RagSettings.from_env()
    chatbot = ChatbotSettings.from_env()

    assert (rag.host, rag.port, rag.database, rag.user, rag.password) == (
        "127.0.0.1", 15432, "shared_local", "local_reader", "local-test-password"
    )
    assert chatbot.top_k == 17


def test_injected_credentials_take_priority_over_shared_file(monkeypatch, shared_env):
    monkeypatch.setenv("GMS_KEY", "injected-test-key")
    monkeypatch.delenv("AI_API_KEY", raising=False)
    monkeypatch.setenv("CHATBOT_AI_API_KEY", "injected-chatbot-key")
    shared_env.write_text(
        "GMS_KEY=file-test-key\n"
        "AI_API_KEY=${GMS_KEY}\n"
        "CHATBOT_AI_API_KEY=file-chatbot-key\n",
        encoding="utf-8",
    )

    config.load_ai_env()

    assert os.environ["GMS_KEY"] == "injected-test-key"
    assert os.environ["AI_API_KEY"] == "injected-test-key"
    assert os.environ["CHATBOT_AI_API_KEY"] == "injected-chatbot-key"


def test_legacy_ai_files_do_not_supply_missing_shared_values(monkeypatch, shared_env):
    monkeypatch.delenv("AI_MODEL", raising=False)
    ai_dir = shared_env.parent.parent / "ai"
    ai_dir.mkdir()
    for env_path in (ai_dir / ".env.local", ai_dir / ".env", shared_env.with_name(".env")):
        env_path.write_text("AI_MODEL=legacy-model\n", encoding="utf-8")
    shared_env.write_text("# No model configured here.\n", encoding="utf-8")
    monkeypatch.chdir(ai_dir)

    config.load_ai_env()

    assert "AI_MODEL" not in os.environ


def test_container_can_use_injected_environment_without_a_file(monkeypatch, shared_env):
    monkeypatch.setenv("AI_MODEL", "container-model")
    assert not shared_env.exists()

    config.load_ai_env()

    assert os.environ["AI_MODEL"] == "container-model"
