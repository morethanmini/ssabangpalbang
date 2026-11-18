# BE-029 Access Separation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** 기존 권한 분리를 조합별 실제 API 테스트와 문서로 검증한다.

**Architecture:** 기존 관리자 쿠키/JWT 보안 체인과 개별 서비스 가드를 유지한다. 공통 BM 통합 테스트 기반에 실제 신고·제재·문의 서비스를 가져와 격리 PostgreSQL에서 검증한다. 누락이 없으면 새 권한 엔진/마이그레이션은 만들지 않는다.

**Tech Stack:** Java 17, Spring Boot/Security, MockMvc, JUnit 5, Testcontainers/PostgreSQL.

**Spec:** docs/superpowers/specs/2026-11-06-access-separation-design.md

## Global Constraints

- 기존 S15P31F104-117의 5SP/S04/담당 유지, 신규 티켓 없음.
- 실제 배포·외부 전달·결제·운영 플래그 활성화 없음.
- 새 사업자 역할/셀프 포털, 미정 가격·보존 정책 확정 없음.
- 기존 Flyway 파일/이력 변경 없음. 추가가 필요한 경우 먼저 원인과 적용 이력을 확인.
- 사용자 지시에 따라 직접 구현하고 마지막 독립 리뷰 1회; 완료 코드 푸시/MR는 별도 요청 시 진행.

## Review Focus

1. 회원과 관리자 숫자 ID 충돌/두 자격증명 동시 전송: 경로별 주체 분리.
2. 로그인 이후 관리자 정지/권한 회수: 다음 요청 차단, 앱 자격 영향 없음.
3. 소통 제한 중 신고/문의 철회: 소유권 유지, 관리자 내부 메모 비공개.
4. 사업자 중지/만료/삭제: 신규 전달 차단과 기존 삭제 후속 경로를 구분.
5. 타 회원·타 업체 ID 위조: 조회/철회/수신자 변경으로 운영 정보 접근 불가.

### Task 1: 권한 축 통합 회귀와 완료 근거

**Files:**
- Create: backend/src/test/java/com/ssafy/ssabangpalbang/admin/integration/AccessSeparationMatrixPostgresTest.java
- Create: docs/requirements/BE-029.md
- Create: docs/review/BE-029_VERIFICATION.md
- Modify: API.md (기존 경로 권한표 링크)

**Interfaces:**
- Consumes: 실제 AdminSessionAuthenticationFilter/JwtAuthenticationFilter, UgcRulesAgreementService.requireWritable(Long), MemberSanctionService, ContentReportController, InquiryWorkflowController/AdminInquiryWorkflowController.
- Produces: 위 Review Focus 5개를 고정하는 재현 가능한 통합 테스트와 API 권한 매트릭스.

- [x] 조합별 테스트를 먼저 작성하고 실행한다. 기존 올바른 동작이 통과하면 회귀 근거로 기록하며 실패를 만들기 위해 제품을 깨지 않는다.
- [x] 실패 시 누락만 최소 수정한다. 결과: 신규 테스트가 기존 제품에서 통과하여 제품 수정/RED→GREEN 대상 없음.
- [x] 권한표·사업자 상태별 노출/문의/청구 경계·완료 근거를 문서화한다.
- [x] 새 PostgreSQL 테스트와 관련 기존 회귀, 전체 일반 테스트를 실행하고 결과를 기록한다.
  - Run: `./backend/gradlew.bat -p backend postgresTest --tests '*AccessSeparationMatrixPostgresTest' --tests '*PresaleInquiryHttpPostgresTest' --tests '*BillingHttpPostgresTest' --tests '*BrokerReconciliationHttpPostgresTest' --tests 'com.ssafy.ssabangpalbang.billing.BillingPostgresTest' --no-daemon --console=plain`
  - Expected: failures/errors 0; 격리 DB, 운영 변경 없음.
- [x] 독립 리뷰: Critical/Important 없음. 비활성 이후 DELIVER 직접 회귀 추가 제안1건은 선택적 보강으로 기록. 완료 코드는 로컬에 보존한다.
