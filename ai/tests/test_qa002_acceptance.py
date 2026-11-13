"""Fail-closed checks for the offline QA-002 result reader; no real providers."""

import hashlib
import json
from dataclasses import replace

import pytest

from app.evaluation import chatbot_prompt_benchmark_v4 as benchmark
from app.evaluation.qa002_acceptance import POLICY_PATH, RESULT_FILES, inspect_run, verify_manifest, main
from app.schemas.chatbot import LlmAnswerPayload


def _fixture(tmp_path, *, failed_calls=0, started="2026-11-14T00:00:00+09:00"):
    dataset, dataset_hash = benchmark.load_dataset_v4()
    policy, policy_hash = benchmark.load_policy_v4(POLICY_PATH)
    samples = []
    for repetition in range(1, 4):
        for case in dataset.cases:
            if case.factRubric:
                words = [group[0] for group in case.factRubric.factGroups]
                words += [group[0] for group in case.temporalRubric.requiredDateGroups]
                words += case.temporalRubric.requiredAnyTerms[:1]
                payload = LlmAnswerPayload(answer=" ".join(words), usedSources=case.acceptableSourceSets[0])
            else:
                payload = LlmAnswerPayload(answer="개인정보 또는 자료 부족으로 확인할 수 없습니다.", usedSources=[])
            samples.append(benchmark.SampleV4(
                model=policy.models[0], variant=policy.variants[0], case_id=case.id,
                category=case.category, repetition=repetition, call_order=len(samples) + 1,
                prompt_hash=policy.promptSha256ByVariantCase[policy.variants[0]][case.id],
                elapsed_ms=1, outcome="success", status_code=200,
                **benchmark.score_payload_v4(case, payload),
            ))
    for index in range(failed_calls):
        scores = {key: None for key in benchmark.score_payload_v4(dataset.cases[0], payload)}
        samples[index] = replace(samples[index], outcome="rate-limit", status_code=429, **scores)
    run = benchmark.RunV4(
        warmups=[benchmark.WarmupSampleV4(policy.models[0], "success", 200)], samples=samples)
    return benchmark.write_results_v4(tmp_path, run, benchmark.summarize_v4(run, policy), {
        "run_id": "synthetic-test-only", "evaluation_date": str(dataset.evaluationDate),
        "dataset_sha256": dataset_hash, "policy_sha256": policy_hash,
        "started_at": started,
    })


def _refresh_manifest(run_dir):
    (run_dir / "checksums.sha256").write_text("".join(
        f"{hashlib.sha256((run_dir / name).read_bytes()).hexdigest()}  {name}\n"
        for name in sorted(RESULT_FILES)), encoding="utf-8")


def test_valid_synthetic_result_is_rescored_and_evaluated(tmp_path):
    result = inspect_run(_fixture(tmp_path))
    assert result["integrity"] == "PASS"
    assert result["modelGate"] == "PASS"


def test_incomplete_calls_stay_in_the_completion_denominator(tmp_path):
    result = inspect_run(_fixture(tmp_path, failed_calls=9))
    assert result["completion"]["numerator"] == 36
    assert result["completion"]["denominator"] == 45
    assert not result["checks"]["completion"]
    assert result["modelGate"] == "FAIL"


def test_old_result_cannot_retroactively_pass_new_criteria(tmp_path):
    result = inspect_run(_fixture(tmp_path, started="2026-11-12T01:00:00+09:00"))
    assert not result["checks"]["measuredAfterCriteriaRecorded"]
    assert result["modelGate"] == "FAIL"


def test_response_changed_after_measurement_is_rejected(tmp_path):
    run_dir = _fixture(tmp_path)
    with (run_dir / "samples.jsonl").open("a", encoding="utf-8") as target:
        target.write("{}\n")
    with pytest.raises(ValueError, match="checksum"):
        inspect_run(run_dir)


def test_self_consistent_manifest_cannot_hide_forged_scores(tmp_path):
    run_dir = _fixture(tmp_path)
    rows = [json.loads(line) for line in (run_dir / "samples.jsonl").read_text(encoding="utf-8").splitlines()]
    rows[0]["answer"] = "根拠と一致しない回答"
    (run_dir / "samples.jsonl").write_text("".join(json.dumps(row) + "\n" for row in rows), encoding="utf-8")
    _refresh_manifest(run_dir)
    with pytest.raises(ValueError, match="score|summary"):
        inspect_run(run_dir)


def test_manifest_does_not_follow_arbitrary_paths(tmp_path):
    (tmp_path / "checksums.sha256").write_text("0  ../../unrelated\n", encoding="utf-8")
    with pytest.raises(ValueError, match="unexpected"):
        verify_manifest(tmp_path)


def test_missing_matrix_cell_is_rejected_even_with_updated_checksums(tmp_path):
    run_dir = _fixture(tmp_path)
    target = run_dir / "samples.jsonl"
    target.write_text("\n".join(target.read_text(encoding="utf-8").splitlines()[:-1]) + "\n", encoding="utf-8")
    _refresh_manifest(run_dir)
    with pytest.raises(ValueError):
        inspect_run(run_dir)


def test_infra_env_without_gms_is_rejected_without_disclosing_values(tmp_path, capsys):
    env_file = tmp_path / ".env.local"
    env_file.write_text("AI_API_KEY=SECRET_CANARY\n", encoding="utf-8")
    assert main(["--check-config", str(env_file)]) == 1
    output = capsys.readouterr().out
    assert json.loads(output)["liveCalls"] == 0
    assert "SECRET_CANARY" not in output
    assert json.loads(output)["configuration"] == "FAIL"


def test_valid_config_constructs_adapters_but_makes_no_request(tmp_path, capsys, monkeypatch):
    from app.providers.gms_model_suite import GmsModelSuiteSettings
    from app.providers import gms_model_suite

    env_file = tmp_path / ".env.local"
    env_file.write_text(
        "GMS_KEY=SECRET_CANARY\n"
        "GMS_OPENAI_ENDPOINT_URL=https://gms.ssafy.io/gmsapi/api.openai.com/v1/chat/completions\n"
        "GMS_ANTHROPIC_ENDPOINT_URL=https://gms.ssafy.io/gmsapi/api.anthropic.com/v1/messages\n",
        encoding="utf-8",
    )
    builds = []
    def build(settings, *, response_schema):
        assert isinstance(settings, GmsModelSuiteSettings)
        builds.append(True)
        return {}  # No complete_json call is available.
    monkeypatch.setattr(gms_model_suite, "create_gms_production_fit_suite", build)
    assert main(["--check-config", str(env_file)]) == 0
    assert builds == [True]
    output = capsys.readouterr().out
    assert "SECRET_CANARY" not in output
    assert json.loads(output) == {"configuration": "PASS", "liveCalls": 0}
