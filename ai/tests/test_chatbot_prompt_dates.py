"""AI-017 source dates in the production chatbot answer prompt."""

from datetime import date, datetime, timedelta, timezone

import pytest

from app.evaluation.chatbot_model_benchmark_v3 import (
    load_dataset_v3,
    load_policy_v3,
    prompt_manifest_v3,
)
from app.prompts import chatbot_prompt
from app.prompts.chatbot_prompt import (
    ANSWER_SYSTEM_PROMPT,
    SYSTEM_PROMPT,
    build_answer_prompt,
    build_user_prompt,
    format_evidence_date,
)
from app.providers.web_search_provider import WebSearchResult
from app.rag.search import ReportChunkHit
from app.services import chatbot_answer_service

from tests.test_chatbot_answer_service import RecordingLlm, _request, _service


TODAY = date(2026, 10, 27)
RETRIEVED_AT = datetime(2026, 10, 27, 3, 0, tzinfo=timezone.utc)


def _web(published_at):
    return WebSearchResult(
        "<b>옥수동</b> 교통", "옥수역 3호선", "https://example.com/a",
        "example.com", RETRIEVED_AT, published_at,
    )


def test_evidence_date_uses_korean_calendar_day() -> None:
    # 16:00 UTC is already the next day in Korea.
    assert format_evidence_date(datetime(2026, 10, 26, 16, 0, tzinfo=timezone.utc)) == "2026-10-27"
    assert format_evidence_date(datetime(2026, 10, 26, 14, 59, tzinfo=timezone.utc)) == "2026-10-26"
    kst = timezone(timedelta(hours=9))
    assert format_evidence_date(datetime(2026, 3, 1, 0, 30, tzinfo=kst)) == "2026-03-01"


def test_naive_evidence_date_is_treated_as_utc() -> None:
    assert format_evidence_date(datetime(2026, 10, 26, 16, 0)) == "2026-10-27"


def test_missing_evidence_date_is_marked_unknown() -> None:
    assert format_evidence_date(None) == "확인 안 됨"


def test_answer_prompt_labels_report_and_web_dates() -> None:
    report = ReportChunkHit(48, "역까지 도보 8분", datetime(2026, 7, 25, 7, 0, tzinfo=timezone.utc), 0.9)
    prompt = build_answer_prompt(
        "교통 어때요?", None, [report],
        [_web(datetime(2026, 9, 1, 0, 0, tzinfo=timezone.utc))],
        today=TODAY,
    )

    assert "[근거 1] (임장 리포트) 작성일 2026-07-25\n역까지 도보 8분" in prompt
    assert "[근거 2] (웹) 옥수동 교통 (example.com) 게시일 2026-09-01\n옥수역 3호선" in prompt


def test_web_without_published_date_never_uses_search_time() -> None:
    prompt = build_answer_prompt("교통 어때요?", None, [], [_web(None)], today=TODAY)

    assert "게시일 확인 안 됨" in prompt
    # RETRIEVED_AT is the search time, not when the page was written.
    assert "2026-10-27" not in prompt.split("<근거>", 1)[1]


def test_today_comes_first_and_question_last() -> None:
    prompt = build_answer_prompt("교통 어때요?", None, [], [], today=TODAY)

    assert prompt.startswith("[오늘 날짜]\n2026-10-27\n\n")
    assert prompt.endswith("<질문>\n교통 어때요?\n</질문>")


def test_answer_prompt_keeps_legacy_layout_apart_from_dates() -> None:
    # usedSources numbering must not move: report first, then web.
    reports = [ReportChunkHit(1, "a", None, 0.9), ReportChunkHit(2, "b", None, 0.8)]
    web = [_web(None)]
    legacy = build_user_prompt("질문", None, reports, web)
    current = build_answer_prompt("질문", None, reports, web, today=TODAY)

    stripped = (
        current.removeprefix("[오늘 날짜]\n2026-10-27\n\n")
        .replace(" 작성일 확인 안 됨", "")
        .replace(" 게시일 확인 안 됨", "")
    )
    assert stripped == legacy


def test_answer_system_prompt_only_changes_time_rules() -> None:
    removed = "- 웹 근거로 시세·교통·개발 정보를 답할 때는 기준 시점과 불확실성을 함께 밝힙니다."
    legacy_lines = [line for line in SYSTEM_PROMPT.splitlines() if line != removed]

    assert removed in SYSTEM_PROMPT.splitlines()
    assert removed not in ANSWER_SYSTEM_PROMPT
    for line in legacy_lines:
        assert line in ANSWER_SYSTEM_PROMPT.splitlines()
    assert "[오늘 날짜]" in ANSWER_SYSTEM_PROMPT
    assert "확인 안 됨" in ANSWER_SYSTEM_PROMPT


def test_v3_evaluation_prompts_stay_frozen() -> None:
    dataset, _ = load_dataset_v3()
    policy, _ = load_policy_v3()

    assert prompt_manifest_v3(dataset) == policy.promptSha256ByCase


@pytest.mark.asyncio
async def test_service_sends_answer_prompt_with_today(monkeypatch) -> None:
    monkeypatch.setattr(chatbot_answer_service, "current_kst_date", lambda: TODAY)
    llm = RecordingLlm({"answer": "도보 8분입니다.", "usedSources": [1]})
    source_at = datetime(2026, 7, 25, 7, 0, tzinfo=timezone.utc)
    service, _, _ = _service([(48, "리포트 근거", source_at, 0.72)], llm=llm)

    await service.answer(_request())

    assert llm.last_system == chatbot_prompt.ANSWER_SYSTEM_PROMPT
    assert llm.last_user.startswith("[오늘 날짜]\n2026-10-27")
    assert "[근거 1] (임장 리포트) 작성일 2026-07-25" in llm.last_user
