# BM Inquiry Foundation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 개인정보를 접수하지 않는 BM 문의 동의·수동 전달 상태 규칙과 항상 비활성인 앱 capability 계약을 구현한다.

**Architecture:** 새 inquiry 패키지의 순수 불변 모델이 동의 맥락과 상태 전이를 검증한다. Spring 조회 API는 고정된 DISABLED 응답만 제공하며 기존 앱 JWT 체인을 그대로 사용한다. DB·전송·관리자 처리 API는 후속 업무로 남긴다.

**Tech Stack:** Java 17, Spring Boot 3.5.16, JUnit 5, AssertJ, MockMvc, 기존 Gradle 의존성.

**Spec:** `docs/superpowers/specs/2026-10-28-bm-inquiry-foundation-design.md`

## Global Constraints

- 이번 분리 Task는 **개인정보 없는 순수 상태 모델 + 항상 차단된 앱용 capability 조회 계약**이다.
- Java 17 / Spring Boot 3.5.16, 기존 테스트 도구만 사용. 신규 의존성 없음.
- 실제 문의 접수·전달·과금, 관리자 화면, SMS·본인인증은 구현하지 않는다.
- 앱 JWT 인증 필수. public 경로 추가 금지. 관리자 쿠키만으로 앱 JWT를 대체하지 않는다.
- DB 스키마·Flyway·운영 설정은 변경하지 않는다.
- BE-040의 담당자·8SP·스프린트·미완료 상태는 변경하지 않는다. 부분 MR은 신규 분리 Task 키만 완료 대상으로 사용한다.
- 구현 전 신규 Jira Task 생성/연결·담당/SP/활성 스프린트 설정·정확한 키 브랜치·착수 커밋/푸시·In Progress 확인을 완료한다.
- 개발 방식은 기존 합의인 직접 구현 + 마지막 독립 리뷰를 유지한다. 완료 코드 푸시·MR 생성·병합·배포는 별도 요청 범위를 따른다.

## Review Focus

1. 미전달 문의가 정확히 접수 후 30일이면 expire 실행 전에도 연락 확인·전달을 할 수 없어야 한다.
2. 확인 실패 후 재확인은 가능하지만, 확인 성공이 전달·업체 수락·청구로 둔갑하면 안 된다.
3. 전달 뒤 취소·철회해도 선택 업체와 전달 시각은 남아야 하며 삭제 완료를 가장하면 안 된다.
4. 인증 누락/관리자 쿠키만 있는 요청과 활성화 쿼리로 capability를 우회할 수 없어야 한다.
5. 미래 동의 시각·과거 전이 시각·잘못된 업체/버전은 거부하고 입력 원문을 오류에 포함하지 않아야 한다.

---

## 착수 전

- [x] 설계·이 계획의 범위를 사용자에게 승인받는다.
- [x] F104에 동일 분리 업무가 이미 있는지 다시 확인한다. 없다면 `[새 BE 코드] BM 문의 동의·수동 중계 상태 계약과 차단 API` Task를 생성한다. 새 BE 코드는 중복 여부를 조회한 후 정한다.
- [x] 담당 박재명, 추천 3SP, 착수 시점의 활성 스프린트로 설정한다. BE-040과 구현 선행 관계, PM-018·BE-016과 관련 관계를 연결한다. 실제 기능 개방에는 BE-016 완료가 필요하지만 이 비수집 기반 Task의 단위 테스트 선행으로 강제하지 않는다.
- [x] 현재 clean linked worktree와 remote를 확인하고 `git fetch origin develop` 후 해당 최신 커밋에서 `codex/<신규 실제 Jira 키>-inquiry-foundation`을 생성한다. 기존 사용자 변경은 섞지 않는다.
- [x] 설계·계획 문서는 승인된 초안으로 보존하되, 코드 착수 표시는 별도의 최초 빈 커밋 `chore(<신규 키>): 작업 시작`과 작업 브랜치 푸시로 남긴다. Jira의 실제 In Progress 전환을 확인한다.

착수 결과: BE-077/S15P31F104-267, 박재명, 3SP, S02(58953). 시작 커밋 `5e2e19e` 푸시와 실제 In Progress 확인 완료.

## File Structure

모든 Java 경로의 기본 루트는 `backend/src/main/java/com/ssafy/ssabangpalbang/`, 테스트는 대응하는 `backend/src/test/java/com/ssafy/ssabangpalbang/`이다.

| 파일 | 책임 |
| --- | --- |
| `inquiry/domain/InquiryKind.java` | 4종 문의 맥락 enum |
| `inquiry/domain/InquiryAgreement.java` | 개인정보 값 없는 수신 업체·동의 버전·종류·시각 |
| `inquiry/domain/ManualInquiryState.java` | 불변 상태와 전이 규칙, 상태 enum 3개를 내부에 둠 |
| `inquiry/dto/InquiryCapabilitiesResponse.java` | 고정 capability 응답 타입 |
| `inquiry/service/InquiryCapabilitiesService.java` | 외부 상태나 설정과 무관하게 비활성 응답 생성 |
| `inquiry/response/InquiryResponseCode.java` | 기존 ResponseCode 구현 |
| `inquiry/controller/InquiryCapabilitiesController.java` | JWT 하위 조회 경로·쿼리 거부·no-store |
| `inquiry/InquiryAgreementTest.java` | 입력 경계 |
| `inquiry/ManualInquiryStateTest.java` | 전이 표 전체 및 시각 경계 |
| `inquiry/InquiryCapabilitiesHttpTest.java` | 실제 앱 인증 체인과 HTTP 계약 |
| `docs/requirements/BM-INQUIRY-FOUNDATION.md` | 신규 Jira 키와 원래 BE-040의 완료 범위 구분 |

## Task 1: 순수 동의·수동 전달 상태 모델

**Files:** 위 3개 domain 파일 + `InquiryAgreementTest.java`, `ManualInquiryStateTest.java`.

**Interfaces:**

- `InquiryKind`: `PRESALE`, `MOVING`, `INTERIOR`, `BROKER_LISTING`.
- `InquiryAgreement(long recipientBusinessId, InquiryKind kind, String consentVersion, Instant consentedAt)` record.
- `ManualInquiryState.received(InquiryAgreement agreement, Instant at): ManualInquiryState`.
- `contactChecked(boolean reachable, Instant at)`, `deliveredTo(long recipientBusinessId, Instant at)`, `cancelled(Instant at)`, `withdrawn(Instant at)`, `expired(Instant at)`은 새 상태를 반환한다. 같은 종료 동작의 반복 요청만 동일 인스턴스를 반환한다.
- Read accessors: `agreement()`, `lifecycle()`, `contactStatus()`, `deliveryStatus()`, `receivedAt()`, `lastChangedAt()`, `deliveredAt()`, `unprocessedExpiresAt()`, `requiresRecipientDeletionFollowUp()`.
- `public static final int UNPROCESSED_MAX_DAYS = 30` is reused by the capability service.
- No persistence, side effects, acceptance/billing state, dependency on Spring or the current user.

- [x] **Step 1: 입력 검증 실패 테스트를 작성한다.**
  - 업체 ID 0/음수, null 종류/버전/시각, 공백 버전, 101자 버전은 `IllegalArgumentException`.
  - 정확히 100자 버전은 허용. 생성 동의 시각 > 접수 시각은 거부.
  - 오류 메시지에 전달한 버전 문자열이 포함되지 않음을 확인한다.
- [x] **Step 2: 상태 규칙 실패 테스트를 작성한다.** 합성 시각 `2026-10-28T00:00:00Z`, 업체 ID 101, 버전 `test-v1`을 사용한다.
  - 최초 ACTIVE/UNVERIFIED/NOT_DELIVERED, 전달 시각 null.
  - 미확인·UNREACHABLE 상태에서는 전달 실패. 실패 후 REACHABLE 재확인 성공.
  - REACHABLE 후 다른 업체 ID 전달 거부, 선택 업체에 전달하면 DELIVERED와 해당 시각 기록.
  - 전달 후 반복 전달 및 연락 상태 변경 거부.
  - 전달 전/후 취소·철회 시 종료 상태, 전달 사실 보존, follow-up은 전달 후 취소/철회일 때만 true.
  - 종료 상태에서 연락 확인/전달/다른 종료 동작 거부; 같은 종료 동작 재요청은 동일 인스턴스 반환.
  - 마지막 전이보다 과거·null 시각은 거부. 같은 시각은 허용.
  - 접수 +30일 -1ns에는 미전달 문의 처리 가능; 정확히 +30일 및 이후에는 expire 호출 전에도 확인·전달 거부.
  - expire는 +30일부터 미전달 ACTIVE만 가능, 전달 완료 자료를 30일 기준으로 만료시키지 않음.
- [x] **Step 3: `./gradlew test --tests '*inquiry.*' --no-daemon --console=plain`을 실행해 새 타입 부재로 실패함을 확인한다.**
- [x] **Step 4: 위 타입과 인터페이스를 구현한다.** 상태 클래스 생성자는 private으로 하고 유효한 팩토리/전이만 노출한다. 입력 오류는 값 없는 `IllegalArgumentException`, 금지 전이는 `IllegalStateException`을 사용한다. 전이 시 이전 불변 객체는 변경하지 않는다.
- [x] **Step 5: 같은 테스트를 재실행해 통과를 확인한다.** 재귀 생성·시간 경계·원본 객체 불변성도 확인한다.
- [x] **Step 6: 신규 Jira 키의 `feat(<키>): 문의 동의·수동 중계 상태 계약 구현` 커밋을 생성한다.** 이 단계에서는 원격 완료 코드 푸시하지 않는다.

## Task 2: 항상 비활성인 앱 capability 계약

**Files:** 위 DTO, service, response, controller 파일 + `InquiryCapabilitiesHttpTest.java`.

**Interfaces:**

- `InquiryCapabilitiesService.disabled(): InquiryCapabilitiesResponse`, 무인자·외부 의존성 없음.
- Response fields: `String availability`, `boolean intakeEnabled`, `boolean deliveryEnabled`, `boolean billingEnabled`, `String deliveryMode`, `String contactCheckMode`, `int unprocessedMaxDays`, `List<String> blockedReasons`.
- `InquiryCapabilitiesController.get(MultiValueMap<String,String> parameters): ResponseEntity<ApiResponse<InquiryCapabilitiesResponse>>`.
- `InquiryResponseCode.INQUIRY_CAPABILITIES_SUCCESS`: code 동일, message `현재 상담 문의 접수는 비활성 상태입니다.`.

- [x] **Step 1: HTTP 실패 테스트를 작성한다.** 제한된 Spring 테스트 설정에 실제 `AuthSecurityConfiguration`·진입점·ObjectMapper·새 controller/service를 사용하고 `JwtTokenProvider`만 모킹한다. 불필요한 JPA/Kafka/Redis 설정은 제외한다.
  - Bearer 누락 및 관리자 쿠키만 있는 GET은 401. 만료/잘못된 Bearer도 401.
  - 유효 Bearer GET은 200, no-store, 설계 JSON의 정확한 고정 값과 두 blockedReasons.
  - `?enabled=true`, `?businessId=101`, 반복 쿼리, 임의 내용 쿼리 모두 400/INVALID_INPUT_VALUE. 입력한 쿼리 값은 응답에 없음.
  - 유효 Bearer로 같은 경로 POST는 405. 문의 접수 경로가 등록되지 않았음을 확인.
- [x] **Step 2: 해당 HTTP 테스트를 실행해 새 조회 경로가 아직 없어서 실패함을 확인한다.**
- [x] **Step 3: DTO/service/응답 코드/controller를 구현한다.** 응답은 설계의 상수만 사용하고 목록은 불변으로 만든다. 쿼리는 `ErrorCode.INVALID_INPUT_VALUE`로 거부하며 controller는 요청 본문을 받지 않는다. 외부 설정이나 administrator 우회 분기를 넣지 않는다.
- [x] **Step 4: `./gradlew test --tests '*inquiry.*' --no-daemon --console=plain`을 실행해 모두 통과함을 확인한다.**
- [x] **Step 5: 신규 키의 `feat(<키>): 문의 capability 차단 조회 계약 추가` 커밋을 생성한다.**

## Task 3: 팀 계약 문서와 최종 검증

**Files:**

- Modify: `docs/API.md`, `docs/ERD.md`.
- Create: `docs/requirements/BM-INQUIRY-FOUNDATION.md`, `docs/review/BM-INQUIRY-FOUNDATION_VERIFICATION.md`.
- Include approved spec/plan, keeping their document status accurate.

**Interfaces:** 문의 capability JSON과 domain 규칙은 앞의 두 Task 정의를 그대로 사용한다. 새 DB 테이블 또는 관리자 쓰기 API가 있다고 문서화하지 않는다.

- [x] **Step 1: API.md에 JWT·정확한 GET 경로·200 차단 응답·400/401/405·no-store·미구현 접수 범위를 기록한다.** 프런트는 capability를 성공적인 문의 접수로 해석하지 않고 기존 문의 버튼 비활성을 유지한다.
- [x] **Step 2: ERD.md에 이번 DB 변경 없음과 후속 문의/동의/원본·증빙 분리 저장 설계가 아직 미구현임을 명시한다.** 미래 테이블을 현재 ERD의 구현 테이블로 추가하지 않는다.
- [x] **Step 3: 신규 요구사항 문서에 실제 Jira 키, BE-040 관계, 합의/미정 정책, 인수 조건, 제외 범위, 후속 BE-016 계약을 기록한다.** 신규 Task 완료가 BE-040 전체 완료가 아님을 강조한다.
- [x] **Step 4: `./gradlew test --no-daemon --console=plain` 전체 기본 테스트와 `git diff --check`를 실행한다.** 기본 태스크에서 제외된 PostgreSQL/Kafka 선택 테스트는 실행했다고 주장하지 않는다. 이번 DB 변경이 없으므로 신규 PostgreSQL 통합 테스트를 발명하지 않는다.
- [x] **Step 5: 검증 문서에 실제 명령·결과·코드 기준·잔여 조건을 기록하고 diff를 확인한다.** 기존 광고 피드, frontend, 인증 public matcher, Flyway, 운영 설정 변경이 없어야 한다.
- [x] **Step 6: 마지막 독립 코드 리뷰를 받고 발견 사항을 수정·재검증한다.** 구현자는 직접 구현하며 중간 구현 subagent를 추가하지 않는다.
- [x] **Step 7: 문서 및 수정 커밋을 신규 키로 남기고 로컬 결과를 사용자에게 전달한다.** 실제 문의 수집/전달·가격 정책 확정·운영 배포·BE-040 Done 처리는 하지 않는다.

실행 결과: 신규 42 cases 및 전체 3,495 cases(실패/오류 0, 조건부 건너뜀 37), 독립 리뷰 지적 없음. 구현 완료 코드는 로컬 커밋으로 보관하며 완료 푸시·MR·운영 배포는 별도 요청을 따른다.

## Self-Review

- Spec coverage: 범위 4.1/4.2는 Task 1, 4.3은 Task 2, 후속·보안·문서·완료 경계는 Task 3 및 Global Constraints에 연결했다.
- Interfaces: 수신 업체는 agreement의 양수 long 하나, 모든 시각은 Instant, 30일 상수는 상태 모델 소유로 통일했다.
- Review Focus: 1/2/3/5는 Task 1, 4 및 쿼리 원문 미반영은 Task 2의 테스트에 연결했다.
- Non-goals: 저장·삭제 배치·영속 멱등성·업체 수락·과금은 미구현으로 명시했고 실제 완료라고 표시할 경로를 두지 않았다.
- Execution approval: 2026-10-28 사용자 승인으로 신규 분리 Task를 생성하고 실제 In Progress 확인 후 구현했다. 원래 BE-040의 전체 완료 처리는 하지 않는다.
