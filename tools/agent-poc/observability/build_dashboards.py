"""Generate the three Grafana dashboards (run: python observability/build_dashboards.py).

Queries only use agentpoc_* series, which the exporter renders from measured records.
Division panels return no data (shown as "No data") instead of 0 when the denominator is 0.
"""

from __future__ import annotations

import json
import re
from pathlib import Path

OUT = Path(__file__).parent / "grafana" / "dashboards"
PROM = {"type": "prometheus", "uid": "prometheus"}
TEMPO = {"type": "tempo", "uid": "tempo"}


class Board:
    def __init__(self, uid, title, description):
        self.uid, self.title, self.description = uid, title, description
        self.panels, self.y, self.x, self.row_h = [], 0, 0, 0

    def _place(self, w, h):
        if self.x + w > 24:
            self.x, self.y = 0, self.y + self.row_h
            self.row_h = 0
        pos = {"x": self.x, "y": self.y, "w": w, "h": h}
        self.x += w
        self.row_h = max(self.row_h, h)
        return pos

    def text(self, content, w=24, h=4):
        self.panels.append({"type": "text", "title": "", "gridPos": self._place(w, h),
                            "options": {"mode": "markdown", "content": content}})

    def panel(self, kind, title, targets, w=8, h=8, unit=None, desc="", options=None, ds=PROM):
        # Neutral single colour: a red/green gradient would read "more tokens" as "bad".
        field = {"defaults": {"noValue": "미측정 / 데이터 없음",
                              "color": {"mode": "fixed", "fixedColor": "#5B8DEF"}}, "overrides": []}
        if unit:
            field["defaults"]["unit"] = unit
        self.panels.append({
            "type": kind, "title": title, "description": desc, "datasource": ds,
            "gridPos": self._place(w, h), "fieldConfig": field, "options": options or {},
            "targets": [{"refId": chr(65 + i), "datasource": ds, **t} for i, t in enumerate(targets)],
        })

    def dump(self):
        for i, p in enumerate(self.panels, start=1):
            p["id"] = i
        board = {"uid": self.uid, "title": self.title, "description": self.description,
                 "schemaVersion": 39, "version": 1, "editable": False, "tags": ["agentpoc", "S15P31F104-277"],
                 "time": {"from": "now-30d", "to": "now"}, "refresh": "30s", "panels": self.panels,
                 "templating": {"list": [{
                     "name": "experiment", "label": "실험", "type": "query", "datasource": PROM,
                     "definition": "label_values(agentpoc_runs_total, experiment)",
                     "query": {"query": "label_values(agentpoc_runs_total, experiment)", "refId": "v"},
                     "includeAll": True, "multi": True, "allValue": ".*", "refresh": 2,
                     "current": {"text": "All", "value": "$__all"}}]}}
        OUT.mkdir(parents=True, exist_ok=True)
        (OUT / f"{self.uid}.json").write_text(json.dumps(board, ensure_ascii=False, indent=1) + "\n",
                                              encoding="utf-8")


_SCOPED = re.compile(r"(agentpoc_(?!history_|role_)[a-z_]+)(\{([^}]*)\})?")


def scoped(expr):
    """Add the $experiment matcher to run-derived series (pilot and main runs stay apart)."""
    def add(m):
        inner = m.group(3)
        return m.group(1) + '{experiment=~"$experiment"' + ("," + inner if inner else "") + "}"
    return _SCOPED.sub(add, expr)


def q(expr, legend="", instant=True):
    return {"expr": scoped(expr), "legendFormat": legend, "instant": instant, "range": not instant}


BAR = {"orientation": "horizontal", "showValue": "always", "displayMode": "basic"}

# 1) overview -------------------------------------------------------------------------
b = Board("agentpoc-overview", "Agent Harness POC · 실행 개요",
          "POC 러너 실행(실행 모드)의 단계별 상태·시간·토큰·재시도. 서비스 AI(ADMIN-002)와 합산하지 않음")
b.text("**개발용 에이전트 하네스 실험(S15P31F104-277)** · 데이터 출처: POC 러너 기록(측정값). "
       "토큰은 공급자 usage 실측, 비용은 Claude Code CLI 단가표 **추정**. 미측정은 0이 아니라 '미측정'.")
b.panel("stat", "정상 종료율(실행 모드)", [q(
    'sum(agentpoc_runs_total{mode="execute",status="SUCCEEDED"}) / (sum(agentpoc_runs_total{mode="execute"}) > 0)')],
    w=6, h=5, unit="percentunit")
b.panel("stat", "게이트 통과율(After)", [q(
    'sum(agentpoc_gate_total{result="SUCCEEDED"}) / (sum(agentpoc_gate_total) > 0)')], w=6, h=5, unit="percentunit")
b.panel("stat", "토큰 미측정 비율", [q(
    'sum(agentpoc_token_measurement_total{measured="false"}) / (sum(agentpoc_token_measurement_total) > 0)')],
    w=6, h=5, unit="percentunit", desc="에이전트 시도 중 공급자 usage가 없던 비율")
b.panel("stat", "가드 거부", [q("sum(agentpoc_guard_violations_total)")], w=6, h=5)
b.panel("bargauge", "단계별 p50 시간", [q(
    "histogram_quantile(0.5, sum by (le, phase) (agentpoc_phase_duration_seconds_bucket))", "{{phase}}")],
    w=12, unit="s", options=BAR)
b.panel("bargauge", "단계별 p95 시간", [q(
    "histogram_quantile(0.95, sum by (le, phase) (agentpoc_phase_duration_seconds_bucket))", "{{phase}}")],
    w=12, unit="s", options=BAR)
b.panel("bargauge", "실패·차단 위치(단계·상태)", [q(
    'sum by (phase, status) (agentpoc_phase_attempts_total{status=~"FAILED|BLOCKED"})', "{{phase}} {{status}}")],
    w=8, options=BAR)
b.panel("bargauge", "재시도(단계별)", [q("sum by (phase) (agentpoc_retries_total)", "{{phase}}")], w=8, options=BAR)
b.panel("table", "역할 구현 여부", [q("agentpoc_role_implemented", "{{phase}}")], w=8,
        desc="0 = 미구현(BE·FE 독립 에이전트 등). 미구현 역할은 성공으로 세지 않음")
b.panel("bargauge", "입력·출력 토큰(측정분, 단계별)", [q(
    'sum by (phase, kind) (agentpoc_tokens_total{kind=~"input|output"})', "{{phase}} {{kind}}")], w=12, options=BAR)
b.panel("stat", "추정 비용 USD(CLI 단가표)", [q("sum(agentpoc_cost_usd_estimate_total)")], w=6, unit="currencyUSD",
        desc="Claude Code가 계산한 추정치. 실제 청구액 아님")
b.panel("stat", "테스트 실패 수(도구 출력 기준)", [q('sum(agentpoc_tests_total{result="failed"})')], w=6)
b.panel("table", "최근 실행 trace(Tempo) — run_id·목적", [{
    "queryType": "traceql",
    "query": '{resource.service.name="agentpoc" && span.agentpoc.run_id != ""} '
             '| select(span.agentpoc.run_id, span.agentpoc.purpose, span.agentpoc.experiment_id)',
    "limit": 20}], w=24, h=9, ds=TEMPO,
    desc="trace를 열면 같은 실행의 단계 span이 보인다. agentpoc.run_id로 패널 http://127.0.0.1:8765/#run=<run_id>를 연다")
b.text("**패널 ↔ Grafana 연결**: 패널의 실행 상세에 같은 `trace_id`가 표시되고 'trace 보기'가 이 Tempo trace를 연다. "
       "Grafana에서 trace의 루트 span 속성 `agentpoc.run_id`를 패널 주소 `http://127.0.0.1:8765/#run=<run_id>`에 넣으면 같은 실행 타임라인이 열린다. "
       "목적(purpose)이 `scoring-check`인 실행은 LLM을 부르지 않은 채점 경로 검증이며 Before/After 표본이 아니다.", h=3)
b.dump()

# 2) before / after -------------------------------------------------------------------
b = Board("agentpoc-compare", "Agent Harness POC · Before/After",
          "같은 과제·모델·조건에서 단일 에이전트(Before)와 하네스(After) 비교. 품질 우선 판정")
b.text("**Before = 지금 재현한 비교군(하네스 도입 전 과거 기록 아님)** · 품질(숨긴 테스트·AC·회귀)을 먼저 보고, "
       "품질이 같거나 나을 때만 시간·토큰·비용을 해석한다. 표본 수(n)가 과제·조건별 2 미만이면 비교 불가.")
b.panel("table", "표본 수 n(채점 완료 실행)", [q("sum by (arm, task_id) (agentpoc_eval_total)", "{{arm}} {{task_id}}")],
        w=8)
b.panel("bargauge", "숨긴 채점 테스트 통과율", [q(
    'sum by (arm) (agentpoc_eval_total{result="SUCCEEDED"}) / (sum by (arm) (agentpoc_eval_total) > 0)', "{{arm}}")],
    w=8, unit="percentunit", options=BAR)
b.panel("bargauge", "인수 조건 충족률(사람 블라인드 채점)", [q(
    "sum by (arm) (agentpoc_ac_met_total) / (sum by (arm) (agentpoc_ac_total) > 0)", "{{arm}}")],
    w=8, unit="percentunit", options=BAR)
b.panel("bargauge", "회귀 건수", [q("sum by (arm) (agentpoc_regressions_total)", "{{arm}}")], w=6, options=BAR)
b.panel("bargauge", "작업 시간 p50(실행 단위)", [q(
    "histogram_quantile(0.5, sum by (le, arm) (agentpoc_run_duration_seconds_bucket))", "{{arm}}")],
    w=6, unit="s", options=BAR)
b.panel("bargauge", "사람 개입 시간 평균(분)", [q(
    "sum by (arm) (agentpoc_human_minutes_total) / (sum by (arm) (agentpoc_human_evaluated_runs_total) > 0)", "{{arm}}")],
    w=6, options=BAR)
b.panel("bargauge", "재시도 합계", [q("sum by (arm) (agentpoc_retries_total)", "{{arm}}")], w=6, options=BAR)
b.panel("bargauge", "입력·출력 토큰 합계(측정분)", [q(
    'sum by (arm, kind) (agentpoc_tokens_total{kind=~"input|output"})', "{{arm}} {{kind}}")], w=12, options=BAR)
b.panel("bargauge", "추정 비용 USD(CLI)", [q("sum by (arm) (agentpoc_cost_usd_estimate_total)", "{{arm}}")],
        w=12, unit="currencyUSD", options=BAR)
b.dump()

# 3) harness history ------------------------------------------------------------------
b = Board("agentpoc-history", "Agent Harness POC · 하네스 운영 이력",
          "2026-10-21 이후 Claude 세션 기록과 merge-gate 파일의 기술 통계. 도입 전 기준선이 없어 비교용이 아님")
b.text("**하네스 운영 이력(기술 통계)** · 2026-10-21 이전 기록이 없어 **도입 전후 비교에 쓰지 않는다**. "
       "토큰은 세션 기록의 공급자 usage(응답당 1회), 비용은 세션 `cost-state`의 CLI 추정.")
b.panel("bargauge", "일별 세션 수", [q("sum by (day) (agentpoc_history_sessions_total)", "{{day}}")], w=12, options=BAR)
b.panel("bargauge", "일별 출력 토큰(측정)", [q(
    'sum by (day) (agentpoc_history_tokens_total{kind="output"})', "{{day}}")], w=12, options=BAR)
b.panel("bargauge", "모델·종류별 토큰(측정)", [q(
    "sum by (model, kind) (agentpoc_history_tokens_total)", "{{model}} {{kind}}")], w=12, options=BAR)
b.panel("bargauge", "일별 추정 비용 USD(CLI)", [q("sum by (day) (agentpoc_history_cli_cost_usd_total)", "{{day}}")],
        w=12, unit="currencyUSD", options=BAR)
b.panel("bargauge", "일별 리뷰어 서브에이전트 호출", [q(
    "sum by (day) (agentpoc_history_reviewer_calls_total)", "{{day}}")], w=12, options=BAR)
b.panel("table", "merge-gate 기록(테스트 미검증 표시·셀프 리뷰 기록)", [q(
    "sum by (test_not_verified, self_review) (agentpoc_history_gates_total)")], w=12)
b.dump()
print("dashboards written to", OUT)
