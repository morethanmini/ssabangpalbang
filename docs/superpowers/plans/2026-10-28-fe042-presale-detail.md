# FE-042 Presale Detail Implementation Plan

> For agentic workers: use superpowers:executing-plans (direct execution + one final independent review). User approved design/implementation without further questions.

**Goal:** Prepare a private, safe presale detail contract and polished existing-style development preview without publishing ads.
**Spec:** `docs/superpowers/specs/2026-10-28-fe042-presale-detail-design.md`
**Architecture:** Reuse CampaignFeedController for the disabled app GET; add explicit public-display FE model/transport/scene and authenticated unavailable route. Feed activation remains impossible. Preview injection only; no database changes.
**Tech Stack:** Java17/Spring MockMvc/H2; Expo React Native/TypeScript; node:test.

## Global Constraints

- Only S15P31F104-265 in branch/title, kickoff pushed and actual In Progress verified before implementation. Start d7a2ee2.
- No admin DTO reuse, PII, actual public feed/official link fixture navigation, inquiry or policy decisions.
- Reuse existing isolated clean worktree/dependencies; no lock or Flyway changes; direct implementation and one final review.
- Completion code push/MR/deployment require separate user request. Original FE-022 stays unchanged.

## Task 1: Disabled detail HTTP contract

**Files:** modify CampaignFeedController.java, BmCampaignFeedHttpTest.java under backend existing packages; docs/API.md.
**Interfaces:** GET /api/v1/advertising/presale-campaigns/{campaignId}, appJWT; 404 CAMPAIGN_NOT_FOUND for positive Long; 400 invalid ID/any query; no-store. Task2 consumes exactly this envelope.
1. Add real HTTP tests for approved/private and guessed IDs, invalid/query IDs, anonymous/admincookie and no-store. Run `./gradlew.bat test --tests '*BmCampaignFeedHttpTest'` in backend (JAVA_HOME C:/Program Files/Java/jdk-17). Expected: new contract tests fail before implementation.
2. Minimal controller method throws existing CAMPAIGN_NOT_FOUND without DB reads, rejects query/invalid IDs. Run same command. Expected: all pass.
3. Document exact disabled API. Run full backend `./gradlew.bat test`. Expected: exit0; tagged optional integration tests excluded by existing build policy.
4. Commit `feat(S15P31F104-265): 분양 상세 비공개 조회 계약` and task-done using backend full test gate.

## Task 2: Display model, scene and development navigation

**Files:** new frontend/src/features/advertising/presaleDetail.ts, presaleDetail.test.mjs, PresaleDetailScene.tsx; new frontend/app/(app)/presale/[id].tsx; modify adModel.ts, AdPreviewExperience.tsx, testUtils/componentContracts.mjs and package.json test list; requirements/review/contracts docs.
**Interfaces:** Task1 404 envelope only; public DTO {campaignId,siteName,address,supply,price,officialUrl,officialLinkReviewed} nested in SponsoredContent.presale plus existing lifecycle/public-photo fields. Request includes sessionVersion/signal/no-store/omit. Display explicit allowlist; no raw admin data. Actual source.open callback opens same canonical presale ID; production source remains disabled.
1. Write behavior tests for strict ID/region/lifecycle/link metadata, malformed/absent supply/price, exact won formatting, photo allowlist, official URL approval and invalid schemes/hosts, time lapse at confirmation, rejected opener; transport 404/200/malformed/cancel/session; route descriptor core/auth/invalid/inactive. Run focused node tests. Expected: RED missing implementation/behavior.
2. Implement pure model/transport and scene; use shared gallery + existing style tokens. Confirmation uses current time, not capture time. Add authenticated unavailable route (no fixtures). Run focused tests then typecheck. Expected: GREEN.
3. Wire preview source.open after existing listing branch; add same-campaign presale fixture, state/back cleanup, no floating tabs on detail. Add behavior tests of actual callback/gallery props, preserving existing listing test interface. Expected: focused tests pass, no listing regressions.
4. Add requirement/API/UI contract/verification documents, keeping public activation out. Run `npm test`, `npm run typecheck`, changed-file eslint in frontend and existing home tests. Expected: exit0.
5. Launch existing ReactNativeWeb preview harness with actual production scene on new local port, inspect 320/390px and link confirmation/unavailable states without external navigation. Record limitations. Commit `feat(S15P31F104-265): 분양 광고 상세·공식 안내 화면` and task-done with full FE test gate.

## Review Focus

- Can arbitrary app/deep-link query or admin cookie expose private presale records/metadata?
- Can preview fixture code or display DTO enter release/core via a live route or source?
- Does official-link confirmation recheck approval, same URL and expiry at confirmation, including a delayed dialog or updated selection?
- Are unsafe URLs, monetary precision, absent fields and stale images handled without inventing claims or exposing private paths?
- Does adding presale navigation leave listing details, map-only-presale, no-wishlist-ads and back navigation intact?

Final: review-package from d7a2ee2; one fresh reviewer, fix Important/Critical via RED→GREEN; archive ledger; no completed code push or MR in this request.
