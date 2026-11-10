"""Append-only JSONL store. The store is the source of truth; Prometheus and Tempo are views.

Layout under the data directory (git-ignored):
  runs/<run_id>.json     run state (phases, attempts) for the panel and resume
  phases.jsonl           one line per phase attempt
  history.jsonl          imported harness history (Claude sessions, merge gates)
  evaluations.jsonl      human scoring per run (minutes, AC met, regressions)
"""

from __future__ import annotations

import json
import os
import re
import threading
from pathlib import Path

from .redact import assert_safe

_LOCK = threading.Lock()
RUN_ID = re.compile(r"[ab]\d{10}-[0-9a-f]{6}")
_GIT_HASH = re.compile(r"[0-9a-f]{7,40}")
VERSION_LABEL_LENGTH = 7


def version_label(value) -> str:
    """Fixed-length harness version for labels and grouping.

    Runs store the .claude commit hash as recorded: older records hold git's short hash, whose
    length grows with the repository (563891d, later 563891df for the same commit); new records
    hold the full hash. Every git hash is shown by its first 7 characters so the same commit is
    one value across old and new records. A non-hash label set in arms.json is kept as is.
    """
    if not value:
        return "unknown"
    text = str(value)
    return text[:VERSION_LABEL_LENGTH] if _GIT_HASH.fullmatch(text) else text


class Store:
    def __init__(self, root: str | os.PathLike):
        self.root = Path(root)
        (self.root / "runs").mkdir(parents=True, exist_ok=True)

    # --- JSONL -----------------------------------------------------------------
    def append(self, name: str, record: dict) -> None:
        assert_safe(record)
        line = json.dumps(record, ensure_ascii=False, sort_keys=True)
        with _LOCK, open(self.root / name, "a", encoding="utf-8", newline="\n") as handle:
            handle.write(line + "\n")

    def read(self, name: str) -> list[dict]:
        path = self.root / name
        if not path.exists():
            return []
        with open(path, encoding="utf-8") as handle:
            return [json.loads(line) for line in handle if line.strip()]

    def replace_all(self, name: str, records: list[dict]) -> None:
        for record in records:
            assert_safe(record)
        path = self.root / name
        temporary = path.with_suffix(path.suffix + ".tmp")
        with _LOCK:
            with open(temporary, "w", encoding="utf-8", newline="\n") as handle:
                for record in records:
                    handle.write(json.dumps(record, ensure_ascii=False, sort_keys=True) + "\n")
            temporary.replace(path)

    # --- run state ---------------------------------------------------------------
    def save_run(self, run: dict) -> None:
        assert_safe(run)
        path = self.root / "runs" / f"{run['run_id']}.json"
        temporary = path.with_suffix(".tmp")
        with _LOCK:
            temporary.write_text(json.dumps(run, ensure_ascii=False, indent=1, sort_keys=True),
                                 encoding="utf-8")
            temporary.replace(path)

    def load_run(self, run_id: str) -> dict | None:
        if not RUN_ID.fullmatch(run_id or ""):
            return None  # ASCII-only format, so no Windows device names (NUL, CON) or paths
        path = self.root / "runs" / f"{run_id}.json"
        if not path.exists():
            return None
        return json.loads(path.read_text(encoding="utf-8"))

    def list_runs(self) -> list[dict]:
        runs = []
        for path in sorted((self.root / "runs").glob("*.json")):
            runs.append(json.loads(path.read_text(encoding="utf-8")))
        runs.sort(key=lambda run: run.get("started_at") or "", reverse=True)
        return runs
