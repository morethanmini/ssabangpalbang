# PortOne V2 Test Lookup Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** BE-074의 테스트 채널 전용 서버 조회 어댑터를 구현하고 기존 비활성 HTTP 계약을 유지한다.

**Architecture:** 기존 IdentityVerificationProvider/Attempt 계약에 제한된 RestClient 구현을 추가한다. 운영 bean·실명 저장·인증 완료 API와 분리한다.

**Tech Stack:** Java17, Spring Boot3.5 RestClient, Jackson, JUnit5, MockRestServiceServer, JDK HttpServer.

**Spec:** `docs/superpowers/specs/2026-11-05-portone-test-lookup-design.md`

## Global Constraints

- Jira217/5SP/담당/스프린트 유지. 원격 시작 커밋 f2e26252 및 In Progress 재사용. 최신 develop14242ce2를 정상 merge한65581af2 기준, unrelated dirty worktree 보존.
- TEST only / PORTONE_V2_TEST. 실제 key/store/channel 값은 Git에 없음. 운영 인증·거주 배지·HTTP/DB/Flyway 변경 없음.
- 고정 HTTPS GET, redirect 금지, connect3초/read5초, 자동 재시도 없음, 최대64KiB JSON.
- id/version/channel type/key/provider 모두 검증. 실패의 본문·cause·인증값 로그 금지.

## Review Focus

- JSON duplicate/trailing/non-object 입력은 가짜 성공을 만들지 않는다.
- 고정 origin의 redirect로 Authorization이 다른 서버에 전달되지 않는다.
- 채널 key/version이 누락된 실제 optional 응답은 안전하게 거부한다.
- 64KiB 상한과 content-type의 비정상 조합은 성공하지 않는다.
- 외부 VERIFIED와 내부 Attempt의 회원/시간/중복 조건을 혼동하지 않는다.

### Task 1: 테스트 전용 제공자 어댑터·방어 회귀·문서

**Files:**
- Create `backend/src/main/java/com/ssafy/ssabangpalbang/identityverification/portone/PortOneTestIdentityVerificationProvider.java`.
- Test `backend/src/test/java/com/ssafy/ssabangpalbang/identityverification/portone/PortOneTestIdentityVerificationProviderTest.java`.
- Update `docs/requirements/BE-074.md`, `docs/review/BE-074_VERIFICATION.md`, `docs/API.md`.

**Interfaces:**
- Consumes existing `IdentityVerificationProvider.LookupResult`, `.ProviderStatus`, `IdentityVerificationAttempt.pending(...).verify(...)`.
- Produces constructor `(String storeId, String channelKey, String apiSecret)`, package-private builder overload for transport-boundary tests, `.code()` / `.lookup(String)`.
- Produces package-private `httpBuilder()` used by the normal constructor and actual loopback redirect regression.

- [ ] Run existing identity tests as baseline: `gradlew.bat test --tests '*identityverification*' --no-daemon --console=plain`, expect green.
- [ ] Write tests proving missing provider: READY/VERIFIED/FAILED, exact URL/header/query, wrong id/channel/version, missing timestamps, unsafe refs/config, malformed/oversized JSON, HTTP/timeouts, no sensitive causes, Attempt ownership/expiry/replay and real redirect non-follow. Fixture values are synthetic literals.
- [ ] Run the targeted command and observe expected missing-class compile RED; once the class exists use failing behavior tests for additional changes.
- [ ] Implement only the TEST adapter to satisfy those assertions. Jackson DTO ignores unrelated personal fields; strict duplicates/trailing and bounded read. No bean or application flag.
- [ ] Targeted identity suite green, existing capability/Attempt tests unchanged; execute backend `test` whole suite, inspect failures/skips rather than hiding them.
- [ ] Update API/requirements/review with exact local API probe + automated counts and remaining full-BE-074 conditions; no schema change means no invented ERD/Flyway edit.
- [ ] `git diff --check`, secret scan limited to synthetic/new files, commit code/tests/docs under217. Completed code push/MR are not included in this request.
- [ ] Fresh whole-branch review, one important-fix RED→GREEN pass if needed; final verification and truthful handoff (BE-074 In Progress).
