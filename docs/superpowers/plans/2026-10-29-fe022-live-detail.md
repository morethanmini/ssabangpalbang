# FE-022 분양 광고 상세 실응답 연결 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 기존 분양 상세 UI를 실제 공개 상세/사진 API에 연결하고 만료·세션·공식 링크 경계를 검증한다.

**Architecture:** 공개 응답 allow-list와 조회 상태는 React Native UI와 분리한다. 기존 `PresaleDetailScene`/공통 갤러리/인증 fetch를 재사용하며 관리자 응답이나 fixture는 실제 route에 넣지 않는다.

**Tech Stack:** TypeScript, Expo Router, TanStack Query, React Native, 기존 Node test runner. 백엔드 계약 회귀는 Gradle/PostgreSQL 테스트를 재사용한다.

**Spec:** `docs/superpowers/specs/2026-10-29-fe022-live-detail-design.md`.

## Global Constraints

- Jira S15P31F104-178 / 담당 jaemyungp47 / 기존 3SP 유지. 착수 push와 In Progress 확인 전 제품 코드 수정 금지.
- 지도에는 분양/미분양만. 찜 광고 없음, 중개 매물 필터/날짜/단지정보 버튼 복원 금지.
- 기존 UI와 인라인 cover/190px·전체화면 contain·swipe·작은 장수 유지.
- 운영 gate/배포/MR 병합/실광고·실개인정보 변경 없음. 미정 정책 유지.

## Review Focus

- 동일 ID처럼 보이는 오염 응답·다른 계정의 늦은 응답: 공개 필드 외 데이터가 표시/캐시되지 않을 것.
- 재조회 도중 중지·404·만료·화면 복귀: 오래된 본문/사진/확인창을 재활성화하지 않을 것.
- 정상 20초 재조회: 사진 갤러리의 현재 선택/전체화면을 불필요하게 초기화하지 않을 것.
- 공식 링크 확인 중 URL·계정·화면 상태 변경: 외부 opener를 실행하지 않을 것.
- 사진 오류/인증 만료/대표 변경: 토큰이 외부 호스트·query cache·로그로 나가지 않고 일반 텍스트 탐색은 유지될 것.

---

### Task 1: 공개 상세 DTO 및 요청·신선도 계약

**Files:**
- Modify: `frontend/src/features/advertising/presaleDetail.ts`
- Create: `frontend/src/features/advertising/presaleDetailQuery.ts`
- Test: `frontend/src/features/advertising/presaleDetail.test.mjs`, `presaleDetailQuery.test.mjs`

**Interfaces:**
- Consumes: 기존 `PresaleFeedTransport`, `PresaleDetailModel`, `presaleRouteDescriptor`, 서버 `CampaignDetailResponse`.
- Produces: `fetchPresaleDetail(...): Promise<PresaleDetailResult>`, 공개 표시 전용 LIVE/UNAVAILABLE 합타입. Query options는 ID/sessionVersion/requestStartedAt으로 분리.

- [ ] 정상 200 allow-list·동일 ID·서울·기간·정수 금액, 정확한 404, 401/403/503/오염 응답 거부와 응답 이후 취소 테스트를 추가해 RED 확인.
- [ ] 최소 어댑터와 20초 재조회/30초 신선도, retry false/gcTime 0/query-key 격리를 구현.
- [ ] 실제 로컬 HTTP QueryObserver로 중지 404/500·세션/ID 변경 취소·느린 응답·복귀 재검증을 GREEN 확인. 기존 차단 계약 회귀도 유지.
- [ ] Task 변경만 커밋.

### Task 2: 기존 Scene·등록 사진·공식 안내 재검증 연결

**Files:**
- Modify: `frontend/app/(app)/presale/[id].tsx`
- Modify: `frontend/src/features/advertising/PresaleDetailScene.tsx`
- Modify (필요한 opt-in만): `frontend/src/features/advertising/AdPhotoGallery.tsx`
- Create (분양 전용일 때): `frontend/src/features/advertising/presaleDetailPhotos.ts`
- Test: 상세/사진 모델·componentContracts 기반 실제 route/Scene wiring 테스트.

**Interfaces:**
- Consumes: Task1 공개 상세 결과·기존 인증 fetch·기존 Scene/Gallery.
- Produces: LIVE 성공 상세, 정확한 오류/UNAVAILABLE 상태, 현재 세션의 허용 origin 사진 source, 확인 시 서버 재검증하는 공식 링크 callback.

- [ ] 실제 route가 성공 Scene을 표시하고 비활성/오류/404/기간 경계에서 본문·사진을 제거하는 테스트를 먼저 RED 확인.
- [ ] 사진 ID/contentPath/origin/type/크기/대표 검증, 토큰 외부 전송 거부·사진 실패·세션 전환 테스트를 RED 확인.
- [ ] 기존 Scene과 opt-in 사진 source를 연결. 기본 공통 갤러리·다른 매물/제휴 화면의 동작은 유지.
- [ ] 공식 안내 확인 후 최신 서버 응답을 받아 같은 URL/캠페인/세션·화면·기간을 재확인한 뒤 opener 실행. 중지/URL 변경/실패/이탈 시 opener 0회 테스트 GREEN.
- [ ] 인라인 cover/전체화면 contain/swipe/장수/선택·복귀 회귀 GREEN.
- [ ] Task 변경만 커밋.

### Task 3: 직접 진입·문서·회귀와 완료 증거

**Files:**
- Modify (필요 시): 기존 pending-route/인증 라우팅과 관련 테스트.
- Modify: `docs/API.md`, `docs/contracts/ADVERTISING_UI_CONTRACT.md`
- Create: `docs/requirements/FE-022.md`, `docs/review/FE-022_VERIFICATION.md`

- [ ] 마커/카드/목록과 ID route 직접 진입이 같은 campaignId를 사용하고 잘못된 ID는 요청하지 않는 테스트를 먼저 RED 확인.
- [ ] 필요한 최소 라우팅 연결을 구현하고 기존 report app-link/계정 격리 회귀 GREEN. 공개 공유 상품은 추가하지 않음.
- [ ] 프론트 `npm test`, `npm run typecheck`, 변경 파일 ESLint, `git diff --check` 실행. 로컬 HTTP 권한이 필요한 테스트는 통신 허용 환경에서 수행.
- [ ] 관련 실제 PostgreSQL 상세·사진·게시 상태 회귀 실행(테스트 이름은 최신 트리에서 확인). 기존 DB/Flyway 이력 변경 없음 확인.
- [ ] 가능한 Android/서버 검증 직접 수행. 로그인·운영 승인 등 에이전트가 대체할 수 없는 조건만 사용자에게 요청. 증거 없는 항목을 Done으로 표시하지 않음.
- [ ] API/요구사항/검증 기록에 확인 환경과 남은 조건을 동기화하고 커밋. 최종 코드 push/MR/병합은 별도 요청 범위를 따름.

## 착수 확인

GitLab 장애 복구 후 develop 5423209를 확인했다. 시작 커밋 53eed76 및 선행 MR !131 코드 f7b8435를 FE-022 브랜치에만 보존해 원격 푸시했고 실제 In Progress·활성 S02를 확인했다. 기존 담당/3SP 유지. MR !131의 실제 병합/기존 업무 Done 전환은 하지 않았다.

