"""FE-013 report generation trace: model/prompt metadata travels beside the result."""

from __future__ import annotations

import pytest
from pydantic import ValidationError

from app.prompts.report_generation import REPORT_PROMPT_VERSION
from app.providers.llm_provider import FakeLlmProvider, LlmJsonResult
from app.schemas.report_backend_http import CompleteHttpRequest
from app.schemas.report_generation import ReportGeneration
from app.services.report_generation import ReportGenerationService
from tests.fixtures.report_generation.builders import (
    build_normalized_input,
    sample_llm_draft,
)
from tests.fixtures.report_worker.builders import (
    claimed_generation,
    sample_evidence_result,
    sufficient_normalized,
)


@pytest.mark.asyncio
async def test_llm_report_records_provider_model_and_prompt_version() -> None:
    draft = sample_llm_draft(
        category_summaries=[
            {"category": "교통", "summary": "교통 요약", "sourceIndexes": [0]},
            {"category": "소음", "summary": "소음 요약", "sourceIndexes": [1]},
        ],
    )
    raw = LlmJsonResult(draft, provider="gms-gemini", model="alias", version="resolved-1")
    result = await ReportGenerationService(FakeLlmProvider(payload=raw)).generate_report(
        build_normalized_input()
    )

    assert result._generation == ReportGeneration(
        mode="LLM",
        provider="gms-gemini",
        modelName="alias",
        modelVersion="resolved-1",
        promptVersion=REPORT_PROMPT_VERSION,
    )
    assert REPORT_PROMPT_VERSION.startswith("sha256-")
    assert "generation" not in result.model_dump()


@pytest.mark.asyncio
async def test_insufficient_report_is_static_without_model() -> None:
    result = await ReportGenerationService(
        FakeLlmProvider(payload=sample_llm_draft())
    ).generate_report(build_normalized_input(sources=[]))

    assert result._generation == ReportGeneration(mode="STATIC")


def test_static_generation_cannot_claim_model() -> None:
    with pytest.raises(ValidationError):
        ReportGeneration(mode="STATIC", modelName="alias")


def test_complete_request_sends_generation_beside_result() -> None:
    body = CompleteHttpRequest(
        processingToken="tok",
        processingAttempt=1,
        generationResult=claimed_generation(sufficient_normalized()),
        evidenceResult=sample_evidence_result(),
        generation=ReportGeneration(mode="LLM", promptVersion="sha256-x"),
    ).model_dump(mode="json")

    assert body["generation"]["promptVersion"] == "sha256-x"
    assert "generation" not in body["generationResult"]
