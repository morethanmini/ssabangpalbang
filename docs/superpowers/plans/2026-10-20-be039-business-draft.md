# BE-039 Business Draft API Implementation Plan

> **이전 계획 보관본 — 재실행하지 않음.** 사업자 직접 신청 기능은 사용자 요청에 따라 관리자 업체 관리로 대체했다. 현재 계약은 [API 문서](../../API.md#관리자-업체-관리-be-039)를 참고한다. 아래 항목과 검증 기록은 이전 구현의 이력이다.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 활성 회원의 사업자 초안 생성과 안전한 재시도를 지원하는 POST /api/v1/businesses를 구현한다.

**Architecture:** 기존 JWT 및 Controller → Service → JPA Repository 구조를 유지한다. 회원 행 잠금으로 동일 회원 요청을 직렬화하고 계정·최초 신청서·감사 이력을 함께 저장한다. 서비스 응답은 DTO이며 심사·계약·과금은 처리하지 않는다.

**Tech Stack:** Java 17, Spring Boot 3.5.16, JPA, PostgreSQL, Flyway, MockMvc, JUnit 5, Testcontainers.

**Spec:** ../specs/2026-10-20-be039-business-draft-design.md

## Global Constraints

- POST /api/v1/businesses 한 개만 추가한다. 새 라이브러리를 추가하지 않는다.
- businessType과 UUID clientRequestId는 필수이며 소유 회원은 JWT에서 결정한다.
- 최초 생성 201 BUSINESS_DRAFT_CREATED, 같은 요청 재시도 200 BUSINESS_DRAFT_ALREADY_CREATED, 다른 유형 재사용 409 BUSINESS_DRAFT_REQUEST_CONFLICT.
- 최초 신청 상태 DRAFT, 신청 버전 1. PM-018 가격·기간·청구 조건은 미정으로 유지하고 운영 기본값을 만들지 않는다.
- 원격 푸시, 배포, Jira 완료 변경은 하지 않는다. 사용자가 추가 승인 없이 구현·검증 진행을 승인했다.

## Review Focus

- 임의 ownerMemberId·승인 상태 주입이 실제 소유자나 DRAFT 상태를 변경하면 안 된다.
- 다른 회원의 같은 요청 UUID는 타인의 ID를 노출하지 않아야 한다.
- 재시도 응답의 생성 시각은 DB 저장 정밀도에서도 최초 응답과 동일해야 한다.
- 유효한 JWT를 가진 탈퇴·삭제 회원도 재시도를 포함해 거부해야 한다.
- 동시 요청·감사 저장 실패가 중복 초안이나 부분 저장을 남기면 안 된다.

## Task 1: 사업자 초안 생성 API

**Files:**
- Create: backend/src/main/java/com/ssafy/ssabangpalbang/business/controller/BusinessController.java
- Create: business 하위 domain/BusinessAccount.java, BusinessApplication.java, BusinessAuditLog.java, BusinessType.java, BusinessApplicationStatus.java
- Create: business 하위 repository/BusinessAccountRepository.java, BusinessApplicationRepository.java, BusinessAuditLogRepository.java
- Create: business 하위 service/BusinessDraftService.java, dto/request/BusinessDraftCreateRequest.java, dto/response/BusinessDraftResponse.java, response/BusinessResponseCode.java
- Modify: backend/src/main/java/com/ssafy/ssabangpalbang/global/error/ErrorCode.java
- Create: backend/src/main/resources/db/migration/V38__add_business_draft.sql (구현 전 번호 충돌 재확인)
- Test: backend/src/test/java/com/ssafy/ssabangpalbang/business/BusinessDraftHttpTest.java
- Test: backend/src/test/java/com/ssafy/ssabangpalbang/business/BusinessDraftServiceTest.java
- Test: backend/src/test/java/com/ssafy/ssabangpalbang/business/BusinessDraftPostgresTest.java
- Modify: docs/API.md

**Interfaces:**
- Consumes: AuthenticatedMember.memberId(), MemberRepository.findByIdForUpdate(Long), Clock.instant(), ApiResponse, BusinessException.
- Produces: BusinessDraftService.create(Long memberId, BusinessDraftCreateRequest request) → CreateResult(BusinessDraftResponse response, boolean alreadyCreated).
- Request: BusinessType businessType, UUID clientRequestId.
- Response: Long businessId, Long applicationId, BusinessType businessType, BusinessApplicationStatus applicationStatus, int applicationVersion, OffsetDateTime createdAt.

- [x] **Step 1: Write failing HTTP behavior tests with real service persistence wiring.**
  Verify first requests for all four type strings return 201 and DRAFT/version 1; authentication and malformed inputs return 401/400; owner/status injection does not affect DB state; replay returns 200 with identical IDs and createdAt; changed type returns 409; withdrawn/deleted/missing member is rejected; cross-member same UUID yields distinct IDs. Test fixtures use an isolated H2 database and real JWT filter with only token parsing stubbed.
- [x] **Step 2: Run RED.**
  Run backend/gradlew.bat test --tests '*BusinessDraftHttpTest' --console=plain. Expected: authenticated valid create fails with 404 because route does not exist (test setup must compile without new production symbols).
- [x] **Step 3: Implement minimal vertical slice and real schema.**
  Add request validation, transaction service, three JPA entities/repositories, response code and controller. Resolve member before looking up request; take write lock; use a microsecond-truncated clock instant for consistent persistence/replay. Add FK/unique/check constraints in V38. DB failure rolls back all writes. Service uses existing global error handling.
- [x] **Step 4: Run GREEN HTTP tests and add service unit tests for failure boundaries.**
  Run backend/gradlew.bat test --tests '*BusinessDraft*' --console=plain. Expected: HTTP and service tests pass; PostgreSQL-tagged tests are excluded by the default task.
- [ ] **Step 5: Write PostgreSQL verification tests and run them.**
  Use real PostgreSQL with the repository's PostGIS/pgvector image and Flyway migrations. Verify request uniqueness, version uniqueness, foreign keys, two simultaneous service calls returning one created/one replay, and rollback on injected database audit failure. Run backend/gradlew.bat postgresTest --tests '*BusinessDraftPostgresTest' --console=plain. Expected: all execute and pass, not skip. If Docker cannot start, record the exact blocker and leave this verification incomplete.
  Attempted: class initialization failed with "Could not find a valid Docker environment". Docker Desktop's backend log reports a sailor-ingest.sock rename access error. Five PostgreSQL scenarios are written and compile, but actual PostgreSQL verification remains incomplete.
- [x] **Step 6: Document and run regression verification.**
  Add API catalog and detailed request/replay/error/PM-018 scope sections. Run backend/gradlew.bat test --console=plain and git diff --check. Expected: full default backend suite and diff check pass; report any baseline failures separately by test name without widening feature scope.
- [x] **Step 7: Commit and review.**
  Commit only the scoped implementation, tests and docs. Run one fresh-context whole-branch review. Fix important findings with a failing regression test first; rerun the affected tests and full default suite. Do not push or merge.

## Verification result — 2026-10-20

- Initial RED: four valid business types expected 201 but returned 404 before implementation.
- BusinessDraftHttpTest: 23 passed; BusinessDraftServiceTest: 7 passed; no skipped tests in these classes.
- Full default backend suite: 2,284 total, 2,247 passed, 37 skipped, 0 failures/errors; BUILD SUCCESSFUL (5m 26s).
- git diff --check passed.
- Fresh independent whole-branch review: no observed Critical/Important/Minor code findings.
- PostgreSQL: five scenarios are implemented and compile, but Testcontainers initialization failed because Docker is unavailable. Migration, PostgreSQL constraints/concurrency/rollback remain unverified. The task is not declared fully verified or ready to merge/deploy.
- No remote push, merge, deployment, production data changes or Jira completion performed.

### Remaining verification

From backend/ with JDK 17 and a functioning Docker engine:

```powershell
$env:JAVA_HOME = 'C:/Program Files/Java/jdk-17'
./gradlew.bat postgresTest --tests '*BusinessDraftPostgresTest' --console=plain
```

### Scope decisions retained after review

- The application repository is nested under the document workspace, so an ignored manual worktree is used. It is not managed through the app's worktree attachment mechanism.
- The initial RED run targets valid create requests so missing tables cannot hide the absent-route failure; all HTTP cases ran after implementation.
- PM-018 commercial values are intentionally absent; price, duplicate-lead and objection policies require team agreement before implementation.
- Edit/submit/approve/expose/bill and replay after later state changes remain future API work, including their own replay contracts.
- Distinct UUIDs may create separate businesses. Limits on multiple businesses and business-number duplication must be decided before subsequent registration validation.
- Physical member deletion is not introduced; existing withdrawal is soft deletion. Any future physical deletion requires an explicit business/audit retention policy.
