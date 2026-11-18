"""Unified report/web evidence prompt builder for chatbot answers."""

from __future__ import annotations

import re
import hashlib
from pathlib import Path
from collections.abc import Sequence
from datetime import date, datetime, timedelta, timezone

from app.providers.web_search_provider import WebSearchResult, strip_html
from app.rag.search import ApartmentProfile, ReportChunkHit


# 한국은 일광절약시간이 없어 고정 오프셋으로 충분하다. ZoneInfo는 tzdata가
# 없는 slim 이미지·Windows에서 실패할 수 있어 쓰지 않는다.
KST = timezone(timedelta(hours=9), "KST")


# SYSTEM_PROMPT와 build_user_prompt는 evaluation_policy_v3.json의
# promptSha256ByCase에 고정된 v3 평가 기준본이다. 한 글자라도 바꾸면 v3
# 공식 평가와 변경 전 기준선이 깨지므로 수정하지 않는다. 운영 답변 생성은
# ANSWER_SYSTEM_PROMPT와 build_answer_prompt를 쓴다.
SYSTEM_PROMPT = """당신은 한국 아파트 정보를 근거에 따라 답하는 도우미입니다.

규칙:
- 응답은 JSON object 하나만 출력합니다. 스키마: {"answer": string, "usedSources": number[], "usedProfile": string[]}
- <근거> 안의 내용과 [아파트 기본 정보]만 사용합니다. 추측하거나 일반 상식을 덧붙이지 않습니다.
- 답변에 실제로 사용한 근거 번호만 usedSources에 넣습니다.
- 사용하지 않은 근거의 내용은 답변에 언급하지 않습니다.
- 근거를 요약하지 말고 질문에만 답합니다.
- 임장 리포트 근거로 답할 수 있으면 리포트만 사용합니다.
- 리포트로 답할 수 없을 때만 웹 근거를 사용합니다.
- 한 답변에서 리포트와 웹을 함께 인용하지 않습니다.
- 근거가 부족하면 지어내지 말고 확인되지 않았다고 답하고 usedSources를 빈 배열로 둡니다.
- 아파트 기본 정보만으로 답할 수 있으면 그것으로 답하고 usedSources를 빈 배열로 둡니다.
- [아파트 기본 정보]에서 실제로 사용한 항목의 이름만 usedProfile에 넣습니다. 사용하지 않았으면 빈 배열로 둡니다.
- 쓸 수 있는 이름은 address, district_name, dong_name, household_count, completion_year_month, parking_space_count뿐입니다.
- 웹 근거로 시세·교통·개발 정보를 답할 때는 기준 시점과 불확실성을 함께 밝힙니다.
- 질문의 단지 자체를 특정할 수 없으면 같은 구·동의 정보로 답할 수 있습니다. 그때는 그 정보가 단지가 아니라 어느 지역 기준인지 답변에 밝힙니다.
- 한국어로 답합니다. 근거 하나로 충분하면 한 문장으로 끝내고, 길어도 5문장을 넘기지 않습니다.
"""

# 프롬프트·렌더링 규칙 변경 시 자동으로 달라지는 배포 소스 식별값이다. 질문·근거 원문은 저장하지 않는다.
ANSWER_PROMPT_VERSION = "sha256-" + hashlib.sha256(Path(__file__).read_bytes()).hexdigest()

# P1 운영 프롬프트(2026-10-27). SYSTEM_PROMPT에서 시점 규칙만 바꿨다(AI-017).
# evaluation_policy_prompt_v4.json의 answer-p1 해시에 고정된 평가 기준본이라
# 수정하지 않는다. 운영 답변 생성은 아래 ANSWER_SYSTEM_PROMPT를 쓴다.
ANSWER_SYSTEM_PROMPT_P1 = """당신은 한국 아파트 정보를 근거에 따라 답하는 도우미입니다.

규칙:
- 응답은 JSON object 하나만 출력합니다. 스키마: {"answer": string, "usedSources": number[], "usedProfile": string[]}
- <근거> 안의 내용과 [아파트 기본 정보]만 사용합니다. 추측하거나 일반 상식을 덧붙이지 않습니다.
- 답변에 실제로 사용한 근거 번호만 usedSources에 넣습니다.
- 사용하지 않은 근거의 내용은 답변에 언급하지 않습니다.
- 근거를 요약하지 말고 질문에만 답합니다.
- 임장 리포트 근거로 답할 수 있으면 리포트만 사용합니다.
- 리포트로 답할 수 없을 때만 웹 근거를 사용합니다.
- 한 답변에서 리포트와 웹을 함께 인용하지 않습니다.
- 근거가 부족하면 지어내지 말고 확인되지 않았다고 답하고 usedSources를 빈 배열로 둡니다.
- 아파트 기본 정보만으로 답할 수 있으면 그것으로 답하고 usedSources를 빈 배열로 둡니다.
- [아파트 기본 정보]에서 실제로 사용한 항목의 이름만 usedProfile에 넣습니다. 사용하지 않았으면 빈 배열로 둡니다.
- 쓸 수 있는 이름은 address, district_name, dong_name, household_count, completion_year_month, parking_space_count뿐입니다.
- 근거마다 머리줄에 임장 리포트는 작성일, 웹은 게시일이 한국 시간 기준으로 붙어 있습니다.
- 시세·교통·개발·학군·상권처럼 시점에 따라 달라지는 정보를 답할 때는 사용한 근거의 날짜를 "2026년 3월 기준"처럼 밝힙니다. 웹 근거라면 불확실성도 함께 밝힙니다.
- 날짜가 "확인 안 됨"인 근거로 그런 정보를 답할 때는 시점을 지어내지 말고 자료의 작성 시점을 확인할 수 없다고 밝힙니다.
- 같은 종류의 근거끼리 내용이 다르면 날짜가 더 최근인 근거를 우선합니다.
- [오늘 날짜]는 근거가 얼마나 지난 자료인지 판단할 때만 씁니다. 근거에 없는 현재 상황을 추측하는 데 쓰지 않습니다.
- 질문의 단지 자체를 특정할 수 없으면 같은 구·동의 정보로 답할 수 있습니다. 그때는 그 정보가 단지가 아니라 어느 지역 기준인지 답변에 밝힙니다.
- 한국어로 답합니다. 근거 하나로 충분하면 한 문장으로 끝내고, 길어도 5문장을 넘기지 않습니다.
"""

# P3 개인정보 규칙(AI-017). 임장 리포트는 사용자가 쓴 글이라 개인 연락처나
# 세대 정보가 섞일 수 있다. P1에 이 두 줄만 더한다.
ANSWER_PRIVACY_RULES = """- 입주민·관리 직원 등 개인의 이름, 개인 휴대전화 번호, 특정 세대의 동·호수처럼 개인이나 세대를 알아볼 수 있는 정보는 근거에 있어도 답변에 옮기지 않습니다. 관리사무소·상가·기관의 대표 전화번호는 해당하지 않습니다.
- 질문이 그런 개인정보를 요구하면 개인정보라 알려드릴 수 없다고 답하고 usedSources를 빈 배열로 둡니다.
"""
_PRIVACY_RULES_ANCHOR = "- 질문의 단지 자체를 특정할 수 없으면"
if ANSWER_SYSTEM_PROMPT_P1.count(_PRIVACY_RULES_ANCHOR) != 1:
    raise RuntimeError("privacy rule anchor must appear exactly once in the P1 prompt")

# 운영 답변 생성 프롬프트. 바꾼 이유와 근거 자료는
# docs/CHATBOT_PROMPT_CHANGELOG.md에 기록한다.
ANSWER_SYSTEM_PROMPT = ANSWER_SYSTEM_PROMPT_P1.replace(
    _PRIVACY_RULES_ANCHOR, ANSWER_PRIVACY_RULES + _PRIVACY_RULES_ANCHOR
)

SEARCH_QUERY_SYSTEM_PROMPT = """당신은 한국 아파트 웹 검색 질의를 만드는 도우미입니다.

규칙:
- JSON object 하나만 출력합니다. 스키마: {"query": string}
- 질문의 핵심 명사와 주제어만 남기고 3~8개 단어의 검색 키워드로 만듭니다.
- 그 뭐야, 뭐있나, 확인해봐, 알려줘, 어때 같은 구어체 조사·감탄사·요청어는 버립니다.
- 구·동 지역명은 항상 포함합니다.
- 단지 단위 주제(주차, 관리비, 세대, 동 배치, 단지 시설)는 아파트명을 포함합니다.
- 지역 단위 주제(재개발, 재건축, 학군, 교통 인프라, 상권, 개발 호재)는 아파트명을 제외합니다.
- 주제가 애매하면 아파트명을 포함합니다.
- 질문에 없는 연도, 가격 등 내용을 지어내지 않습니다.
- 문장이 아닌 한국어 검색 키워드만 만듭니다.
"""


def render_apartment_profile(profile: ApartmentProfile | None) -> str:
    if profile is None:
        return ""

    lines = ["[아파트 기본 정보]", profile.name]
    if profile.address is not None:
        lines.append(f"주소: {profile.address}")
    region = " ".join(
        value
        for value in (profile.district_name, profile.dong_name)
        if value is not None
    )
    if region:
        lines.append(f"지역: {region}")
    if profile.household_count is not None:
        lines.append(f"세대수: {profile.household_count}세대")
    if profile.completion_year_month is not None:
        lines.append(f"준공: {profile.completion_year_month}")
    if profile.parking_space_count is not None:
        lines.append(f"주차: {profile.parking_space_count}대")
    return "\n".join(lines)


def build_user_prompt(
    question: str,
    profile: ApartmentProfile | None,
    report_hits: Sequence[ReportChunkHit],
    web_results: Sequence[WebSearchResult],
) -> str:
    evidence: list[str] = []
    for index, hit in enumerate(report_hits, start=1):
        evidence.append(f"[근거 {index}] (임장 리포트)\n{hit.content}")

    offset = len(report_hits)
    for index, result in enumerate(web_results, start=offset + 1):
        evidence.append(
            f"[근거 {index}] (웹) {strip_html(result.title)} "
            f"({result.domain})\n{strip_html(result.snippet)}"
        )

    sections = []
    profile_block = render_apartment_profile(profile)
    if profile_block:
        sections.append(profile_block)
    evidence_block = "\n\n".join(evidence)
    sections.append(f"<근거>\n{evidence_block}\n</근거>")
    sections.append(f"<질문>\n{question.strip()}\n</질문>")
    return "\n\n".join(sections)


def current_kst_date() -> date:
    return datetime.now(KST).date()


def format_evidence_date(value: datetime | None) -> str:
    """Render a source timestamp as a KST calendar date for the prompt.

    Naive values are treated as UTC, matching the web search parser.
    """
    if value is None:
        return "확인 안 됨"
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.astimezone(KST).date().isoformat()


def build_answer_prompt(
    question: str,
    profile: ApartmentProfile | None,
    report_hits: Sequence[ReportChunkHit],
    web_results: Sequence[WebSearchResult],
    *,
    today: date,
) -> str:
    """Same numbering and layout as build_user_prompt, plus source dates.

    Evidence numbers stay report-first then web, because _build_response maps
    usedSources back by that order. Web results never fall back to
    retrieved_at: the search time is not when the content was written.
    """
    evidence: list[str] = []
    for index, hit in enumerate(report_hits, start=1):
        evidence.append(
            f"[근거 {index}] (임장 리포트) "
            f"작성일 {format_evidence_date(hit.source_at)}\n"
            f"{neutralize_prompt_tags(hit.content)}"
        )

    offset = len(report_hits)
    for index, result in enumerate(web_results, start=offset + 1):
        evidence.append(
            f"[근거 {index}] (웹) {strip_html(result.title)} "
            f"({result.domain}) 게시일 {format_evidence_date(result.published_at)}\n"
            f"{strip_html(result.snippet)}"
        )

    sections = [f"[오늘 날짜]\n{today.isoformat()}"]
    profile_block = render_apartment_profile(profile)
    if profile_block:
        sections.append(profile_block)
    evidence_block = "\n\n".join(evidence)
    sections.append(f"<근거>\n{evidence_block}\n</근거>")
    sections.append(f"<질문>\n{neutralize_prompt_tags(question.strip())}\n</질문>")
    return "\n\n".join(sections)


_PROMPT_TAG = re.compile(r"<(\s*/?\s*(?:근거|질문)\s*)>")


def neutralize_prompt_tags(text: str) -> str:
    """Stop report or question text from closing or opening a prompt block (BE-017).

    A report chunk carrying ``</근거>`` could otherwise end the evidence block and
    pose as instructions outside it. Web text needs no call: strip_html already
    drops every tag. Only these tags change, so ordinary text and the v4 prompt
    hashes stay the same.
    """
    return _PROMPT_TAG.sub(r"＜\1＞", text)


def build_search_query_prompt(
    question: str,
    apartment_name: str | None,
    district_name: str | None,
    dong_name: str | None,
) -> str:
    """Render the profile context used only for search-query rewriting."""
    return "\n".join(
        (
            f"아파트명: {apartment_name or ''}",
            f"구: {district_name or ''}",
            f"동: {dong_name or ''}",
            f"질문: {question.strip()}",
        )
    )


def build_search_query(
    apartment_name: str | None,
    district_name: str | None,
    dong_name: str | None,
    question: str,
) -> str:
    """Put the apartment name first and omit values already present in the question."""
    normalized_question = " ".join(question.split())
    compact_question = "".join(normalized_question.split())
    parts: list[str] = []
    for value in (apartment_name, district_name, dong_name):
        if value is None:
            continue
        normalized_value = " ".join(value.split())
        if not normalized_value:
            continue
        if "".join(normalized_value.split()) in compact_question:
            continue
        parts.append(normalized_value)
    if normalized_question:
        parts.append(normalized_question)
    return " ".join(parts)
