# 문의 실제 상태 지표 연결 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. 직접 구현, 승인 범위 순차 실행.

**Goal:** 실제 문의 처리 3단계를 공통 지표 원장과 같은 트랜잭션으로 연결.
**Architecture:** InquiryMetricRecorder가 저장 행에서 회원/업체/시각을 읽어 ServiceMetricsService UUID 포트 호출. 기존 원장과 제약 재사용.
**Tech Stack:** Java17, Spring JDBC, PostgreSQL.
**Spec:** docs/superpowers/specs/2026-10-30-bm-live-connections-design.md, BE-040/172·BE-018/64.

## Global Constraints

- 미동의/비활성/회원 탈퇴/동의 이전 사실은 기록 금지. 가격/운영 활성화 없음. 기존 SQL 불변.
- 안정 UUID는 type+inquiry UUID 기반이며 원문·연락처를 포함하지 않음.

## Review Focus

- 접수/전달/완료 재전송이 1건씩만 반영됨.
- 취소·잘못된 수신자·실패한 상태 전이에서 전달/완료 지표 없음.
- 거래 롤백 시 문의와 지표 모두 없음.
- 회원별 동의 이후에만 수집, 탈퇴 처리 중 관리자 이력 작업이 수집을 재개하지 않음.
- 실제 업체 ID가 source row에서만 결정됨.

### Task 1: 문의 사실 포트와 호출

**Files:** metrics/ServiceMetricsService.java, inquiry/workflow/InquiryMetricRecorder.java·InquiryWorkflowService.java, InquiryWorkflowPostgresTest.java·관련 생성자/Import 테스트, API/요구사항.
**Interfaces:** `InquiryMetricRecorder.record(UUID inquiryId, MetricType type): void`; `ServiceMetricsService.recordInquiryAt(long member, MetricType type, UUID source, long business, Instant at): boolean`.

- [x] PG 실패 테스트: 처리 3단계 이후 재시도에도 타입별 1건, 미동의 0건, 취소/롤백 후 허위 지표 0건.
- [x] `gradlew postgresTest --tests '*InquiryWorkflowPostgresTest'` RED 확인.
- [x] 실제 저장 행 읽기/동의 시간/멱등 포트와 문의 상태 전이 연결.
- [x] 대상 일반/HTTP/PG GREEN, 최종 전체 test.
- [x] 문서·결정·잔여 정책 기록 및 로컬 커밋. 완료 코드 push/MR 없음.
