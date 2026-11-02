# BE-018 Financial Metrics Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Connect confirmed B2B financial ledger facts without polluting member metrics or production revenue.
**Architecture:** Read-only source adapter over the existing immutable billing audit; separate administrator API and TEST_ONLY report; member log ports reject financial facts.
**Tech Stack:** Java 17, Spring Boot, PostgreSQL JDBC, JUnit/Testcontainers/MockMvc.
**Spec:** docs/superpowers/specs/2026-11-02-financial-metrics-design.md

## Global Constraints
- Existing issue S15P31F104-64, 5SP/assignee/sprint unchanged. Reuse prior kickoff; new continuation branch at actual develop 5076210.
- No live billing, no fabricated member IDs, no new schema, no original migration changes, no UI, no policy activation.
- PRODUCTION unavailable is distinct from known zero. TEST_ONLY explicit and billing feature flag required.
- KST [from,to), 93-day max; money exact KRW strings; independent stages, no invented conversion rates.

## Review Focus
- Duplicate contract versions or request retries must not inflate financial conversion counts.
- Pre-issue adjustments and later corrections must not restate or double-count issued amounts.
- Cross-day reversal can yield negative net cash; large integer money must remain exact.
- A disabled/unimplemented/invalid source must never look like confirmed zero revenue.
- Member deletion/withdrawal and admin authorization must not mix identities or leak source JSON.

### Task 1: Financial source adapter, API and member boundary
**Files:** Create `metrics/FinancialMetricMode.java`, `FinancialMetricReport.java`, `FinancialMetricsQuery.java`, `FinancialMetricsService.java`, `AdminFinancialMetricsController.java`; modify ServiceMetricsService and docs API/requirements/privacy/ERD. Tests: `metrics/FinancialMetricsPostgresTest.java`, `admin/integration/FinancialMetricsHttpPostgresTest.java`, ServiceMetricsPostgresTest.
**Interfaces:** `FinancialMetricsService.summary(LocalDate from,LocalDate to,Long businessId,FinancialMetricMode mode)` returns FinancialMetricReport; SQL query produces daily kind/stage counts and nullable exact amounts, invalid-source sentinel; GET financial endpoint defaults PRODUCTION.
- [ ] Write PG source tests using real BillingService, not mocked financial outputs: version/retry, issuance snapshot, draft/later adjustments, reversal, empty vs unavailable, KST, large totals, tenant filter, invalid evidence and member purge. Add member-port finance rejection tests.
- [ ] Run new PG tests before implementation, confirm RED for missing source classes and/or behavior.
- [ ] Implement adapter/DTO and member-log exclusion, prove PG GREEN.
- [ ] Write actual-cookie HTTP boundary tests, watch missing-controller RED, implement new controller; prove both new and existing metrics/inquiry/billing tests GREEN.
- [ ] Update event definition/API/ERD/privacy docs; commit verified implementation locally.
- [ ] One fresh whole-branch reviewer, fix important findings RED→GREEN, then run complete backend test and all relevant PG suites. No second review; no final completion claim until whole suite green.
- [ ] Record final evidence, commit docs, preserve branch; completed-code push/MR only on separate request.

Run focused: `gradlew.bat test --tests '*ServiceMetrics*Test' postgresTest --tests '*FinancialMetrics*Test' --tests '*ServiceMetricsPostgresTest' --tests '*BillingPostgresTest' --tests '*BillingHttpPostgresTest' --console=plain`.
Expected: zero failures; no skips in selected PG suites. Final: unfiltered `test` plus relevant financial/billing/inquiry/performance PG suites. Perform static review before the long final full suite to avoid rerunning it for known review fixes.
