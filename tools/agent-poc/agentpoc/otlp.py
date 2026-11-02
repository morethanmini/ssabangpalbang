"""OTLP/HTTP JSON trace export (stdlib only). One run = one trace, one phase attempt = one span.

Only loopback endpoints are accepted. Span attributes reuse the stored record, which has
already passed the telemetry safety check, so no prompt or secret can reach the collector.
"""

from __future__ import annotations

import datetime as dt
import hashlib
import json
import urllib.parse
import urllib.request

from . import VERSION

DEFAULT_ENDPOINT = "http://127.0.0.1:4318/v1/traces"
_LOOPBACK = {"127.0.0.1", "localhost", "::1"}


def _nanos(iso: str | None) -> str:
    if not iso:
        return "0"
    stamp = dt.datetime.fromisoformat(iso)
    return str(int(stamp.timestamp() * 1_000_000) * 1000)


def _attr(key: str, value) -> dict | None:
    if value is None:
        return None  # unmeasured values are omitted, never sent as 0
    if isinstance(value, bool):
        return {"key": key, "value": {"boolValue": value}}
    if isinstance(value, int):
        return {"key": key, "value": {"intValue": str(value)}}
    if isinstance(value, float):
        return {"key": key, "value": {"doubleValue": value}}
    return {"key": key, "value": {"stringValue": str(value)}}


def _attrs(pairs: dict) -> list[dict]:
    return [a for a in (_attr(k, v) for k, v in pairs.items()) if a]


def build_trace(run: dict) -> dict:
    trace_id = run["trace_id"]
    root_id = hashlib.sha256(run["run_id"].encode()).hexdigest()[:16]
    error = run["status"] in ("FAILED", "BLOCKED")
    spans = [{
        "traceId": trace_id, "spanId": root_id, "name": f"run {run['arm']}",
        "kind": 1, "startTimeUnixNano": _nanos(run["started_at"]),
        "endTimeUnixNano": _nanos(run.get("ended_at") or run["started_at"]),
        "attributes": _attrs({
            "agentpoc.run_id": run["run_id"], "agentpoc.experiment_id": run["experiment_id"],
            "agentpoc.task_id": run["task_id"], "agentpoc.arm": run["arm"],
            "agentpoc.mode": run["mode"], "agentpoc.status": run["status"],
            "agentpoc.purpose": run.get("purpose", "experiment"),
            "agentpoc.model_id": run.get("model_id"),
            "agentpoc.harness_version": run.get("harness_version"),
            "agentpoc.repo_commit": run.get("repo_commit"),
            "agentpoc.guard_violations": run.get("guard_violations"),
        }),
        "status": {"code": 2 if error else 1},
    }]
    for phase in run["phases"]:
        for attempt in phase["attempts"]:
            tokens = attempt.get("tokens") or {}
            tests = attempt.get("tests") or {}
            spans.append({
                "traceId": trace_id, "spanId": attempt["span_id"], "parentSpanId": root_id,
                "name": phase["key"], "kind": 1,
                "startTimeUnixNano": _nanos(attempt["started_at"]),
                "endTimeUnixNano": _nanos(attempt["ended_at"]),
                "attributes": _attrs({
                    "agentpoc.phase": phase["key"], "agentpoc.attempt_no": attempt["attempt_no"],
                    "agentpoc.status": attempt["status"],
                    "agentpoc.error_class": attempt.get("error_class"),
                    "agentpoc.implemented": phase["implemented"],
                    "gen_ai.usage.input_tokens": tokens.get("input"),
                    "gen_ai.usage.output_tokens": tokens.get("output"),
                    "agentpoc.tokens.cache_read": tokens.get("cache_read"),
                    "agentpoc.tokens.cache_creation": tokens.get("cache_creation"),
                    "agentpoc.token_source": attempt.get("token_source"),
                    "agentpoc.cost_usd_estimate": attempt.get("cost_usd_estimate"),
                    "agentpoc.cost_source": attempt.get("cost_source"),
                    "agentpoc.tests.passed": tests.get("passed"),
                    "agentpoc.tests.failed": tests.get("failed"),
                }),
                "status": {"code": 2 if attempt["status"] in ("FAILED", "BLOCKED") else 1},
            })
    return {"resourceSpans": [{
        "resource": {"attributes": _attrs({"service.name": "agentpoc",
                                           "service.version": VERSION,
                                           "deployment.environment": run.get("environment")})},
        "scopeSpans": [{"scope": {"name": "agentpoc", "version": VERSION}, "spans": spans}],
    }]}


def check_endpoint(endpoint: str) -> None:
    parsed = urllib.parse.urlparse(endpoint)
    if parsed.scheme != "http" or parsed.hostname not in _LOOPBACK:
        raise ValueError("OTLP endpoint must be http://127.0.0.1")


# No proxy handler: HTTP(S)_PROXY variables must not route loopback telemetry elsewhere.
_OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def send(run: dict, endpoint: str = DEFAULT_ENDPOINT, timeout: float = 3.0) -> int:
    check_endpoint(endpoint)
    body = json.dumps(build_trace(run)).encode("utf-8")
    request = urllib.request.Request(endpoint, data=body, method="POST",
                                     headers={"Content-Type": "application/json"})
    with _OPENER.open(request, timeout=timeout) as response:
        return response.status
