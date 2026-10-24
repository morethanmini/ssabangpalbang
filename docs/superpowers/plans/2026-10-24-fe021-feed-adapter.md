# FE-021 분양 광고 조회 어댑터 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 기존 지도에서 앱 전용 비활성 광고 조회 계약을 안전하게 연결한다.

**Architecture:** 순수 요청/응답 모델과 주입 가능한 인증 transport를 TanStack Query 옵션으로 감싼다. 기존 useSponsoredAds가 서버 상태를 조회하되 운영 소스는 null 유지하고, 지도는 별도의 requestEnabled로 viewport debounce를 시작한다.

**Tech Stack:** 기존 Expo/React Native·TypeScript·TanStack Query·Node test. 의존성 추가 없음.

**Spec:** docs/superpowers/specs/2026-10-24-fe021-feed-adapter-design.md

## Global Constraints

- 앱 JWT 경로만 사용. 관리자 쿠키/preview 주입과 외부 광고 활성화 금지.
- 유효 MAP/LIST+bounds만 요청. core/비인증/비활성 화면/검색/자치구/상세는 요청 없음.
- 화면 문맥 외 개인정보를 쿼리/키/로그에 넣지 않는다.
- 성공은 DISABLED·displayEnabled=false·빈 items·null cursor·false hasMore·정책 3개 null만 허용.
- 기존 UI 스타일/일반 단지 탐색·미정 정책·SP/스프린트 유지. 운영 배포/완료 처리 없음.

## Review Focus

- 비정상 bounds 또는 임의 추가 개인정보가 요청으로 새어 나가지 않는가.
- 200 오류 envelope/관리자 응답/활성 또는 부분 응답을 성공으로 오해하지 않는가.
- 지도 진입 시 source=null인데도 첫 유효 viewport 조회가 시작되는가.
- 빠른 지도 이동·로그아웃/계정 전환·화면 이탈에서 과거 요청이 취소·격리되는가.
- 광고 404/네트워크 실패가 일반 단지 목록이나 지도 오류 상태를 오염시키지 않는가.

---

### Task 1: 비활성 앱 피드 요청·응답 어댑터

**Files:**
- Create: frontend/src/features/advertising/presaleFeed.ts
- Test: frontend/src/features/advertising/presaleFeed.test.mjs

**Interfaces:**
- Consumes: AdScreenContext type; buildAdContext bounds semantics; BE-044 ApiResponse/CampaignFeedResponse.
- Produces: canRequestPresaleFeed({core,authenticated,enabled,placement}), buildPresaleFeedRequest(context, sessionVersion), fetchPresaleFeed(request, transport, signal). 결과는 DisabledPresaleFeed 타입만 반환.

- [x] Step 1: 요청 개인정보 제거·잘못된 입력 거부·비활성 응답 allow-list·오류/preview/활성/정책 거부·signal/session 전달을 검증하는 테스트 작성.
- [x] Step 2: `node --test src/features/advertising/presaleFeed.test.mjs` → 신규 모듈 부재 RED 확인.
- [x] Step 3: 기존 좌표 검증을 재사용하고 엄격 parser/transport 구현. no-store·omit·앱 경로 고정.
- [x] Step 4: 같은 명령 → 모든 신규 테스트 PASS, `npm test` → 전체 PASS.
- [x] Step 5: Task 1 코드/테스트 커밋.

### Task 2: 실제 QueryObserver 계약·기존 지도 연결

**Files:**
- Create: frontend/src/features/advertising/presaleFeedQuery.ts
- Create: frontend/src/features/advertising/usePresaleFeedStatus.ts
- Test: frontend/src/features/advertising/presaleFeedQuery.test.mjs
- Modify: frontend/src/features/advertising/AdPlacements.tsx
- Modify: frontend/app/(app)/(tabs)/map.tsx
- Modify: frontend/package.json
- Modify: docs/contracts/ADVERTISING_UI_CONTRACT.md
- Create: docs/requirements/FE-021.md
- Create: docs/review/FE-021_FEED_ADAPTER_VERIFICATION.md

**Interfaces:**
- Consumes: Task 1 request descriptor·transport·DisabledPresaleFeed.
- Produces: presaleFeedQueryOptions(request, transport); usePresaleFeedStatus(context, enabled) returns requestEnabled/status only; useSponsoredAds(context, {enabled?}) returns ads/source/requestEnabled. 서버 source는 null, 개발 fixture만 기존대로 유지.

- [ ] Step 1: 실제 QueryClient/QueryObserver+로컬 HTTP로 요청 없음·비재시도·계정/placement/viewport 키 분리·늦은 응답/중단·새 응답 오염 방지 테스트 작성.
- [ ] Step 2: `node --test src/features/advertising/presaleFeedQuery.test.mjs` → 옵션 모듈 부재 RED.
- [ ] Step 3: 옵션·훅을 구현하고 지도 포커스/AppState·검색/자치구 gate, debounce requestEnabled 연결. UI 구조/색상 변경 없음.
- [ ] Step 4: 새 테스트·전체 `npm test`, `npm run typecheck`, 변경 파일 `eslint`, `git diff --check` → PASS.
- [ ] Step 5: API/화면 계약·FE-021 요구사항·검증/미검증 기록 갱신하고 커밋. 별도 전체 리뷰 수행. 완료 코드 푸시/MR은 사용자 요청 전 보류.
