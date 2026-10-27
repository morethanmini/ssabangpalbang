# BM 사진 구현 실행·판단 기록

## 2026-10-27 MR 준비 재검증

- MR !88 생성 직후 develop 6067080에 다른 V74(member_block 인덱스)가 병합됨. 중복 버전 Flyway 실패를 실제 PostgreSQL 테스트에서 재현한 뒤, 본 MR의 아직 미병합·미적용 파일만 V76/V77로 이동. SQL 본문 동일성 확인, 기존 공유 migration/운영 DB 이력 보존.
- 재번호 이후 집중 단위 67/67 + PG 82/82 GREEN. 전역 Be033ErdV7ConstraintPostgresTest 매니페스트 누락 1건 RED를 확인하고 사진 FK/UNIQUE/CHECK의 정적 기대 목록 및 유일한 지연 FK 명세를 추가, 5/5 GREEN. 전체 backend suite 성공으로 확대 해석하지 않음.
- 사용자 완료 코드 push/MR 요청에 따라 origin/develop 0a52dce 통합. 관리자 client.ts의 ApiError.data와 사진 requestBlob/공통 unwrap을 모두 유지하여 단일 충돌 해결.
- 통합 트리에서 backend 집중 단위 67/67 + 실제 PostgreSQL 82/82, 관리자 전체 360/360 + typecheck/build, 앱 전체 174/174 + typecheck 통과.
- 관리자 npm ci 최초 실행은 이 작업의 Vite/esbuild 파일 잠금으로 EPERM. 해당 미리보기 프로세스만 중지한 뒤 같은 명령 재실행 성공. 다른 작업 서버/dirty worktree 보존.
- develop 및 F104 MR refs 2~86 확인: 공유 최대 V73, 본 작업의 V74/V75 충돌 없음. 기존 migration/운영 DB 수정 없음.
- 전체 backend suite 미완주와 실제 Gateway, FE-036 전체 폼, FE-026 상세/네이티브 연동 대기는 해소된 것으로 간주하지 않음.

승인된 직접 구현 + 최종 독립 리뷰 기록. 전체 backend suite의 미완주, 실저장소/전체 폼/FE-026 연결 대기 상태는 검증 보고서와 함께 읽는다. 아래는 보존용 실행 기록이며 현재 운영 상태를 보장하지 않는다.

# SDD ledger — plan: docs/superpowers/plans/2026-10-27-bm-ad-photos.md

## Setup

- Approved: design and implementation plan, direct implementation + final independent review.
- Workspace: reused clean linked worktree fe020-ad-ui; prior branch HEAD was merged into develop. Existing dirty FE-026 worktree untouched.
- Base: latest origin/develop e17b97d. Kickoff 1214445 pushed; Jira S15P31F104-213 actually In Progress, assignee unchanged.
- Docs cherry-picked only: 76e87f1, ec1e7b6.
- Migration: fetched every currently advertised F104 MR head (2..79); all MR and develop maximum V73, new file V74__add_bm_ad_photos.sql. Recheck before handoff.
- Ruling: reused an existing clean isolated worktree instead of creating another — satisfies latest-develop isolation without disturbing FE-026 — cost if wrong: old local-only tooling may need dependency refresh, no user data reset.
- Baseline backend/admin/frontend verification started; no completion claims yet.
- Baseline admin: 8/8 tests, typecheck/build exit 0; existing chunk-size warning only. Frontend advertising 47/47 and typecheck exit 0. Sandbox-only HTTP timeouts disappeared under identical-code escalated run.
- Ruling: backend full baseline worker was stopped by this agent after >5 minutes in repeated Spring classpath scanning (jcmd verified no assertion failure) — focused TDD first, full suite deferred to integration, no baseline pass claimed — cost if wrong: an existing regression might be discovered later, must be reported by name.
- Docker Desktop launched hidden, Linux engine pipe not yet available; PostgreSQL tests remain required and not claimed passing.
- Task 1 RED: javac of the real BmPhotoPolicyTest with existing JUnit/AssertJ/main classpath failed because the new BM API types/constants were absent (task1-red-api.log). Done outside Gradle to avoid concurrent builds while baseline worker ran.
- Task 1 policy GREEN: Gradle BmPhotoPolicyTest passed, task1-policy-green.log. Persistence test is written but not run; no migration/code completion claim.
- Ruling: while PostgreSQL engine is unavailable, work on independent Task 2 image decoding/sanitization tests before completing Task 1 persistence — keeps security-sensitive SQL gated by its real test — cost if wrong: task commits must remain separated and DB completion cannot be claimed.

## Pre-flight interfaces

- Tasks 1→2/3/4: TargetRef/TargetStamp and collection/asset/revision/operation ownership; consistent types, no conflict.
- Tasks 2→3/4/5: READY is server-verified immutable derivative, not upload success; use AssetResponse without storage keys.
- Tasks 3→4/5: PhotoSetResponse carries updated target/photo revisions; parent form must replace its version.
- Tasks 4→5: canonical resources presale-campaigns/partners/listings, admin cookie+CSRF and authenticated content endpoint; consistent.
- Tasks 1..5→6: app photo DTO excludes private evidence/storage fields. App feed remains disabled.
- Ruling: Task 6 FE-026 ListingDetailScene is not on latest develop; implement common gallery/card now, do not copy its dirty branch. Listing-detail-specific integration remains explicit dependency — preserves approved FE-026 edits — cost if wrong: later small integration patch is required after FE-026 merges.

## Task state

- Task 1: complete; BASE ec1e7b69fb8c504bf180bdd471652696efe875fb; policy 5/5, PostgreSQL 3/3.
- Task 2: complete, local unit/real PostgreSQL; no deployed Gateway E2E claim.
- Task 3: complete; real PostgreSQL 13/13 and legacy administrator/campaign/partner/listing regressions passed.
- Task 4: in_progress; BASE c19eaa6dd35e6bd3e2c471bda5453b58aa825bf5; actual admin-cookie HTTP RED 404 observed before controller existed.
- Task 5: in_progress; BASE c19eaa6; model/API/scope tests RED missing modules, then 11/11 GREEN. UI SSR RED queued separately.
- Task 6: pending (FE-026-specific integration conditional).
- Task 6: in_progress; BASE 403c88f; app model RED missing module, map-category guard RED accepted LISTING/SERVICE -> GREEN. Actual gallery/card browser 0/1/20, all-failed, target reset and 320px/24px fonts checked with external image I/O fixture only.
  Task 1: complete (commits ec1e7b6..e5ede71, tests: bash -c 'cd backend && ./gradlew test --tests '*BmPhotoPolicyTest' --console=plain && ./gradlew postgresTest --tests '*BmPhotoPersistencePostgresTest' --console=plain' → 5 actionable tasks: 5 up-to-date)
- Ruling: use a feature-local JdbcTemplate repository and immutable row records for upload lifecycle, rather than four JPA repositories with duplicate state methods — existing project uses JDBC and it shares the same transaction manager with BM services — cost if wrong: query mapping errors must be caught by PostgreSQL flow tests.
- Ruling: add new V75 cleanup-intent table and require storage.store's reservation callback before remote derivative PUT — necessary to recover uploaded bytes after late cancellation/lost verify responses; no existing V74/V51/V52 changes — cost if wrong: extra schema and cleanup work, requires migration recheck at handoff.
- Task 2 codec/Gateway GREEN: BmPhotoImageSanitizerTest 12 cases, GatewayBmPhotoStorageTest 5 cases, BmPhotoPolicyTest 5 cases. Source files are not deployment evidence.
- Task 2 flow GREEN: real PostgreSQL BmPhotoUploadServiceTest 7/7, including same-request retry, different body conflict, other-admin pending denial, mid-I/O revocation and cancellation, transient read retry, cleanup retry and referenced-copy protection.
- Expanded Task 2 PostgreSQL flow 10/10: target deletion, lost-store-response recovery, and second completion during the active lease added as characterization of the existing fencing/reservation behavior. No new behavior claimed from those already-green assertions.
- Ruling: Task 3 test lives in admin/integration beside the existing package-private genuine admin/BM fixtures and uses real three BM services/Flyway, not fake target state — avoids duplicating authentication/contract fixtures — cost if wrong: test context takes longer but surfaces real transaction interactions.
- Ruling: legacy H2 fixtures (Flyway disabled) get an empty photo collection table via test-only @Sql; mandatory production review guard never skips checks because upload flag is off or a bean is missing — avoids a fail-open security shortcut — cost if wrong: fixture schema might lag, while PostgreSQL tests remain the authoritative constraints.
- Ruling: reverse audit link is stored in immutable bm_photo_revision via real target_version/details_revision/admin FK and collection's target FK; existing legacy audit payloads are not rewritten — keeps old audit JSON compatible — cost if wrong: history UI must join by target version rather than expect new fields inside old JSON.
- Task 3 PostgreSQL GREEN: BmPhotoApprovalPostgresTest 13/13 with real three BM services, administrator account/grant checks and Flyway. Covers original approval revocation, actual audit-version joins, legacy-mode opt-in, feature-off guard enforcement, rights checks, ordering/representative/removal, same-content no-op and old request returning current state, foreign/pending/expired assets, rollback on real audit trigger failure, and two-thread review/replacement race (exactly one old-version success).
- Ruling: manifest/policy integration uses the single real PostgreSQL approval suite rather than a separate mock-only ManifestServiceTest — proves transaction effects rather than mock calls — cost if wrong: slower focused run, includes the exact behaviors specified by both planned test names.
- Task 4 initial implementation: 5/6 HTTP scenarios GREEN; signed-PUT retention case correctly RED (expected 503, actual 200).
- Ruling: reject a signed client PUT grant expiring after the asset's 24h retention deadline — prevents recreating temporary objects after cleanup; same existing retention, not a new business policy — cost if wrong: provider must issue a shorter grant instead of an otherwise usable long one. HTTP regression test written before the fix.
- Ruling: lifecycle/cleanup tests share BmPhotoUploadServiceTest's real PostgreSQL fixture instead of separate fake-only BmPhotoCleanupTest — tests real data and retains explicit cleanup assertions — cost if wrong: focused test command must include postgresTest, not only default test.
- Ruling: HTTP contract tests are consolidated into AdminBmPhotoHttpPostgresTest using actual BE-071 cookies, CSRF, account/grant state and Flyway instead of an extra H2/mock-only AdminBmPhotoHttpTest — avoids weaker duplicate authentication fixtures — cost if wrong: slower Docker-dependent focused run, keep BE-071 unit regressions too.
- Task 4 all-photo PostgreSQL GREEN: 32/32 across HTTP 6, upload lifecycle 10, approval 13, persistence 3; Docker engine 29.8.0. No production/Gateway E2E claim.
- Ruling: reject same-origin signed PUT URLs on the web client in addition to HTTPS/header checks — withCredentials=false omits cross-origin cookies but does not omit same-origin cookies — cost if wrong: provider must use a distinct storage origin.
- Ruling: component tests use .test.ts + React SSR with real Ant Design/TanStack Query because the existing Vitest include excludes .test.tsx and no DOM runtime is installed — keep automated model/contract tests and actual browser interaction checks — cost if wrong: async DOM behavior relies on browser evidence rather than a jsdom test suite.
- Task 5 browser GREEN: genuine component with DEV adapter, 3 selected files produce exactly 3 READY rows; keyboard reorder/cover/evidence/apply produces parent version 2; first-file failure produces only 2 new rows, retry succeeds; target B has zero A photos.
- Ruling: narrowly fix existing admin fixed-sidebar layout at <=767px after browser RED showed viewport 390/document 511/content 135px — hide desktop sidebar, expose same permission-filtered menu in a Drawer, retain desktop appearance — cost if wrong: common layout responsive behavior changes; browser-check menu access and width after the fix.
- Task 5 narrow browser GREEN: viewport 390, document 375/content 375 after sidebar fix; Drawer opens the same permission-filtered menu. Closed-editor queue test RED false-aborted -> GREEN 3/3, no late new operation after unmount.
- Ruling: second full backend attempt was stopped after >13 minutes; jcmd identifies JacksonAutoConfiguration JsonMixinModuleEntries scanning the filesystem/classpath (no assertion failure). Scoped BM/PostgreSQL suites are the reliable local evidence, full-suite success remains unverified — cost if wrong: an unrelated full-suite regression can remain undiscovered, must be visible in handoff.
- Ruling: Task 6 final command uses focused backend suites after the full test command was attempted and could not finish; full postgresTest was not reached by that compound run, while scoped real PostgreSQL was separately green — does not misrepresent an environment-blocked full suite — cost if wrong: full-project regression verification remains a handoff prerequisite, not a pass.
- Ruling: app preview uses an isolated scratch browser harness, with only external image I/O remapped to a local checked-in layout fixture; no fake HTTPS host or gallery fixture is added to the product's existing AdPreviewExperience — preserves the actual app's data sources and no-public-feed boundary — cost if wrong: preview harness is not shipped and must be recreated for later UI checks.
- Task 6 verification: backend focused units 67/67, expanded PostgreSQL 60/60, admin 23/23, app full 161/161 (advertising 53/53), TypeScript and changed-file ESLint green. Latest develop e17b97d and MR refs through 82 still max V73; own V74/V75 have no current collision. Gateway/deployed E2E, FE-036 full forms and FE-026-specific detail integration remain incomplete.
- Final independent reviewer: bm_photos_final_review, read-only range e17b97d..bfa2169. No Critical/Minor findings. Important 1: lost COMPLETE response/expired grant retry repeats PREPARE and cannot recover. Important 2: wrong-size temporary object blocks cleanup before deletion and can starve later candidates. Both verified against source, accepted into one fix pass.
- Ruling: extract the actual upload pipeline into runPhotoUpload and call it from useBmPhotos, testing that production executor with external I/O fakes instead of adding a DOM test dependency — isolates retry state without duplicating the hook's algorithm in tests — cost if wrong: hook orchestration still needs browser verification and SSR/model tests, not a full DOM test runner.
- Ruling: delete known expired temporary keys before recovering their final verify mapping; unknown final resolution still fails/retries and never marks final_deleted_at — fixes wrong-size cleanup and requires the Gateway's idempotent mapping to outlive temporary deletion — cost if wrong: real storage adapter cannot be enabled until INF-008 proves this stronger explicit contract.
- Final: Ruling: deployed Gateway behavior set aside by reviewer — feature remains disabled/503 and must pass real non-production E2E before enabling — cost if wrong: rollout waits on INF-008; local fixtures are not operational proof.
- Final: Ruling: FE-036 full-form/parent-body integration set aside — only reusable photo module and new-version callback are in approved scope — cost if wrong: separate full-form integration remains required; do not mark FE-036 Done.
- Final: Ruling: absent FE-026 detail back button and native font enlargement set aside — preserve dirty FE-026 tree, browser common-gallery check is not native/detail E2E — cost if wrong: that integration and device validation remain follow-up prerequisites.
- Final: Ruling: public ads/inquiries/billing and long-term retention set aside — explicitly outside scope and unresolved policies remain unconfirmed — cost if wrong: no commercial/public rollout can be claimed from this module.
- Final: Ruling: full backend regression success set aside — recorded interrupted runs are not passes; focused suites only support scoped claims — cost if wrong: undiscovered full-project regression remains possible, requires later complete run.
- Final: minor (deferred): none reported by independent reviewer.
- Final: fixed lost COMPLETE response / grant retry — runPhotoUpload 5 behavioral tests RED→GREEN; expired-prepare API marker RED→GREEN; additional lost-PREPARE-expired recovery characterization green; admin full suite 30/30 and build/typecheck green. Hook calls the tested production executor.
- Final: fixed wrong-size TTL cleanup / unknown-final completion — two real PostgreSQL tests RED→GREEN; expanded photo/campaign/listing/partner PG suite 82/82, no failures/errors. New temporary-delete-before-verify contract is explicit and actual Gateway remains unverified/disabled.
- Final verification after fixes: focused backend unit regression 67/67 (BUILD SUCCESSFUL, 2m23s), PostgreSQL 82/82, administrator 30/30 + build/typecheck, unchanged app full 161/161 + typecheck/changed ESLint. No second reviewer dispatched. No full backend success claimed.
- Final: minor (deferred): existing administrator production bundle >500kB warning; no code-splitting scope added to the photo task.
- Preview/evidence preservation: scratch browser harness copied to materials tmp/bm-photo-gallery-preview-20261027 and own port 4331 server restarted from that directory; admin preview remains port 4327. Whole plan scratch will be moved to a named evidence folder after ledger is archived, not discarded.
  Task 2: complete (commits ec1e7b6..6739dd9, tests: bash -c 'cd backend && ./gradlew test --tests '*BmPhoto*Test' --tests '*MediaGatewayClientTest' --tests '*MediaGatewayConfigurationTest' --console=plain && ./gradlew postgresTest --tests '*BmPhoto*Test' --console=plain' → 5 actionable tasks: 1 executed, 4 up-to-date)
  Task 3: complete (commits 6739dd9..c19eaa6, tests: bash -c 'cd backend && ./gradlew test --tests '*PresaleCampaignServiceTest' --tests '*AdminPresaleCampaignHttpTest' --tests '*PartnerAdminHttpTest' --tests '*ListingAdminHttpTest' --tests '*BmAdminSessionIntegrationTest' --console=plain && ./gradlew postgresTest --tests '*BmPhotoApprovalPostgresTest' --console=plain' → 5 actionable tasks: 5 up-to-date)
  Task 4: complete (commits c19eaa6..97daf1e, tests: bash -c 'cd backend && export JAVA_HOME="/c/Program Files/Java/jdk-17" && ./gradlew test --tests "*BmAdminSessionIntegrationTest" --console=plain && ./gradlew postgresTest --tests "*AdminBmPhotoHttpPostgresTest" --console=plain' → 5 actionable tasks: 1 executed, 4 up-to-date)
  Task 5: complete (commits c19eaa6..403c88f, tests: bash -c 'export PATH="/c/Users/SSAFY/AppData/Local/Programs/nodejs-v22.23.1:$PATH"; cd admin && npm test && npm run typecheck && npm run build' → ✓ built in 20.96s)
  Task 6: complete (commits 403c88f..bfa2169, tests: bash -c 'export PATH="/c/Users/SSAFY/AppData/Local/Programs/nodejs-v22.23.1:$PATH"; cd frontend && npm test && npm run typecheck && npm exec eslint -- src/features/advertising/adPhotos.ts src/features/advertising/useAdPhotos.ts src/features/advertising/AdPhotoGallery.tsx src/features/advertising/SponsoredCard.tsx src/features/advertising/adModel.ts' → > tsc --noEmit)
