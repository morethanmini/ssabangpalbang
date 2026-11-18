"""Prometheus text exposition rendered from the store on every scrape.

Labels are bounded (arm, phase, status, task_id, model, harness_version, kind, day). run_id /
attempt_id / run dates never become run labels; they stay in the store and in Tempo traces.
Period comparisons use Prometheus' own time axis (the scrape where a run first appears).
harness_version (first 7 characters of the .claude commit hash, see store.version_label) and
model change only when the harness or the
model is changed on purpose, so each stays a handful of values. (`day` is used only by the
harness-history series, which describe past sessions rather than runs.)
Unmeasured tokens or costs are not added as zero: they only increase the *_unmeasured
counters so dashboards can show the missing ratio.
"""

from __future__ import annotations

import collections
import http.server
import threading

from .store import Store, version_label

BUCKETS = (1, 5, 15, 30, 60, 120, 300, 600, 1200, 1800, 3600, 7200)
EXECUTED = ("SUCCEEDED", "FAILED")


def _esc(value) -> str:
    return str(value).replace("\\", "\\\\").replace('"', '\\"').replace("\n", " ").replace("\r", " ")


def _labels(labels: tuple) -> str:
    if not labels:
        return ""
    return "{" + ",".join(f'{k}="{_esc(v)}"' for k, v in labels) + "}"


class _Registry:
    def __init__(self):
        self.meta: dict[str, tuple[str, str]] = {}
        self.values: dict[str, collections.Counter] = collections.defaultdict(collections.Counter)
        self.hist: dict[str, dict] = {}

    def add(self, name, kind, help_text, labels: dict, value=1.0):
        self.meta.setdefault(name, (kind, help_text))
        self.values[name][tuple(sorted(labels.items()))] += value

    def set(self, name, help_text, labels: dict, value):
        self.meta.setdefault(name, ("gauge", help_text))
        self.values[name][tuple(sorted(labels.items()))] = value

    def observe(self, name, help_text, labels: dict, seconds: float):
        self.meta.setdefault(name, ("histogram", help_text))
        key = tuple(sorted(labels.items()))
        entry = self.hist.setdefault(name, {}).setdefault(
            key, {"buckets": collections.Counter(), "sum": 0.0, "count": 0})
        for bound in BUCKETS:
            if seconds <= bound:
                entry["buckets"][bound] += 1
        entry["sum"] += seconds
        entry["count"] += 1

    def render(self) -> str:
        lines = []
        for name, (kind, help_text) in sorted(self.meta.items()):
            lines.append(f"# HELP {name} {help_text}")
            lines.append(f"# TYPE {name} {kind}")
            if kind == "histogram":
                for key, entry in sorted(self.hist.get(name, {}).items()):
                    for bound in BUCKETS:
                        lines.append(f"{name}_bucket{_labels(key + (('le', str(bound)),))} "
                                     f"{entry['buckets'][bound]}")
                    lines.append(f"{name}_bucket{_labels(key + (('le', '+Inf'),))} {entry['count']}")
                    lines.append(f"{name}_sum{_labels(key)} {entry['sum']:.3f}")
                    lines.append(f"{name}_count{_labels(key)} {entry['count']}")
            else:
                for key, value in sorted(self.values[name].items()):
                    lines.append(f"{name}{_labels(key)} {value:g}")
        return "\n".join(lines) + "\n"


def render(store: Store, implemented_roles: dict[str, bool]) -> str:
    reg = _Registry()
    for role, implemented in implemented_roles.items():
        reg.set("agentpoc_role_implemented", "1 if the harness role exists, 0 if not implemented",
                {"phase": role}, 1 if implemented else 0)

    for run in store.list_runs():
        arm, task = run["arm"], run["task_id"]
        exp = run.get("experiment_id") or "unknown"
        version = {"harness_version": version_label(run.get("harness_version")),
                   "model": run.get("model_id") or "unknown"}
        reg.add("agentpoc_runs_total", "counter", "Runs by final status",
                {"experiment": exp, "arm": arm, "task_id": task, "mode": run["mode"], "status": run["status"],
                 "purpose": run.get("purpose", "experiment"), **version})
        reg.add("agentpoc_guard_violations_total", "counter", "Commands refused by the guard",
                {"experiment": exp, "arm": arm}, run.get("guard_violations", 0))
        purpose = run.get("purpose", "experiment")  # experiment | scoring-check: two values
        if run["mode"] == "execute" and run.get("duration_ms") is not None:
            reg.observe("agentpoc_run_duration_seconds", "Wall-clock run duration (execute mode)",
                        {"experiment": exp, "arm": arm, "task_id": task, "purpose": purpose},
                        run["duration_ms"] / 1000)
        for phase in run["phases"]:
            for attempt in phase["attempts"]:
                labels = {"experiment": exp, "arm": arm, "phase": phase["key"], "status": attempt["status"]}
                reg.add("agentpoc_phase_attempts_total", "counter", "Phase attempts by status", labels)
                if attempt["attempt_no"] > 1:
                    reg.add("agentpoc_retries_total", "counter", "Phase attempts after the first",
                            {"experiment": exp, "arm": arm, "phase": phase["key"]})
                if attempt["status"] not in EXECUTED:
                    continue
                reg.observe("agentpoc_phase_duration_seconds", "Executed phase attempt duration",
                            {"experiment": exp, "arm": arm, "phase": phase["key"]}, attempt["duration_ms"] / 1000)
                if phase["kind"] == "agent":
                    tokens = attempt.get("tokens") or {}
                    measured = attempt.get("token_source") == "provider_usage"
                    reg.add("agentpoc_token_measurement_total", "counter",
                            "Agent attempts with/without provider token usage",
                            {"experiment": exp, "arm": arm, "phase": phase["key"], "measured": str(measured).lower()})
                    for kind, value in tokens.items():
                        if isinstance(value, int):
                            reg.add("agentpoc_tokens_total", "counter",
                                    "Provider-reported tokens (measured only)",
                                    {"experiment": exp, "arm": arm, "phase": phase["key"],
                                     "model": run.get("model_id") or "unknown", "kind": kind}, value)
                    cost = attempt.get("cost_usd_estimate")
                    if isinstance(cost, (int, float)):
                        reg.add("agentpoc_cost_usd_estimate_total", "counter",
                                "Claude Code CLI price-table estimate in USD (not a bill)",
                                {"experiment": exp, "arm": arm, "model": run.get("model_id") or "unknown",
                                 "source": attempt.get("cost_source") or "unknown"}, cost)
                tests = attempt.get("tests")
                if tests:
                    for result in ("passed", "failed"):
                        if isinstance(tests.get(result), int):
                            reg.add("agentpoc_tests_total", "counter", "Test counts from tool output",
                                    {"experiment": exp, "arm": arm, "phase": phase["key"], "result": result},
                                    tests[result])
                if phase["key"] == "gate":
                    reg.add("agentpoc_gate_total", "counter", "Gate decisions",
                            {"experiment": exp, "arm": arm, "result": attempt["status"]})
                if phase["key"] == "evaluation":
                    reg.add("agentpoc_eval_total", "counter", "Hidden-test evaluation per run",
                            {"experiment": exp, "arm": arm, "task_id": task, "result": attempt["status"],
                             "purpose": purpose, **version})

    # A run graded twice keeps its latest grade (same rule as compare.build), so re-posting a
    # score does not double the counters.
    latest = {row["run_id"]: row for row in store.read("evaluations.jsonl")}
    for row in latest.values():
        arm = row["arm"]
        exp = row.get("experiment_id") or "unknown"
        reg.add("agentpoc_human_evaluated_runs_total", "counter", "Runs scored by a person", {"experiment": exp, "arm": arm})
        for key, metric in (("human_minutes", "agentpoc_human_minutes_total"),
                            ("human_interventions", "agentpoc_human_interventions_total"),
                            ("ac_met", "agentpoc_ac_met_total"), ("ac_total", "agentpoc_ac_total"),
                            ("regressions", "agentpoc_regressions_total")):
            value = row.get(key)
            if isinstance(value, (int, float)) and not isinstance(value, bool) and value == value:
                reg.add(metric, "counter", f"Human evaluation: {key}", {"experiment": exp, "arm": arm}, value)
                if key == "human_interventions":  # denominator: only runs where a count was recorded
                    reg.add("agentpoc_human_interventions_recorded_runs_total", "counter",
                            "Runs with a recorded human intervention count", {"experiment": exp, "arm": arm})

    for row in store.read("history.jsonl"):
        if row["schema"] == "agentpoc.history.session.v1":
            reg.add("agentpoc_history_sessions_total", "counter", "Harness-era Claude sessions by KST day",
                    {"day": row["day_kst"]})
            for usage in row["usage"]:
                for kind in ("input", "output", "cache_read", "cache_creation"):
                    value = usage.get(f"{kind}_tokens")
                    if isinstance(value, int):
                        reg.add("agentpoc_history_tokens_total", "counter",
                                "Provider-reported tokens in harness-era sessions (measured)",
                                {"model": usage["model"], "scope": usage["scope"], "kind": kind,
                                 "day": row["day_kst"]}, value)
            estimate = row.get("cli_cost_estimate")
            if estimate and isinstance(estimate.get("total_usd"), (int, float)):
                reg.add("agentpoc_history_cli_cost_usd_total", "counter",
                        "Claude Code CLI cost estimate (not a bill)", {"day": row["day_kst"]},
                        estimate["total_usd"])
            else:
                reg.add("agentpoc_history_cost_unmeasured_sessions_total", "counter",
                        "Sessions without a CLI cost record", {"day": row["day_kst"]})
            harness = row.get("harness") or {}
            for flag in ("dev_loop_skill",):
                if harness.get(flag):
                    reg.add("agentpoc_history_harness_sessions_total", "counter",
                            "Sessions that used the dev-loop skill", {"kind": flag})
            reg.add("agentpoc_history_reviewer_calls_total", "counter", "Reviewer subagent calls",
                    {"day": row["day_kst"]}, harness.get("reviewer_calls", 0))
        elif row["schema"] == "agentpoc.history.gate.v1":
            reg.add("agentpoc_history_gates_total", "counter", "Recorded merge-gate files",
                    {"test_not_verified": str(row["test_not_verified"]).lower(),
                     "self_review": str(row["self_review_recorded"]).lower()})
    return reg.render()


def serve(store: Store, implemented_roles: dict[str, bool], port: int = 9464,
          bind: str = "127.0.0.1") -> http.server.HTTPServer:
    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):  # noqa: N802
            if self.path != "/metrics":
                self.send_error(404)
                return
            body = render(store, implemented_roles).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/plain; version=0.0.4; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *args):
            return

    server = http.server.ThreadingHTTPServer((bind, port), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server
