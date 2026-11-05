"""AI-005: link photo observations to the server's checklist candidates.

The model only proposes links. Anything outside the request (unknown ids,
duplicates, oversize text) is dropped here as well as on the server, so a
loose answer shrinks the suggestion list instead of failing the job.
"""

from __future__ import annotations

import logging
from typing import Any

import jsonschema

from app.prompts.photo_item_suggestion import (
    PROMPT_VERSION,
    RESPONSE_SCHEMA,
    SYSTEM_PROMPT,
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

# Contract limits (docs/contracts/be-076-photo-draft-apply-DRAFT.md section 4).
MAX_SUGGESTIONS = 50
MAX_OBSERVATION_TEXT = 2000
MAX_REASON = 500
MAX_META = 100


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


class PhotoItemSuggestionService:
    def __init__(self, provider: LlmProvider) -> None:
        self._provider = provider

    async def suggest(self, request: ItemSuggestionJobRequest) -> SuggestionPayload:
        if not request.candidates:
            return self._payload([], model=None)
        try:
            raw = await self._provider.complete_json(
                SYSTEM_PROMPT, build_user_prompt(request)
            )
        except LlmProviderError as exc:
            raise PhotoItemSuggestionError(
                "PHOTO_SUGGESTION_PROVIDER_FAILED", str(exc)[:500], retryable=True
            ) from exc

        try:
            jsonschema.validate(instance=raw, schema=_VALIDATION_SCHEMA)
        except jsonschema.ValidationError as exc:
            raise PhotoItemSuggestionError(
                "PHOTO_SUGGESTION_INVALID_RESPONSE",
                f"Suggestion response failed schema validation: {exc.message}"[:500],
                retryable=True,
            ) from exc

        model = raw.model_name if isinstance(raw, LlmJsonResult) else None
        return self._payload(self._accepted(raw["suggestions"], request), model=model)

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
    def _payload(items: list[SuggestionItem], *, model: str | None) -> SuggestionPayload:
        return SuggestionPayload(
            state="SUCCEEDED",
            suggestions=items,
            meta=AnalysisMeta(
                model=model[:MAX_META] if model else None,
                promptVersion=PROMPT_VERSION,
            ),
        )
