"""The real-model smoke script, run here with fake providers and the real catalog file."""

from __future__ import annotations

from pathlib import Path

import pytest

from app.evaluation import photo_catalog_suggestion_smoke as smoke
from app.providers.llm_provider import FakeLlmProvider
from app.services.photo_item_suggestion import PhotoItemSuggestionService

CATALOG_PATH = (
    Path(__file__).resolve().parents[2]
    / "backend/src/main/resources/data/checklist/ssabang_field_visit_checklist_raw_v3_300.json"
)

pytestmark = pytest.mark.skipif(not CATALOG_PATH.exists(), reason="backend catalog not checked out")


def _request():
    return smoke.build_request(smoke.load_catalog(CATALOG_PATH))


def _good_answers() -> tuple[FakeLlmProvider, FakeLlmProvider]:
    checklist = FakeLlmProvider(
        {
            "suggestions": [
                {
                    "observationId": "obs-1",
                    "checklistItemId": smoke.CHECKLIST_ID_BASE + smoke.CHECKLIST_CODES.index("EXT_009") + 1,
                    "observationText": "외벽 페인트가 군데군데 벗겨져 있고",
                    "reason": "외벽 도장 상태를 보여 줍니다.",
                    "uncertainty": "LOW",
                },
                {
                    "observationId": "obs-2",
                    "checklistItemId": smoke.CHECKLIST_ID_BASE + smoke.CHECKLIST_CODES.index("MGT_004") + 1,
                    "observationText": "분리수거장에 재활용 쓰레기가 넘쳐",
                    "reason": "쓰레기 처리 상태를 보여 줍니다.",
                    "uncertainty": "LOW",
                },
            ]
        }
    )
    catalog = FakeLlmProvider(
        {
            "suggestions": [
                {
                    "observationId": "obs-3",
                    "itemCode": "PRK_022",
                    "observationText": "지하주차장 통로 바닥에 물이 고여 있고",
                    "reason": "주차장 바닥 물고임을 보여 줍니다.",
                    "uncertainty": "LOW",
                },
                {
                    "observationId": "obs-4",
                    "itemCode": "COM_011",
                    "observationText": "게시판에 '승강기 정기점검 완료'라고 붙어 있음",
                    "reason": "적힌 점검 안내입니다.",
                    "uncertainty": "MEDIUM",
                },
            ]
        }
    )
    return checklist, catalog


def test_request_is_v3_with_25_checklist_items_and_the_rest_of_the_catalog() -> None:
    request = _request()

    assert request.schemaVersion == 3
    assert len(request.candidates) == 25
    # 300 items: 226 a photo can record, minus the 13 of those already in the checklist.
    assert len(request.catalogCandidates) == 213
    mine = {c.question for c in request.candidates}
    assert not any(c.question in mine for c in request.catalogCandidates)
    photo_codes = {
        item["itemCode"]
        for item in smoke.load_catalog(CATALOG_PATH)
        if "PHOTO" in item.get("evidenceTypes", [])
    }
    assert {c.itemCode for c in request.catalogCandidates} <= photo_codes
    assert len(request.observations) == len(smoke.CASES)


async def test_good_answers_pass_the_contract_and_the_expectations() -> None:
    request = _request()
    checklist, catalog = _good_answers()

    payload = await PhotoItemSuggestionService(checklist, catalog).suggest(request)

    assert smoke.contract_problems(payload, request) == []
    verdicts = {row[0]: row[3] for row in smoke.expectation_rows(payload)}
    assert set(verdicts.values()) == {"기대대로"}
    # obs-1 and obs-2 matched in stage 1, so stage 2 only saw the other four.
    import json

    sent = json.loads(catalog.last_user)
    assert [o["observationId"] for o in sent["observations"]] == ["obs-3", "obs-4", "obs-5", "obs-6"]


async def test_a_missed_expectation_is_flagged_for_review() -> None:
    request = _request()
    checklist, _ = _good_answers()

    payload = await PhotoItemSuggestionService(checklist, FakeLlmProvider({"suggestions": []})).suggest(
        request
    )

    verdicts = {row[0]: row[3] for row in smoke.expectation_rows(payload)}
    assert verdicts["obs-3"] == "확인 필요"
    assert verdicts["obs-1"] == "기대대로"


def test_dry_run_never_calls_the_model(monkeypatch, capsys) -> None:
    never = FakeLlmProvider(error=AssertionError("model must not be called"))
    monkeypatch.setattr(smoke, "_providers", lambda: (never, never))

    assert smoke.main(["--catalog", str(CATALOG_PATH)]) == 0

    out = capsys.readouterr().out
    assert "전체 목록 후보 213개" in out
    assert "--yes" in out
    assert never.last_user is None


def test_runs_are_capped_for_the_shared_quota() -> None:
    with pytest.raises(SystemExit):
        smoke.main(["--catalog", str(CATALOG_PATH), "--runs", "4", "--yes"])


def test_yes_runs_and_reports_contract_result(monkeypatch, capsys) -> None:
    checklist, catalog = _good_answers()
    checklist.is_configured = lambda: True  # type: ignore[method-assign]
    catalog.is_configured = lambda: True  # type: ignore[method-assign]
    monkeypatch.setattr(smoke, "_providers", lambda: (checklist, catalog))

    assert smoke.main(["--catalog", str(CATALOG_PATH), "--yes"]) == 0

    out = capsys.readouterr().out
    assert "계약 규칙: 위반 없음" in out
    assert "로그: Photo item suggestion timing" in out
    assert "확인 필요" not in out
