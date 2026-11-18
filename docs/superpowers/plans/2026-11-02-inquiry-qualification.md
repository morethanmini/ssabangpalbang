# Inquiry Qualification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** BE-040 응답·수동 유효 판정과 BE-041 실제 집계를 완료한다.
**Architecture:** 기존 JdbcTemplate 문의 원장/감사 이력과 관리자 actions를 확장하고 같은 트랜잭션에서 지표를 기록한다. BE-041은 변경된 원장을 집계한다. 별도 업무 브랜치 두 개에서 순차 구현한다.
**Tech Stack:** Java 17, Spring Boot, PostgreSQL/Flyway, Testcontainers, React/Ant Design.
**Spec:** docs/superpowers/specs/2026-11-02-inquiry-qualification-design.md

## Global Constraints

- 기존 V1~V95 불변, 운영 설정·실전송·실청구·미정 정책 값 변경 금지.
- 기존 업무 172/173 담당·SP·S03 유지. 이미 착수한 업무의 빈 시작 커밋 중복 생성 금지.
- 관리자 BM 쿠키/CSRF, 회원→업체→문의 잠금, UUID 멱등·version 유지.

## Review Focus

- 취소/탈퇴와 수락·유효 판정 경합: 취소 후 유효 후보 0.
- UUID 재사용의 본문/정책/사유 변경: 409, 이력·지표 중복 없음.
- 정책 미승인/교체: VALID 차단 또는 후보 제외, 무효/분쟁 기록은 계속 가능.
- 목적 달성·계약 미성사: 기존 유효 사실을 이유 없이 취소하지 않음.
- 수락/심사 KST 경계와 뒤늦은 분쟁: 현재 유효 집계에 정확히 반영, 업체 간 격리.

### Task 1: BE-040 응답·유효 판정

**Files:** Modify `inquiry/workflow/InquiryAction.java`, `InquiryView.java`, `InquiryPolicy.java`, `InquiryWorkflowService.java`, `InquiryMetricRecorder.java`, `metrics/ServiceMetricsService.java` (backend Java root 기준). Create `backend/src/main/resources/db/migration/V96__add_inquiry_qualification.sql`. Tests: `InquiryWorkflowPostgresTest.java`, `admin/integration/InquiryRecipientHttpPostgresTest.java`.

**Interfaces:** consumes `adminAction(UUID, InquiryAction) -> InquiryView`; produces acceptanceStatus/acceptedAt/rejectedAt/validityStatus/validityReason/qualificationPolicyVersion/reviewedAt/qualifiedAt plus billingCandidate. Extended InquiryAction retains its five-argument constructor; adds reasonCode/policyVersion/duplicateChecked/exclusionsChecked.

- [x] Write PG tests for accepted-only-after-delivery, valid-before-policy denied, approved valid, duplicate/fraud/internal exclusions, dispute/cancel invalidation, retry/hash conflict, concurrent cancellation, policy rotation and metrics exactly-once. Expected statuses include PENDING/ACCEPTED/REJECTED, PENDING/VALID/INVALID/DISPUTED.
- [x] Run `gradlew.bat postgresTest --tests '*InquiryWorkflowPostgresTest'`; verify new behaviors fail because missing actions (Docker outage used real JDBC RED first; full PG followed).
- [x] Add migration and minimal transactional implementation; new policy defaults off; record only stored-state metrics.
- [x] Add real BM cookie/CSRF HTTP qualification test and run inquiry PG/HTTP suites; expect zero failures.
- [x] Update BE-040, API, ERD and privacy docs, run normal backend test + selected PG; commit with key172.

### Task 2: BE-041 집계 연결

**Files:** Modify `businessmetrics/BusinessPerformanceService.java`, `BusinessPerformancePostgresTest.java`, `admin/src/pages/bm/PerformancePage.tsx` and its relevant tests; update BE-041/API docs.

**Interfaces:** consumes Task1 bm_inquiry state/timestamps and InquiryPolicy; produces InquiryRow stages INQUIRY_ACCEPTED/REJECTED/VALID/INVALID/DISPUTED and removes implemented unavailable-stage placeholders.

- [x] Start key173 branch at latest develop and register it before locally integrating Task1; confirm Jira In Progress.
- [x] Add failing PG tests for actual workflow facts, KST boundary, dispute/withdraw/current-policy exclusion, cross-business scope; run to see missing rows.
- [x] Implement source query and stage labels, test pending policy remains unavailable and no finance facts invented.
- [x] Run full backend normal tests + selected PG and full admin tests/build; expect zero failures.
- [x] Update documents/evidence; commit with key173; perform one fresh whole-branch review and fix important findings with RED→GREEN.
