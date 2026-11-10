"""AI-006: 사용자가 확정해 적용한 사진 관찰문을 리포트 근거로 다루는 규칙."""

from __future__ import annotations

import copy
import json
from pathlib import Path

import pytest
from pydantic import ValidationError

from app.schemas.report_input import (
    NormalizedReportInput,
    ReportNormalizationSource,
)
from app.services.report_evidence import collect_usable_evidence_sources
from app.services.report_generation import collect_usable_sources
from app.services.report_input_normalizer import normalize_report_input

CONTRACT_ROOT = Path(__file__).resolve().parents[2] / "contracts" / "ai-004"
SOURCE_FIXTURE = CONTRACT_ROOT / "report_normalization_photo_observation_source.json"
EXPECTED_FIXTURE = CONTRACT_ROOT / "report_normalization_photo_observation_expected.json"
CANONICAL_SOURCE = CONTRACT_ROOT / "report_normalization_source.json"


def _payload() -> dict:
    return json.loads(SOURCE_FIXTURE.read_text(encoding="utf-8"))


def _normalize(payload: dict) -> NormalizedReportInput:
    return normalize_report_input(ReportNormalizationSource.model_validate(payload))


def _same_category(payload: dict) -> dict:
    """사진 관찰을 적용한 두 항목(501 교통, 503 단지환경)을 같은 category로 맞춘다."""
    changed = copy.deepcopy(payload)
    for item in changed["checklistItems"]:
        if item["checklistItemId"] == 503:
            item["category"] = "교통"
    return changed


def test_photo_observation_fixture_matches_expected_contract() -> None:
    expected = NormalizedReportInput.model_validate_json(
        EXPECTED_FIXTURE.read_text(encoding="utf-8")
    )

    actual = _normalize(_payload())

    assert actual.model_dump(mode="json") == expected.model_dump(mode="json")


def test_only_applied_text_keeps_photo_observation_origin_without_ai_original() -> None:
    actual = _normalize(_payload())

    observed = {
        source.sourceId: source.photoObservation
        for source in actual.sources
        if getattr(source, "photoObservation", None) is not None
    }
    assert set(observed) == {251, 253, 255}
    assert observed[251].draftId == 31
    assert observed[251].observationId == "obs-1"
    assert observed[255].observationId is None
    # 정규화 결과에는 AI 관찰 원문·추천 버전·사진 파일을 싣지 않는다(출처 묶기용 키만).
    assert set(observed[251].model_dump()) == {"draftId", "observationId", "userEdited"}
    memo = next(source for source in actual.sources if source.sourceId == 201)
    assert memo.photoObservation is None


def test_input_without_photo_observation_stays_valid() -> None:
    source = ReportNormalizationSource.model_validate_json(
        CANONICAL_SOURCE.read_text(encoding="utf-8")
    )

    assert all(record.photoObservation is None for record in source.fieldRecords)


def test_stt_must_not_carry_photo_observation() -> None:
    payload = _payload()
    stt = next(record for record in payload["fieldRecords"] if record["sourceType"] == "STT")
    stt["photoObservation"] = {"draftId": 31, "observationId": "obs-1"}

    with pytest.raises(ValidationError):
        ReportNormalizationSource.model_validate(payload)


def test_unknown_photo_observation_field_is_rejected() -> None:
    payload = _payload()
    record = next(record for record in payload["fieldRecords"] if record["sourceId"] == 251)
    record["photoObservation"]["observationText"] = "AI 원문"

    with pytest.raises(ValidationError):
        ReportNormalizationSource.model_validate(payload)


def test_generation_marks_photo_observation_and_keeps_one_per_category() -> None:
    different_category = collect_usable_sources(_normalize(_payload()))
    same_category = collect_usable_sources(_normalize(_same_category(_payload())))

    def ids(usable) -> list[int]:
        return [item.source_id for item in usable]

    # 교통·단지환경으로 다르면 같은 관찰이라도 각 category의 근거다.
    assert {251, 253} <= set(ids(different_category))
    # 같은 category면 한 번만(먼저 나온 기록) 쓴다.
    assert len({251, 253} & set(ids(same_category))) == 1
    assert len(same_category) == len(different_category) - 1
    # 메모·직접 고른 항목은 그대로 남는다.
    assert {201, 255} <= set(ids(same_category))

    marked = {item.source_id: item.photo_observation for item in different_category}
    assert marked[251] == {"origin": "PHOTO_OBSERVATION", "userEdited": False}
    assert marked[255] == {"origin": "PHOTO_OBSERVATION"}
    assert marked[201] is None


def test_evidence_linking_uses_same_photo_observation_rule() -> None:
    same_category = collect_usable_evidence_sources(_normalize(_same_category(_payload())))
    generation = collect_usable_sources(_normalize(_same_category(_payload())))

    assert [item.source_id for item in same_category] == [
        item.source_id for item in generation
    ]
    assert [item.index for item in same_category] == list(range(len(same_category)))
