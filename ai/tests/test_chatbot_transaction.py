"""실거래 근거 챗봇 답변(AI-001) 테스트."""

from datetime import date, datetime, timedelta, timezone
from decimal import Decimal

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
SUMMARY_SQL = "MAX(collected_at) AS collected_at"
NOW = datetime.now(timezone.utc)
FRESH = NOW - timedelta(days=1)


class NoLlm:
    calls = 0

    async def complete_json(self, system_prompt, user_prompt):
        NoLlm.calls += 1
        raise AssertionError("LLM must not be used for 실거래 answers")


class Cursor:
    def __init__(self, summary_row, fail, area_row):
        self.summary_row = summary_row
        self.fail = fail
        self.area_row = area_row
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
        if "GROUP BY exclusive_area" in self.sql:
            return self.area_row
        if "apartment_transaction" in self.sql:
            return self.summary_row
        return PROFILE_ROW


class Connection:
    def __init__(self, summary_row, fail, log, area_row):
        self.summary_row = summary_row
        self.fail = fail
        self.log = log
        self.area_row = area_row
        self.closed = False

    def cursor(self):
        cursor = Cursor(self.summary_row, self.fail, self.area_row)
        self.log.append(cursor)
        return cursor

    def close(self):
        self.closed = True


class Embedder:
    def encode_query(self, question):
        raise AssertionError("report search must not run for 실거래 answers")


def _service(summary_row, fail=False, area_row=(Decimal("84.97"),)):
    log = []
    service = ChatbotAnswerService(
        provider=NoLlm(),
        embedder=Embedder(),
        connection_factory=lambda: Connection(summary_row, fail, log, area_row),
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
    assert "전용 84.97㎡" in response.answer
    assert "보유 데이터 중 가장 최근 거래일은 2026-10-01" in response.answer
    source = response.sources[0]
    assert source.sourceType == "REAL_ESTATE_TRANSACTION"
    assert source.sourceAt == "2026-10-01"
    resolve = next(c for c in log if "GROUP BY exclusive_area" in c.sql)
    assert resolve.params["area_min"] == 82.5
    assert resolve.params["area_max"] == 85.5
    assert resolve.params["center"] == 84.0
    summary = next(c for c in log if SUMMARY_SQL in c.sql)
    assert summary.params["apartment_id"] == 15
    # Same ±0.05 window as GET /apartments/{id}/transactions?exclusiveArea=84.97
    assert summary.params["area_min"] == Decimal("84.92")
    assert summary.params["area_max"] == Decimal("85.02")
    assert summary.params["since"] == resolve.params["since"]
    # Detail API default toDate is today in Asia/Seoul; same upper bound here.
    kst_today = datetime.now(timezone(timedelta(hours=9))).date()
    assert summary.params["until"] == resolve.params["until"] == kst_today
    assert "BETWEEN %(since)s AND %(until)s" in summary.sql
    assert "is_canceled = FALSE" in summary.sql
    assert "canceled_date" not in summary.sql
    assert "price IS NOT NULL" not in summary.sql
    assert source.transactionFilter is not None
    assert source.transactionFilter.exclusiveArea == 84.97
    assert source.transactionFilter.fromDate == summary.params["since"].isoformat()
    assert NoLlm.calls == 0


@pytest.mark.asyncio
async def test_without_area_the_detail_filter_has_only_the_period() -> None:
    row = (5, date(2026, 10, 1), 90000, 150000, 120000, FRESH)
    service, log = _service(row)

    response = await service.answer(_request("최근 3개월 실거래가 알려줘"))

    assert not any("GROUP BY exclusive_area" in c.sql for c in log)
    summary = next(c for c in log if SUMMARY_SQL in c.sql)
    assert summary.params["area_min"] is None
    kst_today = datetime.now(timezone(timedelta(hours=9))).date()
    assert summary.params["since"] <= kst_today
    assert (kst_today - summary.params["since"]).days in range(89, 93)
    transaction_filter = response.sources[0].transactionFilter
    assert transaction_filter.exclusiveArea is None
    assert transaction_filter.fromDate == summary.params["since"].isoformat()
    assert f"({transaction_filter.fromDate} 이후)" in response.answer


@pytest.mark.asyncio
async def test_asked_area_without_any_stored_type_is_no_evidence() -> None:
    service, log = _service((9, date(2026, 10, 1), 1, 2, 1, FRESH), area_row=None)

    response = await service.answer(_request("59㎡ 실거래가 알려줘"))

    assert response.basisType == "NONE"
    assert response.sources == []
    assert "전용 59㎡ 안팎" in response.answer
    assert not any(SUMMARY_SQL in c.sql for c in log)


@pytest.mark.asyncio
async def test_rows_without_price_are_counted_but_no_price_is_shown() -> None:
    service, _ = _service((2, date(2026, 9, 1), None, None, None, FRESH))

    response = await service.answer(_request("실거래가 알려줘"))

    assert response.basisType == "PUBLIC_DATA"
    assert "2건" in response.answer
    assert "신고 금액이 있는 거래는 없습니다" in response.answer
    assert "최저" not in response.answer


def test_transaction_filter_serializes_for_spring() -> None:
    from app.schemas.chatbot import ChatbotAnswerSource, TransactionFilter

    source = ChatbotAnswerSource(
        sourceType="REAL_ESTATE_TRANSACTION",
        title="t",
        transactionFilter=TransactionFilter(exclusiveArea=84.97, fromDate="2026-04-30"),
    )
    dumped = source.model_dump()
    assert dumped["transactionFilter"] == {
        "exclusiveArea": 84.97,
        "fromDate": "2026-04-30",
    }
    with pytest.raises(ValueError):
        TransactionFilter(fromDate="2026-04-30", toDate="2026-10-30")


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
