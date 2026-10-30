# ADMIN-FE-004 문의·성과 화면 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. 사용자 승인 직접 구현.

**Goal:** 기존 관리자 BM 메뉴에 실제 문의 처리·성과 조회 API 연결.
**Architecture:** 기존 Ant Design/쿠키·CSRF client 사용. 문의 연락처는 별도 메모리 세션, 동작은 확인/UUID 재사용/동시 요청 제어. 조회 표는 서버의 지표 정의를 그대로 구분한다.
**Tech Stack:** React19, TypeScript, Ant Design, TanStack Query, Vitest/Vite.
**Spec:** docs/superpowers/specs/2026-10-30-bm-live-connections-design.md, ADMIN-FE-004/276.

## Global Constraints

- 기존 CRUD/담당 유지, 새로운 BM 권한 라우트 2개만 추가. 운영 설정/수집/전달/과금 활성화 없음.
- 연락처는 명시 조회 후 메모리만, 로그/URL/Query cache/스토리지 금지. 이탈·계정·백그라운드 시 폐기.
- 수동 전달 버튼은 실제 외부 전송 버튼이 아님을 명시. 미정 유효 판정/매출을 0으로 만들지 않음.

## Review Focus

- 닫기/다른 문의 선택 후 지연 연락처 응답이 다시 보이지 않음.
- 중복 탭/네트워크 재시도는 동일 action UUID, 최신 version/수신자 고정.
- 409/권한 오류 시 최신 조회/연락처 폐기, 성공으로 숨기지 않음.
- 기간 [from,to)·최대93일, CTR 분모0은 미산출, 평균 CTR 대신 합산 분자/분모 사용.
- 모든 변경 요청은 기존 쿠키/CSRF client, 앱 Bearer/직접 외부 전송 없음.

### Task 1: API/동작 모델·실제 화면

**Files:** admin/src/api/bmOperations.ts, features/bm/operations/{operationModel.ts,operationModel.test.ts}, pages/bm/{InquiryOperationsPage.tsx,PerformancePage.tsx}, routes.tsx, 요구사항/검증 문서.
**Interfaces:** getInquiries/getInquiry/readInquiryContact/actInquiry/getPerformance. `createContactSession({read,publish,isCurrent})` → show,clear,dispose. `createActionRunner(send,id)` → run(row,action). `availableActions(row)`·`performanceTotals(report)`·`validatePeriod(from,to)`.

- [x] RED: 지연 연락처 폐기·중복 action/재시도·폐기 상태 금지·CTR 가중/0·기간 검증 실패 테스트.
- [x] API·행동 모델·기존 테마 화면/라우트 구현.
- [x] 전체 admin test/typecheck/build, 실제 Vite 화면과 합성 HTTP fixture로 목록/연락처/처리/성과 확인.
- [ ] 마지막 독립 리뷰·중요 지적 RED→GREEN·전체 검증 기록 후 로컬 커밋. 원격 완료 코드 push/MR/배포 없음.
