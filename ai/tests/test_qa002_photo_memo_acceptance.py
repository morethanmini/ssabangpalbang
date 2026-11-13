"""QA-002: applied photo observations and memos through generation + evidence.

Providers are scripted. These tests check source/participant boundaries and
insufficient-data behavior, not an actual model's visual or semantic accuracy.
"""

import copy

import pytest

from app.exceptions.report_evidence import ReportEvidenceLinkError
from app.exceptions.report_generation import ReportGenerationError
from app.providers.llm_provider import FakeLlmProvider
from app.schemas.report_evidence import ClaimType, EvidenceLinkRequest, EvidenceRole
from app.services.report_evidence import ReportEvidenceLinkService
from app.services.report_generation import ReportGenerationService
from tests.fixtures.report_evidence.builders import auto_evidence_draft
from tests.fixtures.report_generation.builders import (
    build_normalized_input,
    build_opinion_candidate,
    sample_llm_draft,
)


def _photo_and_memo():
    checklist = [
        dict(checklistItemId=501 + i, participantRef=ref, category="보행",
             title="진입 경사로", subtitle=None, displayOrder=i + 1,
             fallback=False, completed=True, completedAt=None)
        for i, ref in enumerate(["P1", "P2"])
    ]
    sources = [
        dict(sourceId=201, participantRef="P1", checklistItemId=501,
             recordedAt="2026-07-20T14:20:00+09:00", sourceType="TEXT",
             semanticText="진입 경사로가 가팔라 이동에 주의가 필요합니다.",
             photoObservation=dict(draftId=31, observationId="obs-1", userEdited=True)),
        dict(sourceId=202, participantRef="P2", checklistItemId=502,
             recordedAt="2026-07-20T14:25:00+09:00", sourceType="TEXT",
             semanticText="진입 경사로가 완만해 이동이 편리합니다."),
    ]
    return build_normalized_input(checklist_items=checklist, sources=sources)


def _draft():
    return sample_llm_draft(
        title="진입 경사로 관찰 비교",
        summary="경사로에 대한 관찰이 달라 현장에서 다시 확인해야 합니다.",
        candidates=[
            build_opinion_candidate(participant_ref="P1", category="보행",
                opinion_type="CAUTION", label="진입 경사로", source_index=0,
                summary="가파른 경사로 이동에 주의가 필요합니다."),
            build_opinion_candidate(participant_ref="P2", category="보행",
                opinion_type="POSITIVE", label="진입 경사로", source_index=1,
                summary="완만한 경사로 이동이 편리합니다."),
        ],
        category_summaries=[dict(category="보행", summary="서로 다른 관찰이 있습니다.",
                                 sourceIndexes=[0, 1])],
        conflict_summaries=[],  # The service must supply its neutral conflict summary.
    )


async def _generate():
    normalized = _photo_and_memo()
    generated = await ReportGenerationService(FakeLlmProvider(_draft())).generate_report(normalized)
    return EvidenceLinkRequest(normalizedInput=normalized, generationResult=generated)


@pytest.mark.asyncio
async def test_conflicting_applied_photo_and_memo_keep_both_sides_and_original_sources():
    request = await _generate()
    conflict = request.generationResult.conflictingOpinions[0]
    assert conflict.positiveParticipantRefs == ["P2"]
    assert conflict.cautionParticipantRefs == ["P1"]
    linked = await ReportEvidenceLinkService(
        FakeLlmProvider(auto_evidence_draft(request))
    ).link_evidence(request)
    conflict_claim = next(c for c in linked.claims if c.claimType == ClaimType.CONFLICT)
    assert {(e.sourceId, e.participantRef, e.evidenceRole) for e in conflict_claim.evidences} == {
        (201, "P1", EvidenceRole.SUPPORT_CAUTION),
        (202, "P2", EvidenceRole.SUPPORT_POSITIVE),
    }


@pytest.mark.asyncio
async def test_photo_observation_cannot_be_attributed_to_the_memo_author():
    draft = _draft()
    draft["opinionCandidates"][0]["participantRef"] = "P2"
    with pytest.raises(ReportGenerationError) as error:
        await ReportGenerationService(FakeLlmProvider(draft)).generate_report(_photo_and_memo())
    assert error.value.code == "INVALID_REFERENCE"


@pytest.mark.asyncio
@pytest.mark.parametrize("bad_sides", [([0], [0]), ([0], [1]), ([1], [])])
async def test_conflict_cannot_lose_or_swap_photo_and_memo_evidence(bad_sides):
    request = await _generate()
    draft = copy.deepcopy(auto_evidence_draft(request))
    draft["conflictMappings"][0]["positiveSourceIndexes"] = bad_sides[0]
    draft["conflictMappings"][0]["cautionSourceIndexes"] = bad_sides[1]
    with pytest.raises(ReportEvidenceLinkError):
        await ReportEvidenceLinkService(FakeLlmProvider(draft)).link_evidence(request)


@pytest.mark.asyncio
async def test_raw_photo_without_applied_observation_is_insufficient_not_a_measurement():
    normalized = build_normalized_input(sources=[dict(
        sourceId=210, participantRef="P1", checklistItemId=501,
        recordedAt="2026-07-20T14:20:00+09:00", sourceType="PHOTO",
        photoMetadata=dict(fileId=31, contentType="image/jpeg", sizeBytes=100),
    )])
    provider = FakeLlmProvider()  # Calling it would raise, so no vision inference is hidden here.
    result = await ReportGenerationService(provider).generate_report(normalized)
    assert provider.last_user is None
    assert not result.topPositiveFeatures and not result.topCautionFeatures
    assert not result.conflictingOpinions
    assert all(not category.dataSufficient for category in result.categories)
