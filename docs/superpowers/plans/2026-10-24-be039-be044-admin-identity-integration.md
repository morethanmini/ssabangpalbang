# BE-039·BE-044 Real Admin Identity Integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** 실제 BE-071 로그인으로 업체·캠페인을 관리하고 실제 관리자 ID로 이력을 남기되 과거 회원 이력을 보존한다.

**Architecture:** BE-071의 현재 요청 AdminPrincipal을 읽는 명시적 포트와 DB 권한 가드를 추가한다. 기존 업체·캠페인에 관리자 FK를 확장하고, 두 서비스·응답·업체 경로를 전환한다. Redis I/O만 격리한 실제 로그인 통합 테스트와 PostgreSQL 업그레이드·잠금 테스트로 검증한다.

**Tech Stack:** Java 17, Spring Boot 3.5.16, Spring Security, JPA, Flyway, PostgreSQL/Testcontainers, Redis, JUnit 5/MockMvc/Mockito.

**Spec:** `docs/superpowers/specs/2026-10-24-be039-be044-admin-identity-integration-design.md` (2026-10-24 사용자 승인).

## Global Constraints

- 앱 로그인에는 관리자 능력을 부여하지 않고 기존 독립 admin_account·쿠키 세션·CSRF를 그대로 사용한다.
- 새 로그인/관리자 계정/운영 권한을 생성하지 않는다.
- 잠금 순서: admin_account 행 → 해당 BM 권한 행 → business_account → presale_campaign.
- 기존 V48~V54 실행 SQL을 수정/삭제하지 않고 다음 미사용 Flyway 버전으로 추가한다.
- 기존 *_by_member_id 컬럼/FK와 값은 과거 기록으로 보존하며 자동 관리자 매핑·임의 기본 관리자·가짜 member를 만들지 않는다.
- externalDisplayEnabled와 eligibility.displayEligible는 계속 false다.
- 노출 수·빈도·가격·과금·보관/중복/이의제기 기간은 팀 합의 필요를 유지한다.
- 현재 MR !41 브랜치를 재사용하고 새 작업 시작 커밋을 중복 생성하지 않는다.
- 담당자·SP·스프린트·Jira 상태를 임의 변경하지 않는다.
- Draft 해제/병합/Done/배포는 자동으로 하지 않는다. 운영 DB/계정/Redis/비밀 설정은 변경하지 않는다.
- 기존 실행 방식인 직접 구현 + 마지막 독립 리뷰 유지. 프로덕션 의존성 추가 없음.

## Review Focus

1. admin/member ID 숫자 및 UUID가 같아도 신규 관리자 요청과 과거 요청이 충돌/재귀속되지 않음 — Task 2 업그레이드 테스트.
2. 필터에서 이미 읽은 계정/권한이 가드 진입 전에 변경돼도 최신 DB 상태로 거부 — Task 1 가드/Task 3 PostgreSQL 테스트.
3. BM 권한 행 삭제는 계정 행만 잠가서 막을 수 없음 — Task 3 실제 grant DELETE 경합 테스트.
4. 과거 업체를 수정하면 과거 수정 회원값과 현재 수정 관리자값이 공존함 — Task 2 이력·응답 테스트.
5. 세션 touch를 고정 성공으로 대체하면 로그아웃/유휴 만료가 가짜로 통과함 — Task 3 실제 store+TTL I/O 테스트.

---

## File Structure and Ownership

아래 경로의 `main/`, `test/`는 각각 `backend/src/main/java/com/ssafy/ssabangpalbang/`, `backend/src/test/java/com/ssafy/ssabangpalbang/`를 뜻한다.

- Task 1: `main/admin/security/AdminWebSessionVerifier.java`, `SecurityContextAdminWebSessionVerifier.java` — 실제 관리자 ID 포트/현재 요청 어댑터.
- Task 1: `main/admin/service/AdminBmAccessService.java`, `main/admin/repository/AdminAccountRepository.java` — 트랜잭션 내 계정·BM 권한 잠금/재검사.
- Task 2: 업체·캠페인 domain/repository/service/DTO/controller와 신규 Flyway — admin FK·멱등성·응답·경로 전환.
- Task 2: `main/admin/security/AdminSessionVerifier.java`, `main/admin/service/AdminAccessService.java` — 소비자 전환 후 제거하는 구형 member 기반 포트/가드. `AdminMember` 테이블/엔티티/과거 자료는 보존.
- Task 3: `test/admin/integration/` — 격리된 실제 로그인 통합 fixture, Redis I/O 대역, 시간 제어, HTTP/잠금 검증.
- Task 2/3: 기존 business/advertising 테스트는 기대 계약과 fixture를 전환하되 실패 케이스를 삭제하지 않음.
- Task 3: API/ERD/요구사항/인증 계약/검증 기록 — 새 경로·관리자 행위자·배포 경계 반영.

### Task 1: 현재 요청 관리자 신원과 트랜잭션 BM 권한 가드

**Files:**
- Create: `main/admin/security/AdminWebSessionVerifier.java`, `main/admin/security/SecurityContextAdminWebSessionVerifier.java`.
- Create: `main/admin/service/AdminBmAccessService.java`.
- Modify: `main/admin/repository/AdminAccountRepository.java`.
- Test (create): `test/admin/security/SecurityContextAdminWebSessionVerifierTest.java`, `test/admin/service/AdminBmAccessServiceTest.java`.

**Interfaces:**
- Consumes: 기존 `AdminPrincipal.adminId()`, SecurityContextHolder의 현재 Authentication.
- Produces: `AdminWebSessionVerifier.requireVerifiedAdminId(): Long`; 실제 어댑터는 요청별로 principal을 읽는 @Component.
- Produces: `AdminAccountRepository.findActiveIdForUpdate(Long adminId): Optional<Long>`, `findBmPermissionForUpdate(Long adminId): Optional<String>`.
- Produces: `AdminBmAccessService.requireActiveBmAdmin(): Long`, `@Transactional(propagation=MANDATORY)`.

- [x] **Step 1: RED 테스트 작성.** `verifiedPrincipalReturnsAdminIdAndDoesNotLeakAcrossRequests`는 AdminPrincipal(7)→7, context clear 후 ADMIN_SESSION_REQUIRED를 검증한다. `rejectsMissingAnonymousAppPrincipalAndNonpositiveId`는 인증 없음/미인증/앱 principal/0/-1 모두 거부한다. `checksCurrentAccountThenBmGrant`는 repository 호출 순서 계정→grant, 둘 중 없음이면 ADMIN_ACCESS_DENIED, 성공 7을 단언한다. account와 principal에 권한 정보가 달라도 DB BM 행 결과가 최종 기준임을 검증한다.
- [x] **Step 2: RED 확인.** `cd backend` 후 `.\gradlew.bat test --tests '*SecurityContextAdminWebSessionVerifierTest' --tests '*AdminBmAccessServiceTest' --console=plain`; 신규 타입 부재로 실패해야 한다.
- [x] **Step 3: 신원 어댑터 구현.** 인증된 Authentication의 principal이 AdminPrincipal이고 ID>0인 경우만 반환한다. 그 외 ADMIN_SESSION_REQUIRED. header/body/JWT/member 조회/캐시/ThreadLocal 자체 보관 금지.
- [x] **Step 4: 스칼라 잠금 쿼리·가드 구현.** 첫 native query는 `SELECT id FROM admin_account WHERE id=:adminId AND status='ACTIVE' FOR UPDATE`, 두 번째는 `SELECT permission FROM admin_account_permission WHERE admin_account_id=:adminId AND permission='BM' FOR UPDATE`. 순서대로 실행하고 누락 시 거부한다. 기존 H2 회귀와 PostgreSQL 양쪽에서 쓰는 FOR UPDATE로 grant도 보호한다(이미 계정 단위 직렬화이므로 추가 처리량 제한 없음). EAGER 엔티티/이미 로드한 권한 컬렉션으로 최신 상태 확인을 대체하지 않는다. 기존 두 서비스는 Task 2 전까지 구형 가드를 사용한다.
- [x] **Step 5: GREEN 확인.** Step 2 명령에서 신규 테스트 실패/오류/skip=0. 기존 `*AdminAuthServiceTest`, `*AdminSessionStoreTest`, `*AdminSecurityPolicyTest`도 실행하여 로그인 정책이 그대로임을 확인한다.
- [x] **Step 6: 커밋.** 해당 파일만 stage, `feat(S15P31F104-176): add verified admin identity and locked BM guard`.

### Task 2: 이력 보존 DB 전환과 업체·캠페인 관리 API 연결

**Files:**
- Create: `backend/src/main/resources/db/migration/V55__link_bm_actor_to_admin_account.sql` (Step 1에서 버전 재확인).
- Modify: `main/business/domain/BusinessPartner.java`, `BusinessAuditLog.java`; `main/advertising/domain/PresaleCampaign.java`, `CampaignRevision.java`, `CampaignAuditLog.java`.
- Modify: `main/business/repository/BusinessPartnerRepository.java`, `main/advertising/repository/PresaleCampaignRepository.java`.
- Modify: `main/business/service/AdminBusinessService.java`, `main/advertising/service/PresaleCampaignService.java`.
- Modify: `main/business/controller/AdminBusinessController.java`, `main/business/dto/response/BusinessResponse.java`, `main/advertising/dto/response/CampaignResponse.java`.
- Delete after no consumers: `main/admin/security/AdminSessionVerifier.java`, `main/admin/service/AdminAccessService.java`.
- Test (create): `test/admin/integration/BmActorMigrationPostgresTest.java`.
- Test (modify): `test/business/AdminBusinessHttpTest.java`, `AdminBusinessSessionGateTest.java`, `AdminBusinessPostgresTest.java`, `BusinessMigrationVersionTest.java`; `test/advertising/CampaignServiceTestSupport.java`, `CampaignSessionGateTest.java`, `AdminPresaleCampaignHttpTest.java`, `PresaleCampaignServiceTest.java`, `PresaleCampaignPostgresTest.java`.

**Interfaces:**
- Consumes: Task 1 `AdminBmAccessService.requireActiveBmAdmin()`; 기존 요청·멱등성·version/revision·검수·감사 원자성 계약.
- Produces: `BusinessPartner`/`PresaleCampaign`의 `getCreatedByAdminId()`, `getUpdatedByAdminId()`, `getDeletedByAdminId()`, `hasLegacyActorHistory(): boolean`.
- Produces: `BusinessAuditLog`/`CampaignAuditLog.getActorAdminId()`, `CampaignRevision.getCreatedByAdminId()`.
- Produces: `BusinessPartnerRepository.findByCreatedByAdminIdAndClientRequestId(Long adminId, UUID requestId): Optional<BusinessPartner>` (기존 잠금 유지).
- Produces: `PresaleCampaignRepository.findIdentityByCreatedByAdminIdAndClientRequestId(Long adminId, UUID requestId): Optional<Identity>` (현재 scalar FK→business→campaign 잠금 유지).
- Produces: 업체 `/api/v1/admin/bm/businesses`; 기존 endpoint 동사/본문/status 유지. 응답 actor 두 필드 `createdByAdminId`, `updatedByAdminId` 및 `legacyActorHistory`로 변경. 캠페인 경로 불변.

- [x] **Step 1: 버전 예약 재확인.** origin/develop을 명시적 refspec으로 fetch하고 열린 F104 MR의 migration 파일도 읽기 전용 확인한다. V55가 미사용이면 위 파일명 사용, 예약됐으면 가장 큰 예약 번호+1로 파일·테스트·문서명을 함께 변경한다. 기존 V48~V54 내용/이력/체크섬은 변경하지 않는다. fetch/목록 조회 불가 시 새 migration 번호 확정은 보류하고 다른 RED 테스트부터 진행한다.
- [x] **Step 2: 업그레이드 RED 작성.** `BmActorMigrationPostgresTest`에서 격리 PostgreSQL schema를 Flyway target54로 만든다. member-only 업체/삭제 업체/캠페인/불변 revision/검수 감사 fixture를 넣고 스냅샷을 저장한다. 신규 migration 후 old member ID·FK·UUID·JSON·rowVersion·상태·시각이 동일하고 admin 컬럼은 null인 것을 단언한다. 새 admin-only INSERT는 성공, creator/audit/revision actor 둘 다 null 또는 둘 다 존재는 실패, orphan FK·중복 admin/UUID·잘못된 삭제 actor도 실패해야 한다. 기존 member unique도 유지한다.
- [x] **Step 3: 업그레이드 RED 확인.** `.\gradlew.bat postgresTest --tests '*BmActorMigrationPostgresTest' --console=plain`; 새 admin 컬럼/제약 부재로 실패해야 한다. Docker 불가를 pass/skip 성공으로 보고하지 않는다.
- [x] **Step 4: 확장형 migration 작성.** 두 aggregate에 created/updated/deleted admin FK, 두 감사에 actor_admin_id, revision에 created_by_admin_id를 추가한다. legacy member NOT NULL을 해제하고 creator/audit/revision은 admin XOR member CHECK. managed profile은 updated admin 또는 legacy member가 있으면 허용. 삭제 시각 없음→두 actor null, 있음→둘 중 정확히 하나. 캠페인의 updated actor는 최소 하나 필수이고 과거 updated-member+현재 updated-admin 공존 허용. 신규 admin creator/UUID UNIQUE와 기존 member UNIQUE를 모두 둔다. UPDATE/backfill/계정 생성/기존 기록 삭제 없음.
- [x] **Step 5: 모델·저장·조회 구현.** 기존 factory/변경 메서드의 actor 인자를 `adminId`로 명명하고 신규 admin 필드만 쓴다. legacy 필드/FK는 읽기 보존, 신규 insert에서 null. legacy creator/updater가 있는 행을 수정해도 해당 값은 그대로 두고 updated-admin과 새 admin 감사만 추가. `hasLegacyActorHistory()`는 legacy actor 필드 하나라도 존재 시 true. 신규 admin 필드/legacy nullable JPA mapping과 두 UNIQUE를 migration에 맞춘다. 새 admin 멱등성 repository 메서드로 서비스 조회를 전환한다.
- [x] **Step 6: HTTP/서비스 RED 갱신.** 기존 테스트에 실제 AdminAccount(BM) fixture를 사용하고 mock 포트가 필요하면 새 포트만 대체한다. 성공 기대를 새 경로/응답 admin 필드/DB actor_admin_id로 바꾼 뒤 실행하여 구형 경로/가드/응답 때문에 실패함을 확인한다. 기존 거부·충돌·정지·삭제·감사 실패 케이스는 유지한다. 과거 migration fixture의 member 행을 새 admin 행으로 기계 치환하지 않는다.
- [x] **Step 7: 서비스·컨트롤러·응답 연결.** 두 서비스가 Task 1 가드 반환 adminId만 사용하도록 변경한다. controller를 BM 경로로 옮기고 구형 경로 alias/권한 예외를 만들지 않는다. 구형 member 포트/가드는 모든 소비자 제거 후 삭제한다. AdminMember 역사 테이블/자료는 보존한다. version/revision/status/업체 적격성 및 externalDisplayEnabled=false는 변경하지 않는다.
- [x] **Step 8: legacy 수정·ID 충돌 검증.** upgrade 테스트에서 admin ID와 legacy member ID가 같은 숫자, 동일 UUID를 구성한다. 새 admin 요청은 과거 행 replay가 아니라 별도 생성이어야 하고 동일 admin 재요청은 정확히 1행/1감사여야 한다. 다른 admin의 같은 UUID는 별도 요청이다. legacy 업체/캠페인을 실제 서비스로 수정하면 과거 creator/소재/감사는 그대로, 최신 updatedByAdminId 및 신규 감사는 실제 admin, legacyActorHistory=true. 신규 자료는 false, legacy creator의 createdByAdminId는 null.
- [x] **Step 9: GREEN 확인.** `.\gradlew.bat test --tests '*business.*' --tests '*advertising.*' --tests '*admin.*' --console=plain` 및 `.\gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*BmActorMigrationPostgresTest' --console=plain`. targeted 신규/기존 해당 테스트는 fail/error/skip=0, 구형 production 포트/메서드 소비자=0.
- [x] **Step 10: 커밋.** 변경 파일 명시 stage, `feat(S15P31F104-176): connect BM APIs to admin accounts preserving history`.

### Task 3: 실제 로그인·권한 회수·만료·경합 통합 검증과 문서 동기화

**Files:**
- Create: `test/admin/integration/BmAdminIntegrationTestSupport.java`, `InMemoryRedisFixture.java`, `MutableClock.java`.
- Create: `test/admin/integration/BmAdminSessionIntegrationTest.java`, `BmAdminAuthorizationPostgresTest.java`.
- Modify: `docs/API.md`, `docs/ERD.md`, `docs/requirements/BE-039.md`, `docs/requirements/BE-044.md`, `docs/contracts/admin-session-be071.md`, `docs/contracts/ADVERTISING_UI_CONTRACT.md`, `docs/review/BE-039_VERIFICATION.md`, `docs/review/BE-044_VERIFICATION.md`.

**Interfaces:**
- Consumes: 실제 AdminAuthController/Service, AdminSessionStore, AdminLoginFailureStore, AdminSecurityConfiguration, 두 BM controller/service, Task 1 가드, Task 2 admin FK.
- Produces (test-only): `MutableClock extends Clock`의 `advance(Duration): void`; `InMemoryRedisFixture(StringRedisTemplate template, Clock clock)`의 `install(): void`, `reset(): void`.
- Produces (test-only): `BmAdminIntegrationTestSupport.login(String loginId, String password): AdminCookies`, `AdminCookies(Cookie session, Cookie csrf)`; 실제 HTTPS MockMvc login/me 응답의 쿠키만 사용한다.

- [x] **Step 1: 실제 로그인 RED 작성.** test 전용 profile `bm-admin-integration-test`와 명시적 test configuration으로 서비스/컨트롤러/권한 체인을 로드한다. 실제 비밀번호 해시를 가진 가상 관리자 계정으로 login→me(CSRF)→업체 생성/목록/수정/상태→캠페인 생성/검수/수정→논리 삭제를 호출한다. 201/재요청200/충돌409, admin FK/감사, 외부 노출 false, Secure/HttpOnly/SameSite/쿠키 path를 단언한다. SessionStore/가드/Authentication을 mock하지 않는다.
- [x] **Step 2: 외부 Redis I/O fixture 작성.** StringRedisTemplate의 opsForValue set/get/increment, expire, delete만 ConcurrentHashMap+MutableClock 기반 TTL 저장소로 대체한다. 실제 SessionStore.create/touch/delete와 LoginFailureStore를 실행한다. 성공 값을 고정 반환하거나 세션 ID/비밀번호를 로그·파일에 출력하지 않는다. 테스트 설정/Clock은 해당 profile 안에서만 사용한다.
- [x] **Step 3: RED 실행 후 로그인 흐름 GREEN.** `.\gradlew.bat test --tests '*BmAdminSessionIntegrationTest' --console=plain`. 실패가 실제 연결 결함이면 최소 수정, 테스트 목업으로 우회하지 않는다. frontend 테스트 화면/운영 계정으로 시험하지 않는다.
- [x] **Step 4: 보안 거부와 세션 수명 테스트.** no session, 앱 Bearer+X-Admin, 본문 actorId만 있는 요청, COMMUNITY-only, CSRF 없음/불일치, 이전 업체 경로를 각각 거부한다. 정상 세션에 타인 actorId를 섞어도 서버 행위자는 현재 관리자이며 다른 사람으로 기록되지 않음을 단언한다(기존 unknown-field 처리 정책 유지). 인증이 필요한 GET은 세션없음401, 변경 요청 CSRF 거부403, BM 권한없음403을 실제 체인 기준으로 검증한다. logout 후 같은 cookie 재사용401, idle 30분 만료401, 유휴 만료 전 touch 후 8시간 absolute boundary401, 계정 DISABLED 후401, BM grant 삭제 후403. 각 실패 후 aggregate/감사 행수와 version 불변.
- [x] **Step 5: PostgreSQL 잠금 RED 작성.** `BmAdminAuthorizationPostgresTest`는 기존 Be033PostgresContainerFactory 및 실제 transaction/가드를 사용한다. 가드 전에 계정/권한을 읽어 둔 context에서도 외부 커밋된 DISABLED/삭제 grant를 거부한다. 가드를 통과한 TX가 latch로 대기하는 동안 다른 connection의 계정 DISABLED UPDATE 및 BM grant DELETE는 완료되지 않아야 하고, 첫 TX commit 후 완료돼야 한다. 완료 후 새 요청 거부. timeout에 의존한 sleep 대신 latch/future timeout 및 제한된 DB lock_timeout으로 판정한다.
- [x] **Step 6: 기존 경합 회귀 확장.** actual admin 계정 2개로 동시 생성/수정vs검수/업체 중지vs승인/stale version·revision/감사 실패 rollback을 재검증한다. 승인 후 업체 유형 변경/삭제 시 상세·목록의 displayEligible=false도 직접 단언한다. admin→grant→business→campaign 순서와 MANDATORY(트랜잭션 밖 가드 호출 실패)를 검증한다.
- [x] **Step 7: targeted GREEN.** `.\gradlew.bat postgresTest --tests '*BmAdminAuthorizationPostgresTest' --tests '*BmActorMigrationPostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --console=plain`; 새 HTTP·PostgreSQL 테스트 fail/error/skip=0.
- [x] **Step 8: 문서 갱신.** 새 업체 경로/DTO/legacy 의미/admin FK/잠금 순서/BE-071 실제 연결 상태/CSRF·쿠키 사용 예시/테스트 수·명령을 갱신한다. FE-036에 breaking internal 경로·응답 전환을 명시한다. 실제 로그인 통합(격리환경)과 운영 미검증/미배포를 구분하고 운영 계정발급·환경별 Flyway 사전점검은 후속으로 남긴다. 가격/노출/공개피드 미정 범위를 유지한다.
- [x] **Step 9: 전체 회귀.** `.\gradlew.bat test --console=plain`와 Step 7 PostgreSQL 명령을 새로 실행한다. XML 결과로 total/pass/fail/error/skip을 집계하고 기존 조건부 skip과 신규 skip을 구분한다. `git diff --check` 통과, unresolved 충돌 없음, 새 secrets 없음. 테스트 cache로 최신 변경 검증이 생략됐으면 `--rerun-tasks`를 사용한다.
- [x] **Step 10: 커밋·독립 리뷰.** 검증 근거 기록 후 `test(S15P31F104-176): verify admin login BM lifecycle and actor migration`. 현재 변경 전체와 spec/plan을 신선한 최종 리뷰어 1명에게 읽기 전용으로 검토시킨다. Important/Critical 수정 후 관련 테스트와 전체 회귀를 다시 통과시킨다. Minor 판단/제외 범위를 검증 문서에 남긴다.
- [x] **Step 11: 핸드오프.** 사용자가 기존 요청한 범위에서 브랜치 push/MR !41 내용 갱신. 보호된 develop 직접 push/force push/자동 병합/Draft 해제/Done/배포 없음. 실제 remote commit과 MR diff를 확인한 뒤 변경·증거·남은 운영 연동을 보고한다.

## Self-Review (2026-10-24)

- Spec coverage: 인증·행잠금 Task 1/3, 보존 migration·actor/replay·경로/DTO Task 2, 실제 로그인·회수·만료·경합 Task 3, 문서/운영 경계 Task 3.
- Step scan: 테스트에 이름/단언/명령이 있으며 스키마 버전 선택만 승인된 “다음 미사용 번호” 절차로 결정한다. 구현 본문을 미리 복제하지 않는다.
- Type consistency: 신원 port는 `requireVerifiedAdminId`, 가드는 `requireActiveBmAdmin`, 새 repository는 모두 AdminId 이름. memberId 재해석 없음. grant는 FOR UPDATE로 H2/PG에 동일한 보호 적용.
- Review Focus: 위 5개 모두 소유 task에 테스트로 배치했다. 이전 검증 문서는 과거 증거로 보존하고 이번 결과를 별도 일자/범위로 덧붙인다.
- Proportion: 3개 검증 가능한 deliverable로 분할. 첫 가드는 기존 API를 개방하지 않고 독립 검증, 둘째는 DB/API 전환, 셋째는 실제 세션/경합/회귀 근거.

## Execution Handoff

2026-10-24 사용자 승인. 승인한 `superpowers:executing-plans`로 직접 구현하고 마지막 독립 리뷰 1회 실시한다.
기존 업무 착수 커밋/푸시/In Progress는 이미 완료되어 중복 실행하지 않는다.
