# BE-044 Publication Completion Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans for inline implementation and one final independent review. Preserve the user's existing direct execution preference.

**Goal:** Complete BE-044's original publication acceptance with gated live reads and safe current photo delivery, without enabling production advertisements.
**Architecture:** Keep existing admin writes. Add a default-off app delivery facade, a repeatable-read publication reader and a read-only photo manifest projection. Revalidate photo availability after storage I/O in a fresh transaction.
**Tech Stack:** Java17, Spring Boot, JPA/JDBC, MockMvc, PostgreSQL Testcontainers, Gradle.
**Spec:** `docs/superpowers/specs/2026-10-29-be044-publication-completion-design.md`; Jira S15P31F104-176 original acceptance.

## Global Constraints

- Branch codex/S15P31F104-176-campaign-completion, base b355358 (develop99af87b). Already pushed kickoff; Jira In Progress verified. No duplicate kickoff.
- Default false; no production env/DB/deployment/security-boundary/migration changes. Assignee/SP/sprint unchanged. Policy fields remain null.
- Existing disabled responses remain compatible. New live JSON is an explicit backend contract; FE activation is separate.
- New general functionality outside original campaign publication must be split into a new Jira task, not added here.

## Review Focus

- Mixed campaign/material/photo snapshots and revocation during storage I/O must not expose old or unreviewed material.
- Property/header/query confusion must not open the default-off route; admin cookies must not grant app access.
- Legacy material and managed-photo revisions must not fall back to old images after removal or failed readiness.
- Contract/period boundaries and business status changes must use current DB state, not cached entity state.
- Public JSON and errors must not reveal internal evidence, contact details, IDs of administrators or storage paths.

### Task 1: Gated app publication and current photo delivery

**Files:** new `advertising/service/CampaignDeliveryProperties.java`, `CampaignPublicationReader.java`, `CampaignPublicPhotos.java`, `CampaignAppService.java`; response `CampaignDetailResponse.java`; existing app controller. Test `admin/integration/BmCampaignPublicationPostgresTest.java` plus existing disabled HTTP suites. Implementation ruling: use JDBC projections in the reader rather than extend JPA candidate lookup, to avoid request entity-cache reuse after storage I/O.

**Interfaces:** `feed(CampaignFeedQuery)->CampaignFeedResponse`; `detail(long)->CampaignDetailResponse`; `photo(long,UUID)->PhotoContent`. Consume the same status/revision/business predicates and CampaignValidation as existing eligibility, current BM photo tables and optional BmPhotoStorage. Existing admin scanFeed remains unchanged. Never expose entities.

- [x] Add real-cookie admin setup + app JWT HTTP PostgreSQL tests for live safe payload, period edges, filtered pagination, status/business revocation, source validation, photo approval invalidation and fresh post-I/O check. Literal expected values, no calculated eligibility assertions.
- [x] Run `gradlew.bat postgresTest --tests '*BmCampaignPublicationPostgresTest' --console=plain`; expect behavioral failures against current disabled code before product changes. Actual20 cases/15 expected failures.
- [x] Implement default-off facade and reader, exact DTO allow-list and current photo proxy. No schema changes.
- [x] Same focused command passes all new cases, plus `test --tests '*BmCampaignFeedHttpTest' --tests '*BmCampaignLifecycleHttpTest' --tests '*CampaignLifecycleTest'` remains green. ActualPG20/20 and existing default selected suites pass; new default-off photo guard is included in final whole suite.
- [x] Commit verified implementation locally with the exact Jira key. efd3a2f.

### Task 2: Completion evidence and regression

**Files:** docs/API.md, docs/ERD.md (read path/no schema change note), docs/requirements/BE-044.md, docs/review/BE-044_VERIFICATION.md.
**Interfaces:** Task1 HTTP/JSON/status/transaction guarantees; no changed SQL or FE contract activation.

- [x] Document default-off switch, live/detail/photo allow-list, app adapter dependency, rollout/rollback and unchanged policies.
- [x] Run campaign/business/admin/photo PostgreSQL suites and entire default backend test suite. Independently aggregate XML counts and report all failures/skips. Default3622cases/3585pass+37existing skip; PG91pass,fail/error0.
- [x] Run git diff --check and audit no migration, secret or production env changes.
- [x] Record acceptance met in code/tests separately from remaining merge/deployment/operator/FE rollout. Do not mislabel operational release complete.

## Final review

After task completion, one independent whole-branch review; one TDD fix pass for Critical/Important findings. Final review outcomes go in verification evidence and the execution ledger.
