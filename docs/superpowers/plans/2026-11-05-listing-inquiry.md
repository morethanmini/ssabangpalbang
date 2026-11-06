# FE-027 Listing Inquiry Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** LIVE 매물 상세에서 정확한 담당 중개사에게 동의 기반 문의를 접수한다.

**Architecture:** 기존 PRESALE 문의 상태기계를 대상별로 매개변수화하고 기존 공개 API/차단 정책을 유지한다. 서버가 매물의 수신자를 조회하는 작은 terms 경로를 추가한다.

**Tech Stack:** React Native / Expo / TypeScript / Node test, Spring Boot / JdbcTemplate / PostgreSQL.

**Spec:** ../specs/2026-11-05-listing-inquiry-design.md

## Global Constraints

- 기존 FE-027 5SP 유지. 기존 디자인/분양 문의 계약 유지, 실제 활성화/배포/청구 없음.
- 지도에는 매물 광고 없음, 찜에는 광고 없음, 확인일·필터·단지 정보 버튼 추가 없음.
- 연락처는 화면 메모리에만 유지, 로그/URL/스토어/Query cache에 저장하지 않는다.
- 시작 브랜치/착수 커밋 푸시 후 실제 Jira In Progress 확인을 완료했다.

## Review Focus

- 잘못된 kind/resource/business 응답을 접수 성공으로 믿지 않는다.
- 중개사 변경·매물 중지·거래완료 이후 신규 문의는 저장되지 않는다.
- 요청 타임아웃 이후 다른 requestId를 발급하지 않는다.
- 백그라운드·계정 전환·닫기 이후 지연 응답이 연락처/성공 UI를 복원하지 않는다.
- 분양 문의와 갤러리 동작은 그대로 유지한다.

## Task 1: 매물 담당자 terms와 공통 세션

**Files:** InquiryWorkflowController.java, InquiryWorkflowService.java, presaleInquiry.ts; 신규 listingInquiry.test.mjs, ListingInquiryHttpPostgresTest.java.
**Interfaces:** 기존 `createPresaleInquirySession(deps)` 보존; 신규 `createListingInquirySession({listingId, sessionVersion, transport, id, isCurrent})` 제공. GET listing/{id}/terms → kind BROKER_LISTING/resourceId 및 기존 InquiryTerms 필드.

- [x] 테스트 먼저: 올바른 수신자/종류/매물 연결, 미동의 차단, 중복 탭/재시도 같은 ID, 다른 수신자 응답 거부, 변경 안내 재동의, 종료/중지/다른 사용자 차단.
- [x] 신규 테스트를 실행해 기능 부재 실패를 확인한다.
- [x] 최소 구현 후 신규·기존 PRESALE 세션 및 서버 경계 회귀를 실행한다.

## Task 2: 실제 상세/신청 UI 연결과 검증

**Files:** PresaleInquirySheet.tsx, ListingDetailScene.tsx, frontend/app/(app)/listing/[id].tsx, 신규 listingInquiryWiring.test.mjs, package.json; API.md/요구사항/검증 문서.
**Interfaces:** 상세 `onRequestInquiry?: () => void`, 공통 sheet의 BROKER_LISTING 대상 옵션, 기존 LIVE 세션/transport의 current 검사.

- [x] 실제 컴포넌트 테스트 먼저: CTA·수신자 안내·기본 미체크·중복/성공/오류·앱 복귀 폐기·preview 접수 없음.
- [x] 실패 확인 후 기존 시각 토큰·sheet를 재사용해 연결한다.
- [x] `npm test`, `npm run lint`, `npm run typecheck`; 백엔드 신규/기존 HTTP·PostgreSQL 회귀를 실행한다.
- [x] 현재 소스 렌더링을 모바일 폭에서 확인하고 문서·검증 증거를 갱신한다. 네이티브/실서버를 확인하지 않았다면 분리 기록한다.

## Execution ledger

- Base: develop 3c76a3a3. Kickoff f7c68b97; Jira In Progress / active S03 자동 이동 확인.
- 직접 구현하며 사용자 요청대로 가능한 검증은 자율 수행한다. 최종 코드 push/MR/운영 변경은 하지 않는다.
- 신규 FE 11건은 RED→GREEN, 전체 FE 423/423, lint 오류 0(기존 경고 2), typecheck 통과. 문의 HTTP 4/4, PostgreSQL 매물·분양 22/22 통과.
- PostgreSQL 테스트 전용 cleanup-enabled와 거래완료 증빙 참조를 기존 계약에 맞게 수정했다. 운영 차단/검증은 완화하지 않았다.
- 독립 리뷰 Critical/Important/Minor 0. 네이티브·실서버·실제 업체 전달·전화 발신은 검증 범위로 주장하지 않는다.
- 현재 소스를 새 Linux 경로에 복사한 clean test/bootJar 통과(8m 51s). XML: 508 suites, 3,834 통과·기존 skip 40·fail/error 0. Windows 파일 탐색 지연으로 중단한 실행은 성공에 포함하지 않는다.
