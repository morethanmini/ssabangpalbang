"""Phase runner for one experiment run (Before or After arm).

Modes
- verify  (default): nothing is executed. Phases become PLANNED / NOT_IMPLEMENTED and every
  command is checked by the guard, so a task definition can be validated for free.
- execute: phases run inside an isolated clone under the runs root. Agent phases also need
  allow_llm=True (paid Claude calls); otherwise they are BLOCKED with LLM_NOT_APPROVED.

Safety
- Workspaces are `git clone --local` copies under the runs root with the origin remote
  removed, so nothing can be pushed and the team checkout/worktrees are never touched.
- Resume never resets a tree: it clones the last checkpoint commit into a new attempt
  workspace and runs the failed phase again, up to the phase's attempt limit.
- Commands must match the arm's allowlist and must not match the deny list.
"""

from __future__ import annotations

import datetime as dt
import hashlib
import json
import os
import re
import subprocess
import uuid
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable

from . import VERSION
from .redact import fingerprint
from .store import Store

PLANNED, RUNNING, SUCCEEDED, FAILED = "PLANNED", "RUNNING", "SUCCEEDED", "FAILED"
BLOCKED, NOT_IMPLEMENTED, SKIPPED = "BLOCKED", "NOT_IMPLEMENTED", "SKIPPED"
MAX_ATTEMPTS = 3  # first attempt + limited retry 2


@dataclass(frozen=True)
class Phase:
    key: str
    label: str
    kind: str              # runner | agent | command | gate
    implemented: bool = True
    role: str | None = None  # agent role prompt id
    note: str = ""


# The harness roles that exist today. BE/FE split agents do not exist in .claude/agents,
# so they are listed as NOT_IMPLEMENTED and never counted as successes.
AFTER_PHASES = [
    Phase("orchestrator", "Orchestrator", "runner", note="POC 러너가 단계 순서·재시도 상한을 결정"),
    Phase("impact", "Impact(영향 조사)", "agent", role="impact"),
    Phase("be_agent", "BE Agent", "agent", implemented=False, note="독립 BE 에이전트 없음(.claude/agents)"),
    Phase("fe_agent", "FE Agent", "agent", implemented=False, note="독립 FE 에이전트 없음(.claude/agents)"),
    Phase("implement", "Implement(주 세션)", "agent", role="implement"),
    Phase("lint_tests", "Lint/Tests", "command"),
    Phase("code_checker", "CodeChecker(리뷰 3종)", "agent", role="review"),
    Phase("gate", "Gate", "gate", note="테스트 통과 + 리뷰 차단 지적 0 + 가드 위반 0"),
]
BEFORE_PHASES = [
    Phase("single_agent", "Single Agent", "agent", role="single"),
]
EVALUATION = Phase("evaluation", "Evaluation(숨긴 채점 테스트)", "command",
                   note="두 조건 공통 채점. 조건의 작업 시간에 넣지 않음")

DENY_PATTERNS = [
    re.compile(p) for p in (
        r"\bgit\s+(push|reset|clean|rebase|stash|restore|filter-branch|remote\s+(add|set-url))\b",
        r"--force\b", r"\bglab\b", r"\bssh\b", r"\bscp\b", r"\bkubectl\b",
        r"docker(-compose)?\s.*prod", r"\bpsql\b", r"ssabangpalbang\.kr", r"p\.ssafy\.io",
        r"lab\.ssafy\.com", r"atlassian\.net", r"\brm\s+-rf\s+/",
    )
]
SAFE_ENV_KEYS = {
    "PATH", "SYSTEMROOT", "SYSTEMDRIVE", "WINDIR", "COMSPEC", "PATHEXT", "TEMP", "TMP",
    "HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "JAVA_HOME", "GRADLE_USER_HOME",
    "NUMBER_OF_PROCESSORS", "PROCESSOR_ARCHITECTURE", "LANG", "PROGRAMFILES", "PROGRAMDATA",
}


class GuardViolation(Exception):
    pass


def check_command(argv: list[str], allow_prefixes: list[list[str]]) -> None:
    joined = " ".join(argv)
    for pattern in DENY_PATTERNS:
        if pattern.search(joined):
            raise GuardViolation(f"DENIED_PATTERN:{pattern.pattern[:40]}")
    if not any(argv[: len(prefix)] == prefix for prefix in allow_prefixes):
        raise GuardViolation("NOT_IN_ALLOWLIST")


def safe_env(extra: dict | None = None) -> dict:
    env = {k: v for k, v in os.environ.items() if k.upper() in SAFE_ENV_KEYS}
    env.update(extra or {})
    return env


def now() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="milliseconds")


def _ms(start: str, end: str) -> int:
    return int((dt.datetime.fromisoformat(end) - dt.datetime.fromisoformat(start)).total_seconds() * 1000)


# --- executors -----------------------------------------------------------------------

@dataclass
class PhaseResult:
    status: str
    error_class: str | None = None
    tokens: dict = field(default_factory=lambda: {
        "input": None, "output": None, "cache_read": None, "cache_creation": None})
    token_source: str | None = None
    cost_usd_estimate: float | None = None
    cost_source: str | None = None
    tests: dict | None = None
    review_blocking: int | None = None
    turns: int | None = None


def run_command(argv: list[str], cwd: Path, timeout: int) -> PhaseResult:
    try:
        completed = subprocess.run(argv, cwd=cwd, env=safe_env(), capture_output=True,
                                   text=True, encoding="utf-8", errors="replace", timeout=timeout,
                                   shell=False)
    except subprocess.TimeoutExpired:
        return PhaseResult(FAILED, "TIMEOUT")
    except OSError:
        return PhaseResult(FAILED, "COMMAND_NOT_FOUND")
    tests = parse_test_counts(completed.stdout + "\n" + completed.stderr)
    if completed.returncode != 0:
        return PhaseResult(FAILED, f"EXIT_{completed.returncode}", tests=tests)
    return PhaseResult(SUCCEEDED, tests=tests)


_GRADLE = re.compile(r"(\d+) tests completed, (\d+) failed(?:, (\d+) skipped)?")
_VITEST = re.compile(r"Tests\s+(?:(\d+) failed \| )?(\d+) passed")
_PYTEST = re.compile(r"Ran (\d+) tests?")


def parse_test_counts(output: str) -> dict | None:
    """Counts from the tool's own summary line. No summary -> None (unmeasured), not zero."""
    if match := _GRADLE.search(output):
        total, failed = int(match.group(1)), int(match.group(2))
        return {"passed": total - failed, "failed": failed, "skipped": int(match.group(3) or 0)}
    if "BUILD SUCCESSFUL" in output and ":test" in output and "tests completed" not in output:
        return None
    if match := _VITEST.search(output):
        return {"passed": int(match.group(2)), "failed": int(match.group(1) or 0), "skipped": 0}
    if match := _PYTEST.search(output):
        failed = 0 if re.search(r"\nOK", output) else None
        return {"passed": None if failed is None else int(match.group(1)), "failed": failed,
                "skipped": 0}
    return None


def parse_claude_json(stdout: str) -> PhaseResult:
    """`claude -p --output-format json` result. Usage present -> measured; else null."""
    try:
        data = json.loads(stdout.strip().splitlines()[-1])
    except (json.JSONDecodeError, IndexError):
        return PhaseResult(FAILED, "AGENT_OUTPUT_UNPARSABLE")
    usage = data.get("usage") or {}
    tokens = {
        "input": usage.get("input_tokens"), "output": usage.get("output_tokens"),
        "cache_read": usage.get("cache_read_input_tokens"),
        "cache_creation": usage.get("cache_creation_input_tokens"),
    }
    measured = any(isinstance(v, int) for v in tokens.values())
    cost = data.get("total_cost_usd")
    status = FAILED if data.get("is_error") else SUCCEEDED
    # Reviewer prompts end with "BLOCKING=<n>"; only that integer is kept, never the text.
    blocking = re.search(r"BLOCKING=(\d+)", str(data.get("result") or ""))
    return PhaseResult(
        status, None if status == SUCCEEDED else "AGENT_ERROR", tokens=tokens,
        review_blocking=int(blocking.group(1)) if blocking else None,
        token_source="provider_usage" if measured else None,
        cost_usd_estimate=cost if isinstance(cost, (int, float)) else None,
        cost_source="claude_code_cli_estimate" if isinstance(cost, (int, float)) else None,
        turns=data.get("num_turns") if isinstance(data.get("num_turns"), int) else None,
    )


# --- runner ------------------------------------------------------------------------

@dataclass
class RunConfig:
    repo: Path                   # source repository to clone (read-only use)
    runs_root: Path              # isolated workspaces live here
    store: Store
    arms: dict                   # arms.json content
    task: dict                   # one task from tasks.json
    arm: str                     # before | after
    mode: str = "verify"
    allow_llm: bool = False
    experiment_id: str = "exp-001"
    environment: str = "local-dev"
    agent_executor: Callable | None = None   # injectable for tests
    exporter: Callable | None = None         # OTLP export hook (best effort)


class Runner:
    def __init__(self, config: RunConfig):
        self.c = config
        if config.mode not in ("verify", "execute"):
            raise ValueError("mode must be verify or execute")
        if config.arm not in ("before", "after"):
            raise ValueError("arm must be before or after")
        self.phases = (AFTER_PHASES if config.arm == "after" else BEFORE_PHASES) + [EVALUATION]
        root = config.runs_root.resolve()
        repo = config.repo.resolve()
        if root == repo or repo in root.parents:
            raise GuardViolation("RUNS_ROOT_INSIDE_REPO")

    # -- public ----------------------------------------------------------------------
    def start(self) -> dict:
        run_id = f"{self.c.arm[0]}{dt.datetime.now():%m%d%H%M%S}-{uuid.uuid4().hex[:6]}"
        spec = self.c.task.get("spec_ref") or ""
        run = {
            "schema": "agentpoc.run.v1", "run_id": run_id,
            "trace_id": hashlib.sha256(run_id.encode()).hexdigest()[:32],
            "experiment_id": self.c.experiment_id, "task_id": self.c.task["task_id"],
            "arm": self.c.arm, "mode": self.c.mode, "allow_llm": self.c.allow_llm,
            "environment": self.c.environment, "agent_version": VERSION,
            "harness_version": self.c.arms.get("harness_version"),
            "model_id": self.c.arms.get("model_id"),
            "repo_commit": self.c.task.get("base_commit"),
            "spec": fingerprint(spec),
            "status": RUNNING, "started_at": now(), "ended_at": None, "duration_ms": None,
            "phases": [{"key": p.key, "label": p.label, "kind": p.kind,
                        "implemented": p.implemented, "note": p.note, "attempts": []}
                       for p in self.phases],
            "checkpoints": {}, "guard_violations": 0,
        }
        self.c.store.save_run(run)
        return self._run_from(run, 0)

    def resume(self, run_id: str) -> dict:
        run = self.c.store.load_run(run_id)
        if run is None:
            raise KeyError(run_id)
        if run["mode"] != "execute":
            raise ValueError("RESUME_ONLY_EXECUTE_MODE")
        index = next((i for i, p in enumerate(run["phases"])
                      if p["implemented"] and p["attempts"]
                      and p["attempts"][-1]["status"] in (FAILED, BLOCKED)), None)
        if index is None:
            raise ValueError("NOTHING_TO_RESUME")
        if len(run["phases"][index]["attempts"]) >= MAX_ATTEMPTS:
            raise ValueError("RETRY_LIMIT")
        run["status"] = RUNNING
        run["allow_llm"] = self.c.allow_llm
        return self._run_from(run, index)

    # -- internals -------------------------------------------------------------------
    def _run_from(self, run: dict, index: int) -> dict:
        workspace = None
        if self.c.mode == "execute":
            workspace = self._prepare_workspace(run, index)
        keys = [p.key for p in self.phases]
        i = index
        while i < len(self.phases):
            phase_def, phase = self.phases[i], run["phases"][i]
            started = now()
            result = self._run_phase(phase_def, run, workspace)
            self._record(run, phase, result, started)
            if result.status == SUCCEEDED and workspace is not None:
                run["checkpoints"][phase["key"]] = self._checkpoint(workspace, phase["key"])
            i += 1
            if self.c.mode == "verify" or phase_def.key == "evaluation":
                continue  # verify mode checks every phase so one dry run lists every gap
            if self._needs_fix(phase_def, result) and self._can_retry(run, "implement"):
                i = keys.index("implement")  # limited automatic retry (After arm)
            elif result.status == BLOCKED:
                break  # nothing was produced; scoring the untouched base would mislead
            elif result.status == FAILED:
                i = keys.index("evaluation")  # stop the arm, still score what it produced
        arm_final = [p["attempts"][-1]["status"] for p in run["phases"]
                     if p["attempts"] and p["key"] != "evaluation" and p["implemented"]]
        if self.c.mode == "verify":
            all_final = arm_final + [p["attempts"][-1]["status"] for p in run["phases"]
                                     if p["key"] == "evaluation" and p["attempts"]]
            run["status"] = BLOCKED if BLOCKED in all_final else "VERIFIED"
        elif FAILED in arm_final:
            run["status"] = FAILED
        elif BLOCKED in arm_final:
            run["status"] = BLOCKED
        else:
            run["status"] = SUCCEEDED
        run["ended_at"] = now()
        run["duration_ms"] = _ms(run["started_at"], run["ended_at"])
        self.c.store.save_run(run)
        if self.c.exporter:
            try:
                self.c.exporter(run)
                run["otlp_export"] = "SENT"
            except Exception:  # noqa: BLE001 - export is best effort; the store is the record
                run["otlp_export"] = "FAILED"
            self.c.store.save_run(run)
        return run

    def _needs_fix(self, phase: Phase, result: PhaseResult) -> bool:
        if self.c.arm != "after":
            return False
        if phase.key == "lint_tests":
            return result.status == FAILED
        if phase.key == "code_checker":
            return result.status == SUCCEEDED and (result.review_blocking or 0) > 0
        return False

    @staticmethod
    def _can_retry(run: dict, key: str) -> bool:
        phase = next(p for p in run["phases"] if p["key"] == key)
        return len(phase["attempts"]) < MAX_ATTEMPTS

    def _run_phase(self, phase: Phase, run: dict, workspace: Path | None) -> PhaseResult:
        if not phase.implemented:
            return PhaseResult(NOT_IMPLEMENTED, "ROLE_NOT_IMPLEMENTED")
        commands = self._commands_for(phase)
        try:
            for subdir, argv in commands:
                check_command(argv, self.c.arms["allow_commands"])
                if Path(subdir).is_absolute() or ".." in Path(subdir).parts:
                    raise GuardViolation("CWD_OUTSIDE_WORKSPACE")
        except GuardViolation as violation:
            run["guard_violations"] += 1
            return PhaseResult(BLOCKED, str(violation))
        if self.c.mode == "verify":
            if phase.kind == "command" and not commands:
                return PhaseResult(BLOCKED, "NO_COMMAND_DEFINED")
            if phase.kind == "agent" and not self.c.task.get("spec_text"):
                return PhaseResult(BLOCKED, "SPEC_NOT_FROZEN")
            return PhaseResult(PLANNED)
        if phase.kind == "runner":
            return PhaseResult(SUCCEEDED)
        if phase.kind == "gate":
            return self._gate(run)
        if phase.kind == "agent":
            if not self.c.allow_llm:
                return PhaseResult(BLOCKED, "LLM_NOT_APPROVED")
            if not self.c.task.get("spec_text"):
                return PhaseResult(BLOCKED, "SPEC_NOT_FROZEN")
            executor = self.c.agent_executor or self._claude
            return executor(phase, run, workspace)
        if phase.key == "evaluation":
            self._materialize_hidden_tests(workspace)
        result = PhaseResult(SUCCEEDED)
        total = {"passed": 0, "failed": 0, "skipped": 0}
        measured = False
        for subdir, argv in commands:
            result = run_command(argv, workspace / subdir, self.c.task.get("timeout_seconds", 1800))
            if result.tests:
                measured = True
                for key in total:
                    total[key] += result.tests.get(key) or 0
            if result.status != SUCCEEDED:
                break
        result.tests = total if measured else None
        return result

    def _commands_for(self, phase: Phase) -> list[tuple[str, list[str]]]:
        """Commands as (sub directory, argv). Entries are {"cwd": "backend", "argv": [...]}."""
        if phase.key == "lint_tests":
            entries = self.c.task.get("check_commands", [])
        elif phase.key == "evaluation":
            entries = (self.c.task.get("hidden_tests") or {}).get("commands", [])
        else:
            return []
        return [(entry.get("cwd", "."), list(entry["argv"])) for entry in entries]

    def _materialize_hidden_tests(self, workspace: Path) -> None:
        """Copy the original MR's tests from the solution commit (the agent never saw them)."""
        hidden = self.c.task.get("hidden_tests") or {}
        for rel in hidden.get("paths", []):
            target = (workspace / rel).resolve()
            if workspace.resolve() not in target.parents:
                raise GuardViolation("HIDDEN_TEST_OUTSIDE_WORKSPACE")
            blob = subprocess.run(["git", "-C", str(workspace), "show",
                                   f"{hidden['solution_commit']}:{rel}"],
                                  check=True, capture_output=True).stdout
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(blob)

    def _gate(self, run: dict) -> PhaseResult:
        def last(key):
            phase = next(p for p in run["phases"] if p["key"] == key)
            return phase["attempts"][-1] if phase["attempts"] else None
        tests, review = last("lint_tests"), last("code_checker")
        ok = (tests and tests["status"] == SUCCEEDED and review and review["status"] == SUCCEEDED
              and review.get("review_blocking") == 0 and run["guard_violations"] == 0)
        return PhaseResult(SUCCEEDED if ok else FAILED, None if ok else "GATE_NOT_PASSED")

    def _claude(self, phase: Phase, run: dict, workspace: Path) -> PhaseResult:
        arm = self.c.arms["arms"][self.c.arm]
        prompt_file = Path(self.c.arms["prompt_dir"]) / f"{phase.role}.md"
        prompt = prompt_file.read_text(encoding="utf-8").replace(
            "{{SPEC}}", self.c.task.get("spec_text", ""))
        argv = [self.c.arms["claude_bin"], "-p", prompt, "--output-format", "json",
                "--model", self.c.arms["model_id"], *arm.get("claude_args", [])]
        try:
            completed = subprocess.run(argv, cwd=workspace, capture_output=True, text=True,
                                       encoding="utf-8", errors="replace",
                                       timeout=self.c.task.get("agent_timeout_seconds", 3600))
        except subprocess.TimeoutExpired:
            return PhaseResult(FAILED, "TIMEOUT")
        return parse_claude_json(completed.stdout)

    def _record(self, run: dict, phase: dict, result: PhaseResult, started: str) -> dict:
        attempt_no = len(phase["attempts"]) + 1
        attempt = {
            "attempt_no": attempt_no,
            "attempt_id": f"{run['run_id']}:{phase['key']}:{attempt_no}",
            "span_id": hashlib.sha256(f"{run['run_id']}:{phase['key']}:{attempt_no}".encode()
                                      ).hexdigest()[:16],
            "status": result.status, "error_class": result.error_class,
            "started_at": started, "ended_at": now(),
            "tokens": result.tokens, "token_source": result.token_source,
            "cost_usd_estimate": result.cost_usd_estimate, "cost_source": result.cost_source,
            "tests": result.tests, "review_blocking": result.review_blocking,
            "turns": result.turns,
        }
        attempt["duration_ms"] = _ms(attempt["started_at"], attempt["ended_at"])
        phase["attempts"].append(attempt)
        self.c.store.append("phases.jsonl", {
            "schema": "agentpoc.phase.v1", "experiment_id": run["experiment_id"],
            "task_id": run["task_id"], "arm": run["arm"], "mode": run["mode"],
            "run_id": run["run_id"], "phase": phase["key"], "model_id": run["model_id"],
            "harness_version": run["harness_version"], "repo_commit": run["repo_commit"],
            "environment": run["environment"], **attempt,
        })
        self.c.store.save_run(run)
        return attempt

    def _prepare_workspace(self, run: dict, index: int) -> Path:
        """New isolated clone per (re)start. Resume clones the previous checkpoint."""
        attempt_dir = self.c.runs_root / run["run_id"] / f"ws{index:02d}-{uuid.uuid4().hex[:8]}"
        attempt_dir.parent.mkdir(parents=True, exist_ok=True)
        previous = run.get("workspace")
        source = Path(previous) if previous and Path(previous).exists() else self.c.repo
        commit = self.c.task["base_commit"]
        if previous and run["checkpoints"]:
            commit = list(run["checkpoints"].values())[-1]
        subprocess.run(["git", "clone", "--quiet", "--no-checkout", "--local", str(source),
                        str(attempt_dir)], check=True, capture_output=True)
        subprocess.run(["git", "-C", str(attempt_dir), "remote", "remove", "origin"],
                       check=True, capture_output=True)
        subprocess.run(["git", "-C", str(attempt_dir), "checkout", "--quiet", "--detach", commit],
                       check=True, capture_output=True)
        run["workspace"] = str(attempt_dir)
        return attempt_dir

    @staticmethod
    def _checkpoint(workspace: Path, key: str) -> str:
        identity = ["-c", "user.name=agentpoc", "-c", "user.email=agentpoc@localhost.invalid"]
        subprocess.run(["git", "-C", str(workspace), "add", "-A"], check=True, capture_output=True)
        subprocess.run(["git", "-C", str(workspace), *identity, "commit", "--quiet", "--allow-empty",
                        "--no-verify", "-m", f"agentpoc checkpoint {key}"],
                       check=True, capture_output=True)
        return subprocess.run(["git", "-C", str(workspace), "rev-parse", "HEAD"], check=True,
                              capture_output=True, text=True).stdout.strip()


def workspace_hint(runs_root: Path, run_id: str) -> str:
    """Workspaces are left for inspection; the panel only shows where they are (no delete)."""
    return str(runs_root / run_id)
