"""Command line entry: python -m agentpoc <command> (run from tools/agent-poc)."""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
import time
from pathlib import Path

from . import blind, compare, history, metrics, otlp, panel
from .pipeline import AFTER_PHASES, BEFORE_PHASES, EVALUATION, SETUP, RunConfig, Runner
from .store import Store

POC_ROOT = Path(__file__).resolve().parents[1]
# tools/agent-poc -> repository root. Inside the exporter container the code sits at /app,
# which has no repository above it; only serve-metrics runs there.
REPO_ROOT = POC_ROOT.parents[1] if len(POC_ROOT.parents) > 1 else POC_ROOT
DEFAULT_DATA = POC_ROOT / "data"
# Outside the repository and outside the guarded worktree folder: C:/SSAFY/f104-poc-runs
_ROOT_PARENT = REPO_ROOT.parent.parent if REPO_ROOT.parent.name.endswith("-worktrees") else REPO_ROOT.parent
DEFAULT_RUNS = _ROOT_PARENT / "f104-poc-runs"
DEFAULT_PROJECT = Path.home() / ".claude" / "projects" / "C--SSAFY-S15P31F104"


def load_arms() -> dict:
    arms = json.loads((POC_ROOT / "experiment" / "arms.json").read_text(encoding="utf-8"))
    arms["prompt_dir"] = str(POC_ROOT / arms["prompt_dir"])
    for arm in arms["arms"].values():  # the agent runs inside the workspace: make config paths absolute
        args = arm.get("claude_args", [])
        for i, value in enumerate(args[:-1]):
            if value == "--mcp-config":
                args[i + 1] = str(POC_ROOT / args[i + 1])
    if not arms.get("harness_version"):
        # Full hash: git's short hash grows with the repository, so its length is not stable.
        result = subprocess.run(["git", "-C", str(REPO_ROOT), "log", "-1", "--format=%H", "--", ".claude"],
                                capture_output=True, text=True)
        arms["harness_version"] = result.stdout.strip() or None
    return arms


def load_tasks() -> list[dict]:
    return json.loads((POC_ROOT / "experiment" / "tasks.json").read_text(encoding="utf-8"))["tasks"]


def roles() -> dict[str, bool]:
    seen = {}
    for phase in [SETUP] + AFTER_PHASES + BEFORE_PHASES + [EVALUATION]:
        seen[phase.key] = phase.implemented
    return seen


def exporter(endpoint: str):
    return lambda run: otlp.send(run, endpoint)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="agentpoc")
    parser.add_argument("--data", default=str(DEFAULT_DATA))
    sub = parser.add_subparsers(dest="command", required=True)

    imp = sub.add_parser("import-history", help="harness-era Claude sessions + merge-gate files")
    imp.add_argument("--project-dir", default=str(DEFAULT_PROJECT))
    imp.add_argument("--dev-loop-dir", default=str(REPO_ROOT / "privateDocs" / "dev-loop"))

    run = sub.add_parser("run", help="start a run (verify mode by default)")
    run.add_argument("task_id")
    run.add_argument("--arm", choices=["before", "after"], required=True)
    run.add_argument("--mode", choices=["verify", "execute"], default="verify")
    run.add_argument("--allow-llm", action="store_true", help="paid Claude calls (needs approval)")
    run.add_argument("--experiment", default="exp-001", help="pilot runs use a separate id, e.g. pilot-001")
    run.add_argument("--max-attempts", type=int, default=3, help="per phase, 1 = no automatic retry")
    run.add_argument("--run-budget-usd", type=float, default=None,
                     help="stop before an agent call that could pass this CLI-estimated spend")
    run.add_argument("--budget-per-call", type=float, default=None,
                     help="override --max-budget-usd in arms.json for this run")
    run.add_argument("--runs-root", default=str(DEFAULT_RUNS))
    run.add_argument("--otlp", default=None, help="loopback OTLP endpoint, e.g. http://127.0.0.1:4318/v1/traces")

    res = sub.add_parser("resume", help="resume the failed phase of an execute run")
    res.add_argument("run_id")
    res.add_argument("--allow-llm", action="store_true")
    res.add_argument("--runs-root", default=str(DEFAULT_RUNS))

    exp = sub.add_parser("export-traces", help="send stored runs to the OTLP collector")
    exp.add_argument("--otlp", default=otlp.DEFAULT_ENDPOINT)

    met = sub.add_parser("serve-metrics", help="Prometheus /metrics from the store")
    met.add_argument("--port", type=int, default=9464)
    met.add_argument("--bind", default="127.0.0.1", help="0.0.0.0 only inside the compose network")

    pan = sub.add_parser("serve-panel", help="developer control panel on 127.0.0.1")
    pan.add_argument("--port", type=int, default=8765)
    pan.add_argument("--allow-execute", action="store_true")
    pan.add_argument("--allow-llm", action="store_true")
    pan.add_argument("--runs-root", default=str(DEFAULT_RUNS))
    pan.add_argument("--grafana", default="http://127.0.0.1:3000")
    pan.add_argument("--otlp", default=None)

    sub.add_parser("compare", help="print the Before/After table")

    bpk = sub.add_parser("blind-pack", help="code-named diff + rubric per experiment run for blind grading")
    bpk.add_argument("--experiment", required=True)
    bsc = sub.add_parser("blind-score", help="record a blind grade by code")
    bsc.add_argument("code")
    bsc.add_argument("--ac-met", type=float)
    bsc.add_argument("--ac-total", type=float)
    bsc.add_argument("--regressions", type=float)
    bsc.add_argument("--human-minutes", type=float)
    bsc.add_argument("--human-interventions", type=int,
                     help="times a person stepped in (fixed a file, re-prompted, unblocked the run)")

    args = parser.parse_args(argv)
    store = Store(args.data)

    if args.command == "blind-pack":
        print(json.dumps(blind.pack(store, Path(args.data) / "blind", POC_ROOT, args.experiment)))
        return 0
    if args.command == "blind-score":
        print(json.dumps(blind.score(store, Path(args.data) / "blind", args.code, {
            "ac_met": args.ac_met, "ac_total": args.ac_total,
            "regressions": args.regressions, "human_minutes": args.human_minutes,
            "human_interventions": args.human_interventions})))
        return 0

    if args.command == "import-history":
        sessions = history.import_sessions(Path(args.project_dir))
        gates = history.import_gates(Path(args.dev_loop_dir))
        store.replace_all("history.jsonl", sessions + gates)
        print(json.dumps({"sessions": len(sessions), "gates": len(gates)}))
        return 0
    if args.command in ("run", "resume"):
        tasks = {t["task_id"]: t for t in load_tasks()}
        previous = None
        if args.command == "run":
            task = tasks[args.task_id]
            arm, mode = args.arm, args.mode
        else:
            previous = store.load_run(args.run_id)
            if previous is None:
                print("RUN_NOT_FOUND", file=sys.stderr)
                return 2
            task, arm, mode = tasks[previous["task_id"]], previous["arm"], "execute"
        arms = load_arms()
        per_call = getattr(args, "budget_per_call", None)
        if per_call is not None:
            for arm_conf in arms["arms"].values():
                claude_args = arm_conf.get("claude_args", [])
                if "--max-budget-usd" in claude_args:
                    claude_args[claude_args.index("--max-budget-usd") + 1] = f"{per_call:g}"
        config = RunConfig(repo=REPO_ROOT, runs_root=Path(args.runs_root), store=store,
                           arms=arms, task=task, arm=arm, mode=mode,
                           max_attempts=(getattr(args, "max_attempts", None)
                                         or (previous or {}).get("max_attempts", 3)),
                           run_budget_usd=(getattr(args, "run_budget_usd", None) if args.command == "run"
                                           else (previous or {}).get("run_budget_usd")),
                           allow_llm=args.allow_llm,
                           experiment_id=getattr(args, "experiment", None) or (previous or {}).get("experiment_id", "exp-001"),
                           exporter=exporter(args.otlp) if getattr(args, "otlp", None) else None)
        runner = Runner(config)
        result = runner.start() if args.command == "run" else runner.resume(args.run_id)
        print(json.dumps({"run_id": result["run_id"], "status": result["status"],
                          "phases": {p["key"]: (p["attempts"][-1]["status"] + (
                              ":" + p["attempts"][-1]["error_class"] if p["attempts"][-1]["error_class"] else ""))
                                     for p in result["phases"] if p["attempts"]}},
                         ensure_ascii=False))
        return 0
    if args.command == "export-traces":
        sent = 0
        for run_record in store.list_runs():
            otlp.send(run_record, args.otlp)
            sent += 1
        print(json.dumps({"sent": sent}))
        return 0
    if args.command == "serve-metrics":
        if args.bind != "127.0.0.1" and not Path("/.dockerenv").exists():
            print("--bind other than 127.0.0.1 is only allowed inside the compose container", file=sys.stderr)
            return 2
        server = metrics.serve(store, roles(), args.port, args.bind)
        print(f"metrics on http://{args.bind}:{args.port}/metrics", flush=True)
        _wait(server)
        return 0
    if args.command == "serve-panel":
        ctx = panel.PanelContext(store=store, repo=REPO_ROOT, runs_root=Path(args.runs_root),
                                 arms=load_arms(), tasks=load_tasks(),
                                 allow_execute=args.allow_execute, allow_llm=args.allow_llm,
                                 grafana_url=args.grafana,
                                 exporter=exporter(args.otlp) if args.otlp else None)
        server = panel.serve(ctx, args.port)
        print(f"panel on http://127.0.0.1:{args.port}/", flush=True)
        _wait(server)
        return 0
    if args.command == "compare":
        print(compare.to_markdown(compare.build(store)))
        return 0
    return 1


def _wait(server) -> None:
    try:
        while True:
            time.sleep(3600)
    except KeyboardInterrupt:
        server.shutdown()


if __name__ == "__main__":
    raise SystemExit(main())
