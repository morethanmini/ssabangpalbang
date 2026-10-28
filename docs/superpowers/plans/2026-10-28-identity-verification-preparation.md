# Identity Verification Preparation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 실명·인증값을 실제 수집하지 않고 본인확인 제공자 조회 계약·내부 검증 모델·항상 비활성인 앱 조회 API를 준비한다.

**Architecture:** 제공자 중립 포트와 네트워크/DB 없는 검증 모델을 새 identityverification 패키지에 둔다. 목업 제공자는 test 소스에만 존재하고 내부 검증 모델을 Spring/HTTP에 연결하지 않는다. 앱 JWT 하위 capability API는 하드코딩된 DISABLED/no-store만 반환한다.

**Tech Stack:** Java 17, Spring Boot 3.5.16, JUnit 5, AssertJ, MockMvc, 기존 Gradle 의존성.

**Spec:** `docs/superpowers/specs/2026-10-28-identity-verification-preparation-design.md` (2026-10-28 사용자 승인).

## Global Constraints

- PM-025 #1: 제공자를 지금 정하지 않는다. 실제 연동 전 거주 인증 미출시.
- PM-025 #2: 검증 이름은 심사 중 암호화·지정 관리자만 접근·확정 후 30일 파기. 이번 준비 단계에서는 이름 자체를 수집/저장하지 않는다.
- 본인확인을 가입·탐색·스터디·일반 리뷰에 강제하지 않는다. 자체 SMS/입력 이름/클라이언트 성공값을 공식 본인확인으로 간주하지 않는다.
- 본인확인 결과 유효시간·재사용 기간 숫자는 미정이다. 생성 모델에 명시적인 createdAt/expiresAt만 받고 임의 TTL을 만들지 않는다.
- 실제 시작·완료·콜백·성공 목업 HTTP 경로, 제공자 SDK/통신/키, 운영 활성화 설정을 만들지 않는다.
- 실명·전화번호·CI/DI·증빙·서명값을 모델/로그/픽스처에 추가하지 않는다. DB/Flyway·회원/리뷰/거주 배지·앱 UI·운영 설정 변경 없음.
- 신규 분리 Task는 박재명·3SP·착수 시점 활성 S02. 원 BE-074의 담당/5SP/S03/To Do와 INF-004 In Progress를 보존한다.
- 직접 구현 + 마지막 독립 리뷰 방식을 유지한다. 완료 코드 푸시·MR·병합·배포는 별도 요청 범위다.

## Review Focus

1. 요청의 회원·제공자·참조와 다른 조회 결과를 성공시키지 않고, 다른 회원 요청은 제공자 조회 전에 거부한다.
2. 정확한 만료 시각, 미래/요청 전 완료 시각, null 결과/예외/미확인 상태는 모두 실패로 닫힌다.
3. 같은 인스턴스의 중복 검증과 취소 후 검증은 거부하되 이를 영속·분산 재사용 방지로 주장하지 않는다.
4. 앱 JWT 없는 요청·관리자 쿠키만 있는 요청·쿼리·쓰기 메서드로 실제 인증이 열리지 않는다.
5. 테스트 목업을 운영 bean/profile/환경변수로 활성화할 수 없고 모델/오류 문자열이 요청 참조를 유출하지 않는다.

---

## 착수 전

- [x] 설계 범위 승인.
- [x] 이 계획의 사용자 검토·확인(2026-10-28).
- [x] F104의 BE 코드/본인확인 분리 업무 중복 검색. 없다면 `[BE-078] 본인확인 제공자 연동 규격·서버 검증 기반과 차단 조회 API` Task 생성(코드는 생성 직전 중복 조회로 확정). 담당 박재명, 3SP, 활성 스프린트로 설정하고 Epic S15P31F104-209에 연결한다.
- [x] 새 Task → BE-074(217)의 구현 선행 관계, PM-025(210)/BE-017(56)의 선행/관련 관계를 정리한다. 전체 BE-074/거주 인증 완료로 처리하지 않는다.
- [x] 실제 remote/clean linked worktree 확인 후 `git fetch origin refs/heads/develop:refs/remotes/origin/develop`. 최신 develop에서 `codex/<신규 실제 Jira 키>-identity-verification-preparation` 생성. 현재 미추적 설계·계획 외의 변경을 섞지 않는다.
- [x] `git commit --allow-empty -m "chore(<신규 키>): 작업 시작"` → 해당 브랜치만 최초 push → 새 Jira 실제 In Progress 확인. 실패 시 To Do인 해당 이슈만 정상 전환으로 보완한다.
- [x] Java 17에서 기본 backend test 기준선 확인. 기존 실패가 있으면 신규 실패와 구분하고 원인 조사 전 무관 코드를 수정하지 않는다.

착수 결과: BE-078/S15P31F104-269, 박재명, 3SP, S02(58953), Epic 209. PM-025/210·BE-017/56 → 269 → BE-074/217 Blocks 관계. 최신 develop `91b2f3a`, 브랜치 `codex/S15P31F104-269-identity-verification-preparation`, 빈 시작 커밋 `93b19f0` 최초 푸시 및 실제 In Progress 확인 완료.

## File Structure

Java 기본 루트는 `backend/src/main/java/com/ssafy/ssabangpalbang/`, 테스트 루트는 대응 `backend/src/test/java/com/ssafy/ssabangpalbang/`.

| 파일 | 책임 |
| --- | --- |
| `identityverification/domain/IdentityVerificationProvider.java` | 제공자 코드/서버 조회 포트, 중첩 LookupResult·ProviderStatus |
| `identityverification/domain/IdentityVerificationAttempt.java` | 회원/제공자/요청 참조/명시 기한의 바인딩, 단일 인스턴스 검증·취소 상태 |
| `identityverification/IdentityVerificationAttemptTest.java` | test 전용 제공자로 검증/거부/시간/재호출 경계 |
| `identityverification/dto/IdentityVerificationCapabilitiesResponse.java` | 공개 가능한 비활성 조회 값만 포함 |
| `identityverification/service/IdentityVerificationCapabilitiesService.java` | 설정/제공자와 무관한 비활성 응답 |
| `identityverification/response/IdentityVerificationResponseCode.java` | 기존 ResponseCode 구현 |
| `identityverification/controller/IdentityVerificationCapabilitiesController.java` | 앱 JWT 하위 GET/no-store, 모든 쿼리 거부 |
| `identityverification/IdentityVerificationCapabilitiesHttpTest.java` | 실제 앱 인증 체인/직렬화/경로 계약 |
| `docs/requirements/IDENTITY-VERIFICATION-PREPARATION.md` | 신규 키·정책·원 업무 잔여 범위 |
| `docs/review/IDENTITY-VERIFICATION-PREPARATION_VERIFICATION.md` | 실제 RED/GREEN·회귀·리뷰 증빙과 검증 한계 |
| `docs/API.md`, `docs/ERD.md` | 비활성 HTTP 계약·스키마 변경 없음 명시 |

## Task 1: 제공자 중립 포트와 단일 요청 검증

**Files:** 위 domain 2개와 `IdentityVerificationAttemptTest.java`.

**Interfaces:**
- `IdentityVerificationProvider.code(): String`; `lookup(String providerReference): LookupResult`. 서버 조회 어댑터용 포트이며 Spring bean을 등록하지 않는다.
- `LookupResult(String providerCode, String providerReference, ProviderStatus status, Instant completedAt)`; ProviderStatus는 `SUCCEEDED/PENDING/FAILED/CANCELLED`. 이름/인증값은 포함하지 않는다. 참조가 toString으로 노출되지 않게 한다.
- `IdentityVerificationAttempt.pending(UUID requestId, long memberId, String providerCode, String providerReference, Instant createdAt, Instant expiresAt): IdentityVerificationAttempt`.
- `verify(long authenticatedMemberId, IdentityVerificationProvider provider, Instant now): boolean`; `cancel(): boolean`; `status(): Status`; `verifiedAt(): Optional<Instant>`.
- Status는 `PENDING/VERIFIED/FAILED/CANCELLED/EXPIRED`. verify/cancel은 같은 인스턴스에서 직렬화한다. 검증 성공은 이 내부 모델의 상태일 뿐 실제 회원 인증이나 재사용 가능한 인증 토큰이 아니다.

- [x] **Step 1: 생성·검증 실패 테스트 작성.** 합성 UUID/회원 7/제공자 `TEST_ONLY`/참조 `synthetic-reference`, 생성 `2026-10-28T00:00:00Z`, 명시 만료 `2026-10-28T00:10:00Z` 사용. 이 10분은 테스트 픽스처이지 제품 TTL이 아니다.
  - null 식별자/시각, 0·음수 회원, 공백 제공자/참조, expiresAt <= createdAt은 값 없는 IllegalArgumentException. 합성 참조를 예외/toString에 포함하지 않는다.
  - 정상 조회는 true/VERIFIED/완료 시각을 반환. 동일 모델의 두 번째 검증은 false이며 제공자를 재호출하지 않는다.
  - 다른 회원(0/음수 포함)·null 제공자·다른 provider.code는 조회 전 false이며 PENDING을 훼손하지 않는다. null now는 값 없는 IllegalArgumentException.
  - 조회 결과의 제공자/참조 불일치, null 결과/상태/성공 완료 시각, RuntimeException은 false/FAILED. PENDING·FAILED·CANCELLED 결과는 성공시키지 않는다(PENDING만 재조회 가능).
  - now < createdAt은 입력 거부. now == expiresAt 및 이후는 false/EXPIRED이며 조회하지 않는다. 만료 1ns 전은 허용한다.
  - 성공 완료 시각은 createdAt <= completedAt <= now 및 completedAt < expiresAt만 허용한다. 미래/생성 전/만료 시각은 false/FAILED.
  - 취소 전 검증 성공 없음. 최초 cancel은 true/CANCELLED, 반복 cancel 및 VERIFIED/FAILED/EXPIRED에서 cancel은 false로 상태를 유지한다. 취소/실패/만료/검증 완료 뒤 verify는 false이며 조회하지 않는다.
  - 테스트용 제공자는 test 클래스의 대역만 사용한다. 같은 모델을 재호출하는 테스트와 별개 모델 간 영속 중복 방지 미지원 사실을 구분한다.
- [x] **Step 2: `./gradlew test --tests '*identityverification.IdentityVerificationAttemptTest' --no-daemon --console=plain` 실행 → 새 타입 부재로 RED 확인.**
- [x] **Step 3: 위 시그니처/상태 규칙만 구현.** 생성자 private, 바인딩 필드 final, 상태 변경 직렬화. 조회 실패는 원문을 로그/예외에 내보내지 않는다. provided now는 향후 서버 시계 책임이며 HTTP 입력을 받지 않는다.
- [x] **Step 4: 같은 테스트 재실행 → GREEN.** 제공자 호출 횟수·반환 상태·시각을 검증한다.
- [x] **Step 5: 신규 실제 키의 `feat(<키>): 본인확인 서버 검증 기반 추가` 로컬 커밋.**

## Task 2: 비활성 capability HTTP 계약·문서·전체 검증

**Files:** 위 DTO/service/response/controller/HTTP test, requirements/review/API/ERD 문서.

**Interfaces:**
- `GET /api/v1/identity-verifications/capabilities`, 기존 앱 인증 체인 재사용(public matcher 변경 없음).
- `IdentityVerificationCapabilitiesService.disabled(): IdentityVerificationCapabilitiesResponse`.
- 응답 data는 정확히 `availability="DISABLED"`, `verificationEnabled=false`, `residencyVerificationEnabled=false`, `blockedReasons=["PROVIDER_NOT_CONFIGURED","LIVE_VERIFICATION_NOT_IMPLEMENTED","RESIDENCY_VERIFICATION_NOT_RELEASED"]`.
- controller `get(MultiValueMap<String,String> parameters): ResponseEntity<ApiResponse<IdentityVerificationCapabilitiesResponse>>`, Cache-Control no-store.
- ResponseCode `IDENTITY_VERIFICATION_CAPABILITIES_SUCCESS`, 메시지 `현재 본인확인 및 거주 인증은 비활성 상태입니다.`.

- [x] **Step 1: HTTP 실패 테스트 작성.** 기존 InquiryCapabilitiesHttpTest와 같은 제한된 MVC 구성에서 실제 AuthSecurityConfiguration/GlobalExceptionHandler/새 기능 bean과 JWT provider 테스트 대역 사용.
  - Bearer 누락/관리자 쿠키만/잘못된 토큰/만료 토큰은 401. 유효 토큰은 200/no-store와 위 4개 응답 필드/정확한 값을 검증.
  - 임의/활성화/빈 값/중복 쿼리는 400/COMMON_INVALID_REQUEST이며 값 미반영. POST/PUT/PATCH/DELETE는 인증 후 405.
  - 새 패키지의 RequestMappingHandlerMapping에는 capability 조회만 있고 시작·완료·콜백·목업 성공 핸들러가 없음을 검증. Provider/Attempt 구현 bean도 등록되지 않는다.
- [x] **Step 2: HTTP 테스트 실행 → 미등록 경로 404 등으로 RED 확인.**
- [x] **Step 3: 위 HTTP 계약 구현.** 요청 본문/제공자/상태 모델 주입 없이 비활성 상수만 반환. 모든 쿼리는 ErrorCode.INVALID_INPUT_VALUE로 거부한다.
- [x] **Step 4: `./gradlew test --tests '*identityverification.*' --no-daemon --console=plain` → 모든 신규 테스트 GREEN.**
- [x] **Step 5: API/ERD/요구사항 문서 갱신.** 새 키·3SP/활성 스프린트·BE-074 연결·신규 endpoint·미출시를 명시. PM-025 확정 보존 정책은 유지하되 미구현이며, 제공자/TTL·재사용 기간은 미정. 기존 BE-074/INF-004를 완료 처리하지 않는다.
- [x] **Step 6: `./gradlew test --no-daemon --console=plain`, `git diff --check` 실행.** JUnit XML로 실행/실패/오류/skip 집계. 기본 test의 postgres/stt-kafka-e2e/matching-eval 제외를 명시하고 선택 통합 테스트를 실행했다고 주장하지 않는다.
- [x] **Step 7: 검증 문서에 RED/GREEN·전체 결과·테스트 한계를 기록하고 `feat(<키>): 본인확인 차단 조회 계약과 문서 추가` 로컬 커밋.**
- [x] **Step 8: 직접 구현 전체 브랜치의 마지막 독립 리뷰 1회.** 실제 제공자 암호 검증·DB/분산 replay 방지·이름 암호화/파기·거주 신청 연동 미검증을 명시. Important/Critical 수정 시 TDD와 관련/전체 회귀를 재실행한다.
- [x] **Step 9: 신규 Jira에 실제 완료 범위/커밋/검증/남은 관문만 기록하고 사용자에게 결과 전달.** 완료 코드 push/MR/Done/배포는 하지 않는다. 원 BE-074와 INF-004 상태 유지. Jira 검증 댓글 284935, 신규 기능은 여전히 In Progress이며 원격에는 착수 커밋만 있다.

## Self-review

설계의 포트·목업 격리·바인딩·만료/취소/실패/중복·차단 API·문서·완료 경계는 위 두 Task에 대응한다. Review Focus 1~3/5는 Task 1, 4~5는 Task 2의 테스트가 담당한다. 실제 데이터 수집/수명주기와 분산 동시성은 의도적으로 포함하지 않는다. 새 Task 키/최신 develop 기준점은 착수 단계에서 실제 조회값을 기록한다.
