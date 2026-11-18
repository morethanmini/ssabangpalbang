# BE-044 Presale Campaign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 관리자 전용 분양/미분양 캠페인 초안·불변 소재 버전·검수·생명주기·감사 API를 만들되 기존 인증 및 외부 노출 차단을 유지한다.

**Architecture:** 기존 Spring Boot/JPA 단일 백엔드에 advertising 도메인을 추가한다. BE-039 업체와 기존 AdminAccessService를 재사용하고, 캠페인 행/리비전/감사는 하나의 트랜잭션으로 저장한다. 새 인증 adapter·광고 피드·운영 배포는 추가하지 않는다.

**Tech Stack:** Java 17, Spring Boot 3.5, JPA/Hibernate, PostgreSQL/Flyway, JUnit 5, MockMvc, Testcontainers.

**Spec:** `docs/superpowers/specs/2026-10-23-be044-presale-campaign-design.md`

## Global Constraints

- Jira S15P31F104-176 / BE-044, 기존 담당자·5SP·S02 유지. 작업 브랜치 `codex/S15P31F104-176-presale-campaign`.
- 서비스는 모든 동작에서 기존 AdminAccessService를 호출한다. 운영 verifier 부재 시 403, 임시 인증·ID 매핑·app JWT 우회 금지.
- HTTP 경로 `/api/v1/admin/bm/presale-campaigns`. BE-071 보안 체인을 변경하지 않는다.
- 미정 가격·예산/노출 운영값·승인 책임자·중복/이의제기/보관 기간을 임의 확정하지 않는다.
- 실제 광고 피드와 외부 노출은 비활성. 승인 상태나 내부 적격성을 실제 게시 성공으로 표현하지 않는다.
- 잠금 순서 member → admin_member → business_account → campaign. 상태/자료/감사 저장은 원자적이다.
- DB 운영 접속은 이미 완료한 읽기 전용 Flyway 조회로 한정. 배포·repair·이력 수정·컨테이너 재생성 없음.

## Review Focus

- 소재 편집과 승인 경합: 오래된 revision/version은 409이고 새 소재는 기존 승인으로 노출되지 않음 (Task 2).
- 생성 중복 탭과 삭제 뒤 재시도: 업체·요청 키가 같아도 내용 충돌/삭제를 성공 복원하지 않음 (Task 2).
- 시각/지역 경계: 종료 정각·계약 종료·가짜 서울 코드·NaN/무한 좌표는 허용되지 않음 (Task 1, 3).
- 업체 중지/유형 변경/삭제: 과거 승인 상태가 남아도 현재 업체 상태를 재조회해 적격하지 않음 (Task 2, 3).
- 관리자 세션 미연결·CSRF·가짜 actor: 일반 앱 토큰/본문 ID로 캠페인 저장이나 자료 읽기를 우회하지 못함 (Task 3).

## File Structure and Interfaces

Base: `backend/src/main/java/com/ssafy/ssabangpalbang/advertising/`.

- `domain/{PresaleCampaign,CampaignRevision,CampaignAuditLog,CampaignStatus,CampaignType,CampaignPlacement}.java`:
  영속 상태/불변 리비전/감사. 상태 DRAFT/PENDING_REVIEW/APPROVED/SUSPENDED/EXPIRED,
  유형 PRESALE/UNSOLD, 배치 MAP/LIST/DETAIL.
- `dto/CampaignDetails.java`: 광고 자료 record와 내부 Supply/Price/Material/Contract record.
  Price는 원화 정수 최소/최대·기준·기준일·출처, Supply는 전체/잔여 세대수·기준일·출처,
  Material은 소재 참조/사용권 근거, Contract는 참조/버전/시작·종료 시각을 담는다.
  최상위 필드는 type/siteName/address/latitude/longitude/regionCode/placements/title/description/
  landingUrl/publicContact/supply/price/material/contract/startsAt/endsAt/budgetWon이다.
  금액·수량은 음수 금지, 금액은 원화 정수. 외부 정보를 fetch하지 않는다.
- `dto/request/{CampaignCreateRequest,CampaignUpdateRequest,CampaignStatusRequest,CampaignReviewRequest,CampaignDeleteRequest}.java`:
  설계 문서의 본문 계약. review decision은 APPROVE/REQUEST_CHANGES, checks는 계약/사용권/출처/표현 4종.
- `dto/response/{CampaignResponse,CampaignListResponse,CampaignEligibility}.java`:
  현재 details/revision/version/status/생성·수정 시각과 내부 적격성/차단 사유. 외부 노출 플래그는 항상 false.
- `service/CampaignValidation.java`: `validateDraft(CampaignDetails)`, `validateSubmission(CampaignDetails, Instant)`.
  제공값 형식은 초안에서도 검사하며 제출에는 완전성/근거/기간이 필요하다. 자치구 25개 실제 코드를 사용한다.
- `service/CampaignFingerprint.java`: `of(Long businessId, CampaignDetails details): String`.
  정규화한 생성 입력의 안정적인 SHA-256. 공개 배치 집합 정렬로 입력 순서 차이를 제거한다.
- `service/PresaleCampaignService.java`: create(request):CreateResult, list(page,size):CampaignListResponse,
  get(id):CampaignResponse, update(id,request):CampaignResponse, changeStatus(id,request):CampaignResponse,
  review(id,request):CampaignResponse, delete(id,request):void.
- `repository/{PresaleCampaignRepository,CampaignRevisionRepository,CampaignAuditLogRepository}.java`:
  request key/행 잠금, 캠페인 리비전 조회, 감사 저장.
- `controller/AdminPresaleCampaignController.java`, `response/CampaignResponseCode.java`: 기존 ApiResponse 패턴.
- Modify `global/error/ErrorCode.java`: 캠페인 404/삭제·version·리비전·전이·멱등성 409 코드만 추가.
- Create migration `V54__add_presale_campaign.sql` (MR !35의 STT V52 및 BE-039 V53을 피하며 번호는 작성 직전 develop/MR과 재대조).
  관계형 캠페인/리비전/감사 테이블. 리비전 자료는 JSONB 스냅샷이며 FK/유일성/상태·버전 제약은 DB에도 둔다.

### Task 1: Validated revision data and lifecycle model

**Files:** domain/*.java, dto/CampaignDetails.java, dto/response/CampaignEligibility.java,
service/CampaignValidation.java, service/CampaignFingerprint.java.
**Tests:** `advertising/CampaignValidationTest.java`, `advertising/CampaignLifecycleTest.java`.
**Consumes:** BusinessType/BusinessStatus, server Clock/Instant. **Produces:** immutable normalized details,
validated submission, campaign state transitions/revision invalidation and time-bound eligibility.

- [ ] Write `draftAllowsIncompleteButRejectsMalformedProvidedFields`: empty optional values allowed; negative price,
  min>max, invalid URL/port/userinfo, invalid Seoul code 11999, NaN/infinite/invalid coordinate rejected.
- [ ] Write `submissionRequiresEvidenceAndValidContractWindow`: incomplete data and UNSOLD availableUnits=0 rejected;
  valid manual evidence + advertised interval inside contract window accepted. Future source date rejected.
- [ ] Write lifecycle tests: DRAFT→review→approval; approval requires matching current revision;
  editing an approved campaign creates revision 2, clears approval, returns DRAFT; pause/expire cannot jump to approval.
- [ ] Run `gradlew.bat test --tests '*CampaignValidationTest' --tests '*CampaignLifecycleTest' --console=plain`.
  Observe expected missing behavior RED, not a test typo.
- [ ] Implement normalization, explicit Seoul code membership, URI syntax checks without remote fetch,
  phase-dependent validation and lifecycle state changes. Use server now; local dates interpreted Asia/Seoul.
- [ ] Add Clock-boundary assertions: start-1µs scheduled, start eligible-internal, end expired; external display false in all cases.
- [ ] Re-run the same tests to GREEN; commit only the task's tested model/validation files.

### Task 2: Transactional campaign API service and schema

**Files:** migration, repositories, service/PresaleCampaignService.java, request/response DTOs, ErrorCode.java.
**Tests:** `advertising/PresaleCampaignServiceTest.java`, `advertising/PresaleCampaignPostgresTest.java`.
**Consumes:** Task 1 interfaces, AdminAccessService.requireActiveAdmin(), locked managed BusinessPartner.
**Produces:** service methods above, database-backed request idempotency/revisions/audit and current eligibility.

- [ ] Write service tests for same request replay/current data, changed businessId/body 409, stale version/revision 409,
  deleted replay 409, missing/soft-deleted entity 404, non-advertiser type refusal and inactive business approval refusal.
- [ ] Write PostgreSQL tests for request-key uniqueness, audit FK/required reason, failing audit rolling back
  campaign+revision+status, concurrent create yielding 1 campaign/1 CREATE audit, competing update/review only 1 winner.
- [ ] Run targeted tests and observe RED before implementing repositories/schema/service.
- [ ] Add schema with unique (created_by_member_id, client_request_id), unique (campaign_id, revision), FK business/member,
  nonnegative rowVersion/positive revision, approvedRevision<=currentRevision, valid states and deletion actor pairing.
  JSONB details have no default approval/contract evidence. Do not change existing BE-071/STT migrations.
- [ ] Implement locked order and stable fingerprint; store all supplied details in immutable revision, not mutable payload fields.
  Save+flush before returning version. All mutations including CREATE and soft-delete add audit in same transaction.
- [ ] Re-read current business on detail/list/eligibility. Use explicit publicContact; never return internal business contact data.
  No public feed, remote network delivery or billing side effects.
- [ ] Run unit tests and `gradlew.bat postgresTest --tests '*PresaleCampaignPostgresTest' --console=plain` to GREEN.
  Commit tested persistence/service files and migration.

### Task 3: HTTP boundary, fail-closed verification and team docs

**Files:** controller/AdminPresaleCampaignController.java, response/CampaignResponseCode.java,
`docs/API.md`, `docs/ERD.md`, `docs/requirements/BE-044.md`, `docs/contracts/ADVERTISING_UI_CONTRACT.md`,
`docs/review/BE-044_VERIFICATION.md`.
**Tests:** `advertising/AdminPresaleCampaignHttpTest.java`, `advertising/CampaignSessionGateTest.java`.
**Consumes:** Task 2 service. **Produces:** seven specified admin operations with exact ApiResponse/HTTP contracts.

- [ ] Write HTTP tests for valid CRUD/review and invalid UUID/null/body, negative ids/page, size 101/offset overflow,
  stale version/invalid review, deleted reads, and response not containing internal business contact/evidence secrets.
- [ ] Write session gate test with NO production verifier: GET/POST cannot read/write campaigns. App JWT/custom actor/header
  must not satisfy the current service guard. Keep mock verifier only in isolated behavior tests.
- [ ] Run tests to RED, implement controller/validation/code mapping with no AdminSecurityConfiguration changes, run to GREEN.
- [ ] Document API examples/error/status/revision/time rules, schema, unresolved policy, dependency on real BE-071 integration,
  and FE-021 feed not connected. Clearly label APPROVED versus actual external display.
- [ ] Run whole `gradlew.bat test --console=plain`, both campaign/business PostgreSQL suites and `git diff --check`.
  Read test XML for exact passed/skipped/failed counts and name any pre-existing failure rather than hiding it.
- [ ] Request one fresh whole-branch code review; address valid Critical/Important findings and repeat affected/full tests.
- [ ] Record actual evidence in review document, finish local commits. Do not mark Jira Done, push completed code, create MR,
  merge or deploy without a subsequent user request under repository instructions.

## Self-review

The three tasks cover details/revision checks, lifecycle/approval, server-time eligibility, data/audit integrity,
all requested admin routes, deliberate authentication/output closure and team documentation. Approval/actor migration,
actual public feed and operational policies remain excluded exactly as the approved design states. Error names and
file responsibilities are isolated from existing domains; no new dependencies or unrelated refactors are planned.
