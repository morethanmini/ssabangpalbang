# Partner Request Detail Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** 목록의 직접 철회 대신 전체 카드/더보기로 상세를 열고 상세에서 명시적으로 비동의로 전환한다.

**Architecture:** 기존 본인 문의 조회와 WITHDRAW API를 재사용한다. 목록/단건 상태 엔진이 검증·철회·실패 처리를 공유하되 별도 라우트의 수명주기로 메모리를 정리한다.

**Tech Stack:** React Native, Expo Router, TypeScript, Node test runner, 기존 TSX 이벤트 실행 도구.

**Spec:** `docs/superpowers/specs/2026-11-07-partner-request-detail-design.md`

## Global Constraints

- FE-025 / S15P31F104-183 기존 작업 브랜치·In Progress 유지. 새 Task/SP·의존성·운영 gate·SQL 변경 없음.
- 상세 GET은 본인 전용 경로만 사용하며 UUID 외 신청 정보를 경로·전역 저장소에 넣지 않는다.
- 비동의는 확인·서버 성공 이후만 반영한다. 재동의는 새 신청. 기존 버전·업체·멱등·세션 차단을 유지한다.
- 기존 앱 글꼴·팔레트·48px 이상 터치 영역과 큰 글씨/스크롤을 유지한다.

## Review Focus

- 다른 UUID/잘못된 종류의 단건 응답은 표시하지 않는다 → 모델 단건 조회 테스트.
- 동의 확인창 취소·중복 탭·응답 유실은 다른 요청을 철회하거나 낙관적으로 비동의로 바꾸지 않는다 → 실제 상세 TSX와 엔진 테스트.
- 상세 이탈/계정 변경 뒤 늦은 응답이나 확인 콜백은 표시/변경을 하지 않는다 → 세션 정리 테스트.
- 철회·만료·취소 상태를 ACTIVE 동의처럼 조작할 수 없다 → 종료 상태의 실제 TSX 테스트.
- 목록에서 키보드/접근성으로 누른 카드도 동일 UUID 경로로 이동한다 → 실제 카드 이벤트·라우트 소비 테스트.

### Task 1: 상세 페이지와 동의 관리 연결

**Files:**
- Modify: `frontend/src/features/advertising/partnerRequests.ts`, `PartnerRequestsScene.tsx`, `PartnerInquiryRoutes.tsx`
- Create: `frontend/src/features/advertising/PartnerRequestDetailScene.tsx`, `frontend/app/(app)/partner-inquiries/[id].tsx`
- Test: `partnerRequests.test.mjs`, `partnerRequestsWiring.test.mjs`, `partnerRequestsDetail.test.mjs`
- Docs: `docs/requirements/FE-025.md`, `docs/review/FE-025_VERIFICATION.md`

**Interfaces:**
- Consumes: GET `/api/v1/advertising/inquiries/{UUID}`, existing InquiryView and POST `/{UUID}/end`.
- Produces: `createPartnerRequestDetailSession(deps & { inquiryId: string })`, `PartnerRequestDetailScene` with `inquiryId`, existing session/transport/current/back props and `onNewRequest(item)`; list `onOpenRequest(id)` callback.

- [x] Write RED tests for exact single GET/foreign response, whole-card navigation without a withdrawal control, explicit detail confirmation/cancel/success/uncertain/closed/late callback, route guards and new request navigation.
- [x] Run `npm --prefix frontend run test:partner-inquiry`; confirm expected missing behavior failures.
- [x] Share the validated list/one-item engine, implement the detail page and exact UUID navigation; do not duplicate consent mutation logic.
- [x] Re-run focused tests then full `npm --prefix frontend test`, `typecheck`, `lint`; record existing warnings, not new failures.
- [x] Run actual TSX in localhost QA: card→detail/back/비동의 success/read-only state inspected. Confirm cancellation/uncertain/closed behavior with actual TSX event tests; browser native-dialog handling is not Android proof.
- [x] Update requirements/verification, inspect the diff and migration guard. Keep finished-code push/MR/merge for the user's request. Android follow-up attempt did not produce rendered UI; record the limit rather than claiming native proof.
