# BE-048 Partner Settlement Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 기존 제휴 연결비 원장에 문의 진행 증빙과 금액·입금 대조 조회를 연결한다.

**Architecture:** BillingService의 계약·청구·조정·입금을 재사용하고 읽기 전용 대조 서비스를 더한다. REPEATABLE_READ에서 기존 관리자 권한과 잠금을 거친 뒤 현재 소스 상태를 한 쿼리로 묶어 읽는다.

**Tech Stack:** Java 17, Spring Boot/JDBC/MockMvc, PostgreSQL/Flyway, JUnit/Testcontainers.

**Spec:** docs/superpowers/specs/2026-11-09-partner-settlement-design.md

## Global Constraints

- Jira S15P31F104-185 / 3SP / S04 / 박재명 유지. 완료 코드 푸시·MR·병합·배포는 별도 요청 범위.
- PM-018 유효 문의당 연결비. 서비스 완료 수수료·가격·기간 정책을 새로 확정하지 않는다.
- TEST_ONLY, liveBillingEnabled=false, 기본 gate=false. 새 DB/Flyway·UI 없음.
- 개인정보·회원 ID·원문·비밀값은 대조 응답에 추가하지 않는다.

## Review Focus

1. 완료 실적을 청구 수량에 추가하거나 목적 종료를 실제 완료로 오인하지 않는가.
2. 재판정/보류 해제 후 같은 문의의 재청구 또는 계약 버전 간 이중 청구가 가능한가.
3. 소실/다른 사업자의 현재 문의 정보가 조회되거나 과거 귀속 시각이 바뀌는가.
4. 수납/취소/조정 후 원금·세금·잔액·감사 이력이 일관되는가.
5. 조회가 원장을 수정하거나 기본 gate·실제 관리자 권한을 우회하는가.

### Task 1: 제휴 원장 대조와 인수 검증

**Files:**
- Create: backend/src/main/java/com/ssafy/ssabangpalbang/billing/PartnerReconciliationService.java
- Create: backend/src/main/java/com/ssafy/ssabangpalbang/billing/AdminPartnerReconciliationController.java
- Modify: backend/src/main/java/com/ssafy/ssabangpalbang/billing/BillingService.java, BillingSourceService.java (계약/소스 정책·청구 대상 불일치 fail-closed 재검증)
- Test: backend/src/test/java/com/ssafy/ssabangpalbang/admin/integration/PartnerReconciliationHttpPostgresTest.java
- Test: backend/src/test/java/com/ssafy/ssabangpalbang/billing/PartnerReconciliationGateTest.java
- Docs: docs/API.md, docs/ERD.md, docs/requirements/BE-048.md, docs/review/BE-048_VERIFICATION.md
- Existing docs: docs/requirements/BE-047.md의 과금 선택 미정 문구를 PM-018 확정 기준으로 연결.

**Interfaces:** Consumes BillingService.invoice/contract/invoiceHistory and current bm_inquiry+bm_billing_source; produces PartnerReconciliationService.report(long business, UUID id, long after) and the documented GET endpoint.

- [x] Write HTTP tests with literal expected quantities/amounts (2 leads × 10,000KRW + 10% = 22,000KRW) and observe the missing route return 404.
- [x] Implement the report/controller; preserve snapshots, expose bounded current facts/hold reasons and cursor history, no writes.
- [x] Verify MOVING/INTERIOR, purpose-vs-service completion, hold/dispute/cancel, idempotent retries and cross-version duplicate rejection, policy-change blocking, missing source, KST snapshot attribution, adjustment/payment/reversal, auth/gate/no-store and paging.
- [x] Run focused PostgreSQL tests: `./backend/gradlew.bat -p backend postgresTest --tests '*PartnerReconciliationHttpPostgresTest' --console=plain`; Expected BUILD SUCCESSFUL.
- [x] Run backend test + related billing/inquiry/progress PostgreSQL suites; Expected zero failures and documented environment skips.
- [x] Update API/ERD/requirements/evidence and run migration_guard + git diff --check. Keep completion code local until requested to publish.
- [x] Final independent whole-branch review; any Important/Critical fix uses RED→GREEN and green regression. Record assumptions and remaining external-only conditions.

Review repair scope: BillingService의 청구 저장 대상/계약 대상 재검증과 BillingSourceService의 계약/소스 정책 동일성도 기존 인수 기준에 포함한다. 실제 DB에서 허용되는 과거 불일치 원장은 대조 오류 표시와 발행 차단을 함께 검증한다.
