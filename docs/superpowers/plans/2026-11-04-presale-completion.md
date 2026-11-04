# BE-045 Completion Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Direct implementation plus one final independent review. Steps use checkbox syntax.

**Goal:** Finish existing BE-045 development AC with approved gross cap and manual adjustment policy.
**Architecture:** Shared pure budget policy + JDBC campaign/contract evidence guard, reused by billing writes and existing publication snapshots. Keep immutable TEST_ONLY ledger, cookie/CSRF gates, existing locks and default disabled settings.
**Tech Stack:** Java17 / Spring/JDBC / PostgreSQL / JUnit / MockMvc / Docker.
**Spec:** docs/superpowers/specs/2026-11-04-presale-completion-design.md

## Global Constraints
- Existing S15P31F104-180 / MR !211 / branch, assignee/SP/sprint unchanged. No duplicate kickoff.
- No new migration, deployment, real charges, CPC budget counter, auto refund or auto renewal.
- User-approved gross contract cap; equality allowed. Unit prices and objection period still pending.
- Run test tasks serially on Windows; whole backend suite in isolated Linux builder.

## Review Focus
- Signed contract ownership/reference/version must not authorize another campaign.
- Exact-cap contracts must remain visible, including before first invoice and after valid credit.
- Stopped/unapproved/deleted evidence must not allow subsequent positive collection or photo bytes.
- Concurrent amendment/report reads must never return mismatched principal/history as one snapshot.
- Legacy uncapped campaigns and other BM invoice workflows must remain compatible.

### Task 1: Gross cap and shared evidence guard
**Files:** create `billing/PresaleBudgetPolicy.java`, `advertising/service/PresaleBillingGuard.java`; tests `billing/PresaleBudgetPolicyTest.java`; update reconciliation unit expectations.
**Interfaces:** `PresaleBudgetPolicy.within(BigDecimal cap, BigDecimal gross)` / `require(BigDecimal cap,long gross)`; guard `requireTerms(long,BillingTerms)`, `requireInvoiceBudget(long,BillingTerms,long)`, `collectible(long,BillingTerms,Instant)`, `publicationStatus(long,long,CampaignDetails,Instant)` returns status string and never mutates.
- [x] Write exact/over/zero/gross-tax tests; observe RED.
- [x] Implement pure comparison and JDBC evidence rules with no extra tables; run GREEN.
- [x] Record completed scope and commit (b98eda3).

### Task 2: Enforce writes/publication and actual integration
**Files:** modify `billing/BillingSourceService.java`, `BillingService.java`, `PresaleReconciliation*.java`, `advertising/service/PresaleCampaignService.java`, `CampaignPublicationReader.java`, ErrorCode; adapt existing test constructors/valid contract fixtures; create `admin/integration/PresaleBillingAcceptancePostgresTest.java`.
**Interfaces:** Task1 guard injected into source/campaign/publication services. BillingSource delegates presale validation and receives `Instant` for collection eligibility. All financial mutation stays behind current business lock.
- [x] Write failing real HTTP cases for exact-cap visibility, over-cap signature/positive adjustment, stop/expiry/unapproved collection, photo revocation, duplicate requests and manual credits/history.
- [x] Observe RED before enforcement; connect guards and keep other BM behavior.
- [x] Run targeted PG acceptance and billing/performance/publication regressions to GREEN, resolve any date/ownership fixture incompatibility without relaxing production checks.
- [x] Add bounded real concurrent report/write verification (or explicit retry conflict contract) and verify.
- [x] Commit (b98eda3), integrate latest develop c5debf4 (683a9dd).

### Task 3: Whole verification, docs and existing MR readiness
**Files:** API.md, ERD.md, requirements/BE-045.md, review/BE-045_2026-11-04.md, QA-005-006_BM_E2E_SCENARIOS.md; update existing MR !211 and Jira comments/policy approval.
- [x] Run full Linux Dockerfile clean test/bootJar and targeted PostgreSQL suites, zero failures; disclose optional existing skips (3,818 ordinary passed / 40 optional skips; 108 PG passed).
- [x] Independent review once; Important/Critical fixes RED→GREEN plus green suite.
- [x] Record approved policy, exact development Done conditions and separate operational approvals; no blanket pending-policy blocker for completed development.
- [ ] Commit/push same branch, update MR !211 to Ready when verified. Do not merge or deploy; keep Jira In Progress until merge. External handoff outcome is recorded in Jira and the materials artifact execution ledger rather than inferred from this pre-push checkbox.
