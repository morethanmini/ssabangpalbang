# FE-024 Partner Placement Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a disabled app partner-feed contract, safe private BM-admin preview, and existing apartment-detail partner-card filtering without enabling public advertising.
**Architecture:** Scalar joined partner/business snapshots with bounded descending-ID scans; apartment district is resolved server-side. App Query code accepts only DISABLED responses and does not inject an AdvertisingSource. Existing detail sheet renders typed fixture service cards for internal UI verification.
**Tech Stack:** Existing Spring Boot/JPA/PostgreSQL, React Native/Expo, TanStack Query and node:test. No dependency or schema changes.
**Spec:** docs/superpowers/specs/2026-10-26-fe024-partner-placement-design.md (approved 2026-10-26; user delegated detailed implementation/testing).

## Global Constraints

- Public app always DISABLED, displayEnabled=false, items=[]; no enabling flags or admin-token bridge.
- BM-admin preview requires live BE-071 session/grant; no sensitive management DTOs in feed/cache.
- Only selected apartment ID and MOVING_PARTNER/INTERIOR_PARTNER; no GPS/history/personalization/region-setting collection.
- Preserve source-null behavior, core exclusion, existing listing cards, apartment navigation and shared styles.
- Unresolved exposure/commercial policies remain null. No inquiries, billing, deploy, Jira Done or completion push/MR without another request.
- Preserve every existing Flyway file; there is no new persistent state.

## Review Focus

- Current business suspension/type/version changes hidden by a persistence-context cache must suppress preview candidates (Task 1).
- An ineligible full scan page must still advance the cursor without dropping the next eligible row (Task 1).
- A stale request must not cross apartment/service/session changes or update unrelated apartment cache (Task 2).
- Unknown service types, hidden cards and a filter with no matches must not mislabel a listing or fabricate results (Task 3).
- Short screens and enlarged text must keep sheet controls and original apartment actions usable (Task 3 visual QA).

### Task 1: Partner feed API and live private candidate projection

**Files:** Create partner/dto/PartnerFeedQuery.java, PartnerFeedItem.java, PartnerFeedResponse.java; partner/repository/PartnerFeedRow.java; partner/service/PartnerFeedService.java; partner/controller/PartnerFeedController.java and AdminPartnerFeedController.java under backend/src/main/java/com/ssafy/ssabangpalbang/. Modify PartnerProfileRepository, PartnerReadinessService (package-local scalar evaluator reuse), PartnerResponseCode. Test PartnerFeedPostgresTest and admin/integration/BmPartnerFeedHttpTest; reuse isolated existing fixtures.

**Interfaces:** `PartnerFeedQuery(Long apartmentId, BusinessType serviceType, Long beforeId, Integer size)` validates positive IDs, size 1..100 (default 20), allowed types. `PartnerFeedService.disabled(query)` and `.preview(query)` return PartnerFeedResponse(mode, displayEnabled, asOf, apartmentId, districtCode, items, nextCursor, hasMore, policy). Item carries only id/partnerId, type, display/advertiser names, introduction, effective region, validity dates, honest no-review/quote flags. Policy fields maxCount/minRepeatMs remain null. API paths and authentication are exactly the spec.

- [x] Write HTTP tests first: anonymous denied, app JWT always empty even with enabling params, admin cookie does not authorize app, app JWT does not authorize preview, COMMUNITY/revoked/disabled/expired admin denied, invalid input 400, safe preview/no-store/static route and no mutation. Run before routes exist; expected route assertions fail with 404, not successful empty data.
- [x] Write PostgreSQL tests: current approval only; Seoul whole-city/exact district matching; type filter; start inclusive/end exclusive; edit/suspend/delete/current business changes and malformed approved content excluded; empty scanned page cursor; constant query count; stale managed entity cannot hide external committed business suspension; no private fields or writes. Expected missing feed service/types before implementation.
- [x] Implement scalar joined scan (size+1, descending id) and separate scalar apartment district lookup without collection-fetch pagination/N+1. Validate full approved content and reuse live readiness rules. Map allow-listed DTO only; unknown price/review information is not invented. Disabled app still validates apartment context.
- [x] Run `gradlew.bat test --tests '*BmPartnerFeedHttpTest'` and `gradlew.bat postgresTest --tests '*PartnerFeedPostgresTest' --tests '*PartnerProfilePostgresTest'`. Expected zero failures/errors/skips in these focused tests. No production database or credentials.
- [x] Commit backend/tests as `feat(S15P31F104-182): add private partner feed and disabled app contract`.

### Task 2: Strict app feed adapter and real detail route lifecycle

**Files:** Create frontend/src/features/advertising/partnerFeed.ts, partnerFeedQuery.ts, usePartnerFeedStatus.ts; tests partnerFeed.test.mjs, partnerFeedQuery.test.mjs. Modify frontend/app/(app)/apartment/[id].tsx and advertising test script.

**Interfaces:** `buildPartnerFeedRequest(apartmentId, serviceType, sessionVersion)` returns URL/key descriptor or null; `fetchPartnerFeed(request, authenticatedFetch, signal)` returns only normalized DisabledPartnerFeed; `partnerFeedQueryOptions(request, transport)` has no retry/polling and gcTime=0; `usePartnerFeedStatus(apartmentId, serviceType, enabled)` owns auth/core gate. The real apartment route owns focus/foreground gate; pure ApartmentDetailScene/development fixture gains no QueryClient dependency.

- [x] Tests assert literal minimal URL/query keys; reject invalid IDs/type/session, PREVIEW/active/nonempty/policy-bearing response; strip unknown keys; no-store/credentials omit/session/signal propagation; portable RN abort behavior. Run missing-module RED.
- [x] Real QueryClient/QueryObserver + loopback HTTP tests assert disabled caching, no retries, cache isolation across apartment/type/session, cancellation and late-response exclusion, normal apartment cache preserved, disabled gate no calls. Run RED before implementations.
- [x] Implement adapter/options/hook and integrate only the actual detail route with current lifecycle patterns. Do not expose response items as AdvertisingSource or use admin API. No retry on ad failure and no ad errors in apartment UI.
- [x] Run `npm run test:advertising` with local-network permission (sandbox loopback otherwise EACCES) and `npm run typecheck`; expected zero test/type failures. Commit as `feat(S15P31F104-182): connect disabled partner feed to apartment detail`.

### Task 3: Existing detail sheet partner filters, docs and whole-feature verification

**Files:** Create advertising/partnerCards.ts, partnerCards.test.mjs, PartnerServiceSection.tsx. Modify adModel.ts, AdPlacements.tsx, AdPreviewExperience.tsx, package.json. Update docs/API.md; create docs/requirements/FE-024.md and docs/review/FE-024_VERIFICATION.md.

**Interfaces:** SponsoredContent gains optional serviceType restricted to the two partner types. `filterPartnerCards(candidates, filter)` returns only correctly typed SERVICE cards for ALL/MOVING_PARTNER/INTERIOR_PARTNER, preserving order; listing cards render separately unchanged. PartnerServiceSection reuses SponsoredCard and shared tokens, tracks per-apartment filter state, and renders a truthful empty-filter state.

- [x] Test mixed listing/partner candidates, each type, unknown/missing type, order, and empty matches; run RED before the pure filter exists.
- [x] Add compact filter chips and empty state within the existing sheet. Reuse current hide/report callbacks without fake successes. Add labelled moving/interior fixtures only to the existing development preview; fixture policy may allow its three detail examples and is never an app policy.
- [x] Run full `npm test`, typecheck, changed-file ESLint and backend full test plus focused BM PostgreSQL regressions. Use the already established temporary 2GB Test JVM override, not a tracked build-default change. Expected zero failures; report existing conditional skips separately.
- [x] Build existing local RN-web preview harness from the changed actual components, inspect detail/filter/empty/hide at normal and short widths plus enlarged text. This is browser UI evidence, not Android/Mapbox/production proof.
- [x] Update API/request/response/auth/pagination/disabled boundaries and requirements/verification records; record no ERD/Flyway change, limitations and deferred policies. Run git diff --check. Commit implementation/docs.
- [x] Fresh whole-branch independent review; one TDD fix pass for important findings, minors recorded and disclosed. No push/MR/deploy/Done. Finish with local branch and verification handoff.
