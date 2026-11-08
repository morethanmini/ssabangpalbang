"""Unified report/web-grounded chatbot answer orchestration (AI-009)."""

from __future__ import annotations

import asyncio
import calendar
import contextvars
import logging
from collections.abc import Sequence
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from typing import Any

import jsonschema
from pydantic import ValidationError

from app.prompts.chatbot_prompt import (
    ANSWER_PROMPT_VERSION,
    ANSWER_SYSTEM_PROMPT,
    SEARCH_QUERY_SYSTEM_PROMPT,
    build_answer_prompt,
    build_search_query,
    build_search_query_prompt,
    current_kst_date,
)
from app.providers.llm_provider import LlmJsonResult, LlmProvider, LlmProviderError
from app.providers.web_search_provider import (
    WebSearchProvider,
    WebSearchResult,
    WebSearchStatus,
    create_web_search_provider,
    is_timeout,
    strip_html,
)
from app.rag.search import (
    ApartmentProfile,
    ReportChunkHit,
    fetch_apartment_profile,
    report_documents_exist,
    search_report_documents,
    truncate_to_char_limit,
)
from app.rag.settings_chatbot import ChatbotSettings, WebSearchSettings
from app.repositories.transaction_evidence_repository import (
    TransactionCondition,
    TransactionQuery,
    TransactionSummary,
    detail_area_window,
    is_transaction_question,
    parse_transaction_query,
    resolve_exclusive_area,
    summarize_transactions,
)
from app.schemas.chatbot import (
    INSUFFICIENT_EVIDENCE_ANSWER,
    NONE_BASIS_TYPE,
    PUBLIC_DATA_BASIS_LABEL,
    PUBLIC_DATA_BASIS_TYPE,
    REPORT_BASIS_LABEL,
    REPORT_BASIS_TYPE,
    TRANSACTION_SOURCE_TYPE,
    WEB_BASIS_LABEL,
    WEB_BASIS_TYPE,
    ChatbotAnswerRequest,
    ChatbotAnswerResponse,
    ChatbotAnswerSource,
    ChatbotGeneration,
    ChatbotRetrieval,
    LlmAnswerPayload,
    SearchQueryPayload,
    TransactionFilter,
    llm_answer_json_schema,
)


logger = logging.getLogger(__name__)

_WEB_FILTER_CANDIDATE_LIMIT = 50


class _AnswerTrace:
    """Per-request record of evidence lookups (BE-001 stage 5).

    Kept in a ContextVar so concurrent requests on the shared service never mix,
    and so helpers that tests replace (``_retrieve``/``_search_web``) need no
    extra parameters.
    """

    def __init__(self) -> None:
        self.report: str | None = None
        self.transaction: str | None = None
        self.web_raw: list[str] = []
        self.web_usable = False
        self.profile_used = False

    def web_status(self) -> str | None:
        if self.web_usable:
            return WebSearchStatus.OK
        if WebSearchStatus.TIMEOUT in self.web_raw:
            return WebSearchStatus.TIMEOUT
        if WebSearchStatus.ERROR in self.web_raw:
            return WebSearchStatus.ERROR
        if any(status in (WebSearchStatus.OK, WebSearchStatus.EMPTY) for status in self.web_raw):
            return WebSearchStatus.EMPTY
        return None  # not attempted, or the provider is switched off

    def retrievals(self) -> list[ChatbotRetrieval]:
        found = [("REPORT", self.report), ("WEB", self.web_status()), ("TRANSACTION", self.transaction)]
        return [ChatbotRetrieval(kind=kind, status=status) for kind, status in found if status is not None]


_TRACE: contextvars.ContextVar[_AnswerTrace | None] = contextvars.ContextVar(
    "chatbot_answer_trace", default=None
)


def _trace() -> _AnswerTrace:
    trace = _TRACE.get()
    # Direct calls to helpers (tests) run without answer(); give them a scratch trace.
    return trace if trace is not None else _AnswerTrace()


def _found(items: Sequence[Any]) -> str:
    return WebSearchStatus.OK if items else WebSearchStatus.EMPTY


class ChatbotAnswerError(Exception):
    """Technical failure that Spring should map to fallback."""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


class ChatbotAnswerService:
    def __init__(
        self,
        provider: LlmProvider,
        embedder: Any,
        connection_factory: Any,
        settings: ChatbotSettings,
        web_search_provider: WebSearchProvider | None = None,
        web_settings: WebSearchSettings | None = None,
        rewrite_provider: LlmProvider | None = None,
    ) -> None:
        self.provider = provider
        self.embedder = embedder
        self.connection_factory = connection_factory
        self.settings = settings
        self.web_settings = web_settings or WebSearchSettings.from_env()
        self.web_search_provider = (
            web_search_provider
            or create_web_search_provider(self.web_settings)
        )
        self.rewrite_provider = rewrite_provider

    async def answer(
        self, request: ChatbotAnswerRequest
    ) -> ChatbotAnswerResponse:
        trace = _AnswerTrace()
        token = _TRACE.set(trace)
        try:
            response = await self._answer(request)
        finally:
            _TRACE.reset(token)
        return _finish(response, trace)

    async def _answer(
        self, request: ChatbotAnswerRequest
    ) -> ChatbotAnswerResponse:
        profile, has_report_documents = await asyncio.to_thread(
            self._fetch_profile, request
        )
        if is_transaction_question(request.question):
            return await self._answer_transaction(request, profile)
        if not self.settings.lazy_web_enabled:
            return await self._answer_eager(request, profile)
        return await self._answer_lazy(
            request, profile, has_report_documents
        )

    async def _answer_transaction(
        self,
        request: ChatbotAnswerRequest,
        profile: ApartmentProfile | None,
    ) -> ChatbotAnswerResponse:
        """Deterministic 실거래 answer built only from queried rows.

        No LLM text is involved, so no price or date can be invented. A DB
        failure raises (fallback), which stays distinct from "no rows".
        """
        query = parse_transaction_query(request.question)
        now = datetime.now(timezone.utc)
        condition, summary = await asyncio.to_thread(
            self._summarize_transactions, request, query, now
        )
        _trace().transaction = _found(range(summary.count))
        name = profile.name if profile is not None else request.apartmentName
        return build_transaction_response(
            name, query, condition, summary, now
        )

    def _summarize_transactions(
        self,
        request: ChatbotAnswerRequest,
        query: TransactionQuery,
        now: datetime,
    ) -> tuple[TransactionCondition, TransactionSummary]:
        # The detail API counts days in Asia/Seoul and ends at today by
        # default (no toDate), so the period does the same.
        today = now.astimezone(_KST).date()
        since = _months_ago(today, query.period_months)
        connection = None
        try:
            connection = self.connection_factory()
            area = None
            if query.area_center is not None:
                area = resolve_exclusive_area(
                    connection, request.apartmentId, since, today, query
                )
                if area is None:
                    return (
                        TransactionCondition(since, None),
                        TransactionSummary(0, None, None, None, None, None),
                    )
            area_min, area_max = (
                (None, None) if area is None else detail_area_window(area)
            )
            summary = summarize_transactions(
                connection, request.apartmentId, since, today,
                area_min, area_max,
            )
            return TransactionCondition(since, area), summary
        except Exception as exc:
            raise ChatbotAnswerError("RAG_DB_FAILED", str(exc)) from exc
        finally:
            if connection is not None:
                connection.close()

    async def _answer_eager(
        self,
        request: ChatbotAnswerRequest,
        profile: ApartmentProfile | None,
    ) -> ChatbotAnswerResponse:
        fallback_query = build_search_query(
            profile.name if profile is not None else request.apartmentName,
            profile.district_name if profile is not None else None,
            profile.dong_name if profile is not None else None,
            request.question,
        )
        report_task = asyncio.to_thread(self._retrieve, request)
        web_task = self._rewrite_search_and_filter(
            request, profile, fallback_query
        )
        hits, web_results = await asyncio.gather(report_task, web_task)
        _trace().report = _found(hits)

        top_similarity = hits[0].similarity if hits else None
        used_hits = truncate_to_char_limit(
            hits, self.settings.max_context_chars
        )
        used_web_results = web_results[: self.web_settings.top_k]

        if profile is None and not used_hits and not used_web_results:
            return self._insufficient_evidence(top_similarity)

        payload = await self._generate(
            request.question, profile, used_hits, used_web_results
        )
        return self._build_response(
            request,
            profile,
            used_hits,
            used_web_results,
            payload,
            top_similarity,
        )

    async def _answer_lazy(
        self,
        request: ChatbotAnswerRequest,
        profile: ApartmentProfile | None,
        has_report_documents: bool,
    ) -> ChatbotAnswerResponse:
        fallback_query = build_search_query(
            profile.name if profile is not None else request.apartmentName,
            profile.district_name if profile is not None else None,
            profile.dong_name if profile is not None else None,
            request.question,
        )
        if not has_report_documents:
            _trace().report = WebSearchStatus.EMPTY
            web_results = await self._rewrite_search_and_filter(
                request, profile, fallback_query
            )
            used_web_results = web_results[: self.web_settings.top_k]
            if profile is None and not used_web_results:
                return self._insufficient_evidence(None)
            payload = await self._generate(
                request.question, profile, [], used_web_results
            )
            return self._build_response(
                request,
                profile,
                [],
                used_web_results,
                payload,
                None,
            )

        hits = await asyncio.to_thread(self._retrieve, request)
        _trace().report = _found(hits)
        top_similarity = hits[0].similarity if hits else None
        used_hits = truncate_to_char_limit(
            hits, self.settings.max_context_chars
        )
        first_payload = await self._generate(
            request.question, profile, used_hits, []
        )
        first_response = self._build_response(
            request,
            profile,
            used_hits,
            [],
            first_payload,
            top_similarity,
        )
        if _valid_unique_numbers(first_payload.usedSources, len(used_hits)):
            return first_response
        used_profile = _valid_unique_profile_fields(
            first_payload.usedProfile, profile
        )
        if used_profile:
            _trace().profile_used = True
        if used_profile:
            logger.info(
                "Chatbot answer used profile fields: %s",
                used_profile,
            )
            return first_response

        web_results = await self._rewrite_search_and_filter(
            request, profile, fallback_query
        )
        used_web_results = web_results[: self.web_settings.top_k]
        if not used_web_results:
            return first_response

        try:
            second_payload = await self._generate(
                request.question,
                profile,
                used_hits,
                used_web_results,
            )
        except ChatbotAnswerError as exc:
            logger.warning(
                "Chatbot second answer generation failed: %s", exc.code
            )
            return first_response

        selected_numbers = _valid_unique_numbers(
            second_payload.usedSources,
            len(used_hits) + len(used_web_results),
        )
        if not any(number > len(used_hits) for number in selected_numbers):
            return first_response
        return self._build_response(
            request,
            profile,
            used_hits,
            used_web_results,
            second_payload,
            top_similarity,
        )

    async def _rewrite_search_and_filter(
        self,
        request: ChatbotAnswerRequest,
        profile: ApartmentProfile | None,
        fallback_query: str,
    ) -> list[WebSearchResult]:
        query = await self._rewrite_query(request, profile, fallback_query)
        # 검색어는 질문에서 나오므로(재작성 실패 시 질문 원문) 길이만 남긴다.
        logger.info("Chatbot web search query length=%d", len(query))
        filter_enabled = (
            self.rewrite_provider is not None
            and self.settings.web_result_filter_enabled
        )
        results = await self._search_web(query)
        recent_results = _filter_web_results_by_age(
            results,
            self.web_settings.max_age_days,
        )
        logger.info(
            "Chatbot stale web results filtered: %d",
            len(results) - len(recent_results),
        )
        if not filter_enabled:
            usable = recent_results[: self.web_settings.top_k]
            _trace().web_usable = _trace().web_usable or bool(usable)
            return usable

        apartment_name = (
            profile.name if profile is not None else request.apartmentName
        )
        filtered = _filter_web_results(
            recent_results,
            apartment_name,
            profile.district_name if profile is not None else None,
            profile.dong_name if profile is not None else None,
        )
        logger.info(
            "Chatbot web results filtered: %d",
            len(recent_results) - len(filtered),
        )
        usable = filtered[: self.web_settings.top_k]
        _trace().web_usable = _trace().web_usable or bool(usable)
        return usable

    async def _rewrite_query(
        self,
        request: ChatbotAnswerRequest,
        profile: ApartmentProfile | None,
        fallback_query: str,
    ) -> str:
        if (
            not self.settings.search_rewrite_enabled
            or self.rewrite_provider is None
        ):
            return fallback_query

        apartment_name = (
            profile.name if profile is not None else request.apartmentName
        )
        prompt = build_search_query_prompt(
            request.question,
            apartment_name,
            profile.district_name if profile is not None else None,
            profile.dong_name if profile is not None else None,
        )
        try:
            raw = await self.rewrite_provider.complete_json(
                SEARCH_QUERY_SYSTEM_PROMPT, prompt
            )
            return SearchQueryPayload.model_validate(raw).query
        except (LlmProviderError, ValidationError) as exc:
            logger.warning(
                "Chatbot search query rewrite failed: %s",
                type(exc).__name__,
            )
            return fallback_query

    async def _search_web(
        self, query: str, top_k: int | None = None
    ) -> list[WebSearchResult]:
        limit = _WEB_FILTER_CANDIDATE_LIMIT if top_k is None else top_k
        with_status = getattr(self.web_search_provider, "search_with_status", None)
        try:
            partial_failure = None
            if with_status is not None:
                outcome = await with_status(query, limit)
                results, status = outcome.results, outcome.status
                partial_failure = getattr(outcome, "partial_failure", None)
            else:  # adapters that only implement search()
                results = await self.web_search_provider.search(query, limit)
                status = _found(results)
        except Exception as exc:
            logger.warning("Web search failed: %s", type(exc).__name__)
            results = []
            partial_failure = None
            status = WebSearchStatus.TIMEOUT if is_timeout(exc) else WebSearchStatus.ERROR
        if status != WebSearchStatus.DISABLED:
            _trace().web_raw.append(status)
        if partial_failure in WebSearchStatus.FAILURES:
            # Results came from another collection; if filtering drops them all,
            # web_status() reports this failure instead of EMPTY.
            _trace().web_raw.append(partial_failure)
        if status in WebSearchStatus.FAILURES:
            logger.warning("Chatbot web search could not be completed: %s", status)
        return results

    def _fetch_profile(
        self, request: ChatbotAnswerRequest
    ) -> tuple[ApartmentProfile | None, bool]:
        connection = None
        try:
            connection = self.connection_factory()
            profile = fetch_apartment_profile(
                connection, request.apartmentId
            )
            has_report_documents = report_documents_exist(
                connection, request.apartmentId
            )
            logger.info(
                "Chatbot report documents exist: %s",
                has_report_documents,
            )
            return profile, has_report_documents
        except ChatbotAnswerError:
            raise
        except Exception as exc:
            raise ChatbotAnswerError("RAG_DB_FAILED", str(exc)) from exc
        finally:
            if connection is not None:
                connection.close()

    def _retrieve(self, request: ChatbotAnswerRequest) -> list[ReportChunkHit]:
        try:
            query_vector = self.embedder.encode_query(request.question)
        except Exception as exc:
            raise ChatbotAnswerError("EMBEDDING_FAILED", str(exc)) from exc

        connection = None
        try:
            connection = self.connection_factory()
            hits = search_report_documents(
                connection,
                request.apartmentId,
                query_vector,
                self.settings.top_k,
            )
            return hits
        except ChatbotAnswerError:
            raise
        except Exception as exc:
            raise ChatbotAnswerError("RAG_DB_FAILED", str(exc)) from exc
        finally:
            if connection is not None:
                connection.close()

    async def _generate(
        self,
        question: str,
        profile: ApartmentProfile | None,
        hits: Sequence[ReportChunkHit],
        web_results: Sequence[WebSearchResult],
    ) -> LlmAnswerPayload:
        user_prompt = build_answer_prompt(
            question, profile, hits, web_results, today=current_kst_date()
        )
        try:
            raw = await self.provider.complete_json(
                ANSWER_SYSTEM_PROMPT, user_prompt
            )
        except LlmProviderError as exc:
            raise ChatbotAnswerError("PROVIDER_FAILED", str(exc)) from exc
        payload = self._validate_payload(raw)
        payload._generation = ChatbotGeneration(
            mode="LLM",
            provider=raw.provider if isinstance(raw, LlmJsonResult) else None,
            modelName=raw.model_name if isinstance(raw, LlmJsonResult) else None,
            modelVersion=raw.model_version if isinstance(raw, LlmJsonResult) else None,
            promptVersion=ANSWER_PROMPT_VERSION,
        )
        return payload

    def _validate_payload(self, raw: dict[str, Any]) -> LlmAnswerPayload:
        try:
            jsonschema.validate(instance=raw, schema=llm_answer_json_schema())
        except jsonschema.ValidationError as exc:
            raise ChatbotAnswerError(
                "SCHEMA_VALIDATION_FAILED",
                f"JSON Schema validation failed: {exc.message}",
            ) from exc

        try:
            return LlmAnswerPayload.model_validate(raw)
        except ValidationError as exc:
            raise ChatbotAnswerError(
                "SCHEMA_VALIDATION_FAILED",
                f"Pydantic validation failed: {exc}",
            ) from exc

    def _build_response(
        self,
        request: ChatbotAnswerRequest,
        profile: ApartmentProfile | None,
        hits: Sequence[ReportChunkHit],
        web_results: Sequence[WebSearchResult],
        payload: LlmAnswerPayload,
        top_similarity: float | None,
    ) -> ChatbotAnswerResponse:
        selected_numbers = _valid_unique_numbers(
            payload.usedSources, len(hits) + len(web_results)
        )
        report_hits = [
            hits[number - 1]
            for number in selected_numbers
            if number <= len(hits)
        ]
        web_sources = [
            web_results[number - len(hits) - 1]
            for number in selected_numbers
            if number > len(hits)
        ]

        if report_hits:
            if web_sources:
                logger.warning(
                    "혼합 인용을 REPORT로 정규화했습니다. report=%d web=%d",
                    len(report_hits),
                    len(web_sources),
                )
            title = self._report_title(request, profile)
            return ChatbotAnswerResponse(
                basisType=REPORT_BASIS_TYPE,
                basisLabel=REPORT_BASIS_LABEL,
                answer=payload.answer,
                generation=payload._generation,
                sources=_to_sources(report_hits, title),
                topSimilarity=top_similarity,
                fallbackToWeb=False,
            )

        if web_sources:
            return ChatbotAnswerResponse(
                basisType=WEB_BASIS_TYPE,
                basisLabel=WEB_BASIS_LABEL,
                answer=payload.answer,
                generation=payload._generation,
                sources=[_to_web_source(result) for result in web_sources],
                topSimilarity=top_similarity,
                fallbackToWeb=False,
            )

        if _valid_unique_profile_fields(payload.usedProfile, profile):
            _trace().profile_used = True
        return ChatbotAnswerResponse(
            basisType=NONE_BASIS_TYPE,
            basisLabel=None,
            answer=payload.answer,
            generation=payload._generation,
            sources=[],
            topSimilarity=top_similarity,
            fallbackToWeb=False,
        )

    def _report_title(
        self,
        request: ChatbotAnswerRequest,
        profile: ApartmentProfile | None,
    ) -> str:
        name = profile.name if profile is not None else request.apartmentName
        return f"{name} 임장 리포트" if name else "임장 리포트"

    def _insufficient_evidence(
        self, top_similarity: float | None
    ) -> ChatbotAnswerResponse:
        return ChatbotAnswerResponse(
            basisType=NONE_BASIS_TYPE,
            basisLabel=None,
            answer=INSUFFICIENT_EVIDENCE_ANSWER,
            generation=ChatbotGeneration(mode="STATIC"),
            sources=[],
            topSimilarity=top_similarity,
            fallbackToWeb=False,
        )


WEB_SEARCH_TIMEOUT = "WEB_SEARCH_TIMEOUT"
WEB_SEARCH_UNAVAILABLE = "WEB_SEARCH_UNAVAILABLE"


def _finish(
    response: ChatbotAnswerResponse, trace: _AnswerTrace
) -> ChatbotAnswerResponse:
    """Attach lookup outcomes and refuse to call an outage "no evidence".

    A ``NONE`` answer that cites nothing and used no apartment profile only says
    "we found nothing". When the web lookup itself failed we do not know that,
    so it becomes a retryable failure (Spring stores FAILED, evidenceStatus
    UPSTREAM_ERROR) instead of a misleading NO_EVIDENCE answer. Grounded or
    profile-based answers are kept; the failed lookup is listed in retrievals.
    """
    web = trace.web_status()
    if (
        response.basisType == NONE_BASIS_TYPE
        and not response.sources
        and not trace.profile_used
        and web in WebSearchStatus.FAILURES
    ):
        code = WEB_SEARCH_TIMEOUT if web == WebSearchStatus.TIMEOUT else WEB_SEARCH_UNAVAILABLE
        raise ChatbotAnswerError(code, f"web search {web.lower()} and no other evidence")
    retrievals = trace.retrievals()
    if any(item.status in WebSearchStatus.FAILURES for item in retrievals):
        logger.warning(
            "Chatbot answer kept with a failed lookup: %s",
            ",".join(f"{item.kind}={item.status}" for item in retrievals),
        )
    return response.model_copy(update={"retrievals": retrievals})


def _valid_unique_numbers(numbers: Sequence[int], maximum: int) -> list[int]:
    seen: set[int] = set()
    valid: list[int] = []
    for number in numbers:
        if number < 1 or number > maximum or number in seen:
            continue
        seen.add(number)
        valid.append(number)
    return valid


def _valid_unique_profile_fields(
    fields: Sequence[str], profile: ApartmentProfile | None
) -> list[str]:
    if profile is None:
        return []

    allowed = (
        "address",
        "district_name",
        "dong_name",
        "household_count",
        "completion_year_month",
        "parking_space_count",
    )
    seen: set[str] = set()
    valid: list[str] = []
    for field in fields:
        if field not in allowed or field in seen:
            continue
        value = getattr(profile, field)
        if value is None or (isinstance(value, str) and not value.strip()):
            continue
        seen.add(field)
        valid.append(field)
    return valid


def _to_sources(
    hits: Sequence[ReportChunkHit],
    title: str,
) -> list[ChatbotAnswerSource]:
    """One citation per report, keeping the first selected chunk of each."""
    seen: set[int] = set()
    sources: list[ChatbotAnswerSource] = []
    for hit in hits:
        if hit.source_id in seen:
            continue
        seen.add(hit.source_id)
        sources.append(
            ChatbotAnswerSource(
                sourceType=REPORT_BASIS_TYPE,
                sourceId=hit.source_id,
                reportId=hit.source_id,
                title=title,
                sectionLabel=None,
                url=None,
                sourceAt=(
                    None if hit.source_at is None else hit.source_at.isoformat()
                ),
            )
        )
    return sources


def _to_web_source(result: WebSearchResult) -> ChatbotAnswerSource:
    return ChatbotAnswerSource(
        sourceType=WEB_BASIS_TYPE,
        sourceId=None,
        reportId=None,
        title=result.title,
        sectionLabel=None,
        url=result.url,
        # Basis time only: an unknown publish date stays null instead of
        # pretending the retrieval time is the data date (BE-001).
        sourceAt=(
            None if result.published_at is None else result.published_at.isoformat()
        ),
    )


def _filter_web_results(
    results: Sequence[WebSearchResult],
    apartment_name: str | None,
    district_name: str | None,
    dong_name: str | None,
) -> list[WebSearchResult]:
    keywords = [
        normalized
        for value in (apartment_name, district_name, dong_name)
        if (normalized := _compact(value))
    ]
    if not keywords:
        return []
    return [
        result
        for result in results
        if any(
            keyword in _compact(f"{result.title} {result.snippet}")
            for keyword in keywords
        )
    ]


def _filter_web_results_by_age(
    results: Sequence[WebSearchResult],
    max_age_days: int,
    now: datetime | None = None,
) -> list[WebSearchResult]:
    reference = now or datetime.now(timezone.utc)
    if reference.tzinfo is None:
        reference = reference.replace(tzinfo=timezone.utc)
    else:
        reference = reference.astimezone(timezone.utc)
    cutoff = reference - timedelta(days=max_age_days)

    filtered: list[WebSearchResult] = []
    for result in results:
        published_at = result.published_at
        if published_at is None:
            filtered.append(result)
            continue
        if published_at.tzinfo is None:
            published_at = published_at.replace(tzinfo=timezone.utc)
        else:
            published_at = published_at.astimezone(timezone.utc)
        if published_at >= cutoff:
            filtered.append(result)
    return filtered


_KST = timezone(timedelta(hours=9))
_TRANSACTION_STALE_DAYS = 7
_TRANSACTION_DISCLAIMER = (
    "실거래가는 신고된 과거 거래 금액이며 현재 호가·시세나 담보 평가액이 아닙니다."
)


def _months_ago(today: date, months: int) -> date:
    index = today.year * 12 + (today.month - 1) - months
    year, month0 = divmod(index, 12)
    month = month0 + 1
    day = min(today.day, calendar.monthrange(year, month)[1])
    return date(year, month, day)


def _won(price_man: int) -> str:
    eok, man = divmod(price_man, 10000)
    if eok and man:
        return f"{eok}억 {man:,}만원"
    if eok:
        return f"{eok}억원"
    return f"{man:,}만원"


def _area_text(area: Decimal) -> str:
    """84.9700 → 84.97, 85.00 → 85 (detail screen chip format)."""
    return format(area.normalize(), "f")


def build_transaction_response(
    apartment_name: str | None,
    query: TransactionQuery,
    filter_: TransactionCondition,
    summary: TransactionSummary,
    now: datetime,
) -> ChatbotAnswerResponse:
    condition = (
        f"최근 {query.period_months}개월"
        f"({filter_.from_date.isoformat()} 이후)"
    )
    if filter_.exclusive_area is not None:
        condition += f" · 전용 {_area_text(filter_.exclusive_area)}㎡"
    elif query.area_label:
        condition += f" · {query.area_label}"
    if summary.count == 0:
        return ChatbotAnswerResponse(
            basisType=NONE_BASIS_TYPE,
            basisLabel=None,
            answer=(
                f"조건({condition})에 맞는 실거래 내역이 없습니다. "
                "면적이나 기간을 바꿔 다시 질문해 주세요."
            ),
            sources=[],
            generation=ChatbotGeneration(mode="TRANSACTION"),
            topSimilarity=None,
            fallbackToWeb=False,
        )
    label = apartment_name or "이 단지"
    latest = (
        f"보유 데이터 중 가장 최근 거래일은 "
        f"{summary.latest_deal_date.isoformat()}"
    )
    if summary.min_price is None:
        # Rows without a reported price still count; no price is made up.
        price_line = f"{latest}이고, 신고 금액이 있는 거래는 없습니다."
    else:
        price_line = (
            f"{latest}이고, 거래가는 최저 {_won(summary.min_price)}, "
            f"최고 {_won(summary.max_price)}, "
            f"평균 {_won(summary.avg_price)}입니다."
        )
    lines = [
        f"{label}의 {condition} 실거래는 {summary.count}건입니다.",
        price_line,
    ]
    collected = summary.collected_at
    if collected is not None:
        if collected.tzinfo is None:
            collected = collected.replace(tzinfo=timezone.utc)
        if now - collected > timedelta(days=_TRANSACTION_STALE_DAYS):
            lines.append(
                f"수집 기준 시점이 {collected.date().isoformat()}로 "
                "오래되어 최근 거래가 반영되지 않았을 수 있습니다."
            )
    lines.append(_TRANSACTION_DISCLAIMER)
    return ChatbotAnswerResponse(
        basisType=PUBLIC_DATA_BASIS_TYPE,
        basisLabel=PUBLIC_DATA_BASIS_LABEL,
        answer=" ".join(lines),
        generation=ChatbotGeneration(mode="TRANSACTION"),
        sources=[
            ChatbotAnswerSource(
                sourceType=TRANSACTION_SOURCE_TYPE,
                sourceId=None,
                reportId=None,
                title=f"{label} 실거래가 ({condition}, {summary.count}건)",
                sectionLabel=condition,
                url=None,
                sourceAt=summary.latest_deal_date.isoformat(),
                transactionFilter=TransactionFilter(
                    exclusiveArea=(
                        None
                        if filter_.exclusive_area is None
                        else float(filter_.exclusive_area)
                    ),
                    fromDate=filter_.from_date.isoformat(),
                ),
            )
        ],
        topSimilarity=None,
        fallbackToWeb=False,
    )


def _compact(value: str | None) -> str:
    if value is None:
        return ""
    return "".join(strip_html(value).split()).casefold()
