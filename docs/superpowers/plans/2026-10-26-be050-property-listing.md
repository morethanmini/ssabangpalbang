# BE-050 Property Listing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 관리자 매물 초안·단지 연결·검수·중지·논리 삭제와 안전한 내부 준비 가드 제공.
**Architecture:** broker office/apartment FK와 상세 JSONB, 불변 감사 기반 상세 버전. 기존 관리자 세션과 BM 잠금 재사용, scalar current-state 조회.
**Tech Stack:** Java17/Spring Boot/JPA/PostgreSQL/Flyway/MockMvc/Testcontainers.
**Spec:** docs/superpowers/specs/2026-10-26-be050-property-listing-design.md

## Global Constraints

- 실제 BE-071 BM 세션/현재 권한/CSRF 유지. 앱 토큰 우회·새 계정/역할 없음.
- 서울 단지 기존 ID만 연결. 호가는 ASKING, 공개/문의 false. 미정 상업·만료·법정 검수 정책 확정 금지.
- 신규 V60만 추가(최초 미공개 V59는 develop MR53의59 충돌 확인 후 이동), 기존51/52/57/58/59 SQL/이력 변경·repair·배포 금지.
- 직접 구현 + 마지막 독립 리뷰. 최종 코드 푸시/MR/병합은 별도 요청 범위, 착수 푸시만 기존 지침대로 수행.

## Review Focus

- 다른 관리자와 다른 UUID가 같은 사무소·원본번호를 동시에 만들면 1건만 남고 명확한409.
- 사업자/사무소/단지 변경이 기존 JPA 캐시로 숨겨지지 않으며 승인 버전이 바뀌면 후보 제외.
- 매매/전세/월세의 0·소수 원·혼용 가격과 미래 확인일·사용권 없는 사진은 승인되지 않음.
- 이전 수정/검수/삭제 후에도 과거 상세 버전·근거가 변하지 않고 감사 실패 시 모든 변경 롤백.
- 단지/사무소 필터 페이지의 중복·누락·잘못된 단지 재매핑과 권한 회수 후 쓰기 거부.

### Task 1: 매물 모델·검수·현재 상태 가드

**Files:** Create `backend/src/main/java/com/ssafy/ssabangpalbang/listing/{domain,dto,repository,service}/*.java`; migration `V60__add_property_listing.sql` (initial unpublished59 moved at final develop integration); modify `global/error/ErrorCode.java`. Tests `listing/ListingTestSupport.java`, `listing/PropertyListingPostgresTest.java`.
**Interfaces:** consumes AdminBmAccessService/BusinessPartnerRepository/BrokerOfficeRepository; produces PropertyListingService.create/get/list/update/changeStatus/review/delete/audits/revision, ListingReadinessService.assess(Long), ListingDetails/ListingContent/ListingRequests/ListingResponse/ApartmentIdentity.

- [x] Write real PG failing tests for spec/Review Focus: replay/changed UUID/deleted retry, source duplicate/parallel actors, invalid/incomplete data, versions/approval edit/suspend, historical revision, current DB business/office/apartment changes, audit rollback, filters and Flyway coexistence.
- [x] Run `gradlew.bat postgresTest --tests '*PropertyListingPostgresTest' --console=plain`; Expected: missing feature failure.
- [x] Implement declared interfaces/entities/audit/scalar row queries, V60(initial59) FKs/unique/index/checks. Candidate must include current broker readiness and matching region; no publication.
- [x] Same PG command; Expected: 0failure/0error/0skip, actual Flyway + Hibernate validate. Actual: 14/14 pass after fixing the test-only FcmToken entity scan.
- [x] Commit `feat(S15P31F104-187): implement private property listing management`.

### Task 2: 관리자 HTTP·팀 명세·회귀

**Files:** Create `listing/controller/AdminPropertyListingController.java`, `listing/response/ListingResponseCode.java`; tests `admin/integration/ListingAdminHttpContract.java`, `ListingAdminHttpTest.java`, `ListingAdminHttpPostgresTest.java`; extend BM integration test scans for listing/apartment. Update docs/API.md, docs/ERD.md; add docs/requirements/BE-050.md, docs/review/BE-050_VERIFICATION.md.
**Interfaces:** consumes Task1; publishes `/api/v1/admin/bm/listings` CRUD/status/reviews/audits/revisions and filters per spec. Existing API envelope/status codes.

- [x] Write real-cookie HTTP tests: create201/replay200, negative400/409, full review/edit/history/delete, no appJWT/anonymous/other role/CSRF, grant revocation/no mutation, missing/deleted404, filtered page and future/policy boundaries.
- [x] Run `gradlew.bat test --tests '*ListingAdminHttpTest' --console=plain`; Expected: missing route404 failures. Actual:8 expected404 failures.
- [x] Implement controller/response codes and exact team contracts, policy boundaries and deployment warnings.
- [x] Run HTTP plus old BM tests; Expected: 0failure. Run PostgreSQL listings + existing BM/moderation; Expected: 0failure/0error/0skip. Actual:22 focused HTTP and120 expanded PostgreSQL pass; full suite success with2GB worker, conditional skips reported in verification.
- [x] Commit `feat(S15P31F104-187): expose admin listing API and contracts`.

Final: fresh whole-branch read-only review, one TDD fix pass for significant findings, complete verification record. Preserve branch/worktree and do not deploy or infer unresolved policies.

Final result: fresh independent review Critical0/Important1/Minor1. List snapshot Important fixed with4 actual PostgreSQL RED→GREEN cases; minor invalid JEONSE/monthly price test expansion deferred. New develop3b5f3a6/MR53 integrated, only unpublished listing59 moved to60, API conflict preserved both sections, strict schema manifest refreshed without weakening comparisons. Final integrated PostgreSQL15suites132/132/no skips and full418suites2990passed/37conditional skips/0failure/error. No final code push/MR/production change; worktree retained.
