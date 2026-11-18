# BE-042 Business Billing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Test-only, replayable B2B contract/invoice/adjustment/payment ledger.
**Architecture:** Existing admin session gate + JDBC transactions; immutable contract terms and invoice source snapshots; append-only corrections and bank reconciliation.
**Tech Stack:** Java 17, Spring Boot, PostgreSQL/Flyway, JUnit/Testcontainers/MockMvc.
**Spec:** docs/superpowers/specs/2026-11-02-business-billing-design.md

## Global Constraints
- TEST_ONLY, default disabled; no real charges, transfers, deployment, PG, policy-price invention.
- Existing migration V1..V96 immutable; new version checked against remote MR heads.
- Admin BM cookie + CSRF; never use admin IDs as member IDs.
- Existing issue S15P31F104-174; assignee/SP unchanged; no extra Jira issue.

## Review Focus
- Cross-business resource IDs and request UUID reuse must not leak financial details.
- Concurrent invoice attempts across contract versions must not double-bill a period or inquiry.
- Inquiry dispute/withdrawal/policy changes between draft and issue/payment must block collection.
- Very large money, tax rounding and negative adjustments must not overflow or over-collect.
- Deleted operational sources must not delete historical financial evidence or silently validate it.

### Task 1: Contract terms and exact monetary calculation
**Files:** Create `backend/src/main/java/com/ssafy/ssabangpalbang/billing/BillingTerms.java`, `BillingAmounts.java`; test `billing/BillingAmountsTest.java`.
**Interfaces:** `BillingTerms` immutable contract snapshot; `BillingAmounts.calculate(long unitPrice,long quantity,int vatBps,RoundingMode rounding)` returns net/tax/total longs.
- [x] Write tests for integer KRW, explicit rounding, zero/negative/overflow and missing terms.
- [x] Run `./gradlew.bat test --tests '*BillingAmountsTest' --console=plain` (RED missing implementation).
- [x] Implement terms validation and safe BigDecimal arithmetic.
- [x] Run same test (GREEN), commit.

### Task 2: Persisted ledger and source validation
**Files:** Create `billing/BillingRequests.java`, `BillingViews.java`, `BillingPolicy.java`, `BillingService.java`, `BillingSourceService.java`, new migration; test `billing/BillingPostgresTest.java`; modify ErrorCode.
**Interfaces:** service methods `createContract`, `signContract`, `estimate`, `createInvoice`, `act`, `adjust`, `payment`, `contracts`, `contract`, `invoices`, `invoice`, `csv`; all take business ID and use scoped UUIDs.
- [x] Write actual PG tests for immutable contracts, period/lead calculation, incomplete policies, replay/version conflicts, cross-business sources, duplicate periods/lead claims, source invalidation, dispute, adjustment and payment reversal, concurrent creation.
- [x] Run `./gradlew.bat postgresTest --tests '*BillingPostgresTest' --console=plain` (RED missing implementation).
- [x] Implement schema, source snapshots, locks, idempotent audit and test-only workflow.
- [x] Run same test (GREEN), commit.

### Task 3: HTTP boundary, docs and whole-branch verification
**Files:** Create `billing/AdminBillingController.java`, `billing/BillingResponseCode.java`; test `admin/integration/BillingHttpPostgresTest.java`; update API.md, ERD.md, requirements/BE-042.md, privacy/DATA_RETENTION_INVENTORY.md.
**Interfaces:** Admin-only business-scoped JSON APIs and no-store CSV; no app financial routes.
- [x] Write cookie/CSRF/JWT/grant revocation/cross-business HTTP tests, watch RED.
- [x] Implement routes, document exact bodies/statuses/unknown policy and migration rollback boundary.
- [x] Run HTTP PG tests then backend `test` and relevant `postgresTest` suites, require zero failures.
- [x] Commit, independent final review; fix important findings RED→GREEN with green suite. Leave completed code local until separate push/MR request.
