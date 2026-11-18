"""Blind human grading: pack each experiment run as a code-named diff + rubric, record scores by code.

A pack never names the arm, model calls, timings or the hidden-test result, and it drops the
After arm's role notes (AGENTPOC_*.md) so the grader cannot tell the conditions apart. The
code → run mapping is written to a separate file the grader must not open.
"""

from __future__ import annotations

import json
import math
import secrets
from pathlib import Path

from .pipeline import git
from .store import Store

EXCLUDE = (":(exclude)AGENTPOC_*",)
EVALUATION_KEYS = ("human_minutes", "human_interventions", "ac_met", "ac_total", "regressions")
EVALUATION_MAX = 100_000


def validate_evaluation(values: dict) -> dict:
    """Human scores shared by blind-score and the panel. Omitted = unmeasured (None), never 0.

    Raises ValueError(<code>) for bool, non-numbers, NaN/inf, negatives, values over the cap and
    a non-integer intervention count. The cap is compared before float conversion so a huge
    integer is refused instead of overflowing.
    """
    out = {}
    for key in EVALUATION_KEYS:
        value = values.get(key)
        if value is not None:
            if (isinstance(value, bool) or not isinstance(value, (int, float))
                    or value < 0 or value > EVALUATION_MAX or not math.isfinite(value)):
                raise ValueError(f"INVALID_{key.upper()}")
            if key == "human_interventions":
                if value != int(value):
                    raise ValueError("INVALID_HUMAN_INTERVENTIONS")  # a count: 0, 1, 2 ...
                value = int(value)
        out[key] = value
    if out["ac_met"] is not None and out["ac_total"] is not None and out["ac_met"] > out["ac_total"]:
        raise ValueError("AC_MET_GT_TOTAL")
    return out


def _work_commit(run: dict) -> str | None:
    """Last checkpoint of the arm's own work (before the shared scoring step restored tests)."""
    checkpoints = run.get("checkpoints") or {}
    keys = [p["key"] for p in run["phases"] if p["key"] not in ("setup", "evaluation")]
    for key in reversed(keys):
        if key in checkpoints:
            return checkpoints[key]
    return None


def pack(store: Store, out_dir: Path, poc_root: Path, experiment_id: str) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    mapping_path = out_dir / "mapping.json"
    mapping = json.loads(mapping_path.read_text(encoding="utf-8")) if mapping_path.exists() else {}
    packed = set(mapping.values())
    created = []
    for run in store.list_runs():
        if (run.get("experiment_id") != experiment_id or run["mode"] != "execute"
                or run.get("purpose", "experiment") != "experiment" or run["run_id"] in packed):
            continue
        workspace = Path(run.get("workspace") or "")
        commit = _work_commit(run)
        if not commit or not workspace.exists():
            continue
        base = git("rev-list", "--max-parents=0", "HEAD", cwd=workspace, text=True).stdout.split()[0]
        patch = git("diff", base, commit, "--", ".", *EXCLUDE, cwd=workspace, text=True).stdout
        code = secrets.token_hex(3)
        while code in mapping:
            code = secrets.token_hex(3)
        target = out_dir / code
        target.mkdir()
        (target / "changes.patch").write_text(patch, encoding="utf-8", newline="\n")
        rubric = poc_root / "experiment" / "rubrics" / f"{run['task_id']}.md"
        if rubric.exists():
            (target / "rubric.md").write_text(rubric.read_text(encoding="utf-8"), encoding="utf-8")
        (target / "README.txt").write_text(
            f"blind code {code} / task {run['task_id']}\n"
            "변경 diff와 기준표만 보고 채점한다. 조건(Before/After)·시간·토큰은 의도적으로 뺐다.\n"
            f"입력: python -X utf8 -m agentpoc blind-score {code} --ac-met N --ac-total M "
            "--regressions R --human-minutes T --human-interventions K\n", encoding="utf-8")
        mapping[code] = run["run_id"]
        created.append(code)
    mapping_path.write_text(json.dumps(mapping, indent=1), encoding="utf-8")
    return {"created": created, "total": len(mapping), "mapping_file": str(mapping_path)}


def score(store: Store, out_dir: Path, code: str, values: dict) -> dict:
    mapping = json.loads((out_dir / "mapping.json").read_text(encoding="utf-8"))
    run_id = mapping.get(code)
    if run_id is None:
        raise KeyError("UNKNOWN_BLIND_CODE")
    run = store.load_run(run_id)
    row = {"schema": "agentpoc.evaluation.v1", "run_id": run_id, "arm": run["arm"],
           "task_id": run["task_id"], "experiment_id": run.get("experiment_id"),
           "blind": True, "blind_code": code}
    row.update(validate_evaluation(values))
    store.append("evaluations.jsonl", row)
    return {"blind_code": code, "recorded": True}
