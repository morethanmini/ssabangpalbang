# BE-046 Partner Management Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 관리자 제휴 프로필·검수/중지·감사·업종/지역 필터와 안전한 내부 후보 가드 제공.
**Architecture:** 기존 사업자 FK + 프로필/지역/감사 모델. 관리자 BM 인증과 행 잠금 재사용, 관계형 필터와 JSONB 자료를 분리한다. 공개·문의는 활성화하지 않는다.
**Tech Stack:** Java17, Spring Boot/JPA, PostgreSQL/Flyway, MockMvc/Testcontainers.
**Spec:** docs/superpowers/specs/2026-10-26-be046-partner-management-design.md

## Global Constraints

- 기존 사업자·관리자 인증 재사용. 일반 앱 JWT/권한 회수/CSRF 누락 차단.
- 서울만 지원. 가격 안내는 확정 견적 아님, 후기 없으면 NONE/0/null.
- 외부 노출·문의 전송 false. 미정 상업/운영 정책 확정·배포·실계정 변경 금지.
- V58 추가, 기존 Flyway 이력·SQL 변경 금지. 최초 미공개 V57은 최신 develop의 신고 V57 유입으로 내용 변경 없이 이동했다.

## Review Focus

- 다른 관리자·UUID가 같은 사업자에 동시 등록해도 1개만 생성되고 명확한 충돌을 반환한다.
- 공통 사업자/업종 변경·중지와 계약 종료가 캐시된 JPA 상태로 무시되지 않는다.
- UNKNOWN 가격은 금액을 보장하지 않으며 출처·기준 없는 금액/사용권 없는 사례는 승인되지 않는다.
- 지역 필터·페이지가 중복/누락 없이 서울 전체 취급과 구 단위 취급을 구분한다.
- 감사 실패가 생성/수정/검수/중지/삭제를 모두 롤백하고 기존 근거를 보존한다.

### Task 1: 제휴 프로필 수명주기·필터·후보 가드

**Files:** Create `backend/src/main/java/com/ssafy/ssabangpalbang/partner/{domain,dto,repository,service}/*.java`, `backend/src/main/resources/db/migration/V58__add_partner_profile.sql`; modify `global/error/ErrorCode.java`; create tests `partner/PartnerTestSupport.java`, `partner/PartnerProfilePostgresTest.java`.

**Interfaces:** consumes AdminBmAccessService/BusinessPartnerRepository; produces PartnerProfileService.create/get/list/update/changeStatus/review/delete/audits and PartnerReadinessService.assess(Long). DTOs PartnerDetails/PartnerContent/PartnerRequests/PartnerProfileResponse.

- [x] Write failing real PostgreSQL tests for all Review Focus cases, UUID replay, obsolete version, negative decisions/re-submission, same-payload save, explicit suspend/expire/delete, source/rights/time bounds, invalid category/region, audit persistence.
- [x] Run `gradlew.bat postgresTest --tests '*PartnerProfilePostgresTest' --console=plain`; expect feature-missing failure.
- [x] Implement above types and V58 with scalar freshness guard, relationship indexes, paged ID filtering/bulk load; retain reasons and snapshots. Original V57 implementation is renamed unchanged at latest-develop integration.
- [x] Same PostgreSQL tests pass with Flyway and DDL validate.
- [x] Commit `feat(S15P31F104-181): 제휴 업체 검수 및 후보 관리`.

### Task 2: 관리자 HTTP·팀 문서·통합 회귀

**Files:** Create `partner/controller/AdminPartnerProfileController.java`, `partner/response/PartnerResponseCode.java`; tests `admin/integration/PartnerAdminHttpContract.java`, `PartnerAdminHttpTest.java`, `PartnerAdminHttpPostgresTest.java`; extend BM integration test scanning. Update docs/API.md, docs/ERD.md; add docs/requirements/BE-046.md and docs/review/BE-046_VERIFICATION.md.

**Interfaces:** consumes Task 1; publishes `/api/v1/admin/bm/partners` CRUD/status/reviews/audits, type/regionCode/page/size filters. Existing API envelope and status codes.

- [x] Write HTTP contract tests: real admin cookie/CSRF, regular app token/other role/revocation denied, create201/replay200, filters, version409, direct ACTIVE409, invalid400, deleted404, audit-only history retained.
- [x] Run `gradlew.bat test --tests '*PartnerAdminHttpTest' --console=plain`; expect missing routes404.
- [x] Implement controllers and exact API/ERD/requirements/operational limitations.
- [x] Run focused HTTP and PostgreSQL tests plus existing BM regression, then full `gradlew.bat test`; 0failures and conditional skips reported. Default512MB exhausted heap; a temporary2GB init script rerun passed (2,958pass/37skip/0failure), without changing repository build settings. See verification record.
- [x] Commit `feat(S15P31F104-181): 관리자 제휴 API 및 문서`.

Final: fresh independent whole-branch review, one TDD fix pass for significant findings, no final code push/MR/deployment without request.

Completed: independent review Critical0/Important0/Minor0, PostgreSQL BM74/74, full default-tag suite2,958passed/37conditional skips. Task2 feature commit preceded the final cross-module suite; only this plan and the verification record changed afterward. CI default heap remains a separate follow-up. Branch/worktree preserved.

Latest-develop handoff: merged develop31eb0e6 (MR48 applied-history restoration and content-reportV57). Unpublished partnerV57 renamed byte-identically toV58 after duplicate57 RED. Existing51/52/57 SQL untouched, API conflict keeps both sections. Integrated PostgreSQL BM+content-report83/83 and new whole-branch review Critical0/Important0/Minor0. Full-suite result and handoff evidence are recorded in docs/review/BE-046_VERIFICATION.md before push/MR; no develop merge or deployment is authorized.
