# BE-047 Partner Progress Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 제휴 상담·계약·양측 완료 확인·취소/보류/분쟁의 추적 가능한 서버 계약을 완성한다.

**Architecture:** 기존 문의 원장/행동 이력에 additive 열을 더한다. PartnerProgressService가 회원→사업자→문의 순으로 잠그고 기존 종료·파기 동작을 재사용한다. 조회·행동 API와 기존 유효 문의/청구 후보 차단을 연결한다.

**Tech Stack:** Java17, Spring Boot, JdbcTemplate, PostgreSQL/Flyway, JUnit5/MockMvc/Testcontainers.

**Spec:** docs/superpowers/specs/2026-11-09-partner-progress-design.md

## Global Constraints

- Jira S15P31F104-184 / 기존 5SP·S04·박재명 유지.
- 운영 접수·외부 전달·실청구·배포 승인과 개발 완료를 구분한다.
- 가격·보존/동의 문구·상업 중복/분쟁 기간 미정은 계속 팀 합의 필요다.
- 기존 SQL/이력/운영 DB를 수정하지 않는다. 원격 번호 중복 확인 후 신규 additive migration만 추가한다.
- 기존 앱 JWT, 관리자 BM 쿠키·CSRF, 문의 row_version/UUID/기간·암호화·연락처 파기 정책 유지.

## Review Focus

1. 문의 목적 완료를 실제 서비스 완료로 오인하지 않을 것 → Task1 단독 업체/목적 완료 테스트.
2. 보호 동작이 운영 gate 비활성/사업자 중지 뒤에도 가능한가 → Task1 negative action 테스트.
3. stale version 또는 동시에 취소된 요청이 과금 후보로 남는가 → Task1 경합/후보 회귀.
4. 관리자 수동 보고를 업체 직접 로그인으로 오인할 수 있는가 → Task1 actor/subject 이력, Task2 문서.
5. 오래된 action UUID가 새 사용자/변경 본문에 재사용되는가 → Task1 actor-bound idempotency 회귀.

### Task 1: 진행·증빙 API와 청구 보류 연결

**Files:**
- Create: backend/src/main/java/com/ssafy/ssabangpalbang/inquiry/workflow/PartnerProgress{Service,Action,View,Controller,AdminController}.java
- Create: backend/src/main/resources/db/migration/V<next>__add_partner_inquiry_progress.sql
- Modify: InquiryWorkflowService.java (기존 종료 재사용·후보 보류), BillingSourceService.java (현재 보류 재검증)
- Test: admin/integration/PartnerProgressHttpPostgresTest.java, billing/BillingPostgresTest.java; 기존 H2 문의 fixture. 실제 보안/DB/경합을 하나의 HTTP fixture에서 검증하며 중복 service-only suite를 만들지 않는다.

**Interfaces:** consumes InquiryPolicy.ready(), AdminBmAccessService.requireActiveBmAdmin(); structured-only action payloads use SHA-256 so protection does not depend on the contact encryption key. Produces ownGet(member,UUID,Long), adminGet(UUID,Long), ownAction(member,UUID,PartnerProgressAction), adminAction(UUID,PartnerProgressAction) returning PartnerProgressView. Existing inquiry version is the only public version.

- [x] 기존 inquiry 일반 테스트 기준선 확인.
- [x] 실제 migrated PostgreSQL에서 새 경로/상태/권한·멱등·경합·청구 보류 테스트를 먼저 작성. 미구현 경로/서비스로 실패하는지 확인.
- [x] 신규 migration·DTO·서비스·컨트롤러, 최소 종료 연결과 후보 차단 구현.
- [x] focused PostgreSQL·실제 보안 HTTP 회귀 GREEN 확인(95/95).

### Task 2: 계약·전체 회귀·검토

**Files:** docs/API.md, docs/ERD.md, docs/requirements/BE-047.md, docs/review/BE-047_VERIFICATION.md.

**Interfaces:** Task1의 상태/행동/API/파기·비공개 계약을 문서화한다. BE-048은 승인된 서비스 완료와 현재 보류 여부만 소비하며 실제 수수료 정책은 새로 정하지 않는다.

- [x] API/ERD/요구사항·검증 기록 작성, 기존 미정 정책 유지.
- [x] 전체 backend test(4135pass/40환경skip/실패0), 관련 PostgreSQL95/95, working-tree migration guard 및 diff-check 실행.
- [x] 별도 검토 패스 후 중요한 발견은 RED→GREEN으로 수정. 결과와 환경 한계 기록.
- [x] 구현/검증 결과 인계 준비. 완료 코드 커밋·푸시/MR/병합/운영 변경은 별도 요청 전 실행하지 않는다.
