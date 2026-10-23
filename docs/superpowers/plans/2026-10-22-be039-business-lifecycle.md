# BE-039 Business Lifecycle Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** 관리자 업체 상태·논리 삭제와 BE-071 fail-closed 연동 지점을 구현한다.
**Architecture:** 기존 business 서비스/행 잠금/감사 트랜잭션을 확장하고 관리자 세션 검증만 port로 분리한다.
**Tech Stack:** Java 17, Spring Boot, JPA, Flyway, PostgreSQL, MockMvc/H2, Testcontainers.
**Spec:** docs/superpowers/specs/2026-10-22-be039-business-lifecycle-design.md

## Global Constraints

- 브랜치: codex/S15P31F104-170-business-lifecycle. 원격 push/merge 및 Jira 완료 변경은 하지 않는다.
- 미정 정책은 임의 확정하지 않는다. BE-071 미연동 시 관리자 API 차단.
- 사용자 승인 설계를 이 세션에서 직접 구현하며 기존 작업을 보존한다.

## Review Focus

- 검증기 미등록/null/권한 회수 시 HTTP뿐 아니라 서비스 직접 호출도 차단.
- 삭제와 생성 재시도 경합에서 삭제 데이터가 복원되거나 노출되지 않음.
- 상태 변경/삭제와 정보 수정 경합에서 오래된 요청이 덮어쓰지 못함.
- 감사 기록 실패 시 상태·삭제 정보까지 롤백.
- V38/V39 데이터 보존 및 V40 기본 상태가 자동 노출로 이어지지 않음.

### Task 1: 관리자 세션 경계

**Files:** admin/service/AdminAccessService.java, admin/security/AdminSessionVerifier.java,
business/service/AdminBusinessService.java, business/controller/AdminBusinessController.java,
business/AdminBusinessSessionGateTest.java 및 기존 HTTP/Postgres 테스트.
**Interfaces:** AdminSessionVerifier.requireVerifiedMemberId(): Long. AdminAccessService.requireActiveAdmin(): Long.
서비스 create(request), get(id), list(page,size), update(id,request)는 actor를 클라이언트에서 받지 않는다.

- [x] 관리자 DB 권한+앱 JWT만으로 create/list/get/update를 호출해 403을 기대하는 테스트 작성.
- [x] gradlew test --tests '*AdminBusinessSessionGateTest': 기존 create가 201이므로 RED 확인.
- [x] 선택적 verifier 빈 및 fail-closed 검증 구현; 기존 테스트에 test 전용 verifier 적용.
- [x] gradlew test --tests '*AdminBusiness*': PASS 확인.

### Task 2: 생명주기 및 논리 삭제

**Files:** business domain/DTO/service/controller/repository/response, ErrorCode, V40 migration,
AdminBusinessHttpTest, AdminBusinessPostgresTest.
**Interfaces:** changeStatus(id, BusinessStatusChangeRequest), delete(id, BusinessDeleteRequest),
BusinessAvailabilityService.isDisplayEligible(id): boolean.

- [x] HTTP 상태 전이, 역행 금지, 사유 검증, stale version, 삭제 후 접근/생성 재시도,
  DB 감사 실패 롤백 테스트 작성. 신규 경로 404로 RED 확인.
- [x] 상태 enum/DTO와 V40, 저장소 필터, 감사 메타데이터 및 endpoints 구현.
- [x] 노출 가능 여부 및 모든 허용/금지 전이 테스트.
- [x] gradlew test --tests '*AdminBusiness*' --tests '*BusinessAvailability*': 최종 58건 PASS 확인.
- [x] PostgreSQL V39 업그레이드/삭제 FK 보존/경합 테스트 추가 및 postgresTest 실행 시도.
- [x] Docker Linux engine 준비 후 PostgreSQL 마이그레이션·잠금·제약 테스트 통과 확인.
  10/23 Docker 사용 가능. 기존/최신 develop 통합 상태 모두 13건 통과. 검증 기록 참조.

### Task 3: 문서 및 최종 검증

**Files:** docs/API.md, docs/ERD.md, docs/requirements/BE-039.md,
docs/contracts/admin-session-be071.md, docs/review/BE-039_VERIFICATION.md.

- [x] API·스키마·요구사항·BE-071 연동 계약을 실제 코드에 맞춘다.
- [x] gradlew test 전체 실행. postgresTest 결과와 환경 제약 별도 기록.
- [x] diff --check, 독립 리뷰 및 필요한 회귀 테스트 후 검증 기록 작성.
- [x] push/merge 없이 로컬 변경과 미연동/미검증 항목을 인계한다.

### Task 4: 2026-10-23 최신 develop 통합 및 잔여 검증

- [x] 기존 로컬 변경을 ca5d3aa로 보존. 원격 push/merge 없음.
- [x] Docker가 사용 가능해져 기존 PostgreSQL 테스트 13건 실행 성공.
- [x] develop 6e12d2b를 로컬 통합하고 ERD의 관리자·배치·AI 설명 모두 보존.
- [x] BusinessMigrationVersionTest에서 실제 Flyway 중복 V38 해석 실패(RED) 확인.
- [x] 미공유 BE-039 V38/39/40만 V48/49/50으로 이동. 공유된 마이그레이션 변경 없음.
- [x] 최신 develop 통합 상태에서 HTTP·인증 차단·PostgreSQL 테스트 통과(59건 + 13건).
- [x] 전체 backend test 및 독립 리뷰(2,656 성공/37 skipped/실패·오류 0; 리뷰 결함 없음).
- [x] 검증 기록 갱신. BE-071 미연동 차단과 미정 정책은 유지.

Ruling: 기존 계획의 V38/V39/V40 유지 문구는 당시 브랜치 기준이다. 최신 develop에서 이미 해당 번호를
사용하므로 아직 공유하지 않은 BE-039 파일만 새 번호로 이동한다. 로컬/실험 DB가 구 BE-039 버전을 적용했다면
그 DB는 별도 이관 검토 대상이며, 체크섬 조작·repair·운영 DB 초기화는 하지 않는다.
