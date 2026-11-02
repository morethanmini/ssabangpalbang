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
        observation_ids = {item.observationId for item in request.observations}
        candidate_ids = {item.checklistItemId for item in request.candidates}
        used_items: set[int] = set()
        accepted: list[SuggestionItem] = []
        dropped = 0
        for item in items:
            observation_text = item["observationText"].strip()
            reason = item["reason"].strip()
            if (
                item["observationId"] not in observation_ids
                or item["checklistItemId"] not in candidate_ids
                or item["checklistItemId"] in used_items
                or not observation_text
                or not reason
                or len(accepted) >= MAX_SUGGESTIONS
            ):
                dropped += 1
                continue
            used_items.add(item["checklistItemId"])
            accepted.append(
                SuggestionItem(
                    observationId=item["observationId"],
                    checklistItemId=item["checklistItemId"],
                    observationText=observation_text[:MAX_OBSERVATION_TEXT],
                    reason=reason[:MAX_REASON],
                    uncertainty=item["uncertainty"],
                )
            )
        if dropped:
            logger.info(
                "Photo item suggestions dropped count=%s kept=%s", dropped, len(accepted)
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
