"""HTTP contract of the chatbot answer route as Spring sees it (S15P31F104-23).

Status and ``detail.code`` decide how Spring stores the failure; the route logs
the code and the cause type so production logs show why an answer failed,
without the question, DB or provider text.
"""

import asyncio
import logging
import time

import pytest
from fastapi.testclient import TestClient

from app.api import chatbot
from app.main import app
from app.providers.llm_provider import LlmProviderError
from app.schemas.chatbot import ChatbotAnswerRequest, ChatbotAnswerResponse
from app.services.chatbot_answer_service import ChatbotAnswerError

QUESTION = "금호대우 주차는 어떤가요?"
BODY = {"apartmentId": 7, "question": QUESTION, "messageId": 54}
SECRET_TEXT = 'password authentication failed for user "rag_reader"'


class _Service:
    def __init__(self, result=None, error: Exception | None = None) -> None:
        self.result = result
        self.error = error

    async def answer(self, request):
        if self.error is not None:
            raise self.error
        return self.result


@pytest.fixture
def client() -> TestClient:
    # No ``with``: the lifespan would validate RAG settings and start runtimes.
    return TestClient(app)


def _route_logs(caplog) -> str:
    return "\n".join(
        record.getMessage()
        for record in caplog.records
        if record.name == chatbot.logger.name
    )


def test_disabled_rag_returns_503_and_logs_the_code(
    monkeypatch, client, caplog
) -> None:
    monkeypatch.setenv("RAG_ENABLED", "false")
    caplog.set_level(logging.WARNING, logger=chatbot.logger.name)

    response = client.post("/internal/v1/chatbot/answers", json=BODY)

    assert response.status_code == 503
    assert response.json()["detail"]["code"] == "RAG_DISABLED"
    logs = _route_logs(caplog)
    assert "code=RAG_DISABLED messageId=54" in logs
    assert QUESTION not in logs


def test_missing_rag_settings_return_502_and_log_only_the_cause_type(
    monkeypatch, client, caplog
) -> None:
    monkeypatch.setenv("RAG_ENABLED", "true")
    monkeypatch.setenv("RAG_DB_HOST", "postgres")
    monkeypatch.setenv("RAG_DB_NAME", "ssabang")
    monkeypatch.setenv("RAG_DB_USER", "")
    monkeypatch.setenv("RAG_DB_PASSWORD", "")
    monkeypatch.setattr(
        chatbot,
        "create_llm_provider",
        lambda *args, **kwargs: pytest.fail("settings fail before any provider"),
    )
    caplog.set_level(logging.WARNING, logger=chatbot.logger.name)

    response = client.post("/internal/v1/chatbot/answers", json=BODY)

    assert response.status_code == 502
    assert response.json()["detail"]["code"] == "RAG_DB_FAILED"
    assert "RAG_DB_USER" not in response.text
    logs = _route_logs(caplog)
    assert "code=RAG_DB_FAILED messageId=54 cause=ValueError" in logs
    assert QUESTION not in logs


@pytest.mark.parametrize(
    ("error", "code", "cause", "provider_status"),
    [
        (LlmProviderError(SECRET_TEXT, status_code=429), "PROVIDER_FAILED", "LlmProviderError", "429"),
        (LlmProviderError("LLM provider timeout"), "PROVIDER_FAILED", "LlmProviderError", "None"),
        (RuntimeError(SECRET_TEXT), "RAG_DB_FAILED", "RuntimeError", "None"),
        (RuntimeError("model download failed"), "EMBEDDING_FAILED", "RuntimeError", "None"),
    ],
)
def test_service_failures_return_502_with_code_and_log_no_cause_text(
    monkeypatch, client, caplog, error, code, cause, provider_status
) -> None:
    monkeypatch.setenv("RAG_ENABLED", "true")
    failure = ChatbotAnswerError(code, str(error))
    failure.__cause__ = error
    monkeypatch.setattr(
        chatbot, "_build_service", lambda: _Service(error=failure)
    )
    caplog.set_level(logging.WARNING, logger=chatbot.logger.name)

    response = client.post("/internal/v1/chatbot/answers", json=BODY)

    assert response.status_code == 502
    assert response.json()["detail"]["code"] == code
    assert SECRET_TEXT not in response.text
    logs = _route_logs(caplog)
    assert (
        f"code={code} messageId=54 cause={cause} providerStatus={provider_status}"
        in logs
    )
    assert SECRET_TEXT not in logs
    assert QUESTION not in logs


class _SlowService:
    async def answer(self, request):
        await asyncio.sleep(5)
        raise AssertionError("the deadline must cancel the answer")


def test_answer_past_the_time_budget_returns_504_answer_timeout(
    monkeypatch, client, caplog
) -> None:
    monkeypatch.setenv("RAG_ENABLED", "true")
    monkeypatch.setenv("CHATBOT_ANSWER_TIMEOUT_SECONDS", "0.2")
    monkeypatch.setattr(chatbot, "_build_service", lambda: _SlowService())
    caplog.set_level(logging.WARNING, logger=chatbot.logger.name)

    started = time.monotonic()
    response = client.post("/internal/v1/chatbot/answers", json=BODY)

    assert time.monotonic() - started < 3
    assert response.status_code == 504
    assert response.json()["detail"]["code"] == "ANSWER_TIMEOUT"
    assert "code=ANSWER_TIMEOUT messageId=54 cause=TimeoutError" in _route_logs(caplog)


def test_default_time_budget_stays_below_spring_read_timeout(monkeypatch) -> None:
    monkeypatch.delenv("CHATBOT_ANSWER_TIMEOUT_SECONDS", raising=False)

    # Spring CHATBOT_AI_READ_TIMEOUT defaults to 60s (application.yaml).
    assert chatbot._answer_timeout_seconds() < 60


@pytest.mark.parametrize("raw", ["50s", "0", "-1", "inf", "nan"])
def test_invalid_time_budget_falls_back_to_the_default(monkeypatch, raw) -> None:
    monkeypatch.setenv("CHATBOT_ANSWER_TIMEOUT_SECONDS", raw)

    assert chatbot._answer_timeout_seconds() == chatbot.DEFAULT_ANSWER_TIMEOUT_SECONDS


def test_rag_connection_has_a_connect_timeout(monkeypatch) -> None:
    import psycopg
    import pgvector.psycopg

    from app.rag import db
    from app.rag.config import RagSettings

    captured = {}
    monkeypatch.setattr(psycopg, "connect", lambda **kwargs: captured.update(kwargs) or object())
    monkeypatch.setattr(pgvector.psycopg, "register_vector", lambda connection: None)

    db.connect(RagSettings("postgres", 5432, "ssabang", "reader", "not-a-secret"))

    assert captured["connect_timeout"] == db.CONNECT_TIMEOUT_SECONDS


@pytest.mark.asyncio
async def test_slow_service_build_does_not_block_the_event_loop(monkeypatch) -> None:
    """The first build loads the embedding model; other requests must still run."""
    monkeypatch.setenv("RAG_ENABLED", "true")
    answer = ChatbotAnswerResponse(basisType="NONE", basisLabel=None, answer="근거 부족")

    def slow_build():
        time.sleep(0.5)  # blocking, like SentenceTransformer loading
        return _Service(result=answer)

    monkeypatch.setattr(chatbot, "_build_service", slow_build)
    ticks = 0

    async def ticker() -> None:
        nonlocal ticks
        while True:
            await asyncio.sleep(0.05)
            ticks += 1

    task = asyncio.create_task(ticker())
    try:
        result = await chatbot.generate_answer(ChatbotAnswerRequest(**BODY))
    finally:
        task.cancel()

    assert result.answer == "근거 부족"
    assert ticks >= 5


def test_unsupported_provider_is_a_provider_failure(monkeypatch, client) -> None:
    monkeypatch.setenv("RAG_ENABLED", "true")

    def build():
        raise LlmProviderError("Unsupported AI_PROVIDER: typo")

    monkeypatch.setattr(chatbot, "_build_service", build)

    response = client.post("/internal/v1/chatbot/answers", json=BODY)

    assert response.status_code == 502
    assert response.json()["detail"]["code"] == "PROVIDER_FAILED"
    assert "typo" not in response.text


def test_embedding_model_load_failure_is_embedding_failed(
    monkeypatch, client, caplog
) -> None:
    monkeypatch.setenv("RAG_ENABLED", "true")
    monkeypatch.setenv("RAG_DB_HOST", "postgres")
    monkeypatch.setenv("RAG_DB_NAME", "ssabang")
    monkeypatch.setenv("RAG_DB_USER", "reader")
    monkeypatch.setenv("RAG_DB_PASSWORD", "not-a-secret")
    monkeypatch.setattr(
        chatbot, "create_llm_provider", lambda *args, **kwargs: object()
    )

    def no_model(settings):
        raise OSError("We couldn't connect to 'https://huggingface.co'")

    monkeypatch.setattr(chatbot, "get_shared_embedder", no_model)
    caplog.set_level(logging.WARNING, logger=chatbot.logger.name)

    response = client.post("/internal/v1/chatbot/answers", json=BODY)

    assert response.status_code == 502
    assert response.json()["detail"]["code"] == "EMBEDDING_FAILED"
    assert "huggingface" not in response.text
    assert "code=EMBEDDING_FAILED messageId=54 cause=OSError" in _route_logs(caplog)


def test_enabled_rag_returns_the_service_answer(monkeypatch, client) -> None:
    monkeypatch.setenv("RAG_ENABLED", "true")
    answer = ChatbotAnswerResponse(
        basisType="NONE",
        basisLabel=None,
        answer="확인 가능한 근거가 부족합니다.",
    )
    monkeypatch.setattr(
        chatbot, "_build_service", lambda: _Service(result=answer)
    )

    response = client.post("/internal/v1/chatbot/answers", json=BODY)

    assert response.status_code == 200
    assert response.json()["basisType"] == "NONE"
    assert response.json()["answer"] == "확인 가능한 근거가 부족합니다."
