# BE-044 Presale Feed Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** Add a disabled app feed contract and sanitized BM-admin preview without enabling external advertising.
**Architecture:** One bounded JPQL joined keyset read; existing content validation and live business eligibility; independent app/admin HTTP routes.
**Tech Stack:** Java 17, Spring Boot/JPA/Security, PostgreSQL/Flyway, JUnit/MockMvc/Testcontainers.
**Spec:** docs/superpowers/specs/2026-10-24-presale-feed-design.md

## Global Constraints

- displayEnabled=false always; app items always empty, with no activation bypass.
- Existing BE-071 session/BM checks, app authentication, policies and schema remain unchanged.
- placement MAP/LIST; finite bounds, beforeId>0, size 1..100 (default 20).
- start inclusive/end exclusive; exact approved current revision and current active advertiser only.
- No private details/material reference/actor/audit/contract fields in feed DTO.
- No schema migrations, extra dependencies, deploy, merge or Jira Done.

## Review Focus

- App/header/query parameters cannot turn previews into public data.
- Candidate filtering before/after keyset pagination must not lose unseen rows.
- Live edits/business pauses/period changes cannot be masked by cached eligibility.
- Admin session and DB permission revocation must reject access, including real cookie HTTP.
- Internal material/contract/contact identifiers cannot leak via DTO serialization.

### Task 1: Bounded sanitized feed service

**Files:** advertising/dto/request/CampaignFeedQuery.java, dto/response/CampaignFeedResponse.java,
dto/response/CampaignFeedItem.java, repository/CampaignFeedRow.java, PresaleCampaignRepository.java,
service/CampaignFeedService.java; tests advertising/CampaignFeedPostgresTest.java.

**Interfaces:** preview(CampaignFeedQuery)->CampaignFeedResponse; disabled(CampaignFeedQuery)->CampaignFeedResponse.
Repository scanFeed(Long beforeId, Pageable)->List<CampaignFeedRow> joins campaign/revision/business.

- [x] Write PostgreSQL tests first: approved in-bounds response; wrong state/revision/type/placement/region;
  exact start/end; paused/deleted/type-changed business; campaign edit/delete; seek after filtered empty pages;
  invalid query; sensitive JSON absence; bounded SQL independent of row count; disabled feed empty.
- [x] Run `./gradlew.bat postgresTest --tests '*CampaignFeedPostgresTest' --console=plain`; confirm RED.
- [x] Implement exact interfaces/query/DTO allow-list and eligibility from spec.
- [x] Rerun same command to GREEN; run `./gradlew.bat test --console=plain` for baseline/regression.
- [x] Commit service/query and tests.

### Task 2: HTTP authentication boundaries and team documentation

**Files:** advertising/controller/CampaignFeedController.java, AdminCampaignFeedController.java,
advertising/response/CampaignResponseCode.java; test admin/integration/BmCampaignFeedHttpTest.java;
docs/API.md, docs/requirements/BE-044.md, docs/contracts/ADVERTISING_UI_CONTRACT.md, docs/ERD.md,
docs/review/BE-044_FEED_VERIFICATION.md.

**Interfaces:** consumes Task 1 preview/disabled; exposes two GET paths from spec with no-store responses.

- [x] Add real-login HTTP tests first: BM cookie success, app token/anonymous/community-only/revoked/disabled
  admin denied, app JWT empty response, malformed/invalid bounds and placement 400, no-store headers,
  secret-free JSON, GET never creates audit/state changes. Reuse existing real login/Redis I/O fixture.
- [x] Run `./gradlew.bat test --tests '*BmCampaignFeedHttpTest' --console=plain`; confirm RED.
- [x] Implement controllers with @ModelAttribute query validation; no security-chain relaxation.
- [ ] Rerun HTTP tests to GREEN. Run full `test` and PostgreSQL feed + campaign + BM session/authorization regressions.
- [x] Update API/ERD/requirements/contract with private preview vs disabled app contract and no schema change.
- [ ] Review diff, record real verification counts, commit. One fresh-context whole-branch review; fix important
  findings through RED/GREEN and rerun relevant/full suites. No external release or final code push without request.
