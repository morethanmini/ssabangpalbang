"""실거래 근거 챗봇 답변(AI-001) 테스트."""

from datetime import date, datetime, timedelta, timezone

import pytest

from app.providers.web_search_provider import NullWebSearchProvider
from app.rag.settings_chatbot import ChatbotSettings, WebSearchSettings
from app.repositories.transaction_evidence_repository import (
    is_transaction_question,
    parse_transaction_query,
)
from app.schemas.chatbot import ChatbotAnswerRequest, ChatbotAnswerResponse
from app.services.chatbot_answer_service import (
    ChatbotAnswerError,
    ChatbotAnswerService,
)

PROFILE_ROW = ("래미안 옥수 리버젠", "서울 성동구", "성동구", "옥수동", 1976, "2012-12", 2500)
NOW = datetime.now(timezone.utc)
FRESH = NOW - timedelta(days=1)


class NoLlm:
    calls = 0

    async def complete_json(self, system_prompt, user_prompt):
        NoLlm.calls += 1
        raise AssertionError("LLM must not be used for 실거래 answers")


class Cursor:
    def __init__(self, summary_row, fail):
        self.summary_row = summary_row
        self.fail = fail
        self.sql = ""
        self.params = {}

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return None

    def execute(self, sql, params):
        self.sql = sql
        self.params = params
        if self.fail and "apartment_transaction" in sql:
            raise RuntimeError("db down")

    def fetchone(self):
        if "apartment_transaction" in self.sql:
            return self.summary_row
        return PROFILE_ROW


class Connection:
    def __init__(self, summary_row, fail, log):
        self.summary_row = summary_row
        self.fail = fail
        self.log = log
        self.closed = False

    def cursor(self):
        cursor = Cursor(self.summary_row, self.fail)
        self.log.append(cursor)
        return cursor

    def close(self):
        self.closed = True


class Embedder:
    def encode_query(self, question):
        raise AssertionError("report search must not run for 실거래 answers")


def _service(summary_row, fail=False):
    log = []
    service = ChatbotAnswerService(
        provider=NoLlm(),
        embedder=Embedder(),
        connection_factory=lambda: Connection(summary_row, fail, log),
        settings=ChatbotSettings(),
        web_search_provider=NullWebSearchProvider(),
        web_settings=WebSearchSettings(),
    )
    return service, log


def _request(question):
    return ChatbotAnswerRequest(
        apartmentId=15, question=question, apartmentName="래미안 옥수 리버젠"
    )


def test_intent_and_query_extraction() -> None:
    assert is_transaction_question("84㎡ 최근 실거래가 얼마예요?")
    assert not is_transaction_question("교통 어때요?")
    query = parse_transaction_query("84제곱 최근 6개월 거래가")
    assert (query.area_min, query.area_max) == (82.5, 85.5)
    assert query.period_months == 6
    pyeong = parse_transaction_query("34평 시세 알려줘")
    assert pyeong.area_min < 112.4 < pyeong.area_max
    default = parse_transaction_query("실거래가 알려줘")
    assert default.area_min is None and default.period_months == 12


@pytest.mark.asyncio
async def test_price_question_returns_public_data_from_rows_only() -> None:
    row = (3, date(2026, 10, 1), 120000, 135000, 126667, FRESH)
    service, log = _service(row)

    response = await service.answer(_request("84㎡ 최근 6개월 실거래가 알려줘"))

    assert response.basisType == "PUBLIC_DATA"
    assert response.basisLabel == "공공데이터 기반"
    assert "3건" in response.answer
    assert "12억원" in response.answer
    assert "13억 5,000만원" in response.answer
    assert "호가" in response.answer
    source = response.sources[0]
    assert source.sourceType == "REAL_ESTATE_TRANSACTION"
    assert source.sourceAt == "2026-10-01"
    query = next(c for c in log if "apartment_transaction" in c.sql)
    assert query.params["apartment_id"] == 15
    assert query.params["area_min"] == 82.5
    assert "is_canceled = FALSE" in query.sql
    assert NoLlm.calls == 0


@pytest.mark.asyncio
async def test_no_rows_returns_guidance_without_numbers() -> None:
    service, _ = _service((0, None, None, None, None, None))

    response = await service.answer(_request("실거래가 알려줘"))

    assert response.basisType == "NONE"
    assert response.sources == []
    assert "면적이나 기간" in response.answer


@pytest.mark.asyncio
async def test_stale_collection_adds_notice() -> None:
    old = NOW - timedelta(days=30)
    service, _ = _service((1, date(2026, 5, 1), 90000, 90000, 90000, old))

    response = await service.answer(_request("실거래가 알려줘"))

    assert "오래되어" in response.answer


@pytest.mark.asyncio
async def test_db_failure_is_error_not_no_evidence() -> None:
    service, _ = _service(None, fail=True)

    with pytest.raises(ChatbotAnswerError) as caught:
        await service.answer(_request("실거래가 알려줘"))

    assert caught.value.code == "RAG_DB_FAILED"


def test_public_data_label_is_validated() -> None:
    with pytest.raises(ValueError):
        ChatbotAnswerResponse(
            basisType="PUBLIC_DATA", basisLabel="리포트 기반", answer="x"
        )
