"""Developer-only control panel (MyFirstAgentApp-style), bound to 127.0.0.1.

Internal API (not part of the service API in docs/API.md):
  GET  /api/config                 roles (implemented or not), modes allowed, Grafana links
  GET  /api/tasks                  task catalog (ids, titles, difficulty)
  GET  /api/runs                   run list
  GET  /api/runs/<run_id>          run detail with phase attempts
  POST /api/runs                   {task_id, arm, mode}  -> starts a run
  POST /api/runs/<run_id>/resume   resume the failed phase (execute mode, attempt limit)
  POST /api/runs/<run_id>/evaluation {human_minutes, ac_met, ac_total, regressions}
  GET  /api/compare                Before/After table (JSON + markdown)

POST needs the per-process token embedded in the page (X-AgentPoc-Token) and a loopback
Host header. There is no endpoint for push, merge, deploy, DB access, reset or deleting
workspaces; execute mode and paid LLM calls are off unless the server was started with
--allow-execute / --allow-llm.
"""

from __future__ import annotations

import http.server
import json
import math
import secrets
import threading
from pathlib import Path

from . import compare
from .pipeline import AFTER_PHASES, BEFORE_PHASES, EVALUATION, SETUP, RunConfig, Runner
from .redact import UnsafeTelemetry

_LOOPBACK_HOSTS = ("127.0.0.1", "localhost")


class PanelContext:
    def __init__(self, *, store, repo: Path, runs_root: Path, arms: dict, tasks: list[dict],
                 allow_execute: bool, allow_llm: bool, grafana_url: str, exporter=None):
        self.store, self.repo, self.runs_root = store, repo, runs_root
        self.arms, self.tasks = arms, {t["task_id"]: t for t in tasks}
        self.allow_execute, self.allow_llm = allow_execute, allow_llm
        self.grafana_url, self.exporter = grafana_url, exporter
        self.token = secrets.token_urlsafe(24)
        self.busy = threading.Lock()

    def runner(self, task: dict, arm: str, mode: str) -> Runner:
        return Runner(RunConfig(repo=self.repo, runs_root=self.runs_root, store=self.store,
                                arms=self.arms, task=task, arm=arm, mode=mode,
                                allow_llm=self.allow_llm, exporter=self.exporter))

    def config(self) -> dict:
        def roles(phases):
            return [{"key": p.key, "label": p.label, "kind": p.kind,
                     "implemented": p.implemented, "note": p.note} for p in phases]
        return {
            "modes": ["verify"] + (["execute"] if self.allow_execute else []),
            "allow_llm": self.allow_llm,
            "roles": {"after": roles([SETUP] + AFTER_PHASES + [EVALUATION]),
                      "before": roles([SETUP] + BEFORE_PHASES + [EVALUATION])},
            "grafana": {
                "overview": f"{self.grafana_url}/d/agentpoc-overview",
                "compare": f"{self.grafana_url}/d/agentpoc-compare",
                "history": f"{self.grafana_url}/d/agentpoc-history",
                "trace": f"{self.grafana_url}/explore?schemaVersion=1&panes="
                         '{"t":{"datasource":"tempo","queries":[{"refId":"A","queryType":"traceql",'
                         '"query":"TRACE_ID"}]}}',
            },
            "before_label": compare.BEFORE_LABEL,
        }


def make_handler(ctx: PanelContext):
    class Handler(http.server.BaseHTTPRequestHandler):
        server_version = "agentpoc-panel"

        def log_message(self, *args):
            return

        def _send(self, status: int, payload, content_type="application/json; charset=utf-8"):
            body = payload if isinstance(payload, bytes) else json.dumps(
                payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def _host_ok(self) -> bool:
            host = (self.headers.get("Host") or "").rsplit(":", 1)[0].strip("[]")
            return host in _LOOPBACK_HOSTS

        def _body(self) -> dict:
            length = int(self.headers.get("Content-Length") or 0)
            if length < 0 or length > 10_000:
                raise ValueError("BODY_LENGTH")
            return json.loads(self.rfile.read(length) or b"{}")

        def _token_ok(self) -> bool:
            sent = (self.headers.get("X-AgentPoc-Token") or "").encode("utf-8", "replace")
            return secrets.compare_digest(sent, ctx.token.encode("ascii"))

        def do_GET(self):  # noqa: N802
            if not self._host_ok():
                return self._send(403, {"error": "HOST_NOT_ALLOWED"})
            path = self.path.split("?", 1)[0]
            if path == "/":
                html = (Path(__file__).with_name("panel.html").read_text(encoding="utf-8")
                        .replace("__TOKEN__", ctx.token))
                return self._send(200, html.encode("utf-8"), "text/html; charset=utf-8")
            if path == "/api/config":
                return self._send(200, ctx.config())
            if path == "/api/tasks":
                return self._send(200, [{k: t.get(k) for k in ("task_id", "title", "area", "difficulty",
                                                                 "status", "source_mr")}
                                        for t in ctx.tasks.values()])
            if path == "/api/runs":
                return self._send(200, [{k: r.get(k) for k in (
                    "run_id", "task_id", "arm", "mode", "status", "started_at", "duration_ms",
                    "trace_id", "guard_violations")} for r in ctx.store.list_runs()])
            if path.startswith("/api/runs/"):
                run = ctx.store.load_run(path.rsplit("/", 1)[-1])
                return self._send(200, run) if run else self._send(404, {"error": "RUN_NOT_FOUND"})
            if path == "/api/compare":
                report = compare.build(ctx.store)
                return self._send(200, {**report, "markdown": compare.to_markdown(report)})
            return self._send(404, {"error": "NOT_FOUND"})

        def do_POST(self):  # noqa: N802
            # Read the (bounded) body first so a refusal never resets an unread request.
            try:
                body = self._body()
            except (ValueError, json.JSONDecodeError):
                body = None
            if not self._host_ok():
                return self._send(403, {"error": "HOST_NOT_ALLOWED"})
            if not self._token_ok():
                return self._send(403, {"error": "TOKEN_REQUIRED"})
            if not isinstance(body, dict):
                return self._send(400, {"error": "INVALID_BODY"})
            path = self.path.split("?", 1)[0]
            try:
                if path == "/api/runs":
                    return self._start(body)
                if path.startswith("/api/runs/") and path.endswith("/resume"):
                    return self._resume(path.split("/")[3])
                if path.startswith("/api/runs/") and path.endswith("/evaluation"):
                    return self._evaluate(path.split("/")[3], body)
            except UnsafeTelemetry:
                return self._send(400, {"error": "UNSAFE_VALUE"})
            return self._send(404, {"error": "NOT_FOUND"})

        def _start(self, body: dict):
            task = ctx.tasks.get(body.get("task_id"))
            arm, mode = body.get("arm"), body.get("mode", "verify")
            if task is None or arm not in ("before", "after"):
                return self._send(400, {"error": "INVALID_TASK_OR_ARM"})
            if mode not in ctx.config()["modes"]:
                return self._send(403, {"error": "MODE_NOT_ALLOWED"})
            if mode == "verify":
                return self._send(201, ctx.runner(task, arm, mode).start())
            if not ctx.busy.acquire(blocking=False):
                return self._send(409, {"error": "RUN_IN_PROGRESS"})

            def work():
                try:
                    ctx.runner(task, arm, mode).start()
                finally:
                    ctx.busy.release()
            threading.Thread(target=work, daemon=True).start()
            return self._send(202, {"status": "STARTED"})

        def _resume(self, run_id: str):
            run = ctx.store.load_run(run_id)
            if run is None:
                return self._send(404, {"error": "RUN_NOT_FOUND"})
            if "execute" not in ctx.config()["modes"]:
                return self._send(403, {"error": "MODE_NOT_ALLOWED"})
            if not ctx.busy.acquire(blocking=False):
                return self._send(409, {"error": "RUN_IN_PROGRESS"})
            try:
                result = ctx.runner(ctx.tasks[run["task_id"]], run["arm"], "execute").resume(run_id)
            except ValueError as error:
                return self._send(409, {"error": str(error)})
            finally:
                ctx.busy.release()
            return self._send(200, result)

        def _evaluate(self, run_id: str, body: dict):
            run = ctx.store.load_run(run_id)
            if run is None:
                return self._send(404, {"error": "RUN_NOT_FOUND"})
            row = {"schema": "agentpoc.evaluation.v1", "run_id": run_id, "arm": run["arm"],
                   "experiment_id": run.get("experiment_id"),
                   "task_id": run["task_id"], "blind": True}
            for key in ("human_minutes", "ac_met", "ac_total", "regressions"):
                value = body.get(key)
                if value is not None and (isinstance(value, bool) or not isinstance(value, (int, float))
                                          or not math.isfinite(value) or value < 0 or value > 100_000):
                    return self._send(400, {"error": f"INVALID_{key.upper()}"})
                row[key] = value
            if row["ac_met"] is not None and row["ac_total"] is not None and row["ac_met"] > row["ac_total"]:
                return self._send(400, {"error": "AC_MET_GT_TOTAL"})
            ctx.store.append("evaluations.jsonl", row)
            return self._send(201, row)

    return Handler


def serve(ctx: PanelContext, port: int = 8765) -> http.server.HTTPServer:
    server = http.server.ThreadingHTTPServer(("127.0.0.1", port), make_handler(ctx))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server
