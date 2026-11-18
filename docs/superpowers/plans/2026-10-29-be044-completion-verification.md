# BE-044 Remaining Acceptance Verification Plan

> **For agentic workers:** Use superpowers:executing-plans for inline execution after user review. Preserve the existing direct implementation plus final independent review preference.

**Goal:** Verify the already implemented campaign management acceptance criteria on current develop and fill the HTTP lifecycle regression gap without enabling advertising.

**Architecture:** Reuse the real BE-071 login/cookie/CSRF integration harness, campaign/business services and mutable test clock. Add only a campaign HTTP lifecycle regression class; use the existing PostgreSQL suites for actual Flyway, concurrency, photo approval invalidation and audit rollback. Change production code only if a failing test demonstrates a violation of the existing approved contract.

**Tech Stack:** Java 17, Spring Boot/MockMvc, H2, Testcontainers PostgreSQL, Gradle.

**Spec:** `docs/requirements/BE-044.md`, `docs/superpowers/specs/2026-10-23-be044-presale-campaign-design.md`, `docs/superpowers/specs/2026-10-24-be039-be044-admin-identity-integration-design.md`. Current code/HTTP/SQL supersede obsolete migration/actor notes in historical sections. Jira S15P31F104-176.

## Global Constraints

- Base: develop `c5775f7`; isolated existing worktree, branch `codex/S15P31F104-176-campaign-completion`. Existing kickoff `2a1f8a7` is already in develop; no duplicate empty commit. Branch push and actual In Progress verified before any implementation.
- Keep externalDisplayEnabled/displayEligible false and the ordinary app feed DISABLED/empty. Do not turn administrator preview into app data.
- No production credentials, new administrator accounts/permissions, deployment, production DB operations, Flyway edits, dependency changes, pricing/frequency/retention policy decisions or actual advertising.
- Use existing synthetic test identities and Redis-I/O fixture. Keep authentication/session/CSRF/service/transaction behavior real; do not stub the campaign or readiness result.
- Preserve assignee, 5SP, sprint and original acceptance criteria. Passing internal tests does not complete real publishing/operational gates and does not authorize Jira Done.
- Initial execution was local-only. On2026-10-29 the user explicitly requested push/MR; the verified slice is now split into QA-015/S15P31F104-270 under the repository instructions, so the parent BE-044 is not auto-completed.

## Review Focus

- Time jumps must not accidentally test an expired login session instead of campaign period boundaries; keep fixture periods within 30 minutes.
- Expected phase/status/version values are literal contract expectations, not results calculated with CampaignEligibility.
- Actual HTTP validation failures must leave campaign/revision/audit rows unchanged.
- Service/MockMvc H2 coverage is not PostgreSQL/Flyway or operational Redis/HTTPS evidence.
- Public-display disabled assertions remain present on successful and blocked responses.

### Task 1: Campaign HTTP lifecycle regression and current acceptance evidence

**Files:**
- Create `backend/src/test/java/com/ssafy/ssabangpalbang/admin/integration/BmCampaignLifecycleHttpTest.java`.
- Update `docs/review/BE-044_VERIFICATION.md` and `docs/requirements/BE-044.md` with dated results and still-open gates.
- Do not change API/ERD when no API/schema behavior changed.

**Interfaces:** Extend `BmAdminIntegrationTestSupport`; use `loginBm()`, `write(...)`, `data(...)`, `businessState(...)`, `completeCampaign()` and `MutableClock.advance(Duration)`. Exercise existing `/api/v1/admin/bm/businesses` and `/api/v1/admin/bm/presale-campaigns` endpoints.

- [x] Finish/read the clean c5775f7 whole-backend baseline. Report any failure by name; do not hide unrelated failures. Result:3602 cases, failure/error0, existing optional skip37.
- [x] Add HTTP regressions for: approved future campaign SCHEDULED -> READY at start -> EXPIRED at end while external display stays false; material update clears approval and preserves the previous revision; suspended campaign cannot directly approve and must submit/review again; campaign/contract expiration rejects review without an audit mutation; logical deletion preserves history and rejects replay.
- [x] Run `gradlew.bat test --tests '*BmCampaignLifecycleHttpTest' --console=plain`. Result: 5/5 passed, failure/error/skip0 (41s). These characterize existing behavior, not a fabricated RED->GREEN feature implementation. No contract violation or production fix was needed.
- [x] Run `gradlew.bat postgresTest --tests '*PresaleCampaignPostgresTest' --tests '*CampaignFeedPostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*BmAdminSessionPostgresTest' --tests '*BmAdminAuthorizationPostgresTest' --tests '*BmActorMigrationPostgresTest' --tests '*BmPhotoApprovalPostgresTest' --tests '*AdminBmPhotoHttpPostgresTest' --console=plain`. Result: 8 classes,71/71 passed, failure/error/skip0 (5m35s) on isolated PostgreSQL with current Flyway.
- [x] Run the full default backend suite after any test/code additions; result:471 classes/3607 cases,3570 executed passes,37 existing optional skips,fail/error0 (22m44s,exit0; --info for progress logging). XML independently aggregated. git diff --check passed; no migration/security/publication-policy drift.
- [x] Record the acceptance matrix: implementation, current reproducible test evidence, and external/policy/UI/operational gates separately. Existing registration/review/internal readiness must not be rewritten or falsely labeled actual publication.
- [x] Obtain one fresh final independent review of changed tests/docs. Critical0/Important1/Minor0; one fix pass added full campaign/revision/audit snapshots around rejected writes. Isolated row-version fault injection RED, removed injection, focused5 GREEN. No production fix, extra features, N+1 optimization or re-review. Replacement whole-suite run remains required.
- [x] Prepare verified local changes and exact remaining gates for handoff; no automatic push/MR/Done/deployment. Existing branch/worktree retained under the approved local-only scope.

## Execution Status

User approved this exact test-only plan on2026-10-29 ("계획대로 회귀 테스트 추가·검증"). Baseline passed, five HTTP characterization cases passed, PostgreSQL71 passed. Independent review's one Important assertion gap fixed with an isolated mutation-control RED and focused5 GREEN. Replacement final whole suite passed:3607 cases/fail0/error0/skip37 (3570 executed passes),22m44s. Original interrupted run is not counted as success. No production behavior change. Broader Jira176 acceptance and operational/publication gates remain open.

## Explicit publication request / separate verification Task

User then requested push/MR on2026-10-29. QA-015/S15P31F104-270 created as a2SP Task assigned to jaemyungp47 in active S02; predecessor links170/211 and Issue split from176 recorded. Branch `codex/S15P31F104-270-campaign-http-regression`, kickoff55489bc pushed and Task In Progress verified before packaging metadata. Existing source commits remain unchanged; current develop is stillc5775f7. Full basic test task recheck exit0/UP-TO-DATE and XML3607/fail0/error0/skip37 confirmed. Only Task/document traceability changes were added for publication. MR title uses only270; parent176 remains In Progress and operational/public-display/policy gates stay unchanged. No merge or deployment authorized.
