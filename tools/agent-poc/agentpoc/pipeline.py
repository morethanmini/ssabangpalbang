"""Phase runner for one experiment run (Before or After arm).

Modes
- verify  (default): nothing is executed. Phases become PLANNED / NOT_IMPLEMENTED and every
  command is checked by the guard, so a task definition can be validated for free.
- execute: phases run inside an isolated clone under the runs root. Agent phases also need
  allow_llm=True (paid Claude calls); otherwise they are BLOCKED with LLM_NOT_APPROVED.

Safety
- Workspaces are fresh repositories under the runs root holding only a snapshot of the base
  commit: no remote, no team history, no solution objects. The team checkout is never touched.
- Resume never resets a tree: it clones the last checkpoint commit into a new attempt
  workspace and runs the failed phase again, up to the phase's attempt limit.
- Commands must match the arm's allowlist, contain no shell metacharacters and not match the
  deny list. Child processes get an allowlisted environment; harness git runs with hooks off.
"""

from __future__ import annotations

import datetime as dt
import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import tarfile
import time
import uuid
from xml.etree import ElementTree
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable

from . import VERSION
from .redact import fingerprint
from .store import Store

PLANNED, RUNNING, SUCCEEDED, FAILED = "PLANNED", "RUNNING", "SUCCEEDED", "FAILED"
BLOCKED, NOT_IMPLEMENTED, SKIPPED = "BLOCKED", "NOT_IMPLEMENTED", "SKIPPED"
# A run stopped by a missing or broken login: an environment problem, never a Before/After sample.
ENV_ERROR = "ENV_ERROR"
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
SETUP = Phase("setup", "Setup(의존성 설치)", "command",
              note="과제의 setup_commands(npm ci 등). 두 조건 공통, 작업 시간에 넣지 않음")
# Phases whose time belongs to the experiment harness, not to the arm being measured.
SHARED_PHASES = ("setup", "evaluation")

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
# Only the agent CLI receives its config dir. API keys are never passed on: in -p mode
# ANTHROPIC_API_KEY always wins over the subscription login and would bill the key owner.
# Repository, Jira, GitLab or DB tokens in the parent environment are never passed on either.
AGENT_AUTH_ENV = ("CLAUDE_CONFIG_DIR",)
# Variables that make the CLI bill an API key, a gateway or a cloud provider instead.
API_BILLING_ENV = ("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN", "CLAUDE_CODE_USE_BEDROCK",
                   "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY", "ANTHROPIC_BASE_URL",
                   "ANTHROPIC_PROFILE")


class GuardViolation(Exception):
    pass


def _config_dir(env: dict) -> Path:
    return Path(env.get("CLAUDE_CONFIG_DIR") or Path(env.get("USERPROFILE") or Path.home()) / ".claude")


def login_state_block(env: dict, min_valid_seconds: int = 0) -> str | None:
    """Passive check of the stored claude.ai login: reads field presence and expiry only, never
    prints or keeps token values, and runs no CLI (a CLI call may refresh or clear the login).
    `claude auth status` reports loggedIn=true for a stored login whose refresh token has expired,
    so this check is what tells a usable login apart."""
    try:
        data = json.loads((_config_dir(env) / ".credentials.json").read_text(encoding="utf-8-sig"))
    except FileNotFoundError:
        return "AUTH_LOGIN_MISSING"
    except (OSError, ValueError):
        return "AUTH_SETTINGS_UNREADABLE"
    oauth = data.get("claudeAiOauth") if isinstance(data, dict) else None
    if not isinstance(oauth, dict) or not oauth.get("accessToken") or not oauth.get("refreshToken"):
        return "AUTH_LOGIN_MISSING"
    refresh_expires = oauth.get("refreshTokenExpiresAt")
    if isinstance(refresh_expires, (int, float)) and not isinstance(refresh_expires, bool):
        if refresh_expires / 1000 < time.time() + min_valid_seconds:
            return "AUTH_LOGIN_EXPIRED"
    return None


def subscription_auth_block(binary: str, env: dict, min_valid_seconds: int = 0) -> str | None:
    """None only when the agent CLI would use the claude.ai subscription login (no API billing)."""
    login = login_state_block(env, min_valid_seconds)
    if login:
        return login
    config_dir = _config_dir(env)
    managed = Path(env.get("PROGRAMDATA") or "C:/ProgramData") / "ClaudeCode" / "managed-settings.json"
    for settings in (config_dir / "settings.json", config_dir / "settings.local.json", managed):
        try:
            data = json.loads(settings.read_text(encoding="utf-8-sig"))
        except FileNotFoundError:
            continue
        except (OSError, ValueError):
            return "AUTH_SETTINGS_UNREADABLE"
        if "apiKeyHelper" in data or any(k in (data.get("env") or {}) for k in API_BILLING_ENV):
            return "AUTH_API_KEY_CONFIGURED"
    try:
        completed = subprocess.run([binary, "auth", "status", "--json"], env=env, capture_output=True,
                                   text=True, encoding="utf-8", errors="replace", timeout=60)
        status = json.loads(completed.stdout)
    except (OSError, ValueError, subprocess.TimeoutExpired):
        return "AUTH_STATUS_UNKNOWN"
    if not (isinstance(status, dict) and status.get("loggedIn") is True
            and status.get("authMethod") == "claude.ai" and status.get("apiProvider") == "firstParty"):
        return "AUTH_NOT_SUBSCRIPTION"
    return None


# cmd.exe re-parses its arguments, so shell metacharacters are refused outright.
_SHELL_META = re.compile(r"[&|<>^%!\"`\r\n]")
_COMMIT = re.compile(r"^[0-9a-f]{7,40}$")


def check_command(argv: list[str], allow_prefixes: list[list[str]]) -> None:
    joined = " ".join(argv)
    for pattern in DENY_PATTERNS:
        if pattern.search(joined):
            raise GuardViolation(f"DENIED_PATTERN:{pattern.pattern[:40]}")
    if any(_SHELL_META.search(arg) for arg in argv):
        raise GuardViolation("SHELL_METACHARACTER")
    if not any(argv[: len(prefix)] == prefix for prefix in allow_prefixes):
        raise GuardViolation("NOT_IN_ALLOWLIST")


def check_subdir(subdir: str) -> None:
    """Lexical check; the resolved path is checked again against the workspace before use."""
    if (Path(subdir).is_absolute() or subdir.startswith(("/", "\\")) or ":" in subdir
            or ".." in Path(subdir).parts):
        raise GuardViolation("CWD_OUTSIDE_WORKSPACE")


def check_commit(value: str | None) -> str:
    if not value or not _COMMIT.match(value):
        raise GuardViolation("INVALID_COMMIT_ID")
    return value


def safe_env(extra: dict | None = None) -> dict:
    """Allowlisted variables only: no tokens, no GIT_* redirection, no proxies."""
    env = {k: v for k, v in os.environ.items() if k.upper() in SAFE_ENV_KEYS}
    env.update(extra or {})
    return env


def _git_env() -> dict:
    return safe_env({"GIT_CONFIG_NOSYSTEM": "1", "GIT_TERMINAL_PROMPT": "0"})


def git(*args: str, cwd: Path | None = None, check: bool = True, text: bool = False):
    """Harness-side git: scrubbed env, hooks and fsmonitor disabled (the agent can write .git)."""
    hooks_off = ["-c", f"core.hooksPath={os.devnull}", "-c", "core.fsmonitor=false"]
    command = ["git", *hooks_off, *(["-C", str(cwd)] if cwd else []), *args]
    return subprocess.run(command, env=_git_env(), check=check, capture_output=True, text=text)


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


def junit_counts(cwd: Path, since: float) -> dict | None:
    """Test counts from JUnit XML written by this command (Gradle writes them on success too,
    where the console prints no summary). Reports older than the command start are ignored."""
    totals = {"passed": 0, "failed": 0, "skipped": 0}
    found = False
    for report in Path(cwd).glob("build/test-results/*/TEST-*.xml"):
        try:
            if report.stat().st_mtime + 1 < since:
                continue
            root = ElementTree.parse(report).getroot()
        except (OSError, ElementTree.ParseError):
            continue
        tests = int(root.get("tests", 0))
        failed = int(root.get("failures", 0)) + int(root.get("errors", 0))
        skipped = int(root.get("skipped", 0))
        totals["passed"] += tests - failed - skipped
        totals["failed"] += failed
        totals["skipped"] += skipped
        found = True
    return totals if found else None


def run_command(argv: list[str], cwd: Path, timeout: int, log_path: Path | None = None) -> PhaseResult:
    """Run one allowlisted command. Its output goes only to a local log file beside the
    workspace (execution evidence); records keep just the exit code and test counts."""
    started = time.time()
    try:
        completed = subprocess.run(argv, cwd=cwd, env=safe_env(), capture_output=True,
                                   text=True, encoding="utf-8", errors="replace", timeout=timeout,
                                   shell=False)
    except subprocess.TimeoutExpired:
        return PhaseResult(FAILED, "TIMEOUT")
    except OSError:
        return PhaseResult(FAILED, "COMMAND_NOT_FOUND")
    if log_path is not None:
        log_path.parent.mkdir(parents=True, exist_ok=True)
        with open(log_path, "a", encoding="utf-8") as handle:
            handle.write(f"$ {' '.join(argv)}\n(exit {completed.returncode})\n"
                         f"{completed.stdout}\n{completed.stderr}\n")
    tests = junit_counts(cwd, started) or parse_test_counts(completed.stdout + "\n" + completed.stderr)
    if completed.returncode != 0:
        return PhaseResult(FAILED, f"EXIT_{completed.returncode}", tests=tests)
    return PhaseResult(SUCCEEDED, tests=tests)


_ANSI = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")
_GRADLE = re.compile(r"(\d+) tests completed, (\d+) failed(?:, (\d+) skipped)?")
_VITEST = re.compile(r"Tests\s+(?:(\d+) failed \| )?(\d+) passed")
_PYTEST = re.compile(r"Ran (\d+) tests?")


def parse_test_counts(output: str) -> dict | None:
    """Counts from the tool's own summary line. No summary -> None (unmeasured), not zero."""
    output = _ANSI.sub("", output)  # vitest colours its summary even when piped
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


# CLI messages for a missing, expired or rejected credential. Matched only to classify the
# error; the text itself is never stored.
_AUTH_ERROR = re.compile(r"(?i)/login|log ?in again|not logged in|authenticat|oauth|invalid api key|"
                         r"unauthori[sz]ed|\b401\b|\b403\b|token (?:has )?expired|login expired")


def parse_claude_json(stdout: str, stderr: str = "") -> PhaseResult:
    """`claude -p --output-format json` result. Usage present -> measured; else null.

    On an error result, zero or missing usage is recorded as unmeasured, not as 0: the CLI
    reports zeros when it never reached the model, and that is not a measured spend."""
    try:
        data = json.loads(stdout.strip().splitlines()[-1])
    except (json.JSONDecodeError, IndexError):
        data = None
    if not isinstance(data, dict):
        auth = _AUTH_ERROR.search(stderr or "") or _AUTH_ERROR.search(stdout or "")
        return PhaseResult(FAILED, "AGENT_AUTH_ERROR" if auth else "AGENT_OUTPUT_UNPARSABLE")
    usage = data.get("usage") if isinstance(data.get("usage"), dict) else {}

    def count(key):  # only non-negative ints count as measured; anything else is unmeasured
        value = usage.get(key)
        return value if isinstance(value, int) and not isinstance(value, bool) and value >= 0 else None
    tokens = {
        "input": count("input_tokens"), "output": count("output_tokens"),
        "cache_read": count("cache_read_input_tokens"),
        "cache_creation": count("cache_creation_input_tokens"),
    }
    cost = data.get("total_cost_usd")
    if isinstance(cost, bool) or not isinstance(cost, (int, float)) or cost != cost or cost < 0:
        cost = None
    status = FAILED if data.get("is_error") else SUCCEEDED
    error_class = None
    if status == FAILED:
        error_class = "AGENT_ERROR"
        if not any(tokens.values()):  # nothing reached the model: zeros are not a measurement
            tokens = {k: None for k in tokens}
            if not cost:
                cost = None
        api_status = data.get("api_error_status")
        if api_status in (401, 403) or (all(v is None for v in tokens.values()) and (
                _AUTH_ERROR.search(str(data.get("result") or "")) or _AUTH_ERROR.search(stderr or ""))):
            error_class = "AGENT_AUTH_ERROR"
    measured = any(v is not None for v in tokens.values())
    # Reviewer prompts end with "BLOCKING=<n>"; only that integer is kept, never the text.
    blocking = re.search(r"BLOCKING=(\d+)", str(data.get("result") or ""))
    return PhaseResult(
        status, error_class, tokens=tokens,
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
    # experiment: counts as a Before/After sample. scoring-check: free check of the scoring
    # path (no LLM). Only "experiment" runs enter the comparison table.
    purpose: str = "experiment"
    max_attempts: int = MAX_ATTEMPTS         # per phase; the pilot uses 1 (no automatic retry)
    run_budget_usd: float | None = None      # stop before an agent call that could exceed it


class Runner:
    def __init__(self, config: RunConfig):
        self.c = config
        if config.mode not in ("verify", "execute"):
            raise ValueError("mode must be verify or execute")
        if config.arm not in ("before", "after"):
            raise ValueError("arm must be before or after")
        if config.purpose not in ("experiment", "scoring-check"):
            raise ValueError("purpose must be experiment or scoring-check")
        if not 1 <= config.max_attempts <= MAX_ATTEMPTS:
            raise ValueError("max_attempts must be 1..3")
        self.phases = ([SETUP] + (AFTER_PHASES if config.arm == "after" else BEFORE_PHASES)
                       + [EVALUATION])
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
            "purpose": self.c.purpose, "max_attempts": self.c.max_attempts,
            "run_budget_usd": self.c.run_budget_usd,
            "per_call_budget_usd": self._per_call_cap(),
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
        if run.get("status") in (ENV_ERROR, "ABORTED"):
            raise ValueError("ENV_ERROR_START_NEW_RUN")  # a fixed environment needs a new approved run
        index = next((i for i, p in enumerate(run["phases"])
                      if p["implemented"] and p["attempts"]
                      and p["attempts"][-1]["status"] in (FAILED, BLOCKED)), None)
        if index is None:
            raise ValueError("NOTHING_TO_RESUME")
        if len(run["phases"][index]["attempts"]) >= self.c.max_attempts:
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
            if self.c.mode == "execute" and phase_def.key == "setup" and result.status in (FAILED, BLOCKED):
                break  # no working environment: neither arm work nor scoring is meaningful
            if self.c.mode == "verify" or phase_def.key == "evaluation":
                continue  # verify mode checks every phase so one dry run lists every gap
            if self._needs_fix(phase_def, result) and self._can_retry(run, "implement"):
                i = keys.index("implement")  # limited automatic retry (After arm)
            elif result.status == BLOCKED:
                break  # nothing was produced; scoring the untouched base would mislead
            elif result.status == FAILED and phase_def.kind == "agent":
                break  # agent error: stop at once, scoring a broken call would not be a sample
            elif result.status == FAILED:
                i = keys.index("evaluation")  # gate failure: stop the arm, still score what it produced
        arm_final = [p["attempts"][-1]["status"] for p in run["phases"]
                     if p["attempts"] and p["key"] != "evaluation" and p["implemented"]]
        if self.c.mode == "verify":
            all_final = arm_final + [p["attempts"][-1]["status"] for p in run["phases"]
                                     if p["key"] == "evaluation" and p["attempts"]]
            run["status"] = BLOCKED if BLOCKED in all_final else "VERIFIED"
        elif any((p["attempts"][-1]["error_class"] or "").startswith(("AUTH_", "AGENT_AUTH_"))
                 for p in run["phases"] if p["attempts"]):
            run["status"] = ENV_ERROR  # environment/auth problem, not an experiment result
            run["failure_category"] = "ENVIRONMENT_AUTH"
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

    def _can_retry(self, run: dict, key: str) -> bool:
        phase = next(p for p in run["phases"] if p["key"] == key)
        return len(phase["attempts"]) < self.c.max_attempts

    def _per_call_cap(self) -> float | None:
        args = self.c.arms["arms"][self.c.arm].get("claude_args", [])
        for i, value in enumerate(args[:-1]):
            if value == "--max-budget-usd":
                try:
                    return float(args[i + 1])
                except ValueError:
                    return None
        return None

    def _budget_block(self, run: dict) -> str | None:
        """Run-level spend guard, checked before every agent call.

        Spent = sum of the CLI cost estimates of agent attempts so far. An attempt without a
        cost value makes the spend unknown, so the run stops instead of guessing. The next call
        is allowed only if spent + per-call cap stays within the run budget, so a run can pass
        its budget by at most what a single call overshoots its own cap.
        """
        if self.c.run_budget_usd is None:
            return None
        cap = self._per_call_cap()
        if cap is None:
            return "NO_PER_CALL_CAP"
        spent = 0.0
        for phase in run["phases"]:
            if phase["kind"] != "agent":
                continue
            for attempt in phase["attempts"]:
                if attempt["status"] not in (SUCCEEDED, FAILED):
                    continue
                cost = attempt.get("cost_usd_estimate")
                if not isinstance(cost, (int, float)):
                    return "BUDGET_UNKNOWN_COST"
                spent += cost
        run["spent_usd_estimate"] = round(spent, 4)
        if spent + cap > self.c.run_budget_usd + 1e-9:
            return "RUN_BUDGET_REACHED"
        return None

    def _run_phase(self, phase: Phase, run: dict, workspace: Path | None) -> PhaseResult:
        if not phase.implemented:
            return PhaseResult(NOT_IMPLEMENTED, "ROLE_NOT_IMPLEMENTED")
        commands = self._commands_for(phase)
        try:
            for subdir, argv in commands:
                check_command(argv, self.c.arms["allow_commands"])
                check_subdir(subdir)
            if phase.key == "evaluation" and commands:
                check_commit(self.c.task.get("base_commit"))
                check_commit((self.c.task.get("hidden_tests") or {}).get("solution_commit"))
        except GuardViolation as violation:
            run["guard_violations"] += 1
            return PhaseResult(BLOCKED, str(violation))
        if self.c.mode == "verify":
            if phase.key == "setup" and not commands:
                return PhaseResult(SKIPPED, "NO_SETUP")
            if phase.kind == "command" and not commands:
                return PhaseResult(BLOCKED, "NO_COMMAND_DEFINED")
            if phase.kind == "agent" and not self.c.task.get("spec_text"):
                return PhaseResult(BLOCKED, "SPEC_NOT_FROZEN")
            return PhaseResult(PLANNED)
        if phase.key == "setup" and not commands:
            return PhaseResult(SKIPPED, "NO_SETUP")
        if phase.kind == "runner":
            return PhaseResult(SUCCEEDED)
        if phase.kind == "gate":
            return self._gate(run)
        if phase.kind == "agent":
            if not self.c.allow_llm:
                return PhaseResult(BLOCKED, "LLM_NOT_APPROVED")
            if not self.c.task.get("spec_text"):
                return PhaseResult(BLOCKED, "SPEC_NOT_FROZEN")
            blocked = self._budget_block(run)
            if blocked:
                return PhaseResult(BLOCKED, blocked)
            executor = self.c.agent_executor or self._claude
            return executor(phase, run, workspace)
        if phase.key == "evaluation":
            try:
                run["protected_files_restored"] = self._materialize_hidden_tests(workspace)
            except GuardViolation as violation:
                run["guard_violations"] += 1
                return PhaseResult(BLOCKED, str(violation))
        result = PhaseResult(SUCCEEDED)
        total = {"passed": 0, "failed": 0, "skipped": 0}
        measured = False
        for subdir, argv in commands:
            cwd = (workspace / subdir).resolve()
            if cwd != workspace.resolve() and workspace.resolve() not in cwd.parents:
                run["guard_violations"] += 1  # e.g. a junction the agent created
                return PhaseResult(BLOCKED, "CWD_OUTSIDE_WORKSPACE")
            attempt_no = len(next(p for p in run["phases"] if p["key"] == phase.key)["attempts"]) + 1
            log = self.c.runs_root / run["run_id"] / "logs" / f"{phase.key}-{attempt_no}.log"
            result = run_command(argv, cwd, self.c.task.get("timeout_seconds", 1800), log)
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
        if phase.key == "setup":
            entries = self.c.task.get("setup_commands", [])
        elif phase.key == "lint_tests":
            entries = self.c.task.get("check_commands", [])
        elif phase.key == "evaluation":
            entries = (self.c.task.get("hidden_tests") or {}).get("commands", [])
        else:
            return []
        return [(entry.get("cwd", "."), list(entry["argv"])) for entry in entries]

    def _materialize_hidden_tests(self, workspace: Path) -> int:
        """Restore the scoring inputs from the *source* repo, never from the agent's workspace.

        - hidden test files from the solution commit (the workspace has no history, so the
          agent could not read them),
        - build/test configuration (`protected_paths`) from the base commit, so an edited
          gradlew.bat / package.json / vitest config cannot fake a pass.
        Returns how many protected files the agent had changed (recorded on the run).
        """
        hidden = self.c.task.get("hidden_tests") or {}
        root = workspace.resolve()
        restores = [(hidden["solution_commit"], rel) for rel in hidden.get("paths", [])]
        restores += [(self.c.task["base_commit"], rel) for rel in self.c.task.get("protected_paths", [])]
        changed = 0
        for commit, rel in restores:
            target = (workspace / rel).resolve()
            if root not in target.parents:
                raise GuardViolation("HIDDEN_TEST_OUTSIDE_WORKSPACE")
            blob = git("show", f"{check_commit(commit)}:{rel}", cwd=self.c.repo).stdout
            if commit == self.c.task["base_commit"] and (not target.exists() or target.read_bytes() != blob):
                changed += 1
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(blob)
        return changed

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
        binary = shutil.which(self.c.arms["claude_bin"])
        if binary is None:
            return PhaseResult(BLOCKED, "AGENT_CLI_NOT_FOUND")
        # The prompt goes through stdin, never argv: a claude.cmd shim would let cmd.exe
        # expand %VAR% or run "&" sequences that appear in the spec text.
        args = ["-p", "--output-format", "json", "--model", self.c.arms["model_id"],
                *arm.get("claude_args", [])]
        if any(_SHELL_META.search(a) for a in args):
            return PhaseResult(BLOCKED, "SHELL_METACHARACTER")
        env = safe_env({k: os.environ[k] for k in AGENT_AUTH_ENV if k in os.environ})
        timeout = self.c.task.get("agent_timeout_seconds", 3600)
        auth_block = subscription_auth_block(binary, env, min_valid_seconds=timeout + 600)
        if auth_block:
            return PhaseResult(BLOCKED, auth_block)
        try:
            completed = subprocess.run([binary, *args], cwd=workspace, input=prompt,
                                       capture_output=True, text=True, encoding="utf-8",
                                       errors="replace", env=env, timeout=timeout)
        except subprocess.TimeoutExpired:
            return PhaseResult(FAILED, "TIMEOUT")
        result = parse_claude_json(completed.stdout, completed.stderr)
        if result.status == FAILED and result.error_class != "AGENT_AUTH_ERROR" and login_state_block(env):
            result.error_class = "AGENT_AUTH_ERROR"  # the login broke during the call
        return result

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
        """New isolated workspace per (re)start.

        First start: a snapshot of `base_commit` (git archive) committed into a fresh repository,
        so the workspace has no team history, no remote and no solution objects to peek at.
        Resume: a clone of the previous workspace at its last checkpoint (it only ever holds
        the snapshot and checkpoints).
        """
        attempt_dir = self.c.runs_root / run["run_id"] / f"ws{index:02d}-{uuid.uuid4().hex[:8]}"
        attempt_dir.parent.mkdir(parents=True, exist_ok=True)
        previous = run.get("workspace")
        if previous and Path(previous).exists() and run["checkpoints"]:
            checkpoint = check_commit(list(run["checkpoints"].values())[-1])
            git("clone", "--quiet", "--no-hardlinks", "--no-checkout", str(previous), str(attempt_dir))
            git("remote", "remove", "origin", cwd=attempt_dir)
            git("checkout", "--quiet", "--detach", checkpoint, cwd=attempt_dir)
        else:
            base = check_commit(self.c.task["base_commit"])
            archive = git("archive", "--format=tar", base, cwd=self.c.repo).stdout
            attempt_dir.mkdir()
            with tarfile.open(fileobj=io.BytesIO(archive)) as tar:
                tar.extractall(attempt_dir, filter="data")
            # The team's agent configuration (.claude hooks, CLAUDE.md, ...) is removed in both
            # arms: its approval guards would block any write, and it is not what is compared.
            for rel in self.c.arms.get("strip_paths", []):
                target = (attempt_dir / rel).resolve()
                if attempt_dir.resolve() not in target.parents:
                    raise GuardViolation("STRIP_PATH_OUTSIDE_WORKSPACE")
                if target.is_dir():
                    shutil.rmtree(target)
                elif target.exists():
                    target.unlink()
            git("init", "--quiet", cwd=attempt_dir)
            self._commit(attempt_dir, f"agentpoc base {base[:12]}")
        run["workspace"] = str(attempt_dir)
        return attempt_dir

    @staticmethod
    def _commit(workspace: Path, message: str) -> str:
        identity = ["-c", "user.name=agentpoc", "-c", "user.email=agentpoc@localhost.invalid",
                    "-c", "commit.gpgsign=false"]
        git("add", "-A", cwd=workspace)
        git(*identity, "commit", "--quiet", "--allow-empty", "--no-verify", "-m", message, cwd=workspace)
        return git("rev-parse", "HEAD", cwd=workspace, text=True).stdout.strip()

    def _checkpoint(self, workspace: Path, key: str) -> str:
        return self._commit(workspace, f"agentpoc checkpoint {key}")


def workspace_hint(runs_root: Path, run_id: str) -> str:
    """Workspaces are left for inspection; the panel only shows where they are (no delete)."""
    return str(runs_root / run_id)
