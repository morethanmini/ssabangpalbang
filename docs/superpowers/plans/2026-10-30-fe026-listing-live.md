# FE-026 Listing LIVE Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 단지 상세 매물 목록·상세·검수 사진을 공개 API에 연결한다.
**Architecture:** 기존 DTO/card와 source를 섞지 않고 순수 공개 파서·화면 회차 Query를 기존 UI에 전달한다.
**Tech Stack:** TypeScript/React Native/Expo/TanStack Query/Node HTTP tests. 새 의존성 없음.
**Spec:** `docs/superpowers/specs/2026-10-30-fe026-listing-live-design.md`.

## Global Constraints

- S15P31F104-188, 박재명/기존5SP/S03/In Progress. 사용자 지시로274 중복 분리를 철회하고 로컬 변경을188 브랜치로 보존. 274 착수 커밋8146c02는188 브랜치에 포함하지 않음.
- 서버 gatefalse, 지도/찜/core 비노출. private DTO·원본·외부 사진 폴백·배포·실청구 없음.
- 기존 디자인·필터/확인일/단지정보 버튼 제거 유지. 기존 FE-026 담당/SP·완료 경계 보존.

## Review Focus

- 세션/단지/화면 회차 변경 직후 이전 성공·사진 프레임이 재노출되지 않을 것.
- 빈 후보 페이지 cursor 진행, 중복/역행/다른 단지 응답은 실패할 것.
- 사진 revision만 바뀔 때 선택/실패 상태를 초기화하고 인증은 승인 콘텐츠 경로에만 전달할 것.
- gatefalse/404/인증·서버 오류가 다른 결과나 fixture 성공으로 둔갑하지 않을 것.
- 현재 단지 화면의 LIVE 진입은 source 후보가 없어도 작동하되 지도·찜에 요청이 생기지 않을 것.

### Task 1: 공개 계약·페이지·상세·미디어

**Files:** listingFeed.ts, listingLive.ts, listingLiveQuery.ts, listingLive.test.mjs, testUtils/listingLiveFixtures.mjs, package.json.
**Interfaces:** `fetchListingFeed(request,transport,signal):ListingFeed`, `fetchListingDetail(id,transport,sessionVersion,signal):ListingDetailResult`, `listingLiveQueryOptions(request,transport)`, `currentListingFeed/currentListingDetail`, `listingDetailMedia/listingPhotoSource`.

- [x] 실제 HTTP LIVE·정밀 금액·private/타 단지·빈 페이지/역행·정확404/오류와 사진 경로·인증·만료 테스트를 먼저 작성. Expected: 기존 DISABLED-only 파서/없는 함수로 기능 실패.
- [x] 기존 Disabled 계약을 보존하며 공개 item·detail/manifest와 keyset 검증, 요청 시작 시각을 추가한다. 순수 미디어 함수는 검수 path만 승인.
- [x] InfiniteQueryObserver로 페이지/취소/세션·회차 격리·새로고침 실패를 검증하고 신선도/유효기간을 적용. Expected: 전체 frontend0fail.
- [x] Task1 구현·테스트·계획을 로컬 commit. 완료 코드 push는 별도 요청 전 하지 않음.

### Task 2: 기존 화면 연결·검증·문서

**Files:** useListingFeedStatus.ts, AdPlacements.tsx, ListingDetailScene.tsx, apartment/ApartmentDetailScene.tsx, app/(app)/apartment/[id].tsx, app/(app)/listing/[id].tsx, 요구사항/검증/API 문서.
**Interfaces:** Task1 result를 현재 화면/세션 검증 후 기존 ListingSection/ListingDetailScene과 AdPhotoGallery imageSource에 전달. 다음 페이지는 기존 스타일의 작은 더보기 동작으로 제공한다.

- [x] 실제 컴포넌트 wiring을 실행하는 테스트로 LIVE item/정확ID 이동·이미지 인증/동일revision 유지·다른 회차 차단을 먼저 검증. Expected: 기존 status-only/UI차단 경로 실패.
- [x] 기존 Query·갤러리와 화면 회차를 연결. 클라이언트 상태 숨김/재시도/더보기·DISABLED 비노출을 유지하고 preview fixture는 개발 화면에만 둔다.
- [x] `npm test`, `npm run typecheck`, 변경 ESLint·Android/Hermes export/가능한 UI 검증·git diff --check 실행. 실패/미검증은 이름과 원인 기록.
- [x] API/요구사항·최종 검증 기록 후 로컬 commit. 전체 브랜치 독립 리뷰1회, Important는 RED→GREEN/전체회귀로 보완. Jira는 MR병합 전 In Progress.
