"""HTTP contract of the chatbot answer route as Spring sees it (S15P31F104-23).

Status and ``detail.code`` decide how Spring stores the failure; the route logs
the code and the cause type so production logs show why an answer failed,
without the question, DB or provider text.
"""

import logging

import pytest
from fastapi.testclient import TestClient

from app.api import chatbot
from app.main import app
from app.providers.llm_provider import LlmProviderError
from app.schemas.chatbot import ChatbotAnswerResponse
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
