"""BE-001 (S15P31F104-17) stage 5: a web search outage is not "no evidence".

Covers the provider status (OK / EMPTY / TIMEOUT / ERROR / DISABLED), the service
rule that turns "no evidence because the web lookup failed" into a retryable
error, the additive ``retrievals`` field, and the HTTP mapping of the new codes.
No real HTTP call is made.
"""

import asyncio
from datetime import date, datetime, timezone

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.api import chatbot as chatbot_api
from app.providers.web_search_provider import (
    KakaoWebSearchProvider,
    NullWebSearchProvider,
    WebSearchProvider,
    WebSearchResult,
    WebSearchStatus,
)
from app.rag.search import ApartmentProfile, ReportChunkHit
from app.rag.settings_chatbot import ChatbotSettings, WebSearchSettings
from app.repositories.transaction_evidence_repository import (
    TransactionCondition,
    TransactionSummary,
)
from app.schemas.chatbot import (
    INSUFFICIENT_EVIDENCE_ANSWER,
    ChatbotAnswerRequest,
    ChatbotAnswerResponse,
)
from app.services.chatbot_answer_service import (
    WEB_SEARCH_TIMEOUT,
    WEB_SEARCH_UNAVAILABLE,
    ChatbotAnswerError,
    ChatbotAnswerService,
)

SOURCE_AT = datetime(2026, 8, 12, 3, 0, tzinfo=timezone.utc)
PROFILE = ApartmentProfile(
    name="래미안 옥수 리버젠",
    address="서울 성동구 독서당로 175",
    district_name="성동구",
    dong_name="옥수동",
    household_count=1976,
    completion_year_month="2012-12",
    parking_space_count=2500,
)
HIT = ReportChunkHit(48, "옥수역 도보 8분", SOURCE_AT, 0.81)
WEB = WebSearchResult(
    "옥수동 교통 정리",
    "성동구 옥수동 교통",
    "https://example.com/okssu",
    "example.com",
    SOURCE_AT,
    SOURCE_AT,
)


# --------------------------------------------------------------------- provider

def _settings(**overrides: object) -> WebSearchSettings:
    values = {
        "provider": "kakao",
        "api_key": "test-key",
        "base_url": "https://dapi.example.com",
        "top_k": 5,
        "timeout_seconds": 10.0,
        "collections": ("web",),
    }
    values.update(overrides)
    return WebSearchSettings(**values)


class _Response:
    def __init__(self, status_code: int, payload: object = None, bad_json: bool = False):
        self.status_code = status_code
        self._payload = payload
        self._bad_json = bad_json

    def json(self) -> object:
        if self._bad_json:
            raise ValueError("not json")
        return self._payload


def _documents(count: int) -> dict:
    return {
        "documents": [
            {
                "title": f"문서 {index}",
                "contents": "요약",
                "url": f"https://a{index}.example.com/x",
                "datetime": "2026-08-10T12:34:56+09:00",
            }
            for index in range(count)
        ]
    }


def _per_collection(outcomes: dict[str, object]):
    """client_factory whose answer depends on the collection in the URL."""

    class Client:
        def __init__(self, **kwargs):
            pass

        async def __aenter__(self):
            return self

        async def __aexit__(self, *args):
            return None

        async def get(self, url, headers, params):
            outcome = outcomes[url.rsplit("/", 1)[-1]]
            if isinstance(outcome, BaseException):
                raise outcome
            return outcome

    return Client


async def _status(outcomes: dict[str, object]) -> tuple[str, int]:
    provider = KakaoWebSearchProvider(
        _settings(collections=tuple(outcomes)), client_factory=_per_collection(outcomes)
    )
    outcome = await provider.search_with_status("옥수동 교통", 5)
    return outcome.status, len(outcome.results)


@pytest.mark.asyncio
async def test_results_are_ok_and_no_documents_is_empty() -> None:
    assert await _status({"web": _Response(200, _documents(2))}) == (WebSearchStatus.OK, 2)
    assert await _status({"web": _Response(200, {"documents": []})}) == (WebSearchStatus.EMPTY, 0)


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "outcome",
    [
        httpx.TimeoutException("timeout"),
        httpx.ReadTimeout("read timeout"),
        asyncio.TimeoutError(),
    ],
)
async def test_timeouts_are_timeout(outcome) -> None:
    assert await _status({"web": outcome}) == (WebSearchStatus.TIMEOUT, 0)


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "outcome",
    [
        _Response(401, {}),  # bad key
        _Response(429, {}),  # quota exhausted
        _Response(503, {}),
        _Response(200, bad_json=True),
        _Response(200, ["not", "an", "object"]),
        _Response(200, {"docs": "?"}),  # no documents array: malformed, not "none found"
        httpx.ConnectError("refused"),
    ],
)
async def test_failures_are_error_not_empty(outcome) -> None:
    assert await _status({"web": outcome}) == (WebSearchStatus.ERROR, 0)


@pytest.mark.asyncio
async def test_any_collection_with_results_is_ok_even_if_another_failed() -> None:
    assert await _status(
        {"web": _Response(200, _documents(1)), "blog": httpx.TimeoutException("t")}
    ) == (WebSearchStatus.OK, 1)


@pytest.mark.asyncio
async def test_empty_plus_failed_collection_is_a_failure_not_empty() -> None:
    # Absence was not confirmed by every collection.
    assert await _status(
        {"web": _Response(200, {"documents": []}), "blog": httpx.TimeoutException("t")}
    ) == (WebSearchStatus.TIMEOUT, 0)
    assert await _status(
        {"web": _Response(200, {"documents": []}), "blog": _Response(500, {})}
    ) == (WebSearchStatus.ERROR, 0)


@pytest.mark.asyncio
async def test_results_with_a_failed_collection_keep_the_failure() -> None:
    provider = KakaoWebSearchProvider(
        _settings(collections=("web", "blog")),
        client_factory=_per_collection(
            {"web": _Response(200, _documents(1)), "blog": httpx.TimeoutException("t")}
        ),
    )
    outcome = await provider.search_with_status("q", 5)
    assert (outcome.status, outcome.partial_failure) == (WebSearchStatus.OK, WebSearchStatus.TIMEOUT)


@pytest.mark.asyncio
async def test_switched_off_provider_is_disabled_not_an_outage() -> None:
    unconfigured = KakaoWebSearchProvider(_settings(api_key=""))
    assert (await unconfigured.search_with_status("q", 5)).status == WebSearchStatus.DISABLED
    assert (await NullWebSearchProvider().search_with_status("q", 5)).status == WebSearchStatus.DISABLED


@pytest.mark.asyncio
async def test_search_keeps_its_never_raise_list_contract() -> None:
    provider = KakaoWebSearchProvider(
        _settings(), client_factory=_per_collection({"web": httpx.TimeoutException("t")})
    )
    assert await provider.search("q", 5) == []


@pytest.mark.asyncio
async def test_default_status_wraps_adapters_that_only_implement_search() -> None:
    class Raising(WebSearchProvider):
        def __init__(self, error):
            self.error = error

        async def search(self, query, top_k):
            raise self.error

    assert (await Raising(TimeoutError()).search_with_status("q", 1)).status == WebSearchStatus.TIMEOUT
    assert (await Raising(RuntimeError("x")).search_with_status("q", 1)).status == WebSearchStatus.ERROR


# ---------------------------------------------------------------------- service

class _Llm:
    def __init__(self, payload: dict):
        self.payload = payload
        self.call_count = 0

    async def complete_json(self, system_prompt, user_prompt):
        self.call_count += 1
        return self.payload


class _Web:
    """search() only: the service must classify exceptions itself."""

    def __init__(self, results=None, error: BaseException | None = None):
        self.results = results or []
        self.error = error

    async def search(self, query, top_k):
        if self.error is not None:
            raise self.error
        return self.results


def _service(
    *,
    web,
    hits=(),
    profile: ApartmentProfile | None = None,
    has_reports: bool = True,
    lazy: bool = False,
    payload: dict | None = None,
) -> ChatbotAnswerService:
    service = ChatbotAnswerService(
        provider=_Llm(payload or {"answer": "답변", "usedSources": [1], "usedProfile": []}),
        embedder=None,
        connection_factory=lambda: None,
        settings=ChatbotSettings(
            lazy_web_enabled=lazy,
            search_rewrite_enabled=False,
            web_result_filter_enabled=False,
        ),
        web_search_provider=web,
        web_settings=WebSearchSettings(max_age_days=100000),
    )
    service._fetch_profile = lambda request: (profile, has_reports)
    service._retrieve = lambda request: list(hits)
    return service


def _request(question: str = "교통 어때요?") -> ChatbotAnswerRequest:
    return ChatbotAnswerRequest(apartmentId=15, question=question, apartmentName=PROFILE.name)


def _kinds(response: ChatbotAnswerResponse) -> dict[str, str]:
    return {item.kind: item.status for item in response.retrievals}


@pytest.mark.asyncio
@pytest.mark.parametrize("lazy", [False, True])
@pytest.mark.parametrize(
    ("error", "code"),
    [
        (httpx.TimeoutException("t"), WEB_SEARCH_TIMEOUT),
        (asyncio.TimeoutError(), WEB_SEARCH_TIMEOUT),
        (RuntimeError("quota"), WEB_SEARCH_UNAVAILABLE),
    ],
)
async def test_no_evidence_because_web_failed_is_a_retryable_error(lazy, error, code) -> None:
    service = _service(web=_Web(error=error), has_reports=False, lazy=lazy)

    with pytest.raises(ChatbotAnswerError) as raised:
        await service.answer(_request())

    assert raised.value.code == code


@pytest.mark.asyncio
@pytest.mark.parametrize("lazy", [False, True])
async def test_web_found_nothing_stays_a_no_evidence_answer(lazy) -> None:
    service = _service(web=_Web(results=[]), has_reports=False, lazy=lazy)

    response = await service.answer(_request())

    assert response.basisType == "NONE"
    assert response.answer == INSUFFICIENT_EVIDENCE_ANSWER
    assert _kinds(response) == {"REPORT": "EMPTY", "WEB": "EMPTY"}


@pytest.mark.asyncio
async def test_switched_off_web_keeps_the_old_no_evidence_answer() -> None:
    service = _service(web=NullWebSearchProvider(), has_reports=False)

    response = await service.answer(_request())

    assert response.basisType == "NONE"
    assert _kinds(response) == {"REPORT": "EMPTY"}  # WEB not attempted


@pytest.mark.asyncio
async def test_report_answer_is_kept_when_web_failed() -> None:
    service = _service(web=_Web(error=httpx.TimeoutException("t")), hits=[HIT])

    response = await service.answer(_request())

    assert response.basisType == "REPORT"
    assert response.sources[0].reportId == 48
    assert _kinds(response) == {"REPORT": "OK", "WEB": "TIMEOUT"}


@pytest.mark.asyncio
async def test_web_answer_lists_web_ok() -> None:
    service = _service(web=_Web(results=[WEB]), has_reports=False)

    response = await service.answer(_request())

    assert response.basisType == "WEB"
    assert response.sources[0].url == WEB.url
    assert _kinds(response) == {"REPORT": "EMPTY", "WEB": "OK"}


@pytest.mark.asyncio
async def test_profile_answer_is_kept_when_web_failed() -> None:
    payload = {"answer": "1976세대입니다.", "usedSources": [], "usedProfile": ["household_count"]}
    service = _service(
        web=_Web(error=RuntimeError("down")), has_reports=False, profile=PROFILE, payload=payload
    )

    response = await service.answer(_request("세대수 알려줘"))

    assert response.basisType == "NONE"
    assert response.answer == "1976세대입니다."
    assert _kinds(response)["WEB"] == "ERROR"


@pytest.mark.asyncio
async def test_llm_none_without_profile_and_failed_web_is_an_error() -> None:
    # The LLM ran (profile exists) but cited nothing and used no profile field.
    payload = {"answer": "잘 모르겠어요.", "usedSources": [], "usedProfile": []}
    service = _service(
        web=_Web(error=RuntimeError("down")), has_reports=False, profile=PROFILE, payload=payload
    )

    with pytest.raises(ChatbotAnswerError) as raised:
        await service.answer(_request())

    assert raised.value.code == WEB_SEARCH_UNAVAILABLE


@pytest.mark.asyncio
async def test_partial_outage_filtered_to_nothing_is_an_outage_not_no_evidence() -> None:
    # One collection timed out; the other's results are all dropped by the age
    # filter. Absence was never confirmed, so this is not NO_EVIDENCE.
    from app.providers.web_search_provider import WebSearchOutcome

    class PartlyDown(WebSearchProvider):
        async def search(self, query, top_k):
            return []

        async def search_with_status(self, query, top_k):
            stale = WebSearchResult("무관한 문서", "다른 지역", "https://x.example.com", "x.example.com", SOURCE_AT, SOURCE_AT)
            return WebSearchOutcome([stale], WebSearchStatus.OK, WebSearchStatus.TIMEOUT)

    service = _service(web=PartlyDown(), has_reports=False)
    service.web_settings = WebSearchSettings(max_age_days=1)  # SOURCE_AT is older: filtered out

    with pytest.raises(ChatbotAnswerError) as raised:
        await service.answer(_request())

    assert raised.value.code == WEB_SEARCH_TIMEOUT


@pytest.mark.asyncio
async def test_lazy_uncited_report_hits_and_failed_web_is_an_error() -> None:
    # Lazy path: reports exist but the first answer cites none and uses no
    # profile, then the web lookup fails. Returning the first (NONE) answer
    # would hide the outage.
    payload = {"answer": "잘 모르겠어요.", "usedSources": [], "usedProfile": []}
    service = _service(
        web=_Web(error=RuntimeError("down")), hits=[HIT], has_reports=True, lazy=True, payload=payload
    )

    with pytest.raises(ChatbotAnswerError) as raised:
        await service.answer(_request())

    assert raised.value.code == WEB_SEARCH_UNAVAILABLE


@pytest.mark.asyncio
async def test_concurrent_answers_do_not_share_lookup_records() -> None:
    class ByQuestion:
        async def search(self, query, top_k):
            if "장애" in query:
                raise httpx.TimeoutException("t")
            return []

    service = _service(web=ByQuestion(), has_reports=False)

    failed, empty = await asyncio.gather(
        service.answer(_request("장애 나는 질문")),
        service.answer(_request("평범한 질문")),
        return_exceptions=True,
    )

    assert isinstance(failed, ChatbotAnswerError) and failed.code == WEB_SEARCH_TIMEOUT
    assert isinstance(empty, ChatbotAnswerResponse)
    assert _kinds(empty) == {"REPORT": "EMPTY", "WEB": "EMPTY"}


@pytest.mark.asyncio
@pytest.mark.parametrize(("count", "status"), [(3, "OK"), (0, "EMPTY")])
async def test_transaction_answer_lists_transaction_lookup(count, status) -> None:
    service = _service(web=_Web(error=RuntimeError("never called")))
    summary = TransactionSummary(count, date(2026, 10, 1) if count else None, 1, 3, 2, None)
    service._summarize_transactions = lambda request, query, now: (
        TransactionCondition(date(2025, 11, 1), None),
        summary,
    )

    response = await service.answer(_request("최근 실거래가 얼마야?"))

    assert _kinds(response) == {"TRANSACTION": status}


def test_retrievals_are_additive_and_default_empty() -> None:
    legacy = ChatbotAnswerResponse.model_validate(
        {"basisType": "NONE", "basisLabel": None, "answer": "답", "sources": []}
    )
    assert legacy.retrievals == []
    assert "retrievals" in legacy.model_dump()
    with pytest.raises(Exception):
        ChatbotAnswerResponse.model_validate(
            {
                "basisType": "NONE",
                "basisLabel": None,
                "answer": "답",
                "retrievals": [{"kind": "PLACE", "status": "OK"}],
            }
        )


# ------------------------------------------------------------------------ route

@pytest.mark.parametrize("code", [WEB_SEARCH_TIMEOUT, WEB_SEARCH_UNAVAILABLE])
def test_route_maps_web_outage_to_502_with_code(monkeypatch, code) -> None:
    async def fail(request):
        raise ChatbotAnswerError(code, "web search failed")

    monkeypatch.setattr(chatbot_api, "is_rag_enabled", lambda: True)
    monkeypatch.setattr(chatbot_api, "_answer", fail)
    app = FastAPI()
    app.include_router(chatbot_api.router)

    response = TestClient(app).post(
        "/internal/v1/chatbot/answers", json={"apartmentId": 15, "question": "교통 어때요?"}
    )

    assert response.status_code == 502  # Spring: 5xx -> retryable FAILED
    assert response.json()["detail"]["code"] == code
    assert "web search failed" not in response.text  # message stays fixed
