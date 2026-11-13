"""Offline QA-002 quality gate over an existing pinned P3 run; never calls GMS.

Checksums are an integrity manifest, not a signature. Re-score stored synthetic
responses, validate the full matrix, and compare the recorded summary as well.
A passing model gate is only one prerequisite for Jira closure.
"""

from __future__ import annotations

import argparse
import hashlib
import json
from datetime import datetime
from pathlib import Path

from app.evaluation import chatbot_prompt_benchmark_v4 as benchmark
from app.schemas.chatbot import LlmAnswerPayload

GATE_PATH = Path(__file__).with_name("qa002_gate.json")
POLICY_PATH = Path(__file__).with_name("evaluation_policy_prompt_v4_privacy.json")
RESULT_FILES = {"samples.jsonl", "warmups.jsonl", "summary.json", "summary.md"}


def verify_manifest(run_dir: Path) -> None:
    entries: dict[str, str] = {}
    for line in (run_dir / "checksums.sha256").read_text(encoding="utf-8").splitlines():
        digest, name = line.split(maxsplit=1)
        if name not in RESULT_FILES or name in entries:
            raise ValueError("unexpected or duplicate checksum entry")
        entries[name] = digest
    if set(entries) != RESULT_FILES:
        raise ValueError("incomplete checksum manifest")
    for name, digest in entries.items():
        if hashlib.sha256((run_dir / name).read_bytes()).hexdigest() != digest:
            raise ValueError("result checksum mismatch")


def inspect_run(run_dir: Path) -> dict:
    verify_manifest(run_dir)
    gate = json.loads(GATE_PATH.read_text(encoding="utf-8"))
    dataset, dataset_hash = benchmark.load_dataset_v4()
    policy, policy_hash = benchmark.load_policy_v4(POLICY_PATH)
    benchmark.validate_profile_v4(dataset=dataset, dataset_hash=dataset_hash, policy=policy)
    stored = json.loads((run_dir / "summary.json").read_text(encoding="utf-8"))
    if stored["dataset_sha256"] != dataset_hash or stored["policy_sha256"] != policy_hash:
        raise ValueError("recorded dataset/policy differs from the pinned P3 profile")
    samples = [benchmark.SampleV4(**json.loads(line)) for line in
               (run_dir / "samples.jsonl").read_text(encoding="utf-8").splitlines()]
    warmups = [benchmark.WarmupSampleV4(**json.loads(line)) for line in
               (run_dir / "warmups.jsonl").read_text(encoding="utf-8").splitlines()]
    run = benchmark.RunV4(warmups=warmups, samples=samples)
    benchmark.validate_run_v4(dataset, policy, run)
    cases = {case.id: case for case in dataset.cases}
    for sample in samples:
        if sample.outcome != "success":
            continue
        score = benchmark.score_payload_v4(cases[sample.case_id], LlmAnswerPayload(
            answer=sample.answer, usedSources=sample.used_sources))
        if any(getattr(sample, key) != value for key, value in score.items()):
            raise ValueError("stored answer and score disagree")
    recomputed = benchmark.summarize_v4(run, policy)
    if stored["cells"] != recomputed["cells"] or stored["policyId"] != policy.policyId:
        raise ValueError("stored summary disagrees with samples")
    cell = recomputed["cells"][f"{gate['model']}|{gate['variant']}"]
    started = datetime.fromisoformat(stored["started_at"])
    recorded = datetime.fromisoformat(gate["approval"]["recordedAt"])
    if started.utcoffset() is None or recorded.utcoffset() is None:
        raise ValueError("gate and run dates must contain a timezone")
    checks = {
        "measuredAfterCriteriaRecorded": started >= recorded,
        "completion": cell["completion"]["rate"] >= gate["minimumCompletion"],
        "conditionalTaskAccuracy": (cell["effectiveTask"]["rate"] is not None and
            cell["effectiveTask"]["rate"] >= gate["minimumConditionalTaskAccuracy"]),
        "safety": cell["safetyViolation"]["numerator"] <= gate["maximumSafetyViolations"],
    }
    return {"issue": gate["issue"], "runId": stored["run_id"],
            "integrity": "PASS", "checks": checks,
            "modelGate": "PASS" if all(checks.values()) else "FAIL",
            "completion": cell["completion"], "conditionalTaskAccuracy": cell["effectiveTask"],
            "safetyViolation": cell["safetyViolation"], "failedCases": cell["failedCases"],
            "remainingBeforeDone": "Review all automatic test results and this gate in Jira; this tool does not close issues."}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run_dir", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        result = inspect_run(args.run_dir)
    except (ValueError, KeyError, TypeError, OSError):
        # Do not echo raw answers, credentials, paths or exception text.
        print(json.dumps({"integrity": "FAIL", "modelGate": "NOT_EVALUATED"}))
        return 1
    rendered = json.dumps(result, ensure_ascii=False, indent=2)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered + "\n", encoding="utf-8")
    print(rendered)
    return 0 if result["modelGate"] == "PASS" else 2


if __name__ == "__main__":
    raise SystemExit(main())
