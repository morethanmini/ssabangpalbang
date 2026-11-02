"""Test fixtures: a throwaway git repository with a base and a solution commit."""

from __future__ import annotations

import subprocess
import tempfile
from pathlib import Path

from agentpoc.pipeline import FAILED, SUCCEEDED, PhaseResult, RunConfig
from agentpoc.store import Store

GIT_ID = ["-c", "user.name=t", "-c", "user.email=t@localhost.invalid"]
ARMS = {
    "model_id": "test-model", "harness_version": "h1", "claude_bin": "claude", "prompt_dir": ".",
    "allow_commands": [["python", "-m", "unittest"]],
    "arms": {"before": {"claude_args": []}, "after": {"claude_args": []}},
}


def git(repo: Path, *args: str) -> str:
    return subprocess.run(["git", "-C", str(repo), *GIT_ID, *args], check=True,
                          capture_output=True, text=True).stdout.strip()


class Fixture:
    def __init__(self):
        self.tmp = tempfile.TemporaryDirectory()
        root = Path(self.tmp.name)
        self.repo, self.runs, self.data = root / "repo", root / "runs", root / "data"
        self.repo.mkdir()
        git(self.repo, "init", "-q")
        (self.repo / "calc.py").write_text("def add(a, b):\n    raise NotImplementedError\n")
        (self.repo / "build.cfg").write_text("strict = true\n")
        git(self.repo, "add", "-A")
        git(self.repo, "commit", "-q", "-m", "base")
        self.base = git(self.repo, "rev-parse", "HEAD")
        (self.repo / "calc.py").write_text("def add(a, b):\n    return a + b\n")
        (self.repo / "test_hidden.py").write_text(
            "import unittest\nfrom calc import add\n\n\nclass T(unittest.TestCase):\n"
            "    def test_add(self):\n        self.assertEqual(add(2, 3), 5)\n")
        git(self.repo, "add", "-A")
        git(self.repo, "commit", "-q", "-m", "solution")
        self.solution = git(self.repo, "rev-parse", "HEAD")
        git(self.repo, "checkout", "-q", self.base)
        self.store = Store(self.data)

    def task(self, **overrides) -> dict:
        task = {
            "task_id": "T0", "title": "add", "base_commit": self.base, "spec_text": "add 구현",
            "check_commands": [{"cwd": ".", "argv": ["python", "-m", "unittest", "discover", "-q"]}],
            "hidden_tests": {"solution_commit": self.solution, "paths": ["test_hidden.py"],
                             "commands": [{"cwd": ".", "argv": ["python", "-m", "unittest", "test_hidden"]}]},
            "timeout_seconds": 120,
        }
        task.update(overrides)
        return task

    def config(self, arm="after", mode="execute", allow_llm=True, executor=None, **task) -> RunConfig:
        return RunConfig(repo=self.repo, runs_root=self.runs, store=self.store, arms=ARMS,
                         task=self.task(**task), arm=arm, mode=mode, allow_llm=allow_llm,
                         agent_executor=executor)

    def close(self):
        self.tmp.cleanup()


TOKENS = {"input": 100, "output": 20, "cache_read": 0, "cache_creation": 5}


class FakeAgent:
    """Writes a correct implementation; the reviewer reports the scripted blocking counts."""

    def __init__(self, blocking=(0,), fail_implement_times=0, implement_ok=True, tamper=False):
        self.tamper = tamper
        self.blocking = list(blocking)
        self.fail_implement_times = fail_implement_times
        self.implement_ok = implement_ok
        self.calls = []

    def __call__(self, phase, run, workspace: Path) -> PhaseResult:
        self.calls.append(phase.key)
        if phase.key in ("implement", "single_agent"):
            if self.fail_implement_times > 0:
                self.fail_implement_times -= 1
                return PhaseResult(FAILED, "AGENT_ERROR", tokens=dict(TOKENS), token_source="provider_usage")
            body = "return a + b" if self.implement_ok else "return a - b"
            (workspace / "calc.py").write_text(f"def add(a, b):\n    {body}\n")
            if self.tamper:
                (workspace / "build.cfg").write_text("strict = false\n")
            (workspace / "test_own.py").write_text(  # the agent's own (visible) test
                "import unittest\nfrom calc import add\n\n\nclass Own(unittest.TestCase):\n"
                "    def test_runs(self):\n        self.assertIsNotNone(add(1, 1))\n")
        if phase.key == "code_checker":
            blocking = self.blocking.pop(0) if len(self.blocking) > 1 else self.blocking[0]
            return PhaseResult(SUCCEEDED, tokens=dict(TOKENS), token_source="provider_usage",
                               cost_usd_estimate=0.01, cost_source="claude_code_cli_estimate",
                               review_blocking=blocking)
        return PhaseResult(SUCCEEDED, tokens=dict(TOKENS), token_source="provider_usage",
                           cost_usd_estimate=0.01, cost_source="claude_code_cli_estimate")
