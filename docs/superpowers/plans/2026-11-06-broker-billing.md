# BE-051 Broker Billing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Follow test-driven-development and finish with one independent review.

**Goal:** Complete the existing broker monthly advertising billing verification without live billing or inquiry-based fees.
**Architecture:** Reuse BillingService's immutable TEST_ONLY ledger. Add a JDBC broker readiness guard and an admin-only snapshot reconciliation endpoint; no new tables or migrations.
**Tech Stack:** Java 17, Spring Boot, JdbcTemplate, PostgreSQL, MockMvc/Testcontainers.
**Spec:** `docs/superpowers/specs/2026-11-06-broker-billing-design.md`

## Global Constraints

- Existing BE-051 / S15P31F104-190, assignee/SP/sprint unchanged. Kickoff pushed and Jira In Progress before implementation.
- No production data, activation, price/policy invention, Flyway changes, final push/MR/merge/deploy without a separate request.
- Monthly office-level fee only. No per-lead or sale commission. Keep ledger originals and audit history.
- Business lock already serializes office changes; preserve lock order. Snapshot reports must not write ledger rows or leak contact/member data.

## Review Focus

- Null/malformed review JSON; timestamp representation; exact expiry; stale business version; office deleted/foreign scope.
- KST half-open month boundaries, retained inquiry limits, immutable office association, no price multiplication by inquiries/listings.
- Disabled flag, real admin BM permission, READ_ONLY/app JWT, revocation, cross-business and wrong invoice kind.
- Snapshot consistency and cursor bounds; no lock reversal, no real charging, no automatic refund/proration.

### Task 1: Broker source eligibility

**Files:** BillingSourceService.java, new BrokerBillingGuard.java; BillingPostgresTest.java; affected explicit test imports.
**Interface:** `BrokerBillingGuard.requireTerms(business, terms)`, `collectible(business, terms, at)`, and `snapshot(business, office, at)` returning a sanitized readiness snapshot.

- [x] Add a PostgreSQL test: an unverified office can retain a draft but cannot sign. Run and observe BILLING_POLICY_PENDING/SOURCE_CHANGED missing (RED).
- [x] Implement guard from existing BrokerReadiness rules; wire signing/estimate and current source checks. Update valid broker test fixtures, not their expectations.
- [x] Add tests for suspension, expiry and stale business version blocking issue/positive payment while read/credit/reversal survive. Verify monthly one-unit and duplicate-period behavior.
- [x] Run focused billing PostgreSQL tests (Expected: PASS) and commit task changes locally.

### Task 2: Monthly broker reconciliation endpoint

**Files:** new BrokerReconciliationService.java, AdminBrokerReconciliationController.java, BrokerReconciliationHttpPostgresTest.java, BrokerReconciliationGateTest.java.
**Interface:** GET route in spec; TEST_ONLY report with monthly checks, sanitized office, current listing counts, retained month inquiry counts, ledger/history and manual review reasons. `after` nonnegative, history page 100.

- [x] Write real-cookie HTTP test for a broker monthly invoice report; run expecting missing route 404 (RED).
- [x] Implement report using existing BillingService gate/locks, one repeatable-read snapshot, aggregate counts scoped by business+office, KST half-open period and asOf.
- [x] Cover permissions/scopes, retained counts/PII absence, no mutations, adjustments, paging, invalid kind/cursor, current paused/deleted sources.
- [x] Run targeted HTTP PostgreSQL and billing unit regressions (Expected: PASS) and commit locally.

### Task 3: Docs and whole-branch verification

**Files:** API.md, docs/requirements/BE-051.md, docs/review/BE-051_VERIFICATION.md.

- [x] Document policies, report semantics, errors, no schema change and unresolved commercial choices.
- [x] Run default backend test suite and PostgreSQL billing regressions; inspect result totals and failures. Run migration guard against branch base (Expected: PASS; migration diff empty).
- [x] Independent final review, fix Important/Critical once with RED→GREEN and regressions. Record evidence and local-only handoff; do not mark Done before actual completion criteria.
