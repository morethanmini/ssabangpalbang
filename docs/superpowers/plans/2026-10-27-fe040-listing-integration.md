# FE-040 Listing Integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Preserve the already approved direct implementation + one final independent review method. Steps use checkbox syntax for tracking.

**Goal:** Deliver the approved detail-only listing UI and disabled app contract through its own Jira/MR without completing FE-026.
**Architecture:** Import the preserved, already implemented FE-026 changes into latest develop; reconcile shared ad model/card/scripts with !88. Keep app/public and private-admin boundaries closed.
**Tech Stack:** Existing Java 17/Spring Boot, React Native/Expo, TanStack Query, Node tests. No new dependencies/migration.
**Spec:** `docs/superpowers/specs/2026-10-27-fe040-listing-integration-design.md` plus the existing approved FE-026 design's current policy sections.

## Global Constraints

- Jira241 / FE-040 / 박재명 / S02 / 3SP; branch contains exactly this Jira key. Kickoff59cd85c pushed and actual In Progress confirmed before product edits.
- Source dirty worktree remains untouched. Latest initial base24ae80d includes !88; no checkout/reset/stash there.
- Preserve existing shared photos, all test scripts and team code. No public activation, private DTO reuse, new location/personalization, filters, wishlist ads, schema/history repair, store/OTA/deploy.
- FE-026/FE-036 are not MR completion targets. Current policy takes precedence over older design history.

## Review Focus

- Shared SponsoredContent/Card must retain !88 photo support and safe listing support together.
- Map/selected-card/bottom-list and wishlist must never display/request listing/service ads, including fallback after hiding presale.
- False active/private payloads and guessed listing IDs must never reveal fixtures/private data.
- Slow same-apartment session changes must not leak a previous session response; cancellation/key separation remains real HTTP tested.
- Narrow UI and large text must retain advertisement/asking-price labels, amount/area/office, detail/back while removed controls stay absent.

### Task 1: Preserve, integrate, verify and hand off the limited implementation

**Files:** existing `backend/.../listing/{controller,dto,service,response}`, bounded `ApartmentRepository`, related test files; `frontend/src/features/advertising/{listing*,Listing*,SponsoredCard,AdPlacements,AdPreviewExperience,adModel*}`, listing route and existing screen seams/package scripts; API/FE-026/FE-040 requirements/review docs.
**Interfaces:** Consume the approved ListingFeedQuery/Context/Response, `buildListingFeedRequest`, `fetchListingFeed`, `listingFeedQueryOptions`, `ListingCardModel`, existing AdPhoto DTO/gallery. The production feed remains status-only; optional listing/photos coexist in shared SponsoredContent. No new wire response.

- [x] Snapshot a generated source patch and hash; baseline full frontend test. Import listing tests first and run against latest develop: expect missing listing modules (RED), not socket failures.
- [x] Import remaining approved implementation, reconcile only genuine shared-file conflicts. Preserve !88 model/card/photo normalization and all current npm test commands. Run imported tests + TypeScript; expected zero failure.
- [x] Add behavioral coverage before any new integration fix. Preserve tested listing/photo data in shared normalization; independently pin same-apartment session cancellation via real HTTP/QueryObserver. Watch a concrete regression RED before changing product code, or record a green characterization when no fix is needed.
- [x] Run full frontend tests, TypeScript, changed-file ESLint, frontend preview bundle; backend default test with bounded diagnostics if existing classpath scan stalls, focused listing/auth/photo regressions and real PostgreSQL suites. No claim of full success for an interrupted suite.
- [x] Verify actual components at390/320px: presale-only map and selected card, ad-free wishlist, detail listing card/detail/back, no filters/date/apartment-info buttons, DISABLED unavailable route/guard. Preserve native/E2E limits.
- [x] Update API/requirements/evidence and Jira's superseded policy text without changing existing assignees/SP/Sprint. Review whole branch once independently, one TDD fix pass for Important/Critical.
- [x] Commit/push this key only; create ready MR using team template and attach it. Do not merge/deploy or mark the broader FE-026/FE-036 Done. Ready/Open MR !93 created; latest develop2f88159 subsequently merged into this feature branch for the final regression gate.

**Verification:** frontend `npm test`, `npm run typecheck`, changed-source ESLint (fail if no paths); backend `gradlew test` plus `postgresTest` for Listing/Partner/Campaign/BmPhoto/ERD constraints. Expected failures/errors0; conditional skips and uncompleted full suite explicitly recorded.
