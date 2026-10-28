# FE-026 Contextual Listings Implementation Plan

> 2026-10-27 UI 단순화: 중개 매물 목록/상세의 확인일 표시, 거래유형/가격/면적 필터, 단지 정보 이동 버튼과 전용 footer 공간을 제거한다. 내부 확인일 및 서버/전송 필터 계약은 보존하며 화면은 빈 필터로 단지 매물을 표시한다. 아래 과거 필터·단지 이동 UI 구현 기록은 현재 화면 사양이 아니다. 이사/인테리어 제휴 분류는 유지한다.

> 2026-10-27 사용자 정책 정정: 아래 과거 완료 기록 중 지도/지도 하단 목록/찜의 매물 UI·조회 부분은 폐기한다. 지도는 분양(PRESALE) 전용, 찜은 광고 없음, 매물·제휴는 단지 상세(DETAIL)에만 둔다. 기존 MAP/LIST/FAVORITES 서버 비노출 계약·전송 정밀도 도구는 호환용으로 보존하되 앱의 요청 gate·카드 모델·섹션에서 차단한다. 최신 인수 기준은 docs/requirements/FE-026.md. 아래 원본 Task1~3은 실행 이력이며 다시 수행할 계획이 아니다.

## 찜 광고 제외 후속 (2026-10-27)

- [x] 실제 HTTP observer·카드 모델·섹션 상태 테스트에서 찜/지도 차단 기대를 먼저 실패 확인(3건 RED), DETAIL 조회 정상 유지 확인.
- [x] 찜 hook/광고 캐시 무효화·광고 전용 찜 미리보기 제거. 상세만 매물 조회/표시 허용, 실제 찜 UI/해제/단지 이동 유지.
- [x] 최종 전체 frontend169/169·typecheck·브랜치 변경 코드26파일 lint·웹 예시 재빌드·diff-check 통과. 실제 찜 파일이 원본 develop과 동일함을 별도 비교하고 API/요구사항/증빙 갱신. 정책 변경의 독립 리뷰 Critical0/Important0, 순수 로직27/27.
- [ ] 변경 후 실제 브라우저 인터랙션 재확인(CUA 연결 종료로 보류). 이전 UI 캡처/소스 동일성 검증을 새 브라우저·실기기 인수로 대체하지 않음. 완료 코드 commit/push/MR·배포·Jira Done은 별도 요청 전까지 하지 않음.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task (preserve the user's direct implementation + one final independent review method). Steps use checkbox (`- [ ]`) syntax for tracking. User approved this plan and direct implementation + one final independent review on 2026-10-26.

**Goal:** Prepare an app-JWT-only disabled listings contract and existing-style contextual listing/filter/detail UI without publishing real advertising.

**Architecture:** Keep BE-050 private management untouched. A separate read-only app endpoint validates screen/filter context but always returns a strictly disabled response; app transport rejects preview/active payloads. Pure listing models drive reusable cards, filters and detail scenes in the existing `__DEV__`-only preview; normal screens remain ad-free while publication is blocked.

**Tech Stack:** Existing Java 17/Spring Boot, MockMvc/PostgreSQL test conventions, Expo/React Native, TanStack Query, Node tests and shared design tokens. No new dependency or migration.

**Spec:** `docs/superpowers/specs/2026-10-26-fe026-contextual-listings-design.md` (approved 2026-10-26; builder check: nothing important left).

## Global Constraints

- Jira S15P31F104-188 / FE-026, current 5SP/S03/박재명 unchanged. This plan does not represent actual feature completion.
- Implementation start: reuse this isolated worktree; fetch explicit develop ref; use the suitable `codex/S15P31F104-188-*` branch or rebase/merge latest develop non-destructively; do one kickoff empty commit/push and verify In Progress before product edits. Design commits are not kickoff. No force push or direct develop push.
- Existing 193 build branch/commits and AAB38 remain preserved; no additional build/store/OTA/deploy/completion push/MR/Done in this scope without the relevant user request.
- `/api/v1/advertising/listings` uses app JWT, never an admin session. GET list always DISABLED/displayEnabled=false/items=[]; GET detail always 404. No admin preview endpoint, active switch, real listing-table scan, business contact, inquiry or billing.
- Seoul only; MAP/LIST use displayed viewport, DETAIL selected apartment, FAVORITES the authenticated user's context. Never accept memberId/favorite ID arrays/device GPS/personalization as an app feed authority.
- Money: canonical integer strings, max 18 digits; area: decimal string, positive, up to two fractional digits within BE-050 limits. Never round-trip money through JS Number. Blank is absent, not fabricated zero.
- No new location permission/personalization UI/region settings/global tab. Core makes no advertising requests or UI. Keep all existing advertisement policy values unresolved/null.
- Reuse shared color/font/glass/card/sheet primitives and existing navigation; fixtures only under existing `ads-preview` guard `__DEV__ && !isCoreTrack`. Production direct links must not reveal fixtures.
- Do not change existing Flyway/history/admin models/approval/readiness policies, migration checksums, package lock or unrelated scripts. API.md/requirements record disabled-only scope and remaining real-device/publication acceptance.

## Review Focus

- Admin-cookie-only requests and extra enable/preview parameters must never expose BE-050 source/evidence/audit rows (Task 1 HTTP tests).
- Two selected trade types or very large prices must not cross-apply filters, round amounts, or invent zero for absent values (Tasks 1/2 tests).
- Session, viewport, selected apartment and favorite changes while old requests finish must not restore stale/user-crossing cards (Task 2 real QueryObserver/HTTP tests).
- A deep link to a guessed listing ID, including one used in fixtures, must not bypass publication/core/dev guards (Tasks 1/3 route tests).
- Long labels, large text and small screens must preserve apartment/map/wishlist interactions; DISABLED must not masquerade as EMPTY (Task 3 behavior/visual checks).

## File map

- `backend/.../listing/dto/ListingFeedQuery.java`: flat query binding and normalization; `ListingFeedContext.java`/`ListingFeedResponse.java`: immutable safe app-only context/disabled envelope.
- `backend/.../listing/service/ListingFeedService.java`: selected apartment district lookup and disabled result; `controller/ListingFeedController.java`: app endpoints; `response/ListingResponseCode.java`: add LISTING_FEED_SUCCESS.
- `backend/src/test/java/.../listing/ListingFeedQueryTest.java` and `admin/integration/BmListingFeedHttpTest.java`: pure validation and real auth/controller/DB boundary; extend `BmAdminIntegrationTestSupport` scanning only as needed.
- `frontend/src/features/advertising/listingModel.ts`: canonical filters/view model/formatting/navigation; `listingFeed.ts` + `listingFeedQuery.ts` + `useListingFeedStatus.ts`: strict app transport/query lifetime.
- Same directory `ListingFilters.tsx`, `ListingSection.tsx`, `ListingDetailScene.tsx`: controlled existing-style UI; extend `SponsoredCard.tsx`/`AdPlacements.tsx`/`adModel.ts` only for typed listing content, not other categories' behavior.
- Existing map/detail/wishlist screens: status-only hooks and hidden-by-default contextual entry integration; `AdPreviewExperience.tsx` supplies synthetic models only in dev preview. New `frontend/app/(app)/listing/[id].tsx`: authenticated safe detail/not-visible route, never fixture fallback.
- Tests `listingModel.test.mjs`, `listingFeed.test.mjs`, `listingFeedQuery.test.mjs`, `listingNavigation.test.mjs`, `listingPreviewGate.test.mjs`; append to current test:advertising, preserve every other test script.
- `docs/API.md`, new `docs/requirements/FE-026.md`, `docs/review/FE-026_VERIFICATION.md`; no ERD change because no schema change.

### Task 1: App-only disabled listing API

**Files:** backend files above, auth integration support, API.md and requirement contract section.
**Interfaces:** `ListingFeedQuery` fields: placement, apartmentId, west/south/east/north, tradeType, minSaleWon/maxSaleWon, minDepositWon/maxDepositWon, minMonthlyRentWon/maxMonthlyRentWon, minAreaM2/maxAreaM2, beforeId, size. `normalize()` produces `ListingFeedContext(placement, apartmentId, bounds, filters)`; wire placement is uppercase and bounds is `{west,south,east,north}`; unused fields may be null but filters normalize absent values consistently. Money/area remain strings. `ListingFeedService.disabled(ListingFeedQuery)` returns `ListingFeedResponse("DISABLED",false,asOf,context,List.of(),null,false,Policy(null,null))`. `LISTING_FEED_SUCCESS` uses existing ApiResponse. DETAIL checks existing Seoul district via a scalar lookup, missing apartment404/non-Seoul400. MAP/LIST and FAVORITES do not query private listing rows; FAVORITES returns scope only, not IDs. Detail route uses existing LISTING_NOT_FOUND after positive-ID validation. All query keys are singleton; duplicate or non-allowlisted keys (including enable/preview/memberId/favorite arrays/device location) return400, not silently selecting the first value.

- [x] Add failing `ListingFeedQueryTest` assertions: legal placements are MAP/LIST/DETAIL/FAVORITES; viewport required only MAP/LIST; apartmentId required only DETAIL; forbid mixed context; finite ordered world bounds; beforeId>0; size1..100/default20; exact trade enums and legal price-field combinations; integer money <=18 digits; area positive/two decimals; min<=max; absent values stay absent.
- [x] Add failing real `BmListingFeedHttpTest` cases following BmPartnerFeedHttpTest: app JWT receives no-store DISABLED/empty/null policy; anonymous/admin cookie alone401; `preview=true&enabled=true&mode=ACTIVE`400, never rows; guessed positive detail404 including real admin row; malformed context/ID/non-Seoul400, missing apartment404; admin/source/evidence/contact/audit/favorite/device coordinate keys absent (viewport in context is allowed). Assert private listing/audit counts unchanged. Duplicate tradeType and memberId/apartmentIds/private-location parameters400.
- [x] Run `backend/gradlew.bat test --tests '*ListingFeedQueryTest' --tests '*BmListingFeedHttpTest'`. Expected RED: absent new classes/endpoint, not infrastructure failure. Record exact expected failure before implementation.
- [x] Implement the named DTOs/service/controller and only required repository scalar district lookup; BigInteger/BigDecimal normalization, Clock asOf, no-store and existing JWT security chain. Do not add public auth permit rules or an activation flag.
- [x] Re-run same tests; expected zero failure/error/skip. Also run `test --tests '*BmPartnerFeedHttpTest' --tests '*BmCampaignFeedHttpTest' --tests '*ListingAdminHttpTest'` (retain actual existing class names if repository renames them; record adjustment).
- [x] Document exact response/query/error contract and commit `feat(S15P31F104-188): add disabled app listings contract`.

### Task 2: Exact filters, strict transport and request lifetime

**Files:** listingModel/feed/query/hook and four Node test files; package test script.
**Interfaces:**
- `ListingFilterValues` has optional tradeType (`SALE|JEONSE|MONTHLY_RENT`), six money strings and two area strings named exactly as Task1. `ListingFilterInput` accepts partial raw unknown values for those keys. `normalizeListingFilters(input: ListingFilterInput): ListingFilterValues | null`; omitted/blank fields omitted.
- `ListingContext` is `{placement:'MAP'|'LIST',bounds:AdBounds} | {placement:'DETAIL',apartmentId:number} | {placement:'FAVORITES'}`. Transport maps AdBounds.ne/sw to the wire west/south/east/north form; response context comparison uses the same canonical mapping and absent/null normalization, not raw JSON property order.
- `ListingFeedRequest` contains path, context, filters, sessionVersion, queryKey. `buildListingFeedRequest(context: ListingContext, filters: ListingFilterValues, sessionVersion: number): ListingFeedRequest | null`; path base above, size20, no beforeId in current disabled-only client. queryKey prefix `['advertising','listings',sessionVersion,...normalizedContextAndFilters,null]` covers every relevant field and the absent cursor, with no access token/member/favorite ID array. Do not add infinite-query behavior while hasMore is always false.
- `fetchListingFeed(request, transport, signal?): Promise<DisabledListingFeed>` checks envelope/code/context/asOf/empty items/null policy and rejects ACTIVE/ADMIN_PREVIEW/nonempty payloads. Transport is existing authenticatedFetch with expectedSessionVersion, credentials omit, no-store, Accept JSON, AbortSignal.
- `fetchListingDetailStatus(listingId:number,transport,sessionVersion:number,signal?):Promise<'UNAVAILABLE'>` in listingFeed.ts accepts only a positive safe ID and the same authenticated transport; only expected404/LISTING_NOT_FOUND becomes UNAVAILABLE. Unexpected200/private/preview payloads are rejected without creating a model. Node HTTP tests pin exact ID/path, abort/session isolation and200 rejection.
- `listingFeedQueryOptions(request|null, transport)` produces disabled null-query, retry:false, gcTime:0, no stale placeholder transfer and no error thrown into unrelated apartment UI. `useListingFeedStatus(context,filters,enabled)` gates core/auth/session/screen activity and exposes status only, never an AdvertisingSource.
- `ListingCardModel` is an explicit safe developer-fixture model: listingId/apartmentId positive safe integers, apartmentName/title/officeName, priceType:'ASKING', tradeType, price:{saleWon?,depositWon?,monthlyRentWon?}, exclusiveArea string, floorDescription/moveInDescription/confirmedOn and optional allowed public image. Display text/amounts do not contain private evidence/contact. `filterListingModels(items,context,filters,hiddenIds,favoriteApartmentIds?:ReadonlySet<number>)` preserves order, deduplicates listingId only, never removes distinct listings in one apartment. FAVORITES without that local-only preview set yields[]; the set is never transmitted. `formatListingPrice(item):string` uses integer/string formatting, not Number. `listingNavigationTargets(item)` yields exact `/(app)/listing/[id]` and `/(app)/apartment/[id]` targets with the item's IDs, not row indexes.

- [x] Write failing Node tests with exact assertions:
  ```js
  assert.equal(normalizeListingFilters({ tradeType: 'SALE', minSaleWon: '9007199254740993' }).minSaleWon, '9007199254740993');
  assert.equal(normalizeListingFilters({ tradeType: 'JEONSE', minSaleWon: '1' }), null);
  assert.equal(normalizeListingFilters({ tradeType: 'SALE', maxSaleWon: '' }).maxSaleWon, undefined);
  assert.equal(normalizeListingFilters({ minAreaM2: '84.001' }), null);
  ```
  Add range reversal/negative/whitespace/exponent/overflow/mixed-context tests and legal monthly zero deposit vs absent; fixture price source validation must not treat SALE zero as valid asking price.
- [x] Write real local HTTP + QueryObserver RED cases (reuse existing helper pattern, not source-text assertions): core/anonymous/inactive/invalid context sends0; valid query sends exact context/filter values and no private fields; abort/late response/401/non-JSON/context mismatch; session and viewport/selected apartment switches isolate cache; favorite mutation invalidates prefix and removes old view models; last favorite means no fetch. Unexpected preview/active/nonempty responses never become cards.
- [x] Run `node --test src/features/advertising/listing*.test.mjs` from frontend; expected missing-module RED. Implement exact interfaces, string/BigInt formatting and controlled fixture filtering, keeping production fetch status-only.
- [x] Run focused Node tests then full `npm test`, `npm run typecheck`, changed-file ESLint; expected failures/skips0. Preserve package-lock/current scripts; do not install a new testing library.
- [x] Commit `feat(S15P31F104-188): add safe listing filters and query lifecycle`.

### Task 3: Existing-style UI, safe navigation and handoff evidence

**Files:** UI/routes/host screens and docs listed above; development preview only fixtures. Consume Task2 exact models/functions and Task1 disabled contract; do not reinterpret backend responses or change placements globally.
**Interfaces:** `ListingFilters({value,onChange})`, `ListingSection({items,context,filters,hiddenIds,favoriteApartmentIds?,onFilterChange,onOpenListing,onOpenApartment})`, `ListingDetailScene({item,onBack,onOpenApartment})` use ListingFilterValues/ListingCardModel/ListingContext. Missing/disabled source renders no production entry, while dev fixtures can deliberately show READY/EMPTY/loading/error. Route `/(app)/listing/[id]` validates positive safe ID, respects authenticated/core gating, uses Task2 fetchListingDetailStatus and renders '현재 볼 수 없는 매물이에요' on UNAVAILABLE. No contact action or fixture fallback. Extend safe SponsoredContent with optional typed listing model if needed; never expose admin rows through generic provider.

- [x] Add failing behavior tests for `listingNavigationTargets` using reordered/filtered lists, mismatched apartment IDs, hidden/duplicate listing IDs and same-apartment distinct listings. Test preview gate as a pure predicate using dev/core inputs and real route integration so release/developer flags or guessed fixture IDs cannot show samples. DISABLED is not EMPTY; a rejected/old response clears nothing in another current context and cannot restore old items.
- [x] Run focused navigation/gate tests; expect RED. Implement minimal card/filter/detail components using existing shared styles and __DEV__ guard. Touch existing map/detail/wishlist only at integration seams; preserve gestures, tabs, stack/list view, transaction data, partner section and ordering. Expose no new UI in normal DISABLED app state.
- [x] Re-run focused tests; expect GREEN. Dev preview examples must say 예시, with exact '중개 매물 광고'/'호가' labels, correct transaction-specific price/㎡/office/asOf, empty/missing fields not fabricated, and truthful hide/report outcomes.
- [x] Verify in browser/native web preview at390 and320px, large text, long title, all trade types, each context and empty/error; record screenshots from actual components and distinguish preview from real device. Check map selection/card/detail/apartment navigation and existing partner/presale visual regressions. No dependency install/new APK without need/approval.
- [x] Run full frontend tests/typecheck/changed-file ESLint and backend default test; with local Docker available run focused listing/partner/campaign PostgreSQL suites too. Expected0failure/error; report conditional skips/container unavailability explicitly. Real-device/publish/inquiry acceptance remains pending, not Done.
- [x] Complete API.md, FE-026 requirements and verification evidence including tests/screenshots, no schema change, rollback by reverting additive source (no migration repair), untouched private data/production settings and all deferred publication/policy work. Commit `feat(S15P31F104-188): integrate contextual listing preview UI`.
- [x] One final fresh independent whole-branch review; one TDD fix pass for Important/Critical, disclose minor/ruling list, preserve branch, no completion push/MR/merge/deploy/Jira Done unless separately requested.

## Self-review and execution handoff

Coverage: Task1 owns app JWT/disabled/no-store/Seoul/query/detail boundaries; Task2 exact amounts/context/cache/concurrency and filter/navigation models; Task3 all screen/developer/navigation/visual/documentation gates. Task2 consumes Task1 exact filter/context/envelope; Task3 consumes Task2 model/functions without duplicating contract. Every Review Focus line maps to explicit task tests. No implementation bodies, dependencies, migration or live-publication policy invented.

Use direct implementation plus one final independent review as approved: the three tasks share one small app/query/UI contract, so one implementer avoids repeated handoffs. Kickoff7ff0e70 pushed and actual Jira188 In Progress verified before product edits. Real publication/inquiry/payment and full release acceptance remain outside this limited implementation.
