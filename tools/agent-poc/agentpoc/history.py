"""Import existing harness history as descriptive statistics (not a Before/After comparison).

Sources (read-only):
- Claude Code session transcripts (~/.claude/projects/<project>/*.jsonl and <session>/subagents/*.jsonl)
  * tokens: provider `usage` on each assistant response -> MEASURED. Streaming writes the same
    response several times, so usage is counted once per (message.id, requestId).
  * cost: the last `cost-state` record -> Claude Code's own price-table ESTIMATE, not a bill.
- privateDocs/dev-loop/<KEY>/merge-gate.json -> self-review gate evidence (flags only, no text).

Nothing here stores prompt, response, tool input or file content. Only counts, model ids,
timestamps, a session hash and the Jira key parsed from the git branch are kept.
"""

from __future__ import annotations

import collections
import datetime as dt
import hashlib
import json
import re
from pathlib import Path

from .redact import jira_key

KST = dt.timezone(dt.timedelta(hours=9))
_TS = re.compile(r'"timestamp":\s*"([0-9T:\.\-]+Z)"')
_BRANCH = re.compile(r'"gitBranch":\s*"([^"]{1,200})"')
_TYPE_ASSISTANT = re.compile(r'"type":\s*"assistant"')
_TYPE_COST = re.compile(r'"type":\s*"cost-state"')
_KNOWN_AGENTS = {
    "f104-impact-investigator", "f104-reviewer-correctness", "f104-reviewer-security",
    "f104-reviewer-design-rule", "Explore", "Plan", "general-purpose", "claude", "fork",
}
_KNOWN_SKILLS = {"f104-dev-loop", "code-review", "simplify", "security-review", "run",
                 "run-ssabangpalbang-frontend"}
_TOKEN_KEYS = (
    ("input", "input_tokens"),
    ("output", "output_tokens"),
    ("cache_read", "cache_read_input_tokens"),
    ("cache_creation", "cache_creation_input_tokens"),
)


def _parse_ts(value: str) -> dt.datetime:
    return dt.datetime.fromisoformat(value.replace("Z", "+00:00"))


def _tool_category(block: dict) -> str:
    name = block.get("name") or "unknown"
    if name.startswith("mcp__"):
        return "mcp:" + name.rsplit("__", 1)[-1][:60]
    if name in ("Agent", "Task"):
        kind = (block.get("input") or {}).get("subagent_type") or "general-purpose"
        return "agent:" + (kind if kind in _KNOWN_AGENTS else "other")
    if name == "Skill":
        skill = (block.get("input") or {}).get("skill") or ""
        return "skill:" + (skill if skill in _KNOWN_SKILLS else "other")
    return name[:60]


def _scan_file(path: Path, acc: dict) -> None:
    seen = acc["seen"]
    with open(path, encoding="utf-8", errors="replace") as handle:
        for line in handle:
            match = _TS.search(line)
            if match:
                stamp = _parse_ts(match.group(1))
                acc["first"] = min(acc["first"], stamp) if acc["first"] else stamp
                acc["last"] = max(acc["last"], stamp) if acc["last"] else stamp
            branch = _BRANCH.search(line)
            if branch:
                key = jira_key(branch.group(1))
                if key:
                    acc["keys"][key] += 1
            if acc["scope"] == "main" and _TYPE_COST.search(line):
                try:
                    acc["cost_state"] = json.loads(line)
                except json.JSONDecodeError:
                    pass
                continue
            if not _TYPE_ASSISTANT.search(line):
                continue
            try:
                record = json.loads(line)
            except json.JSONDecodeError:
                continue
            message = record.get("message") or {}
            # Claude Code writes one line per content block with the same message id, so tool
            # calls are de-duplicated by their own tool_use id.
            for index, block in enumerate(message.get("content") or []):
                if isinstance(block, dict) and block.get("type") == "tool_use":
                    tool_id = block.get("id") or f"{message.get('id')}:{index}"
                    if tool_id not in acc["tool_ids"]:
                        acc["tool_ids"].add(tool_id)
                        acc["tools"][_tool_category(block)] += 1
            usage = message.get("usage")
            identity = (message.get("id"), record.get("requestId"))
            if not usage or identity in seen or message.get("model") == "<synthetic>":
                continue  # <synthetic> replies are written locally, not reported by the provider
            seen.add(identity)
            model = (message.get("model") or "unknown")[:60]
            bucket = acc["usage"][(acc["scope"], model)]
            bucket["responses"] += 1
            for name, key in _TOKEN_KEYS:
                value = usage.get(key)
                if isinstance(value, int):
                    bucket[name] += value
                    bucket[f"{name}_measured"] += 1


def summarize_session(main_file: Path) -> dict | None:
    acc = {
        "first": None, "last": None, "keys": collections.Counter(), "tools": collections.Counter(),
        "usage": collections.defaultdict(collections.Counter), "seen": set(), "tool_ids": set(),
        "cost_state": None,
        "scope": "main",
    }
    _scan_file(main_file, acc)
    subagent_files = sorted((main_file.parent / main_file.stem / "subagents").glob("*.jsonl"))
    acc["scope"] = "subagent"
    for sub in subagent_files:
        _scan_file(sub, acc)
    if acc["first"] is None:
        return None

    usage_rows = []
    for (scope, model), bucket in sorted(acc["usage"].items()):
        row = {"scope": scope, "model": model, "responses": bucket["responses"]}
        for name, _ in _TOKEN_KEYS:
            # A token kind that no response reported stays null (unmeasured), never 0.
            row[f"{name}_tokens"] = bucket[name] if bucket[f"{name}_measured"] else None
        usage_rows.append(row)

    cost = acc["cost_state"]
    cli_estimate = None
    if cost:
        cli_estimate = {
            "source": "claude_code_cost_state",
            "kind": "ESTIMATE",
            "total_usd": cost.get("totalCostUSD"),
            "has_unknown_model_cost": cost.get("hasUnknownModelCost"),
            "api_duration_ms": cost.get("totalAPIDuration"),
            "lines_added": cost.get("totalLinesAdded"),
            "lines_removed": cost.get("totalLinesRemoved"),
            "by_model_usd": {
                str(model)[:60]: (values or {}).get("costUSD")
                for model, values in (cost.get("modelUsage") or {}).items()
            },
        }

    session_id = main_file.stem
    tools = dict(acc["tools"])
    return {
        "schema": "agentpoc.history.session.v1",
        "session_ref": hashlib.sha256(session_id.encode()).hexdigest()[:12],
        "started_at": acc["first"].isoformat(),
        "ended_at": acc["last"].isoformat(),
        "day_kst": acc["first"].astimezone(KST).date().isoformat(),
        "wall_seconds": round((acc["last"] - acc["first"]).total_seconds(), 1),
        # Branch of the checkout the session ran in, NOT necessarily the issue worked on
        # (scheduled runs start in the main folder, which stays on one feature branch).
        "checkout_branch_key": acc["keys"].most_common(1)[0][0] if acc["keys"] else None,
        "subagent_files": len(subagent_files),
        "usage": usage_rows,
        "token_source": "provider_usage",
        "cli_cost_estimate": cli_estimate,
        "tools": tools,
        "harness": {
            "dev_loop_skill": tools.get("skill:f104-dev-loop", 0) > 0,
            "reviewer_calls": sum(v for k, v in tools.items() if k.startswith("agent:f104-reviewer")),
            "impact_calls": tools.get("agent:f104-impact-investigator", 0),
        },
    }


def import_sessions(project_dir: Path) -> list[dict]:
    rows = []
    for path in sorted(project_dir.glob("*.jsonl")):
        row = summarize_session(path)
        if row:
            rows.append(row)
    return rows


# --- merge-gate evidence ---------------------------------------------------------------

def _read_text(path: Path) -> str:
    raw = path.read_bytes()
    for encoding in ("utf-8", "cp949"):
        try:
            return raw.decode(encoding)
        except UnicodeDecodeError:
            continue
    return raw.decode("utf-8", errors="replace")


_FAIL_N = re.compile(r"실패\s*([1-9]\d*)")


def _iso_or_none(value) -> str | None:
    if not isinstance(value, str):
        return None
    try:
        return _parse_ts(value).isoformat() if value.endswith("Z") else dt.datetime.fromisoformat(value).isoformat()
    except ValueError:
        return None


def summarize_gate(path: Path) -> dict | None:
    try:
        data = json.loads(_read_text(path))
    except (json.JSONDecodeError, OSError):
        return None
    tests = data.get("tests") or []
    if isinstance(tests, str):
        tests = [tests]
    text = " ".join(str(item) for item in tests)
    review = data.get("self_review")
    return {
        "schema": "agentpoc.history.gate.v1",
        "issue_key": jira_key(path.parent.name),
        "mr": data.get("mr") if isinstance(data.get("mr"), int) else None,
        "created_at": _iso_or_none(data.get("created_at")),
        "test_entries": len(tests),
        "test_not_verified": "NOT_VERIFIED" in text,
        "test_failure_reported": bool(_FAIL_N.search(text)),
        "self_review_recorded": bool(review),
        "open_items": len(data.get("open_items") or []),
        "has_migration_check": "migration_check" in data,
        "has_ui_check": "ui_check" in data,
    }


def import_gates(dev_loop_dir: Path) -> list[dict]:
    rows = []
    for path in sorted(dev_loop_dir.glob("*/merge-gate.json")):
        row = summarize_gate(path)
        if row:
            rows.append(row)
    return rows
