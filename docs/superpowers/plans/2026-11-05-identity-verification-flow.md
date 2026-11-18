# BE-074 Identity Flow Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 서버 요청·결과 재조회·회원 바인딩·단일 소비·실명 수명주기·BE-075 연결 계약을 기존 BE-074에서 구현한다.

**Architecture:** 기존 Spring/JDBC 패턴에 저장 모듈과 API 활성 스위치를 분리한다. 외부 조회는 트랜잭션 밖, 확정은 회원→요청 잠금으로 수행. AES-GCM과 기존 관리자 권한을 재사용한다.

**Tech Stack:** Java17, Spring Boot3.5, JdbcTemplate/PostgreSQL, JDK RestClient, Jackson, JUnit5/Testcontainers.

**Spec:** `docs/superpowers/specs/2026-11-05-identity-verification-flow-design.md`

## Global Constraints

- 217/5SP/담당/스프린트 유지. 기존 착수 f2e26252와 In Progress 확인을 재사용. 기존623acc0b 위에 명시적 fetch로 발견한 최신 develop365f54a5를 통합한 분리 작업 트리 사용.
- 요청10분·1신청1회 소비·미연결 만료 시 이름 파기(사용자 확정). 심사 확정30일·취소 즉시·지정 심사자(PM-025/010).
- 운영 비밀값/실계약·실사용자 인증·배포·푸시/MR 없음. TEST 결과로 LIVE 거주 인증 금지. 다른 업무/기존 마이그레이션 불변.
- 이름/비밀값은 합성 테스트 데이터 외 소스·로그·일반 DTO에 없음. 모든 API no-store. 일반 리뷰/가입 영향 없음.

## Review Focus

- 외부 조회 도중 취소·만료·탈퇴/동시 완료 → 최종 트랜잭션 재검증으로 성공 부활 금지.
- TEST 성공이 LIVE 신청에 소비되거나 임의 application ID가 HTTP로 연결되는지 → 차단.
- 암호문을 다른 행/회원에 옮기거나 키를 교체했을 때 → 인증 태그/키 ring 검증 실패, 기존 키는 정상 회전 지원.
- 파기 시각과 같은 시각의 열람 및 신규 API를 끈 상태의 파기 → 차단/계속 파기.
- 심사자 외·감사 저장 실패·BE-075 트랜잭션 rollback → 이름 비공개/소비 rollback.

### Task 1: 제공자 결과·암호화·설정 경계

**Files:**
- Create `identityverification/flow/VerifiedIdentityProvider.java`, `VerifiedNameCipher.java`, `IdentityVerificationSettings.java` (backend Java root).
- Create `identityverification/portone/PortOneLookupClient.java`, `PortOneVerifiedIdentityProvider.java`; refactor existing `PortOneTestIdentityVerificationProvider.java` without changing old public contracts.
- Test `identityverification/flow/VerifiedNameCipherTest.java`, `IdentityVerificationSettingsTest.java`, `identityverification/portone/PortOneVerifiedIdentityProviderTest.java` (backend test root).

**Interfaces:**
- Produces `VerifiedIdentityProvider extends IdentityVerificationProvider` with `IdentityResult lookupIdentity(String reference)`, redacted record `(LookupResult metadata, String verifiedName)`; default lookup returns metadata.
- Produces `VerifiedNameCipher(Map<String,String> base64Keys,String activeKeyId)`, `encrypt(UUID,long,String):String`, `decrypt(UUID,long,String):String`. Generic errors only.
- Produces configuration record(prefix `ssabangpalbang.identity-verification`), mode enum TEST/LIVE, storageEnabled/apiEnabled, public store/channel, secret, name key ring/current id, consentVersion, contractApproved/privacyApproved; redacted diagnostics. requestTtl exactly10m, retentionAfterDecision exactly30d, cleanupInterval positive/default1m/max1m (final review enforces the approved policy, not just upper bounds).
- Existing metadata adapter uses shared transport, richer provider requires name on VERIFIED and exact configured mode; fixed origin/64KiB/timeout/redirect/duplicate media protections preserved.

- [x] Run baseline `gradlew.bat test --tests '*identityverification*' --no-daemon --console=plain`, expect existing126 green.
- [x] Write new provider/cipher/settings tests first: missing name/PII ignored, TEST/LIVE mismatch, wrong reference/channel/version, cipher tamper/AAD/rotation, no raw diagnostics, enable gates. Run same command, expect missing-symbol RED.
- [x] Implement above interfaces, reuse bounded HTTP client. Run identity suite, expect green and unchanged default capabilities/Attempt tests.
- [x] Commit Task1 source/tests/settings documentation. Use task-done command above; record fresh counts.

### Task 2: 영속 요청·HTTP·거주 연결·파기·검증

**Files:**
- Create `backend/src/main/resources/db/migration/V104__create_identity_verification_request.sql` (최신 develop V102, 원격 위치 원장 V103과 구분).
- Create `identityverification/flow/IdentityVerificationFlow.java`, `IdentityVerificationModule.java`, `IdentityVerificationCleanup.java`, `IdentityVerificationViews.java`, `IdentityVerificationRequests.java`, `IdentityVerificationController.java`, `AdminVerifiedNameController.java`.
- Modify existing capabilities service (default contract unchanged), global ErrorCode/response codes, `member/repository/MemberDataPurgeRepository.java`.
- Test `identityverification/flow/IdentityVerificationFlowHttpTest.java`, `IdentityVerificationFlowPostgresTest.java`; extend relevant default/purge regressions, use existing Postgres container factory and test-only provider.
- Update `docs/API.md`, `docs/ERD.md`, `docs/requirements/BE-074.md`, `docs/requirements/PM-025.md`, privacy retention inventory and `docs/review/BE-074_VERIFICATION.md`.

**Interfaces:**
- Flow `start(long,Start):StartView`, `status(long,UUID):StatusView`, `complete(long,UUID):StatusView`, `cancel(long,UUID):StatusView`, `claimForResidence(long,UUID,UUID):Claim`, `finalizeResidence(UUID,Instant):void`, `cancelResidence(UUID):void`, `verifiedName(AdminPrincipal,UUID):VerifiedName`, `purgeDue():int`.
- Claim/finalize/cancelResidence require caller transaction; no HTTP binding route. Claim returns only request/application IDs/time, never plaintext. Module disabled by default, no mock production provider. storage switch keeps cleanup alive when API off.
- Start DTO requires `purpose=RESIDENCY`, `consentAccepted=true`, exact consentVersion; rejects unknown fields. Complete/cancel accept empty JSON only. AuthenticatedMember from JWT, no member argument from body. Admin uses REVIEW+allowlist and durable audit.
- PK request UUID; mode/status/consent/time/name ciphertext/destroy time/application UUID, partial UNIQUE(member) open states, UNIQUE(application). Dedicated access audit stores no name/ref/secret. Purge member rows in existing data purge transaction.

- [x] Write HTTP and PG integration tests first and run compile/targeted RED. Assert the five review-focus cases including two service instances/late lookup, single consume, caller rollback, no name leakage, default404, enabled JWT401/CSRF403, expiry10m exactly, 30d destruction and API-off cleanup.
- [x] Implement DB/flow/HTTP/lifecycle/codes. External provider call outside locks. Finalize rechecks current membership/status/expiry/mode. Keep return status idempotent, hide foreign member IDs with404.
- [x] Run `gradlew.bat test --tests '*identityverification*' --tests '*MemberDataPurge*' --no-daemon --console=plain` and `gradlew.bat postgresTest --tests '*IdentityVerificationFlowPostgresTest' --no-daemon --console=plain`; expect green, no skipped new PG tests. Check migration fresh/full baseline upgrade, no previous SQL edits.
- [x] Update API/ERD/policy/handoff docs with caller obligations and remaining external success/BE-075 consumer verification. Commit source/tests/docs, task-done targeted+PG evidence.

### Task 3: 백업에서 실명 복원 방지·전체 회귀·독립 리뷰

**Files:**
- Modify `infra/scripts/backup-postgres.sh`, `infra/backup/f104-daily-backup`, `infra/cd/ops/rehearsal.sh`.
- Test existing `infra/scripts/tests/test_backup_restore_guards.py`, `infra/backup/f104-daily-backup.test.sh`, `infra/cd/ops/tests/stub_test.sh`; extend PG integration dump/restore test.
- Modify settings and tests to require `backup-exclusion-verified`; update API/policy/privacy inventory/verification record.

**Interfaces:**
- All three repository dump commands pass `--exclude-table-data=public.identity_verification_request`; schema/audits remain. Isolated restore must have0 identity requests and preserve audit rows.
- `IdentityVerificationSettings.backupExclusionVerified` defaultsfalse and is required for apiEnabled. All synthetic active fixtures settrue. Actual external CD controller remains unmodified; operator must verify its dump exclusion before enabling real collection.

- [x] Write failing executable backup argument/gate regressions and run before implementation (no source-text-only assertions). Run isolated PG dump/restore against real pg_dump/pg_restore.
- [x] Add exclusion options and activation gate. Run backup helper/daily/ops tests, PG tests, full backend `test`, privacy scan and local migration guard; record exact failures/skips/counts.
- [x] Complete API/ERD/requirements/retention/review docs, commit and task-done. Generate whole-branch review package, dispatch one fresh reviewer per native execution. Fix Important/Critical via RED→GREEN once and rerun full suite. No deployment/real identity request/Done claims beyond evidence.
