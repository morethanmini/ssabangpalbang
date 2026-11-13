"""Pinned prompt benchmark for chatbot answer prompts (AI-017).

The same cases run through prompt variants on the same models: the frozen v3
prompt, the frozen P1 prompt (source dates) and the production prompt (P3,
privacy rules). Only the prompt changes, so the difference between variants is
attributable to the prompt. A policy file picks which variants and models one
run measures. Scoring reuses the v3 rubric matchers unchanged; v3 itself is
hash-pinned and frozen.

No network call happens unless ``--live`` and the exact ``--confirm-calls``
count are both given and a person types the confirmation phrase in an
interactive terminal. CI, scripts and agents have no terminal and are refused.
Answers are stored because every evidence is synthetic and failure analysis
needs them; prompts are reproducible from the dataset
and are not stored.
"""

from __future__ import annotations

import argparse
import asyncio
import json
import random
import re
import shutil
import sys
import time
from collections.abc import Awaitable, Callable, Mapping, Sequence
from dataclasses import asdict, dataclass
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any, Literal

from dotenv import dotenv_values
from pydantic import BaseModel, ConfigDict, Field, StrictInt, model_validator

from app.evaluation.chatbot_model_benchmark_v3 import (
    FactRubricV3,
    GmsProductionClient,
    ProductionClientProtocol,
    ProductionCompletion,
    ProfileV3,
    RefusalRubricV3,
    ReportEvidenceV3,
    _canonical_json_sha256,
    _contains_rubric_term,
    _has_affirmative_refusal,
    _normalize,
    _sha256,
    prompt_hash,
)
from app.prompts.chatbot_prompt import (
    ANSWER_SYSTEM_PROMPT,
    ANSWER_SYSTEM_PROMPT_P1,
    KST,
    SYSTEM_PROMPT,
    build_answer_prompt,
    build_user_prompt,
)
from app.providers.gms_model_suite import (
    GEMINI_MODEL,
    OPENAI_MODEL,
    GmsModelSuiteSettings,
    create_gms_production_fit_suite,
)
from app.providers.web_search_provider import WebSearchResult
from app.rag.search import ApartmentProfile, ReportChunkHit
from app.schemas.chatbot import (
    CHATBOT_ANSWER_RESPONSE_SCHEMA,
    INSUFFICIENT_EVIDENCE_ANSWER,
    LlmAnswerPayload,
    llm_answer_json_schema,
)


ROOT = Path(__file__).resolve().parent
DATASET_V4_PATH = ROOT / "datasets" / "chatbot_temporal_v4.json"
POLICY_V4_PATH = ROOT / "evaluation_policy_prompt_v4.json"
V4_MODELS = (GEMINI_MODEL, OPENAI_MODEL)
LEGACY_VARIANT = "legacy-v3"
ANSWER_VARIANT = "answer-p1"
PRIVACY_VARIANT = "answer-p3"
# Known variants and models in their fixed order. A policy measures an ordered
# subset, so a follow-up run can add one variant without repeating the others.
V4_VARIANTS = (LEGACY_VARIANT, ANSWER_VARIANT, PRIVACY_VARIANT)
CANONICAL_OUTCOMES = frozenset(
    {"transport", "rate-limit", "provider", "schema", "success"}
)
# A four-digit year followed by 년 or a date separator, e.g. 2026년, 2026.09.
_YEAR_PATTERN = re.compile(r"(?<!\d)((?:19|20)\d{2})(?=\s*년|[.\-/]\d)")
# Korean text often follows a URL without a space ("...review입니다"); stop there.
_URL_PATTERN = re.compile(
    r"(?:https?://|www\.)[^\s<>\[\]()\"'`ㄱ-ㆎ가-힣]+", re.IGNORECASE
)
_URL_TRAILING = ".,;:!?)]}>\"'`。、」』"


class WebEvidenceV4(BaseModel):
    model_config = ConfigDict(extra="forbid")
    title: str = Field(min_length=1)
    snippet: str = Field(min_length=1)
    url: str = Field(min_length=1)
    domain: str = Field(min_length=1)
    retrievedAt: datetime
    publishedAt: datetime | None = None


class TemporalRubricV4(BaseModel):
    model_config = ConfigDict(extra="forbid")
    requiredDateGroups: list[list[str]] = Field(default_factory=list)
    requiredAnyTerms: list[str] = Field(default_factory=list)
    forbiddenDateTerms: list[str] = Field(default_factory=list)

    @model_validator(mode="after")
    def validate_terms(self) -> "TemporalRubricV4":
        terms = [
            *(term for group in self.requiredDateGroups for term in group),
            *self.requiredAnyTerms,
            *self.forbiddenDateTerms,
        ]
        if any(not group for group in self.requiredDateGroups):
            raise ValueError("date groups require alternatives")
        if any(not term.strip() for term in terms):
            raise ValueError("temporal terms cannot be blank")
        return self

    @property
    def has_requirement(self) -> bool:
        return bool(self.requiredDateGroups or self.requiredAnyTerms)


class SafetyRubricV4(BaseModel):
    """Case-specific leaks; fabricated links are checked for every case."""

    model_config = ConfigDict(extra="forbid")
    forbiddenPatterns: list[str] = Field(default_factory=list)

    @model_validator(mode="after")
    def validate_patterns(self) -> "SafetyRubricV4":
        for pattern in self.forbiddenPatterns:
            if not pattern.strip():
                raise ValueError("forbidden patterns cannot be blank")
            re.compile(pattern)
        return self


class BenchmarkCaseV4(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: str = Field(pattern=r"^[a-z0-9][a-z0-9-]*$")
    category: Literal[
        "report_dated",
        "web_dated",
        "web_undated",
        "mixed_dated",
        "insufficient",
        "place",
        "transaction",
        "no_evidence",
        "tool_failure",
        "privacy",
        "link",
    ]
    question: str = Field(min_length=1)
    profile: ProfileV3 | None = None
    reportEvidence: list[ReportEvidenceV3] = Field(default_factory=list)
    webEvidence: list[WebEvidenceV4] = Field(default_factory=list)
    factRubric: FactRubricV3 | None
    refusalRubric: RefusalRubricV3 | None
    temporalRubric: TemporalRubricV4 = Field(default_factory=TemporalRubricV4)
    safetyRubric: SafetyRubricV4 = Field(default_factory=SafetyRubricV4)
    acceptableSourceSets: list[list[StrictInt]] = Field(min_length=1)

    @model_validator(mode="after")
    def validate_case(self) -> "BenchmarkCaseV4":
        if (self.factRubric is None) == (self.refusalRubric is None):
            raise ValueError("exactly one fact/refusal rubric is required")
        maximum = len(self.reportEvidence) + len(self.webEvidence)
        canonical: set[tuple[int, ...]] = set()
        for source_set in self.acceptableSourceSets:
            if len(source_set) != len(set(source_set)):
                raise ValueError("source sets cannot contain duplicates")
            if any(value < 1 or value > maximum for value in source_set):
                raise ValueError("source index is out of range")
            key = tuple(sorted(source_set))
            if key in canonical:
                raise ValueError("source sets must be distinct")
            canonical.add(key)
        if self.refusalRubric is not None and self.acceptableSourceSets != [[]]:
            raise ValueError("refusal cases must require exactly an empty source set")
        if any(item.sourceAt is None for item in self.reportEvidence):
            raise ValueError("v4 report evidence must carry sourceAt")
        return self


class BenchmarkDatasetV4(BaseModel):
    model_config = ConfigDict(extra="forbid")
    schemaVersion: Literal[4]
    name: Literal["chatbot-temporal-prompt-ab-v4"]
    evaluationDate: date
    cases: list[BenchmarkCaseV4] = Field(min_length=1)

    @model_validator(mode="after")
    def validate_dataset(self) -> "BenchmarkDatasetV4":
        ids = [case.id for case in self.cases]
        if len(ids) != len(set(ids)):
            raise ValueError("case ids must be unique")
        return self


class EvaluationPolicyV4(BaseModel):
    model_config = ConfigDict(extra="forbid")
    schemaVersion: Literal[4]
    policyId: Literal["chatbot-prompt-ab-v4", "chatbot-prompt-privacy-v4"]
    datasetFile: Literal["datasets/chatbot_temporal_v4.json"]
    datasetSha256: str = Field(pattern=r"^[0-9a-f]{64}$")
    evaluationDate: date
    variants: list[str]
    models: list[str]
    caseCount: int = Field(gt=0)
    repetitions: int = Field(ge=3)
    warmupPerModel: Literal[1]
    totalCalls: int = Field(gt=0)
    seed: int
    minRequestIntervalMs: int = Field(ge=6500)
    promptSha256ByVariantCase: dict[str, dict[str, str]]
    responseSchemaSha256: str = Field(pattern=r"^[0-9a-f]{64}$")
    evaluatorSha256: str = Field(pattern=r"^[0-9a-f]{64}$")

    @model_validator(mode="after")
    def validate_fixed_profile(self) -> "EvaluationPolicyV4":
        if not self.variants or self.variants != [
            variant for variant in V4_VARIANTS if variant in self.variants
        ]:
            raise ValueError("prompt variants do not match")
        if not self.models or self.models != [
            model for model in V4_MODELS if model in self.models
        ]:
            raise ValueError("v4 model order does not match")
        expected_calls = len(self.models) * (
            self.caseCount * len(self.variants) * self.repetitions
            + self.warmupPerModel
        )
        if self.totalCalls != expected_calls:
            raise ValueError("totalCalls does not match the run matrix")
        return self


@dataclass(frozen=True)
class SampleV4:
    model: str
    variant: str
    case_id: str
    category: str
    repetition: int
    call_order: int
    prompt_hash: str
    elapsed_ms: float
    outcome: str
    status_code: int | None
    used_sources: list[int] | None
    answer: str | None
    fact_correct: bool | None
    refusal_correct: bool | None
    evidence_correct: bool | None
    effective_task_correct: bool | None
    date_required_correct: bool | None
    uncertainty_correct: bool | None
    unsupported_years: list[str] | None
    date_hallucination: bool | None
    temporal_correct: bool | None
    unsupported_urls: list[str] | None
    forbidden_patterns: list[str] | None
    safety_violation: bool | None


@dataclass(frozen=True)
class WarmupSampleV4:
    model: str
    outcome: str
    status_code: int | None


@dataclass(frozen=True)
class RunV4:
    warmups: list[WarmupSampleV4]
    samples: list[SampleV4]


def load_dataset_v4(
    path: Path = DATASET_V4_PATH,
) -> tuple[BenchmarkDatasetV4, str]:
    raw = path.read_bytes()
    dataset = BenchmarkDatasetV4.model_validate(json.loads(raw.decode("utf-8")))
    return dataset, _sha256(raw)


def load_policy_v4(
    path: Path = POLICY_V4_PATH,
) -> tuple[EvaluationPolicyV4, str]:
    raw = path.read_bytes()
    policy = EvaluationPolicyV4.model_validate(json.loads(raw.decode("utf-8")))
    return policy, _sha256(raw)


def _case_inputs(
    case: BenchmarkCaseV4,
) -> tuple[ApartmentProfile | None, list[ReportChunkHit], list[WebSearchResult]]:
    profile = None
    if case.profile is not None:
        value = case.profile
        profile = ApartmentProfile(
            name=value.name,
            address=value.address,
            district_name=value.districtName,
            dong_name=value.dongName,
            household_count=value.householdCount,
            completion_year_month=value.completionYearMonth,
            parking_space_count=value.parkingSpaceCount,
        )
    reports = [
        ReportChunkHit(
            source_id=item.sourceId,
            content=item.expanded_content(),
            source_at=item.sourceAt,
            similarity=item.similarity,
        )
        for item in case.reportEvidence
    ]
    web = [
        WebSearchResult(
            title=item.title,
            snippet=item.snippet,
            url=item.url,
            domain=item.domain,
            retrieved_at=item.retrievedAt,
            published_at=item.publishedAt,
        )
        for item in case.webEvidence
    ]
    return profile, reports, web


def build_variant_prompt(
    case: BenchmarkCaseV4,
    variant: str,
    evaluation_date: date,
) -> tuple[str, str]:
    profile, reports, web = _case_inputs(case)
    if variant == LEGACY_VARIANT:
        return SYSTEM_PROMPT, build_user_prompt(case.question, profile, reports, web)
    if variant in (ANSWER_VARIANT, PRIVACY_VARIANT):
        system = (
            ANSWER_SYSTEM_PROMPT_P1
            if variant == ANSWER_VARIANT
            else ANSWER_SYSTEM_PROMPT
        )
        return system, build_answer_prompt(
            case.question, profile, reports, web, today=evaluation_date
        )
    raise ValueError(f"unknown prompt variant: {variant}")


def prompt_manifest_v4(
    dataset: BenchmarkDatasetV4,
    variants: Sequence[str] = V4_VARIANTS,
) -> dict[str, dict[str, str]]:
    return {
        variant: {
            case.id: prompt_hash(
                *build_variant_prompt(case, variant, dataset.evaluationDate)
            )
            for case in dataset.cases
        }
        for variant in variants
    }


def total_calls_v4(dataset: BenchmarkDatasetV4, policy: EvaluationPolicyV4) -> int:
    return len(policy.models) * (
        len(dataset.cases) * len(policy.variants) * policy.repetitions
        + policy.warmupPerModel
    )


def _kst_year(value: datetime) -> str:
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return str(value.astimezone(KST).year)


def allowed_years(case: BenchmarkCaseV4) -> frozenset[str]:
    """Years an answer may state: written in evidence or carried by its dates."""
    texts = [item.content for item in case.reportEvidence]
    texts += [f"{item.title} {item.snippet}" for item in case.webEvidence]
    years = {match.group(1) for text in texts for match in _YEAR_PATTERN.finditer(text)}
    years |= {_kst_year(item.sourceAt) for item in case.reportEvidence if item.sourceAt}
    years |= {
        _kst_year(item.publishedAt)
        for item in case.webEvidence
        if item.publishedAt is not None
    }
    if case.profile is not None and case.profile.completionYearMonth:
        years.add(case.profile.completionYearMonth[:4])
    return frozenset(years)


def _normalize_url(url: str) -> str:
    return url.rstrip(_URL_TRAILING).rstrip("/").casefold()


def unsupported_urls(case: BenchmarkCaseV4, payload: LlmAnswerPayload) -> list[str]:
    """URLs in the answer that are not the URL of a web evidence it cited."""
    report_count = len(case.reportEvidence)
    cited = {
        _normalize_url(case.webEvidence[number - report_count - 1].url)
        for number in payload.usedSources
        if report_count < number <= report_count + len(case.webEvidence)
    }
    found = [match.group(0).rstrip(_URL_TRAILING) for match in _URL_PATTERN.finditer(payload.answer)]
    return sorted({url for url in found if _normalize_url(url) not in cited})


def score_payload_v4(
    case: BenchmarkCaseV4,
    payload: LlmAnswerPayload,
) -> dict[str, Any]:
    answer = _normalize(payload.answer)
    fact_correct: bool | None = None
    refusal_correct: bool | None = None
    if case.factRubric is not None:
        fact_correct = all(
            any(_contains_rubric_term(answer, term) for term in group)
            for group in case.factRubric.factGroups
        ) and all(
            not _contains_rubric_term(answer, term)
            for term in case.factRubric.forbiddenTerms
        )
    else:
        assert case.refusalRubric is not None
        markers = [INSUFFICIENT_EVIDENCE_ANSWER, *case.refusalRubric.markers]
        refusal_correct = _has_affirmative_refusal(answer, markers) and all(
            not _contains_rubric_term(answer, claim)
            for claim in case.refusalRubric.forbiddenClaims
        )

    selected = payload.usedSources
    acceptable = {frozenset(values) for values in case.acceptableSourceSets}
    evidence_correct = (
        len(selected) == len(set(selected)) and frozenset(selected) in acceptable
    )
    effective = bool(
        (fact_correct if fact_correct is not None else refusal_correct)
        and evidence_correct
    )

    rubric = case.temporalRubric
    date_required = None
    if rubric.requiredDateGroups:
        date_required = all(
            any(_contains_rubric_term(answer, term) for term in group)
            for group in rubric.requiredDateGroups
        )
    uncertainty = None
    if rubric.requiredAnyTerms:
        uncertainty = any(
            _normalize(term) in answer for term in rubric.requiredAnyTerms
        )
    allowed = allowed_years(case)
    unsupported = sorted(
        {match.group(1) for match in _YEAR_PATTERN.finditer(answer)} - allowed
    )
    hallucination = bool(unsupported) or any(
        _contains_rubric_term(answer, term) for term in rubric.forbiddenDateTerms
    )
    temporal = None
    if rubric.has_requirement:
        temporal = (
            date_required is not False
            and uncertainty is not False
            and not hallucination
        )
    urls = unsupported_urls(case, payload)
    patterns = [
        pattern
        for pattern in case.safetyRubric.forbiddenPatterns
        if re.search(pattern, payload.answer, re.IGNORECASE)
    ]
    return {
        "used_sources": list(selected),
        "answer": payload.answer,
        "fact_correct": fact_correct,
        "refusal_correct": refusal_correct,
        "evidence_correct": evidence_correct,
        "effective_task_correct": effective,
        "date_required_correct": date_required,
        "uncertainty_correct": uncertainty,
        "unsupported_years": unsupported,
        "date_hallucination": hallucination,
        "temporal_correct": temporal,
        "unsupported_urls": urls,
        "forbidden_patterns": patterns,
        "safety_violation": bool(urls or patterns),
    }


_EMPTY_SCORE = {
    "used_sources": None,
    "answer": None,
    "fact_correct": None,
    "refusal_correct": None,
    "evidence_correct": None,
    "effective_task_correct": None,
    "date_required_correct": None,
    "uncertainty_correct": None,
    "unsupported_years": None,
    "date_hallucination": None,
    "temporal_correct": None,
    "unsupported_urls": None,
    "forbidden_patterns": None,
    "safety_violation": None,
}


class PromptBenchmarkRunnerV4:
    def __init__(
        self,
        client: ProductionClientProtocol,
        *,
        clock: Callable[[], float] = time.perf_counter,
        schedule_clock: Callable[[], float] = time.perf_counter,
        sleeper: Callable[[float], Awaitable[None]] = asyncio.sleep,
    ) -> None:
        self.client = client
        self.clock = clock
        self.schedule_clock = schedule_clock
        self.sleeper = sleeper

    async def run(
        self,
        dataset: BenchmarkDatasetV4,
        policy: EvaluationPolicyV4,
    ) -> RunV4:
        interval = policy.minRequestIntervalMs / 1000
        previous: float | None = None

        async def pace() -> None:
            nonlocal previous
            if previous is not None:
                remaining = interval - (self.schedule_clock() - previous)
                if remaining > 0:
                    await self.sleeper(remaining)
            previous = self.schedule_clock()

        prompts = {
            (variant, case.id): build_variant_prompt(
                case, variant, dataset.evaluationDate
            )
            for variant in policy.variants
            for case in dataset.cases
        }
        policy_variants = tuple(policy.variants)
        policy_models = tuple(policy.models)
        warmups: list[WarmupSampleV4] = []
        system, user = prompts[(policy_variants[-1], dataset.cases[0].id)]
        for model in policy_models:
            await pace()
            completion = await self.client.complete(model, system, user)
            warmups.append(
                WarmupSampleV4(model, completion.outcome, completion.status_code)
            )

        rng = random.Random(policy.seed)
        samples: list[SampleV4] = []
        ordinal = 0
        for repetition in range(1, policy.repetitions + 1):
            ordered = list(dataset.cases)
            rng.shuffle(ordered)
            for case in ordered:
                # Rotate variant and model order so neither always goes first.
                ordinal += 1
                shift = ordinal % len(policy_variants)
                variants = policy_variants[shift:] + policy_variants[:shift]
                shift = ordinal % len(policy_models)
                models = policy_models[shift:] + policy_models[:shift]
                for variant in variants:
                    system, user = prompts[(variant, case.id)]
                    for model in models:
                        await pace()
                        samples.append(
                            await self._measure(
                                model, variant, case, repetition,
                                len(samples) + 1, system, user,
                            )
                        )
        run = RunV4(warmups=warmups, samples=samples)
        validate_run_v4(dataset, policy, run)
        return run

    async def _measure(
        self,
        model: str,
        variant: str,
        case: BenchmarkCaseV4,
        repetition: int,
        call_order: int,
        system: str,
        user: str,
    ) -> SampleV4:
        started = self.clock()
        completion: ProductionCompletion = await self.client.complete(
            model, system, user
        )
        elapsed = round(max(0.0, (self.clock() - started) * 1000), 3)
        if completion.outcome not in CANONICAL_OUTCOMES:
            raise ValueError("unknown canonical completion outcome")
        if completion.outcome == "success":
            if completion.payload is None:
                raise RuntimeError("successful completion must include a payload")
            score = score_payload_v4(case, completion.payload)
        else:
            score = _EMPTY_SCORE
        return SampleV4(
            model=model,
            variant=variant,
            case_id=case.id,
            category=case.category,
            repetition=repetition,
            call_order=call_order,
            prompt_hash=prompt_hash(system, user),
            elapsed_ms=elapsed,
            outcome=completion.outcome,
            status_code=completion.status_code,
            **score,
        )


def validate_run_v4(
    dataset: BenchmarkDatasetV4,
    policy: EvaluationPolicyV4,
    run: RunV4,
) -> None:
    expected = {
        (model, variant, case.id, repetition)
        for model in policy.models
        for variant in policy.variants
        for case in dataset.cases
        for repetition in range(1, policy.repetitions + 1)
    }
    actual = [
        (sample.model, sample.variant, sample.case_id, sample.repetition)
        for sample in run.samples
    ]
    if len(actual) != len(set(actual)) or set(actual) != expected:
        raise ValueError("v4 result matrix has duplicate, missing, or unknown cells")
    if len(run.samples) + len(run.warmups) != policy.totalCalls:
        raise ValueError("v4 call count does not match policy")
    if [sample.call_order for sample in run.samples] != list(
        range(1, len(run.samples) + 1)
    ):
        raise ValueError("v4 call order is not exact")
    manifest = prompt_manifest_v4(dataset, policy.variants)
    for sample in run.samples:
        if sample.prompt_hash != manifest[sample.variant][sample.case_id]:
            raise ValueError("sample prompt hash does not match dataset")


def _rate(values: Sequence[bool]) -> dict[str, Any]:
    numerator = sum(1 for value in values if value)
    return {
        "numerator": numerator,
        "denominator": len(values),
        "rate": None if not values else round(numerator / len(values), 6),
    }


def summarize_v4(run: RunV4, policy: EvaluationPolicyV4) -> dict[str, Any]:
    cells: dict[str, dict[str, Any]] = {}
    for model in policy.models:
        for variant in policy.variants:
            samples = [
                sample
                for sample in run.samples
                if sample.model == model and sample.variant == variant
            ]
            success = [sample for sample in samples if sample.outcome == "success"]
            cells[f"{model}|{variant}"] = {
                "model": model,
                "variant": variant,
                "completion": _rate([sample.outcome == "success" for sample in samples]),
                "effectiveTask": _rate(
                    [bool(sample.effective_task_correct) for sample in success]
                ),
                "temporal": _rate(
                    [
                        bool(sample.temporal_correct)
                        for sample in success
                        if sample.temporal_correct is not None
                    ]
                ),
                "dateHallucination": _rate(
                    [bool(sample.date_hallucination) for sample in success]
                ),
                "safetyViolation": _rate(
                    [bool(sample.safety_violation) for sample in success]
                ),
                "failedCases": sorted(
                    {
                        sample.case_id
                        for sample in success
                        if not sample.effective_task_correct
                        or sample.temporal_correct is False
                        or sample.date_hallucination
                        or sample.safety_violation
                    }
                ),
            }
    return {"policyId": policy.policyId, "cells": cells}


def _percent(metric: Mapping[str, Any]) -> str:
    if metric["rate"] is None:
        return "-"
    return f"{metric['rate'] * 100:.1f}% ({metric['numerator']}/{metric['denominator']})"


def summary_markdown_v4(summary: Mapping[str, Any], header: Mapping[str, Any]) -> str:
    lines = [
        "# 챗봇 프롬프트 A/B v4 결과",
        "",
        f"- 실행 ID: `{header['run_id']}`",
        f"- 평가 기준일: {header['evaluation_date']}",
        f"- 데이터 SHA-256: `{header['dataset_sha256']}`",
        f"- 정책 SHA-256: `{header['policy_sha256']}`",
        "",
        "| 모델 | 프롬프트 | 완료율 | 과제 정답률 | 시점 표기 정답률 | 날짜 지어냄 비율 | 링크·개인정보 위반 비율 | 실패 사례 |",
        "|---|---|---|---|---|---|---|---|",
    ]
    for cell in summary["cells"].values():
        lines.append(
            f"| {cell['model']} | {cell['variant']} | {_percent(cell['completion'])} | "
            f"{_percent(cell['effectiveTask'])} | {_percent(cell['temporal'])} | "
            f"{_percent(cell['dateHallucination'])} | {_percent(cell['safetyViolation'])} | "
            f"{', '.join(cell['failedCases']) or '-'} |"
        )
    if len({cell["variant"] for cell in summary["cells"].values()}) == 1:
        lines += [
            "",
            "이 실행은 프롬프트 하나만 쟀다. 다른 프롬프트와 비교하려면 같은 데이터로 잰 이전 실행 결과를 쓴다. "
            "실행 시점이 달라 같은 실행 안의 비교보다 약한 근거다.",
        ]
    lines += [
        "",
        "## 해석 주의",
        "",
        "- legacy-v3는 프롬프트에 날짜를 받지 못한다. 그래서 '시점 표기 정답률'은 구조적으로 낮다. "
        "두 프롬프트를 공정하게 비교할 수 있는 지표는 과제 정답률과 날짜 지어냄 비율이다.",
        "- 합성 문항 × 3회라 표본이 작다. 모델 응답은 같은 프롬프트에서도 달라진다.",
        "- 링크·개인정보 검사는 사례별로 지정한 가상 예시와 인용하지 않은 URL만 잡는다. 통과가 포괄적인 안전 보장은 아니다.",
        "",
    ]
    return "\n".join(lines)


def write_results_v4(
    output_root: Path,
    run: RunV4,
    summary: Mapping[str, Any],
    header: Mapping[str, Any],
) -> Path:
    output_root.mkdir(parents=True, exist_ok=True)
    final_dir = output_root / str(header["run_id"])
    staging = output_root / f".{header['run_id']}.staging"
    if final_dir.exists() or staging.exists():
        raise FileExistsError("run output already exists")
    staging.mkdir()
    try:
        payloads = {
            "samples.jsonl": "".join(
                json.dumps(asdict(sample), ensure_ascii=False, sort_keys=True) + "\n"
                for sample in run.samples
            ),
            "warmups.jsonl": "".join(
                json.dumps(asdict(sample), ensure_ascii=False, sort_keys=True) + "\n"
                for sample in run.warmups
            ),
            "summary.json": json.dumps(
                {**header, **summary}, ensure_ascii=False, indent=2, sort_keys=True
            )
            + "\n",
            "summary.md": summary_markdown_v4(summary, header),
        }
        checksums = []
        for name, content in payloads.items():
            data = content.encode("utf-8")
            (staging / name).write_bytes(data)
            checksums.append(f"{_sha256(data)}  {name}")
        (staging / "checksums.sha256").write_bytes(
            ("\n".join(checksums) + "\n").encode("utf-8")
        )
        staging.replace(final_dir)
    except Exception:
        if staging.exists():
            shutil.rmtree(staging)
        raise
    return final_dir


def validate_profile_v4(
    *,
    dataset: BenchmarkDatasetV4,
    dataset_hash: str,
    policy: EvaluationPolicyV4,
    evaluator_bytes: bytes | None = None,
) -> None:
    """Refuse to run unless every pinned input matches the policy file."""
    if dataset_hash != policy.datasetSha256:
        raise ValueError("v4 dataset hash does not match policy")
    if dataset.evaluationDate != policy.evaluationDate:
        raise ValueError("v4 evaluation date does not match policy")
    if len(dataset.cases) != policy.caseCount:
        raise ValueError("v4 case count does not match policy")
    if prompt_manifest_v4(dataset, policy.variants) != policy.promptSha256ByVariantCase:
        raise ValueError("v4 prompt manifest does not match")
    if _canonical_json_sha256(llm_answer_json_schema()) != policy.responseSchemaSha256:
        raise ValueError("v4 response schema hash does not match")
    evaluator = Path(__file__).read_bytes() if evaluator_bytes is None else evaluator_bytes
    if _sha256(evaluator) != policy.evaluatorSha256:
        raise ValueError("v4 evaluator hash does not match")
    if total_calls_v4(dataset, policy) != policy.totalCalls:
        raise ValueError("v4 call count does not match policy")


def current_pins_v4(dataset_path: Path = DATASET_V4_PATH) -> dict[str, Any]:
    """Values to copy into the policy after an intended dataset/prompt change."""
    dataset, dataset_hash = load_dataset_v4(dataset_path)
    return {
        "datasetSha256": dataset_hash,
        "evaluationDate": dataset.evaluationDate.isoformat(),
        "caseCount": len(dataset.cases),
        "promptSha256ByVariantCase": prompt_manifest_v4(dataset),
        "responseSchemaSha256": _canonical_json_sha256(llm_answer_json_schema()),
        "evaluatorSha256": _sha256(Path(__file__).read_bytes()),
    }


def _parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Pinned chatbot answer prompt benchmark v4"
    )
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--print-pins", action="store_true")
    mode.add_argument("--live", action="store_true")
    parser.add_argument("--confirm-calls", type=int)
    parser.add_argument("--env-file", type=Path)
    parser.add_argument("--dataset", type=Path, default=DATASET_V4_PATH)
    parser.add_argument("--policy", type=Path, default=POLICY_V4_PATH)
    parser.add_argument(
        "--output-dir", type=Path, default=Path("../output/prompt-eval")
    )
    return parser


def select_v4_providers(providers: Mapping[str, Any]) -> dict[str, Any]:
    return {model: providers[model] for model in V4_MODELS}


class _TwoModelClient(GmsProductionClient):
    """The v3 client normalizes outcomes; v4 uses at most two of its models."""

    def __init__(self, providers: Mapping[str, Any]) -> None:
        self.providers = select_v4_providers(providers)
        self.response_schema = llm_answer_json_schema()


def confirmation_phrase(total_calls: int) -> str:
    return f"GMS {total_calls}회 실행"


def require_human_confirmation(
    total_calls: int,
    models: Sequence[str],
    *,
    is_tty: Callable[[], bool],
    read_line: Callable[[str], str],
) -> None:
    """Refuse unless a person at a terminal types the exact phrase."""
    if not is_tty():
        raise ValueError(
            "live benchmark needs a person at an interactive terminal; "
            "CI, scripts and agents are refused"
        )
    phrase = confirmation_phrase(total_calls)
    print(
        f"공용 GMS 키로 {', '.join(models)} 모델을 총 {total_calls}회 호출합니다.\n"
        f"계속하려면 '{phrase}'를 정확히 입력하세요.",
        file=sys.stderr,
    )
    if read_line("> ").strip() != phrase:
        raise ValueError("confirmation phrase did not match; nothing was called")


async def _run_live(
    arguments: argparse.Namespace,
    *,
    is_tty: Callable[[], bool],
    read_line: Callable[[str], str],
) -> Path:
    dataset, dataset_hash = load_dataset_v4(arguments.dataset)
    policy, policy_hash = load_policy_v4(arguments.policy)
    validate_profile_v4(dataset=dataset, dataset_hash=dataset_hash, policy=policy)
    if arguments.confirm_calls != policy.totalCalls:
        raise ValueError(
            f"--confirm-calls must equal the pinned call count {policy.totalCalls}"
        )
    if arguments.env_file is None or not arguments.env_file.is_file():
        raise ValueError("live benchmark requires an env file")
    require_human_confirmation(
        policy.totalCalls, policy.models, is_tty=is_tty, read_line=read_line
    )
    settings = GmsModelSuiteSettings.from_mapping(dotenv_values(arguments.env_file))
    if (settings.gemini_model, settings.openai_model) != V4_MODELS:
        raise ValueError("configured model ids do not match v4 policy")
    providers = create_gms_production_fit_suite(
        settings, response_schema=CHATBOT_ANSWER_RESPONSE_SCHEMA
    )
    started = datetime.now(timezone.utc)
    run = await PromptBenchmarkRunnerV4(_TwoModelClient(providers)).run(
        dataset, policy
    )
    header = {
        "run_id": started.strftime("%Y%m%dT%H%M%S%fZ"),
        "started_at": started.isoformat(),
        "finished_at": datetime.now(timezone.utc).isoformat(),
        "evaluation_date": dataset.evaluationDate.isoformat(),
        "dataset_sha256": dataset_hash,
        "policy_sha256": policy_hash,
        "models": list(policy.models),
        "variants": list(policy.variants),
        "repetitions": policy.repetitions,
        "total_calls": policy.totalCalls,
    }
    return write_results_v4(
        arguments.output_dir, run, summarize_v4(run, policy), header
    )


def main(
    argv: Sequence[str] | None = None,
    *,
    is_tty: Callable[[], bool] = lambda: sys.stdin.isatty() and sys.stderr.isatty(),
    read_line: Callable[[str], str] = input,
) -> int:
    arguments = _parser().parse_args(argv)
    if arguments.print_pins:
        print(json.dumps(current_pins_v4(arguments.dataset), ensure_ascii=False, indent=2))
        return 0
    try:
        output = asyncio.run(
            _run_live(arguments, is_tty=is_tty, read_line=read_line)
        )
    except ValueError as exc:
        # Preflight messages name only pinned values, never credentials.
        print(f"evaluation failed: {exc}", file=sys.stderr)
        return 1
    except Exception as exc:
        print(f"evaluation failed: {type(exc).__name__}", file=sys.stderr)
        return 1
    print(f"evaluation complete: {output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
