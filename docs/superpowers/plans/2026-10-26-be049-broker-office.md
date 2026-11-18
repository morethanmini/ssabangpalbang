# BE-049 Broker Office Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 관리자 전용 중개사무소 확인·중지·변경 이력과 fail-closed 매물 적격성 제공.
**Architecture:** 기존 사업자 FK를 참조하는 사무소/감사 테이블. 서비스가 관리자→사업자→사무소 잠금과 version을 확인하고 모든 변경과 감사 기록을 원자적으로 처리한다.
**Tech Stack:** Java 17, Spring Boot/JPA, Flyway, PostgreSQL, MockMvc/Testcontainers.
**Spec:** docs/superpowers/specs/2026-10-26-be049-broker-office-design.md

## Global Constraints

- 외부 광고/매물 노출은 항상 false, 실제 계정/권한/운영 DB 변경 금지.
- BE-071 BM 세션·CSRF 재사용. 앱 JWT로 관리자 API 접근 금지.
- 서울만 지원. 재확인/만료 주기·공개 표시·가격 정책은 팀 합의 필요.
- 마이그레이션 V56 추가, 기존 이력 수정 금지.

## Review Focus

- 공통 사업자 변경/중지/삭제 후 확인된 사무소가 계속 적격으로 남지 않아야 한다.
- 동일 UUID 동시 재시도와 다른 UUID 동일 사업자 생성은 중복 사무소/감사를 만들지 않아야 한다.
- 오래된 화면의 version/사업자 version으로 확인·수정하면 충돌해야 한다.
- 감사 저장 실패 시 변경 전체가 롤백되고 확인 근거가 유실되지 않아야 한다.
- 앱 JWT·다른 관리자 권한·CSRF 누락으로 개인정보 포함 조회/변경이 불가능해야 한다.

### Task 1: 사무소 수명주기·원자적 확인·적격성

**Files:** Create `backend/src/main/java/com/ssafy/ssabangpalbang/broker/{domain,dto,repository,service}/*.java`, migration `V56__add_broker_office.sql`; modify `global/error/ErrorCode.java`; test `broker/BrokerOfficePostgresTest.java` and `broker/BrokerTestSupport.java`.

**Interfaces:** consumes `AdminBmAccessService.requireActiveBmAdmin()` and `BusinessPartnerRepository.findByIdForUpdate(Long)`; produces `BrokerOfficeService.create/get/list/update/changeStatus/review/delete/audits` and `BrokerReadinessService.assess(Long)` returning `BrokerOfficeResponse.Readiness`.

- [x] Write failing PostgreSQL tests: DRAFT create/replay; confirmed office listingReady true but external false; changes clear confirmation; business modification/suspension blocks; stale version and direct VERIFIED rejected; evidence/future dates/non-Seoul invalid; duplicates and audit rollback/concurrency guarded.
- [x] Run `gradlew.bat postgresTest --tests '*BrokerOfficePostgresTest' --console=plain`; expect feature-missing compile/behavior failure before implementation.
- [x] Implement above interfaces, bounded pagination and V56 constraints/indexes matching spec. Persist full private snapshots with checks/evidence in audit.
- [x] Same tests pass on PostgreSQL with Flyway/DDL validation.
- [x] Commit `feat(S15P31F104-186): 중개사무소 확인 및 적격성 관리`.

### Task 2: 관리자 HTTP 계약·보안·팀 문서

**Files:** Create `broker/controller/AdminBrokerOfficeController.java`, `broker/response/BrokerResponseCode.java`, `admin/integration/BrokerAdminHttpPostgresTest.java`, `docs/requirements/BE-049.md`; modify admin integration test scanning, `docs/API.md`, `docs/ERD.md`.

**Interfaces:** consumes Task 1 service/request/response types; produces `/api/v1/admin/bm/broker-offices` CRUD, status, reviews, audit endpoints. First create 201/replay200, validation400/conflicts409/notfound404.

- [x] Write failing HTTP tests with real BE-071 cookie login/CSRF: anonymous/app JWT/other permission denied, missingCSRF denied, authorized create/replay/update/review/audit accepted; stale version409; deleted404; list bounds400.
- [x] Run HTTP RED contract on H2 while Docker unavailable (expected404); PostgreSQL contract re-run after implementation with Docker restored. Evidence in BE-049_VERIFICATION.md.
- [x] Implement controller/envelopes and document exact API/ERD, verification vs external activation, unresolved policies and safe migration/rollback.
- [x] Run `gradlew.bat postgresTest --tests '*Broker*PostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*BmAdmin*PostgresTest' --tests '*BmActorMigrationPostgresTest' --console=plain` and the default `test` suite separately; both green. Do not apply the PostgreSQL-only `--tests` filter to the default task.
- [x] Commit `feat(S15P31F104-186): 관리자 중개사무소 API 및 계약 문서`.

Final: full default test suite + focused PostgreSQL regression, independent whole-branch review, no final push/MR/deploy without request.
