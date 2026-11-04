# BE-045 Presale Reconciliation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans task-by-task. Steps use checkbox syntax.

**Goal:** Reproducible TEST_ONLY presale campaign/period-fee ledger reconciliation.
**Architecture:** Read-only result assembled under one repeatable-read transaction using existing billing gates and immutable ledger. Pure comparison separated from JDBC observation queries.
**Tech Stack:** Java 17, Spring Boot/JDBC, PostgreSQL/Flyway, JUnit/Testcontainers/MockMvc.
**Spec:** docs/superpowers/specs/2026-11-04-presale-reconciliation-design.md

## Global Constraints
- S15P31F104-180, existing assignee/SP/sprint unchanged. Existing pushed kickoff reused.
- TEST_ONLY, default disabled; no live billing, activation, deployment or policy invention.
- No migration or published SQL change; no contact/member/raw audit text in report.

## Review Focus
- Cross-business/campaign identifiers must never leak financial or performance data.
- Zero retained observations must not be asserted as zero real delivery.
- Paused/deleted/revised campaigns must retain original invoices and manual corrections.
- Budget tax ambiguity must not be silently resolved or used to authorize billing.
- Audit pagination and repeatable-read must not yield incomplete evidence labelled complete.

### Task 1: Comparison result and rules
**Files:** create `billing/PresaleReconciliation.java`, test `billing/PresaleReconciliationTest.java` (under existing main/test Java package roots).
**Interfaces:** `PresaleReconciliation.compare(Contract,Invoice,Campaign)` returns `Checks`; `Campaign` exposes sanitized current campaign facts only. No persistence or mutations.
- [x] Write failing cases for exact period fee, original versus adjusted money, reference/period mismatch, missing/ambiguous/exceeded budget and invalid region.
- [x] Run `gradlew.bat test --tests '*PresaleReconciliationTest' --console=plain` and confirm missing implementation RED.
- [x] Implement comparisons; run same command GREEN (plus BillingAmountsTest and BusinessPerformanceTest).
- [x] Commit task.

### Task 2: Scoped report integration and HTTP
**Files:** create `billing/PresaleReconciliationService.java`, `billing/AdminPresaleReconciliationController.java`, test `admin/integration/PresaleReconciliationHttpPostgresTest.java`.
**Interfaces:** `service.report(long businessId,UUID invoiceId,long after)` returns `Report` containing invoice/contract, checks, campaign, retained counts, warnings and audit cursor. Existing `BillingService.invoice`, `contract`, `invoiceHistory` enforce access/disabled policy and ledger scoping.
- [x] Write missing-route RED tests with real admin cookies and PostgreSQL: anonymous/JWT/non-BM/cross-business/revoked/default-disabled, retained events at KST boundaries, campaign isolation, duplicate replay, paused campaign and correction evidence, zero observations and budget ambiguity.
- [x] Observe missing-service/controller compilation RED, then real PG run RED on two date comparisons; no missing-route behavior claim when the classes did not compile.
- [x] Implement report and endpoint, rerun GREEN; preserve existing issue/payment behavior.
- [x] Run focused billing/performance/campaign postgres regression (63/63) and general backend `test` in Linux Dockerfile builder (3814 pass, 40 pre-existing optional local-infra skips, zero failures/errors); bootJar succeeds.
- [x] Update API.md, ERD.md (read relation only), requirements/BE-045.md and verification evidence. Independent review Important fix RED→GREEN with both pure/HTTP regression; commit locally. Do not push completed code or create MR without user request.
