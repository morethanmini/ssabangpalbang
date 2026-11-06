"""AI-005: link photo observations to the server's checklist candidates.

Two stages:
1. The member's own checklist (candidates), as before.
2. Only for schemaVersion 3 (contract section 4-2): observations that no checklist item
   took are tried against the full catalog (up to 300 items). Those suggestions carry
   itemCode and inChecklist=false so the app can offer "add and record".

The model only proposes links. Anything outside the request (unknown ids,
duplicates, oversize text) is dropped here as well as on the server, so a
loose answer shrinks the suggestion list instead of failing the job.
"""

from __future__ import annotations

import asyncio
import logging
import time
from typing import Any

import jsonschema

from app.prompts.photo_item_suggestion import (
    CATALOG_PROMPT_VERSION,
    CATALOG_RESPONSE_SCHEMA,
    CATALOG_SYSTEM_PROMPT,
    PROMPT_VERSION,
    RESPONSE_SCHEMA,
    SYSTEM_PROMPT,
    build_catalog_user_prompt,
    build_user_prompt,
)
from app.providers.llm_provider import (
    LlmJsonResult,
    LlmProvider,
    LlmProviderError,
    to_openai_json_schema,
)
from app.schemas.photo_job import (
    AnalysisMeta,
    ItemSuggestionJobRequest,
    SuggestionItem,
    SuggestionPayload,
)

logger = logging.getLogger(__name__)

# Strict JSON Schema (no extra keys) for checking whatever the provider returned.
_VALIDATION_SCHEMA = to_openai_json_schema(RESPONSE_SCHEMA)
_CATALOG_VALIDATION_SCHEMA = to_openai_json_schema(CATALOG_RESPONSE_SCHEMA)

# Contract limits (docs/contracts/be-076-photo-draft-apply-DRAFT.md section 4).
MAX_SUGGESTIONS = 50
MAX_OBSERVATION_TEXT = 2000
MAX_REASON = 500
MAX_META = 100

# Catalog suggestions become new checklist items, so keep them few (see CATALOG_SYSTEM_PROMPT).
MAX_CATALOG_SUGGESTIONS = 3


# Words written in the photo (signs, notices) reach the observation inside quotes, e.g.
# "안내문에 '격주 화요일 소독'이라고 붙어 있음". Opening quote -> closing quote.
_QUOTE_PAIRS = {"'": "'", '"': '"', "‘": "’", "“": "”", "「": "」", "『": "』"}
_UNCERTAINTY_ORDER = {"LOW": 0, "MEDIUM": 1, "HIGH": 2}


def _squash(text: str) -> str:
    return " ".join(text.split())


def _quoted_spans(text: str) -> list[tuple[int, int]]:
    """(start, end) of the text between each pair of quotes. An unclosed quote ends the scan."""
    spans: list[tuple[int, int]] = []
    index = 0
    while index < len(text):
        closing = _QUOTE_PAIRS.get(text[index])
        if closing is None:
            index += 1
            continue
        end = text.find(closing, index + 1)
        if end == -1:
            break
        spans.append((index + 1, end))
        index = end + 1
    return spans


def _ground(quoted: str, observation: str) -> tuple[str, bool, str]:
    """
    Decide what text a suggestion may show and whether it rests on words written in the photo.

    Returns (text, uses_written_words, outcome). The model may only quote the observation; a
    paraphrase or invented text becomes the whole observation ("REPLACED"). A quote taken only
    from inside quotation marks would show a sign's words as if they were a fact, so it also
    becomes the whole observation, which keeps "...라고 적혀 있음" around it ("QUOTED_ONLY").
    """
    part = _squash(quoted)
    source = _squash(observation)
    spans = _quoted_spans(source)
    if not part or part not in source:
        return observation.strip(), bool(spans), "REPLACED"

    touches_quote = False
    start = source.find(part)
    while start != -1:
        end = start + len(part)
        inside = any(low <= start and end <= high for low, high in spans)
        if not inside:
            touches_quote = any(start < high and low < end for low, high in spans)
            return quoted, touches_quote, "KEPT"
        start = source.find(part, start + 1)
    return observation.strip(), True, "QUOTED_ONLY"


def _at_least_medium(uncertainty: str) -> str:
    return uncertainty if _UNCERTAINTY_ORDER[uncertainty] >= 1 else "MEDIUM"


class PhotoItemSuggestionError(Exception):
    """Technical failure; the job is reported as FAILED and the draft stays usable."""

    def __init__(self, code: str, message: str, *, retryable: bool) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.retryable = retryable


def _elapsed_ms(started: float) -> int:
    return int((time.monotonic() - started) * 1000)


class PhotoItemSuggestionService:
    """
    catalog_provider must be built with CATALOG_RESPONSE_SCHEMA (the schema is fixed per
    provider). Without it, catalogCandidates are ignored and only stage 1 runs.
    catalog_timeout_seconds bounds stage 2 so a slow catalog call cannot lose stage 1.
    total_timeout_seconds is the job's own limit (the worker cancels the whole call at it):
    stage 2 also stops TOTAL_MARGIN_SECONDS before it, and is skipped when no time is left,
    so a slow stage 1 still gets reported.
    """

    TOTAL_MARGIN_SECONDS = 1.0

    def __init__(
        self,
        provider: LlmProvider,
        catalog_provider: LlmProvider | None = None,
        *,
        catalog_timeout_seconds: float | None = None,
        total_timeout_seconds: float | None = None,
    ) -> None:
        for name, value in (
            ("catalog_timeout_seconds", catalog_timeout_seconds),
            ("total_timeout_seconds", total_timeout_seconds),
        ):
            if value is not None and value <= 0:
                raise ValueError(f"{name} must be positive")
        self._provider = provider
        self._catalog_provider = catalog_provider
        self._catalog_timeout_seconds = catalog_timeout_seconds
        self._total_timeout_seconds = total_timeout_seconds

    async def suggest(self, request: ItemSuggestionJobRequest) -> SuggestionPayload:
        started = time.monotonic()
        checklist_items: list[SuggestionItem] = []
        model: str | None = None
        checklist_ms: int | None = None
        if request.candidates:
            raw = await self._complete(
                self._provider, SYSTEM_PROMPT, build_user_prompt(request), _VALIDATION_SCHEMA
            )
            model = _model_of(raw)
            checklist_items = self._accepted(raw["suggestions"], request)
            checklist_ms = _elapsed_ms(started)

        catalog = await self._suggest_from_catalog(
            request,
            checklist_items,
            checklist_ran=bool(request.candidates),
            time_limit=self._catalog_time_limit(started),
        )
        if model is None:
            model = catalog.model

        items = checklist_items + catalog.items
        if request.catalog_mode:
            items = [
                item.model_copy(update={"inChecklist": item.checklistItemId is not None})
                for item in items
            ]
        logger.info(
            "Photo item suggestion timing draftId=%s checklist_ms=%s catalog_ms=%s "
            "total_ms=%s candidates=%s catalog_candidates=%s catalog_sent=%s "
            "remaining_observations=%s checklist_kept=%s catalog_kept=%s catalog_skip=%s",
            request.draftId,
            checklist_ms,
            catalog.elapsed_ms,
            _elapsed_ms(started),
            len(request.candidates),
            len(request.catalogCandidates),
            catalog.sent,
            catalog.remaining_observations,
            len(checklist_items),
            len(catalog.items),
            catalog.skip_reason,
        )
        prompt_version = (
            f"{PROMPT_VERSION}+{CATALOG_PROMPT_VERSION}" if catalog.ran else PROMPT_VERSION
        )
        return self._payload(items, model=model, prompt_version=prompt_version)

    def _catalog_time_limit(self, started: float) -> float | None:
        """Seconds stage 2 may use: its own share, cut to what the job limit leaves."""
        limit = self._catalog_timeout_seconds
        if self._total_timeout_seconds is not None:
            left = (
                self._total_timeout_seconds
                - (time.monotonic() - started)
                - self.TOTAL_MARGIN_SECONDS
            )
            limit = left if limit is None else min(limit, left)
        return limit

    async def _complete(
        self,
        provider: LlmProvider,
        system_prompt: str,
        user_prompt: str,
        validation_schema: dict[str, Any],
    ) -> Any:
        try:
            raw = await provider.complete_json(system_prompt, user_prompt)
        except LlmProviderError as exc:
            raise PhotoItemSuggestionError(
                "PHOTO_SUGGESTION_PROVIDER_FAILED", str(exc)[:500], retryable=True
            ) from exc

        try:
            jsonschema.validate(instance=raw, schema=validation_schema)
        except jsonschema.ValidationError as exc:
            raise PhotoItemSuggestionError(
                "PHOTO_SUGGESTION_INVALID_RESPONSE",
                f"Suggestion response failed schema validation: {exc.message}"[:500],
                retryable=True,
            ) from exc
        return raw

    async def _suggest_from_catalog(
        self,
        request: ItemSuggestionJobRequest,
        checklist_items: list[SuggestionItem],
        *,
        checklist_ran: bool,
        time_limit: float | None = None,
    ) -> "_CatalogOutcome":
        if not request.catalog_mode:
            return _CatalogOutcome.skipped("NOT_REQUESTED")
        if self._catalog_provider is None:
            logger.warning("Catalog candidates sent but no catalog provider is configured")
            return _CatalogOutcome.skipped("NO_PROVIDER")

        used = {item.observationId for item in checklist_items}
        remaining = [o for o in request.observations if o.observationId not in used]
        if not remaining:
            return _CatalogOutcome.skipped("ALL_OBSERVATIONS_MATCHED")

        # The server already leaves out titles the member has (section 4-2); this is only
        # a backup with the same rule as the add-item API (same title = same item).
        my_questions = [item.question for item in request.candidates]
        mine = {_squash(question) for question in my_questions}
        catalog = [c for c in request.catalogCandidates if _squash(c.question) not in mine]
        if not catalog:
            return _CatalogOutcome.skipped("CATALOG_ALL_IN_CHECKLIST", remaining=len(remaining))
        if time_limit is not None and time_limit <= 0:
            if not checklist_ran:
                raise PhotoItemSuggestionError(
                    "PHOTO_SUGGESTION_TIMEOUT",
                    "No time left for catalog item suggestion",
                    retryable=True,
                )
            logger.warning(
                "No time left for catalog item suggestion; keeping checklist suggestions "
                "draftId=%s",
                request.draftId,
            )
            return _CatalogOutcome.skipped("NO_TIME_LEFT", remaining=len(remaining))

        prompt = build_catalog_user_prompt(
            [{"observationId": o.observationId, "text": o.text} for o in remaining],
            [
                {"itemCode": c.itemCode, "category": c.category, "question": c.question}
                for c in catalog
            ],
            my_questions,
        )
        started = time.monotonic()
        try:
            call = self._complete(
                self._catalog_provider,
                CATALOG_SYSTEM_PROMPT,
                prompt,
                _CATALOG_VALIDATION_SCHEMA,
            )
            if time_limit is None:
                raw = await call
            else:
                raw = await asyncio.wait_for(call, timeout=time_limit)
        except (PhotoItemSuggestionError, asyncio.TimeoutError) as exc:
            if not checklist_ran:
                # Nothing else to return: fail (retryable) like a single-stage call.
                if isinstance(exc, PhotoItemSuggestionError):
                    raise
                raise PhotoItemSuggestionError(
                    "PHOTO_SUGGESTION_TIMEOUT",
                    "Catalog item suggestion exceeded its time limit",
                    retryable=True,
                ) from exc
            # Stage 1 already has an answer: keep it rather than fail the whole job.
            code = exc.code if isinstance(exc, PhotoItemSuggestionError) else "TIMEOUT"
            logger.warning(
                "Catalog item suggestion failed; keeping checklist suggestions "
                "draftId=%s code=%s elapsed_ms=%s",
                request.draftId,
                code,
                _elapsed_ms(started),
            )
            return _CatalogOutcome.skipped(
                f"FAILED_{code}",
                remaining=len(remaining),
                sent=len(catalog),
                elapsed_ms=_elapsed_ms(started),
            )

        limit = min(MAX_CATALOG_SUGGESTIONS, MAX_SUGGESTIONS - len(checklist_items))
        items = self._accepted_catalog(raw["suggestions"], remaining, catalog, limit)
        return _CatalogOutcome(
            items=items,
            ran=True,
            model=_model_of(raw),
            sent=len(catalog),
            remaining_observations=len(remaining),
            elapsed_ms=_elapsed_ms(started),
            skip_reason=None,
        )

    @staticmethod
    def _accepted(
        items: list[dict[str, Any]], request: ItemSuggestionJobRequest
    ) -> list[SuggestionItem]:
        observation_texts = {item.observationId: item.text for item in request.observations}
        candidate_ids = {item.checklistItemId for item in request.candidates}
        used_items: set[int] = set()
        accepted: list[SuggestionItem] = []
        dropped = 0
        replaced = 0
        quoted_only = 0
        for item in items:
            observation_text = item["observationText"].strip()
            reason = item["reason"].strip()
            if (
                item["observationId"] not in observation_texts
                or item["checklistItemId"] not in candidate_ids
                or item["checklistItemId"] in used_items
                or not observation_text
                or not reason
                or len(accepted) >= MAX_SUGGESTIONS
            ):
                dropped += 1
                continue
            observation_text, uses_written_words, outcome = _ground(
                observation_text, observation_texts[item["observationId"]]
            )
            replaced += outcome == "REPLACED"
            quoted_only += outcome == "QUOTED_ONLY"
            uncertainty = item["uncertainty"]
            if uses_written_words:
                # Words on a sign say what is claimed, not what was seen: never LOW.
                uncertainty = _at_least_medium(uncertainty)
            used_items.add(item["checklistItemId"])
            accepted.append(
                SuggestionItem(
                    observationId=item["observationId"],
                    checklistItemId=item["checklistItemId"],
                    observationText=observation_text[:MAX_OBSERVATION_TEXT],
                    reason=reason[:MAX_REASON],
                    uncertainty=uncertainty,
                )
            )
        if dropped:
            logger.info(
                "Photo item suggestions dropped count=%s kept=%s", dropped, len(accepted)
            )
        if replaced or quoted_only:
            logger.info(
                "Photo item suggestion text replaced by its observation "
                "not_quoted=%s quoted_words_only=%s",
                replaced,
                quoted_only,
            )
        return accepted

    @staticmethod
    def _accepted_catalog(
        items: list[dict[str, Any]],
        observations: list[Any],
        catalog: list[Any],
        limit: int,
    ) -> list[SuggestionItem]:
        """Stage 2 is stricter: one item per observation, no HIGH, at most `limit` items."""
        observation_texts = {item.observationId: item.text for item in observations}
        item_codes = {item.itemCode for item in catalog}
        used_codes: set[str] = set()
        used_observations: set[str] = set()
        accepted: list[SuggestionItem] = []
        dropped = 0
        too_unsure = 0
        for item in items:
            observation_text = item["observationText"].strip()
            reason = item["reason"].strip()
            if (
                item["observationId"] not in observation_texts
                or item["itemCode"] not in item_codes
                or item["itemCode"] in used_codes
                or item["observationId"] in used_observations
                or not observation_text
                or not reason
                or len(accepted) >= limit
            ):
                dropped += 1
                continue
            if item["uncertainty"] == "HIGH":
                # A guess should not make the member add a new item.
                too_unsure += 1
                continue
            observation_text, uses_written_words, _ = _ground(
                observation_text, observation_texts[item["observationId"]]
            )
            uncertainty = item["uncertainty"]
            if uses_written_words:
                uncertainty = _at_least_medium(uncertainty)
            used_codes.add(item["itemCode"])
            used_observations.add(item["observationId"])
            accepted.append(
                SuggestionItem(
                    observationId=item["observationId"],
                    itemCode=item["itemCode"],
                    inChecklist=False,
                    observationText=observation_text[:MAX_OBSERVATION_TEXT],
                    reason=reason[:MAX_REASON],
                    uncertainty=uncertainty,
                )
            )
        if dropped or too_unsure:
            logger.info(
                "Catalog item suggestions dropped count=%s high=%s kept=%s",
                dropped,
                too_unsure,
                len(accepted),
            )
        return accepted

    @staticmethod
    def _payload(
        items: list[SuggestionItem], *, model: str | None, prompt_version: str
    ) -> SuggestionPayload:
        return SuggestionPayload(
            state="SUCCEEDED",
            suggestions=items,
            meta=AnalysisMeta(
                model=model[:MAX_META] if model else None,
                promptVersion=prompt_version,
            ),
        )


def _model_of(raw: Any) -> str | None:
    return raw.model_name if isinstance(raw, LlmJsonResult) else None


class _CatalogOutcome:
    def __init__(
        self,
        *,
        items: list[SuggestionItem],
        ran: bool,
        model: str | None,
        sent: int,
        remaining_observations: int,
        elapsed_ms: int | None,
        skip_reason: str | None,
    ) -> None:
        self.items = items
        self.ran = ran
        self.model = model
        self.sent = sent
        self.remaining_observations = remaining_observations
        self.elapsed_ms = elapsed_ms
        self.skip_reason = skip_reason

    @classmethod
    def skipped(
        cls,
        reason: str,
        *,
        remaining: int = 0,
        sent: int = 0,
        elapsed_ms: int | None = None,
    ) -> "_CatalogOutcome":
        return cls(
            items=[],
            ran=False,
            model=None,
            sent=sent,
            remaining_observations=remaining,
            elapsed_ms=elapsed_ms,
            skip_reason=reason,
        )
