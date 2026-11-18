"""Before/After comparison table. Quality first, efficiency second, no invented rates.

Rules (fixed before any run, see experiment/protocol.md):
1. Only execute-mode runs with a finished evaluation phase count as samples.
2. A task is "비교 불가" unless both arms have at least MIN_SAMPLES samples.
3. Quality is compared first: hidden-test pass rate, AC rate (human, blind), regressions.
   If After is worse on any quality metric, efficiency gains are not reported as improvement.
4. Ratios are printed only when both sides are measured; unmeasured stays "미측정".
5. The Before arm is a control reproduced now, not a pre-harness historical baseline.
6. A task whose samples mix model ids, or whose After samples mix harness versions, is
   "비교 불가": the difference could come from the model or harness change, not the arm.
"""

from __future__ import annotations

import statistics

from .store import Store, version_label

MIN_SAMPLES = 2
BEFORE_LABEL = "Before(현재 재현 비교군, 과거 기준선 아님)"


def _sum_tokens(run: dict, kind: str):
    values, unmeasured = [], 0
    for phase in run["phases"]:
        if phase["kind"] != "agent" or phase["key"] == "evaluation":
            continue
        for attempt in phase["attempts"]:
            if attempt["status"] not in ("SUCCEEDED", "FAILED"):
                continue
            value = (attempt.get("tokens") or {}).get(kind)
            if isinstance(value, int):
                values.append(value)
            else:
                unmeasured += 1
    if unmeasured or not values:
        return None  # one unmeasured attempt makes the run total unknown
    return sum(values)


def _cost(run: dict):
    values = []
    for phase in run["phases"]:
        for attempt in phase["attempts"]:
            if phase["kind"] == "agent" and attempt["status"] in ("SUCCEEDED", "FAILED"):
                if not isinstance(attempt.get("cost_usd_estimate"), (int, float)):
                    return None
                values.append(attempt["cost_usd_estimate"])
    return round(sum(values), 4) if values else None


def _work_ms(run: dict):
    """Arm working time: run wall clock minus the shared evaluation phase."""
    if run.get("duration_ms") is None:
        return None
    spent = sum(a["duration_ms"] for p in run["phases"] if p["key"] in ("setup", "evaluation")
                for a in p["attempts"])
    return run["duration_ms"] - spent


def sample(run: dict, evaluation: dict | None) -> dict | None:
    if run["mode"] != "execute" or run.get("purpose", "experiment") != "experiment":
        return None  # verify runs and free scoring checks are never Before/After samples
    phase = next((p for p in run["phases"] if p["key"] == "evaluation"), None)
    if not phase or not phase["attempts"]:
        return None
    eval_attempt = phase["attempts"][-1]
    if eval_attempt["status"] not in ("SUCCEEDED", "FAILED"):
        return None
    retries = sum(max(0, len(p["attempts"]) - 1) for p in run["phases"] if p["key"] != "evaluation")
    return {
        "run_id": run["run_id"], "arm": run["arm"], "task_id": run["task_id"],
        "experiment_id": run.get("experiment_id"),
        "model_id": run.get("model_id"), "harness_version": version_label(run.get("harness_version")),
        "hidden_pass": eval_attempt["status"] == "SUCCEEDED",
        "work_ms": _work_ms(run),
        "input_tokens": _sum_tokens(run, "input"), "output_tokens": _sum_tokens(run, "output"),
        "cost_usd_estimate": _cost(run), "retries": retries,
        "gate_passed": next((p["attempts"][-1]["status"] == "SUCCEEDED" for p in run["phases"]
                             if p["key"] == "gate" and p["attempts"]), None),
        "human_minutes": (evaluation or {}).get("human_minutes"),
        "human_interventions": (evaluation or {}).get("human_interventions"),
        "ac_rate": (evaluation["ac_met"] / evaluation["ac_total"]
                    if evaluation and evaluation.get("ac_total") else None),
        "regressions": (evaluation or {}).get("regressions"),
    }


def _agg(values, fn):
    measured = [v for v in values if v is not None]
    if not values:
        return None, 0, 0
    if len(measured) != len(values):
        return None, len(measured), len(values)
    return fn(measured), len(measured), len(values)


def build(store: Store) -> dict:
    evaluations = {row["run_id"]: row for row in store.read("evaluations.jsonl")}
    samples = [s for s in (sample(r, evaluations.get(r["run_id"])) for r in store.list_runs()) if s]
    keys = sorted({(s["experiment_id"] or "", s["task_id"]) for s in samples})
    rows = []
    for experiment, task in keys:
        arms = {}
        for arm in ("before", "after"):
            group = [s for s in samples if s["task_id"] == task and s["arm"] == arm
                     and (s["experiment_id"] or "") == experiment]
            arms[arm] = {
                "n": len(group),
                "hidden_pass_rate": _agg([1.0 if s["hidden_pass"] else 0.0 for s in group],
                                         statistics.mean)[0],
                "ac_rate": _agg([s["ac_rate"] for s in group], statistics.mean)[0],
                "regressions": _agg([s["regressions"] for s in group], sum)[0],
                "median_work_ms": _agg([s["work_ms"] for s in group], statistics.median)[0],
                "median_input_tokens": _agg([s["input_tokens"] for s in group], statistics.median)[0],
                "median_output_tokens": _agg([s["output_tokens"] for s in group], statistics.median)[0],
                "median_cost_usd_estimate": _agg([s["cost_usd_estimate"] for s in group],
                                                 statistics.median)[0],
                "retries": sum(s["retries"] for s in group),
                "gate_pass_rate": _agg([None if s["gate_passed"] is None else float(s["gate_passed"])
                                        for s in group], statistics.mean)[0] if arm == "after" else None,
                "median_human_minutes": _agg([s["human_minutes"] for s in group],
                                             statistics.median)[0],
                "median_human_interventions": _agg([s["human_interventions"] for s in group],
                                                   statistics.median)[0],
                "models": sorted({s["model_id"] or "unknown" for s in group}),
                "harness_versions": sorted({s["harness_version"] or "unknown" for s in group}),
            }
        rows.append({"experiment_id": experiment, "task_id": task, **arms,
                     "verdict": verdict(arms["before"], arms["after"])})
    return {"min_samples": MIN_SAMPLES, "before_label": BEFORE_LABEL, "samples": len(samples),
            "tasks": rows}


def verdict(before: dict, after: dict) -> str:
    if before["n"] < MIN_SAMPLES or after["n"] < MIN_SAMPLES:
        return "비교 불가(표본 부족)"
    if len(set(before["models"]) | set(after["models"])) > 1:
        return "비교 불가(모델 혼재)"
    if len(after["harness_versions"]) > 1:
        return "비교 불가(After 하네스 버전 혼재)"
    quality = []
    for key, higher_is_better in (("hidden_pass_rate", True), ("ac_rate", True),
                                  ("regressions", False)):
        b, a = before[key], after[key]
        if a is None or b is None:
            quality.append("미측정")
        elif a == b:
            quality.append("동등")
        else:
            quality.append("우위" if (a > b) == higher_is_better else "열위")
    if "열위" in quality:
        return "품질 열위: 효율 지표와 무관하게 개선으로 보지 않음"
    if "미측정" in quality:
        return "품질 미측정 항목 있음: 판정 보류"
    return "품질 " + ("우위" if "우위" in quality else "동등") + ": 효율 지표는 표의 원자료로 판단"


def _fmt(value, kind=""):
    if value is None:
        return "미측정"
    if kind == "rate":
        return f"{value * 100:.0f}%"
    if kind == "ms":
        return f"{value / 1000:.1f}s"
    if kind == "usd":
        return f"${value:.4f}(추정)"
    return f"{value:g}" if isinstance(value, float) else str(value)


def to_markdown(report: dict) -> str:
    lines = [
        f"- 표본: 채점 완료 실행 {report['samples']}건, 과제·조건별 최소 {report['min_samples']}건이어야 비교",
        f"- Before = {report['before_label']}",
        "- 비용은 Claude Code CLI 단가표 추정이며 실제 청구액이 아님",
        "",
        "| 실험 | 과제 | 조건 | n | 숨긴 테스트 통과 | AC 충족 | 회귀 | 작업 시간(중앙) | 입력 토큰 | 출력 토큰 "
        "| 비용 | 재시도 | 게이트 통과 | 사람 개입(분) | 사람 개입(횟수) | 모델 | 하네스 버전 | 판정 |",
        "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|",
    ]
    if not report["tasks"]:
        lines.append("| — | — | — | 0 | 미측정 | 미측정 | 미측정 | 미측정 | 미측정 | 미측정 | 미측정 | — | — "
                     "| 미측정 | 미측정 | — | — | 비교 불가(실행 없음) |")
    for row in report["tasks"]:
        for arm in ("before", "after"):
            data = row[arm]
            lines.append(
                f"| {row['experiment_id']} | {row['task_id']} | {arm} | {data['n']} | {_fmt(data['hidden_pass_rate'], 'rate')} "
                f"| {_fmt(data['ac_rate'], 'rate')} | {_fmt(data['regressions'])} "
                f"| {_fmt(data['median_work_ms'], 'ms')} | {_fmt(data['median_input_tokens'])} "
                f"| {_fmt(data['median_output_tokens'])} | {_fmt(data['median_cost_usd_estimate'], 'usd')} "
                f"| {data['retries']} | {_fmt(data['gate_pass_rate'], 'rate') if arm == 'after' else '—'} "
                f"| {_fmt(data['median_human_minutes'])} | {_fmt(data['median_human_interventions'])} "
                f"| {', '.join(data['models']) or '—'} | {', '.join(data['harness_versions']) or '—'} "
                f"| {row['verdict'] if arm == 'after' else ''} |")
    return "\n".join(lines) + "\n"
