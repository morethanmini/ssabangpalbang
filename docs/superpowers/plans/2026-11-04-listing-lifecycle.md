# BE-052 Listing Lifecycle Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Existing user choice is direct implementation plus one final independent reviewer. Steps use checkbox syntax.

**Goal:** Complete existing BE-052 lifecycle, expiry, reconfirmation and safe restoration against real admin/app paths.
**Architecture:** Existing review enum is unchanged; one additive typed JSONB lifecycle column provides independent operation facts. Reuse common readiness, publication snapshot, locks and immutable audit snapshots.
**Tech Stack:** Java17 / Spring/JPA / PostgreSQL17 / JUnit+MockMvc / Docker.
**Spec:** docs/superpowers/specs/2026-11-04-listing-lifecycle-design.md

## Global Constraints
- S15P31F104-191, 5SP, same assignee. Kickoff already pushed; Jira In Progress before implementation. No duplicate ticket/kickoff.
- No changes to applied migrations, production DB/config, real ad gates, price/objection/reconfirmation cycle values. V100 is tentative new additive migration, recheck against remote before publishing.
- Reuse clean existing linked worktree; no nested worktree. Direct implementation, one final reviewer only.
- No completed code push/MR/merge/deploy without separate user request; kickoff push is standing permission.

## Review Focus
- Generic update/review/status cannot bypass terminal lifecycle or expired confirmation.
- A deleted listing restores to the same ID/reference but never directly ACTIVE, and past inquiries remain.
- Exact UTC deadline and KST date boundaries, missing/legacy facts and malformed input remain safe.
- Concurrent operations and audit failure cannot commit half a transition or reverse lock order.
- Photo streaming and fresh app queries fail closed after operation/deadline without exposing private evidence.

### Task 1: Lifecycle policy, persistence and readiness
**Files:** new `listing/dto/ListingLifecycle.java`, `listing/service/ListingLifecyclePolicy.java`, `V100__add_listing_lifecycle.sql`; modify PropertyListing, ListingRow, PropertyListingRepository, ListingSnapshot, ListingResponse, ListingReadinessService and ListingPublicationReader. Tests new `listing/service/ListingLifecyclePolicyTest.java`. Existing audit action CHECK/index remains unchanged: STATUS operations and UPDATE reconfirmation, specific action in snapshot.lifecycle.lastAction.
**Interfaces:** `ListingLifecycle.empty()`, `ListingLifecyclePolicy.blockers(ListingLifecycle,Instant):List<String>`, `effectiveState(ListingStatus,Instant,ListingLifecycle,Instant):String`, `validUntil(Instant,ListingLifecycle):Instant`. Later task uses lifecycle data and these pure policies.
- [x] Write exact expiry, request/overdue confirmation, terminal and legacy defaults tests; run `gradlew.bat test --tests '*ListingLifecyclePolicyTest'` expecting missing implementation RED.
- [x] Implement small pure policy and additive persistence/projection/snapshot fields, connect readiness/public validUntil; rerun GREEN.
- [x] Verify fresh listing admin baseline and PostgreSQL schema, commit locally and ledger result.

### Task 2: Versioned commands and real HTTP integration
**Files:** ListingRequests, PropertyListingService, AdminPropertyListingController; new admin/integration/ListingLifecyclePostgresTest.java; existing inquiry/publication fixtures reused only as controlled external I/O.
**Interfaces:** `ListingRequests.Lifecycle(version,action,confirmationDueAt,expiresAt,confirmedOn,evidenceReference,reason)`, Action enum, `PropertyListingService.lifecycle(Long,Lifecycle):ListingResponse`; list overload includeDeleted while old callers preserved. Task1 fields required in all snapshots.
- [x] Add failing HTTP actions (new endpoint404), strict field validation, scope/CSRF, terminal bypass prevention, deadline boundary, soft restore/DRAFT, detail history and includeDeleted. Observe RED.
- [x] Implement commands and common review guard, preserve locks/versions/audit rollback. RECONFIRM bumps detailsRevision with immutable old content.
- [x] Add real app detail/feed/photo recheck + prior inquiry preservation and concurrent one-winner/audit-failure coverage; run targeted PG suites serially to GREEN.
- [x] Commit locally, record the final task command/results.

### Task 3: Full verification, docs and independent review
**Files:** docs/API.md, ERD.md, requirements/BE-052.md, review/BE-052_2026-11-04.md, qa/QA-005-006_BM_E2E_SCENARIOS.md.
- [x] Run Flyway classifier/history guard and real PG migration/regressions, full Linux test/bootJar; report optional existing skips accurately. Existing unrelated exhaustive PG schema-manifest gap explicitly recorded, not weakened.
- [x] One fresh-context whole branch review; Important pending-confirmation restoration gap fixed in one RED→GREEN pass + full green related PG/ordinary regression, ledger all findings.
- [x] Update exact API fields/state/restore/rollback/policy pending and actual test evidence; no false production activation/completion claims.
- [x] Commit final code/docs locally, Jira progress/evidence comment, preserve In Progress until authorized merge. Report completion and await separate completed-code push/MR request.
