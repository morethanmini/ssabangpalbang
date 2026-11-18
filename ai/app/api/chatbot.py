"""Internal chatbot answer route (AI-009).

HTTP for now; the final deployment has the GPU host consume Kafka instead.
Only this module knows about transport — the service stays reusable either way.
"""

from __future__ import annotations

import asyncio
import logging
import math
import os
from typing import Any

from fastapi import APIRouter, HTTPException

from app.providers.llm_provider import LlmProviderError, create_llm_provider
from app.rag.config import RagSettings, is_rag_enabled
from app.rag.db import connect
from app.rag.embedder import get_shared_embedder
from app.rag.settings_chatbot import ChatbotSettings
from app.schemas.chatbot import (
    CHATBOT_ANSWER_RESPONSE_SCHEMA,
    CHATBOT_SEARCH_QUERY_SCHEMA,
    ChatbotAnswerRequest,
    ChatbotAnswerResponse,
)
from app.services.chatbot_answer_service import (
    ChatbotAnswerError,
    ChatbotAnswerService,
)

router = APIRouter(prefix="/internal/v1/chatbot", tags=["chatbot"])
logger = logging.getLogger(__name__)

DEFAULT_ANSWER_TIMEOUT_SECONDS = 50.0


def _build_service() -> ChatbotAnswerService:
    rag_settings = RagSettings.from_env()
    rewrite_provider = create_llm_provider(
        CHATBOT_SEARCH_QUERY_SCHEMA,
        purpose="CHATBOT",
    )
    answer_provider = create_llm_provider(
        CHATBOT_ANSWER_RESPONSE_SCHEMA,
        purpose="CHATBOT",
    )
    try:
        embedder = get_shared_embedder(rag_settings)
    except Exception as exc:
        # Model download/load failures (no network, no cache, wrong dimension) are
        # not database failures.
        raise ChatbotAnswerError("EMBEDDING_FAILED", str(exc)) from exc
    return ChatbotAnswerService(
        provider=answer_provider,
        rewrite_provider=rewrite_provider,
        embedder=embedder,
        connection_factory=lambda: connect(rag_settings),
        settings=ChatbotSettings.from_env(),
    )


@router.post("/answers", response_model=ChatbotAnswerResponse)
async def generate_answer(
    request: ChatbotAnswerRequest,
) -> ChatbotAnswerResponse:
    if not is_rag_enabled():
        logger.warning(
            "chatbot answer rejected code=RAG_DISABLED messageId=%s",
            request.messageId,
        )
        raise HTTPException(
            status_code=503,
            detail={
                "code": "RAG_DISABLED",
                "message": "Database-backed chatbot answers are disabled",
            },
        )

    timeout = _answer_timeout_seconds()
    try:
        return await asyncio.wait_for(_answer(request), timeout=timeout)
    except ChatbotAnswerError as exc:
        # Spring treats any 5xx as technical AI failure → fallback.
        raise _failure(exc, request) from exc
    except TimeoutError as exc:
        _log_failure("ANSWER_TIMEOUT", exc, request)
        raise HTTPException(
            status_code=504,
            detail={
                "code": "ANSWER_TIMEOUT",
                "message": "Chatbot answer took longer than the time budget",
            },
        ) from exc


async def _answer(request: ChatbotAnswerRequest) -> ChatbotAnswerResponse:
    try:
        # The first build loads the embedding model (seconds to minutes when it is
        # not cached yet); off the event loop so health checks keep answering.
        service = await asyncio.to_thread(_build_service)
    except ChatbotAnswerError:
        raise
    except LlmProviderError as exc:
        raise ChatbotAnswerError("PROVIDER_FAILED", str(exc)) from exc
    except Exception as exc:
        _log_failure("RAG_DB_FAILED", exc, request)
        raise HTTPException(
            status_code=502,
            detail={
                "code": "RAG_DB_FAILED",
                "message": "Chatbot answer service could not be prepared",
            },
        ) from exc
    return await service.answer(request)


def _answer_timeout_seconds() -> float:
    """Whole-answer budget. It must stay below Spring's read timeout (60s) so
    Spring receives a coded failure instead of cutting the connection while the
    LLM retries (each call may take AI_READ_TIMEOUT × (1 + AI_JSON_RETRY_COUNT))."""
    raw = os.getenv("CHATBOT_ANSWER_TIMEOUT_SECONDS", "").strip()
    if not raw:
        return DEFAULT_ANSWER_TIMEOUT_SECONDS
    try:
        value = float(raw)
    except ValueError:
        value = math.nan
    if not math.isfinite(value) or value <= 0:
        # A typo must not turn every chatbot answer into a bare 500.
        logger.warning(
            "invalid CHATBOT_ANSWER_TIMEOUT_SECONDS; using %s",
            DEFAULT_ANSWER_TIMEOUT_SECONDS,
        )
        return DEFAULT_ANSWER_TIMEOUT_SECONDS
    return value


def _failure(
    exc: ChatbotAnswerError, request: ChatbotAnswerRequest
) -> HTTPException:
    _log_failure(exc.code, exc.__cause__ or exc, request)
    # The code is the contract; the message stays fixed because exception text
    # can carry DB accounts or provider output.
    return HTTPException(
        status_code=502,
        detail={"code": exc.code, "message": "Chatbot answer generation failed"},
    )


def _log_failure(
    code: str, cause: BaseException, request: ChatbotAnswerRequest
) -> None:
    """Log the code and cause type only: messages can carry DB or provider text."""
    logger.warning(
        "chatbot answer failed code=%s messageId=%s cause=%s providerStatus=%s",
        code,
        request.messageId,
        type(cause).__name__,
        getattr(cause, "status_code", None),
    )
