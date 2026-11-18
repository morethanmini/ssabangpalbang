# BM Ad Photos Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 관리자에게 세 BM 유형 공통 사진 업로드·대표/순서/삭제 기능을 제공하고 앱에 같은 사진 계약을 표시하는 재사용 모듈을 만든다.

**Architecture:** 회원 미디어와 별개인 BM 자산·불변 사진 revision을 관리한다. 짧은 DB 예약/확정 트랜잭션 사이에서 Gateway I/O와 이미지 정제를 수행하며, 유형별 어댑터가 기존 자료 변경·승인 해제·감사를 원자적으로 연결한다. FE-036 전체 CRUD와 운영 광고 공개는 만들지 않는다.

**Tech Stack:** Java 17, Spring Boot 3.5, PostgreSQL/Flyway, JUnit/Testcontainers, Java ImageIO, metadata-extractor 2.19.0, React/Ant Design/TanStack Query/Vitest, React Native/Expo/Node tests.

**Spec:** [승인된 설계](../specs/2026-10-27-bm-ad-photos-design.md). 작업 기준 develop `d234e94`; 실제 착수 시 최신 버전으로 재확인한다.

## Global Constraints

- 광고당 0~20장, JPEG/PNG, 파일당 1~10MiB, 디코딩 최대 24메가픽셀, 사진별 사용권 근거 최대 500자. 기존 회원 미디어 정책은 바꾸지 않는다.
- 초안은 사진 없이 저장 가능. 대표사진은 사진이 있으면 정확히 1장. 최초 비어 있지 않은 목록 적용 시에만 관리 사진 모드로 전환하며 이후 레거시 방식 복귀 금지.
- 관리 사진 모드의 캠페인·매물은 사진 없이 검수 제출/승인 불가, 제휴 사진은 선택. 적용 변경은 DRAFT·승인 해제·자료 revision 증가·감사까지 한 트랜잭션.
- 관리자 쿠키·ACTIVE 계정·현재 BM 권한·쓰기 CSRF 필수. 회원 ID/토큰 대용 금지. 원격 I/O 중 DB 잠금을 유지하지 않는다.
- 미사용 임시 업로드는 준비 후 24시간 정리 대상. 과거 적용 자산·증빙의 임의 영구 삭제 금지. 저장소 미준비는 503.
- 실제 광고/매물 피드 DISABLED 유지. 지도·지도 하단은 분양만, 찜은 광고 없음, 매물/제휴는 단지 상세만. 제거한 확인일·필터·단지 정보 버튼 복원 금지.
- 기존 FE-026 미커밋 변경 보존. 실제 기능 코드 착수 전 정확한 F104 Jira 키 브랜치 → 시작 커밋/푸시 → In Progress 확인. 이미 착수한 업무는 중복 시작 커밋 금지.
- 담당자·SP·스프린트·전체 FE-036 완료 상태를 임의 변경하지 않는다. 코드 완료 푸시/MR/병합·운영 배포는 별도 승인 범위를 따른다.
- 기존/적용된 migration 변경·삭제·repair 금지. 신규 SQL 번호는 최신 develop+열린 MR의 실제 파일 대조 후 정하며, 계획만으로 V74를 예약했다고 간주하지 않는다.

## Review Focus

1. 업로드 검증 도중 권한 회수/대상 삭제/취소: 확정 거부, READY 또는 적용으로 되살리지 않기(Task 2·4).
2. 적용 후 만료 전 같은 PUT URL 재사용: 표시용 사본이 바뀌지 않기(Task 2).
3. 사진 저장과 기존 검수/본문 수정 동시 요청: 기존 version·잠금 순서로 직렬화, 승인 우회 금지(Task 3).
4. 관리자에서 A 광고 업로드 도중 B 광고로 이동: 늦게 온 A 응답이 B에 섞이지 않고 로컬 파일 URL 해제(Task 5).
5. 앱 갤러리에서 빈 목록·만료·전부 실패·크게 설정한 글꼴: 빈 큰 공간·잘못된 카운터·가려진 뒤로 가기 금지(Task 6).

## 착수 전 실행 경계

계획 검토 전 제품 코드를 수정하지 않는다. 이후 직접 구현+마지막 독립 리뷰 방식으로 진행하는 안이다. 이 문서/설계는 문서 커밋만 하며 개발 착수 커밋을 대신하지 않는다.

- [ ] `git remote get-url origin`, `git status --short`, `git worktree list --porcelain`, 앱의 `AGENTS.md`를 재확인하고 기존 FE-026 변경을 건드리지 않을 작업 위치를 확보한다. 현재 자료 저장소를 앱 remote로 착각하지 않는다. 별도 worktree가 필요하면 native 도구를 우선 사용하되 실제 F104 checkout 대상으로 생성되는지 확인한다.
- [ ] 최신 develop과 FE-036(213)·INF-008(239)의 상태/설명을 읽는다. 공통 사진 slice는 기존 FE-036의 일부로 `S15P31F104-213`에 연결하고 `codex/S15P31F104-213-bm-ad-photos` 브랜치를 사용한다. 아래 커밋의 `<key>`는 모두 이 키다. 담당자 변경/전체 이슈 완료 처리는 하지 않는다. 다른 사람이 같은 slice를 이미 착수한 증거가 있으면 변경을 섞지 말고 그 겹침만 확인한다.
- [ ] 최초 개발 착수 시 사용자 지침의 빈 커밋/원격 푸시와 해당 업무 In Progress 확인을 수행한다. 완료/보류 이슈를 재개하지 않는다.
- [ ] baseline: backend `./gradlew test`, admin `npm test`/`npm run typecheck`/`npm run build`, frontend `npm run test:advertising`/`npm run typecheck`. 기존 실패는 증빙하고 원인과 진행 영향을 보고한다. Docker가 준비되면 `./gradlew postgresTest`를 별도 실행하며 같은 작업 트리 Gradle 병렬 실행 금지.
- [ ] migration 번호 선점: 최신 develop과 열려 있는 F104 MR의 migration 경로를 모아 정수 최댓값+1을 계산하고 충돌이 없는지 대조한다. **제품 파일 생성 전에** 그 숫자로 본 계획의 SQL 파일 경로를 확정한다. 계획 시점 develop 최댓값은 V73이지만 열린 MR/운영 적용 여부를 읽지 않았으므로 V74는 확정하지 않았다. 운영 이력이 추가 확인을 요구하면 읽기 전용 확인만 수행한다.

## 파일 구조·공통 타입

새 backend root는 `backend/src/main/java/com/ssafy/ssabangpalbang/bmphoto/`(이하 `B/`), 테스트 root는 `backend/src/test/java/com/ssafy/ssabangpalbang/bmphoto/`(이하 `BT/`)다. 이 축약은 아래 정확한 상대 경로에만 사용한다.

- `domain/BmPhotoTarget.java`: enum `PRESALE_CAMPAIGN`, `PARTNER`, `LISTING`, 외부 경로를 각각 `presale-campaigns`, `partners`, `listings`로 엄격 매핑.
- `domain/BmPhotoCollection.java`, `BmPhotoAsset.java`, `BmPhotoRevision.java`, `BmPhotoRevisionItem.java`, `BmPhotoOperation.java`: 소유권·상태·불변 목록·멱등 예약.
- `repository/BmPhotoCollectionRepository.java`, `BmPhotoAssetRepository.java`, `BmPhotoRevisionRepository.java`, `BmPhotoOperationRepository.java`: FK·잠금·조회/확정. 영구 데이터는 DB, 로컬 디스크는 저장소 대체 금지.
- `dto/BmPhotoRequests.java`, `BmPhotoResponses.java`: 요청 UUID·순서/대표/근거·업로드 및 목록 응답. 공통 `TargetRef(BmPhotoTarget type, long id)`, `TargetStamp(long version, long detailsRevision)`, `PhotoItem(UUID assetId, String rightsEvidence)`를 정의한다.
- `service/BmPhotoPolicy.java`, `BmPhotoTransactions.java`, `BmPhotoUploadService.java`, `BmPhotoManifestService.java`, `BmPhotoCleanupService.java`: 정책, 짧은 DB 트랜잭션, 원격 업로드 흐름, 적용, 미사용 정리.
- `integration/BmPhotoTargetAdapter.java`, `CampaignPhotoTargetAdapter.java`, `PartnerPhotoTargetAdapter.java`, `ListingPhotoTargetAdapter.java`: 기존 대상 상태/잠금/자료 변경/감사 연결.
- `gateway/BmPhotoStorage.java`, `GatewayBmPhotoStorage.java`, `BmPhotoGatewayProperties.java`, `SafeStorageHttpClient.java`; `image/BmPhotoImageSanitizer.java`: 내부 Gateway·검증된 사본·엄격한 URL 경계.
- `controller/AdminBmPhotoController.java`: 관리자 API만, 새 일반 앱 조회 API 없음.
- `admin/src/features/bm/photos/`: `types.ts`, `photoDraft.ts`, `api.ts`, `useBmPhotos.ts`, `BmPhotoManager.tsx`, `BmPhotoPreviewPage.tsx`, 각각의 `.test.ts`/`.test.tsx`. 기존 `admin/src/api/client.ts`의 오류/인증 경계를 공유한다.
- `frontend/src/features/advertising/adPhotos.ts`, `adPhotos.test.mjs`, `AdPhotoGallery.tsx`: 앱 표시용 데이터/갤러리. FE-026의 기존 모델/상세 연동은 아래 Task 6 의존성을 지킨다.

## Task 1: 사진 컬렉션·정책·불변 revision 저장

**Files:** 위 `B/domain/`, `B/repository/`, `B/dto/`, `B/service/BmPhotoPolicy.java`; `BT/BmPhotoPolicyTest.java`, `BT/BmPhotoPersistencePostgresTest.java`; 신규 `backend/src/main/resources/db/migration/V76__add_bm_ad_photos.sql`, `V77__add_bm_photo_cleanup_intent.sql`(착수 시 V74/V75였으나 MR 준비 중 develop 6067080에 다른 V74가 병합되어 본 작업 미적용 파일만 재번호 부여. 기존 공유 migration은 보존).

**Interfaces:** `BmPhotoPolicy.validateUpload(String contentType, long sizeBytes): void`; `validateManifest(List<PhotoItem> items, UUID representativeAssetId): void`; `TargetRef`, `TargetStamp`, 요청/응답 record. `BmPhotoCollection`은 nullable campaign_id/partner_id/listing_id 중 정확히 하나만 가지며 각 실제 테이블 FK·대상별 UNIQUE 제약을 갖는다. 자산은 collection과 업로드 관리자 FK를 갖고, revision 항목은 revision/collection/asset의 복합 FK와 순서·자산 UNIQUE로 교차 연결을 차단한다. collection 현재 revision은 최초 적용 전 없으며 응답의 photoRevision=0으로 표시한다. 멱등 키는 관리자+대상+동작+UUID, 본문 fingerprint를 포함한다.

- [ ] **RED 작성:** `uploadBounds`, `manifestBounds`, `foreignTargetAssetRejected`, `revisionCannotBeRewritten`, `requestIdDifferentBodyConflicts` 테스트. 핵심 assertion: `20`개 통과/`21`개 거부, `10*1024*1024` 통과/`+1` 거부, `0`바이트 및 WebP 거부, 중복 ID/목록 밖 대표 거부, 다른 collection 자산 FK 실패, 동일 멱등 키의 다른 fingerprint 거부.
- [ ] **RED 확인:** `./gradlew test --tests '*BmPhotoPolicyTest'`; Docker 준비 후 `./gradlew postgresTest --tests '*BmPhotoPersistencePostgresTest'`. 새 타입/동작 부재로 실패하는지 기록한다.
- [ ] **구현:** 상태 `PENDING/VERIFYING/READY/FAILED/EXPIRED/CANCELLED`, 만료·행위자·불변 키/해시를 저장한다. `bm_photo_collection`, `bm_photo_asset`, `bm_photo_revision`, `bm_photo_revision_item`, `bm_photo_operation` 신규 테이블과 제약만 추가한다. 새로운 revision은 삽입만, 과거 row 수정 API 없음. nullable 근거는 초안에 허용하되 최대 500자·제어문자 검증.
- [ ] **GREEN 확인:** 위 두 명령 및 migration 중복 검사. 회원 file_meta/FileUsage 변경이 없고 적용 migration diff가 없음을 확인한다.
- [ ] **커밋:** 신규 모델/SQL/테스트만 `feat(<key>): BM 사진 자산과 불변 목록 저장`.

## Task 2: 실제 바이트 검증·정제·멱등 업로드·미사용 정리

**Files:** `B/gateway/`, `B/image/`, `B/service/BmPhotoTransactions.java`, `BmPhotoUploadService.java`, `BmPhotoCleanupService.java`; `BT/BmPhotoImageSanitizerTest.java`, `BmPhotoUploadServiceTest.java`, `GatewayBmPhotoStorageTest.java`, `BmPhotoCleanupTest.java`; `backend/build.gradle`; 비밀값 없는 설정 예시와 `contracts/bm-ad-image-storage-v1.md` 신규.

**Interfaces:** `BmPhotoStorage.prepare(String type,long bytes): PreparedUpload`; `verify(String uploadKey,String type,long bytes): VerifiedObject`; `read(VerifiedObject,long byteLimit): byte[]`; `store(SanitizedImage image): VerifiedObject`; `delete(String key): void`. 내부 목적은 문자열 `BM_AD_IMAGE`이며 회원 enum 미사용. `BmPhotoImageSanitizer.sanitize(byte[] input,String expectedType): SanitizedImage(bytes,type,width,height,sha256)`; `BmPhotoUploadService.prepare(TargetRef,PrepareRequest): UploadResponse`, `complete(TargetRef,UUID,CompleteRequest): AssetResponse`, `cancel(TargetRef,UUID): void`; cleanup `runOnce(Instant now,int limit): CleanupResult`.

- [ ] **RED 작성:** JPEG/PNG 정상, EXIF/GPS 제거, orientation 2~8, 손상/MIME 위조/24MP 초과/정제 결과 10MiB 초과 거부, 완료 재시도·동시 완료 단일 확정, 검증 도중 권한 회수/대상 삭제/취소 후 READY 방지, 원 PUT 재실행 후 사본 해시 불변, 지원하지 않는 Gateway 503, 만료/삭제 실패 재시도 테스트. `assertThat(outputShaAfterReput).isEqualTo(outputShaBeforeReput)`와 `assertThat(statusAfterRevocation).isNotEqualTo(READY)`를 포함한다.
- [ ] **RED 확인:** `./gradlew test --tests '*BmPhotoImageSanitizerTest' --tests '*BmPhotoUploadServiceTest' --tests '*GatewayBmPhotoStorageTest' --tests '*BmPhotoCleanupTest'`.
- [ ] **구현:** DB 예약→원격 처리→권한/상태 재확정으로 분리한다. complete는 fencing token/lease로 중복 worker의 늦은 확정을 거부한다. Gateway로 원본을 검증한 뒤 제한된 byte[]를 ImageIO로 디코딩하고 metadata-extractor로 orientation만 읽어 적용, 메타데이터 없는 새 JPEG/PNG를 인코딩한다. `store`는 새 업로드→PUT→verify로 별도 불변 키를 확정한다. 원본/취소/미사용 객체만 24시간 후 정리하며 과거 revision 참조가 있으면 삭제하지 않는다. Gateway BM 용도 지원을 가정하지 않는다.
- [ ] **경계 구현:** `ssabangpalbang.bm.photos.enabled=false`, storage host allowlist 비어 있으면 fail closed. 원격 URL은 HTTPS·허용 host·userinfo 없음·리다이렉트 없음·응답 크기 제한, 업로드는 서버가 확인한 method/최소 headers만 사용한다. 쿠키/관리자 CSRF/내부 인증값을 Signed URL 목적지에 전달하지 않는다. 2단계 원격 작업의 키를 작업 row에 기록해 장애 후 고아를 회수한다. URL/토큰을 로그에 넣지 않는다. 회전용 의존성은 [공식 2.19.0 릴리스](https://github.com/drewnoakes/metadata-extractor/releases/tag/2.19.0)를 확인한 `com.drewnoakes:metadata-extractor:2.19.0` 한 개만 추가한다.
- [ ] **GREEN·커밋:** 위 명령 통과 및 회원 Gateway 회귀 `./gradlew test --tests '*MediaGatewayClientTest' --tests '*MediaGatewayConfigurationTest'`; `feat(<key>): BM 사진 업로드 검증과 안전한 사본 처리`. 실제 저장소 E2E는 아직 별도 조건임을 기록한다.

## Task 3: 사진 적용·기존 세 BM 검수/감사 연결

**Files:** `B/integration/`, `B/service/BmPhotoManifestService.java`; 기존 `advertising/service/PresaleCampaignService.java`, `partner/service/PartnerProfileService.java`, `listing/service/PropertyListingService.java` 및 각 도메인 감사/응답 타입; `BT/BmPhotoManifestServiceTest.java`, `BmPhotoApprovalPostgresTest.java`.

**Interfaces:** `BmPhotoTargetAdapter.supports(BmPhotoTarget): boolean`; `lock(TargetRef,Long expectedVersion): TargetStamp`; `markPhotosChanged(TargetRef,TargetStamp,UUID collectionId,long photoRevision,long adminId,String reason): TargetStamp`; `requirePhotoReviewReady(TargetRef): void`. 이 인터페이스는 이미 현재 BM 권한을 잠근 같은 트랜잭션 안에서만 호출한다. `BmPhotoManifestService.get(TargetRef): PhotoSetResponse`; `replace(TargetRef,ReplaceRequest): PhotoSetResponse`. PhotoSetResponse는 targetVersion/detailsRevision/photoRevision/representativeAssetId/items를 가진다.

- [ ] **RED 작성:** 첫 비어 있지 않은 적용만 mode 전환, 전환 전 빈 적용 no-op, 이후 빈 적용도 mode 유지, 준비/완료만으로 승인 유지, 실제 대표·순서·근거·제거 변경은 DRAFT/승인 해제, 동일 요청 재시도 revision 불변, 오래된 target/photo version 409, 다른 대상 READY/미완료 자산 거부, 감사 실패 전체 롤백. 기존 status/review API가 사진 부족/근거 누락을 우회하지 못하는 세 유형 테스트를 포함한다.
- [ ] **RED 확인:** `./gradlew test --tests '*BmPhotoManifestServiceTest'`; `./gradlew postgresTest --tests '*BmPhotoApprovalPostgresTest'`.
- [ ] **구현:** 관리자→BM grant→사업자→필요 시 사무소→대상→collection→asset/operation 순으로 잠근다. 기존 details를 보존한 새 도메인 revision을 만들고 해당 도메인의 기존 편집 의미를 호출한다. 불변 사진 revision과 domain audit를 같은 트랜잭션에 기록하고 감사 데이터에 collection/photoRevision 링크를 추가한다. 과거 감사 JSON의 새 필드는 nullable로 읽는다. 사진만 바꿔도 캠페인 소재 revision이 존재해야 하며 변경되지 않은 details도 새 revision에 보존한다.
- [ ] **GREEN 확인:** 사진 적용↔승인/본문 수정/삭제를 실제 PostgreSQL에서 barrier로 경합시켜 stale 한 쪽의 409·승인 유효성·감사 일관성을 검증한다. 기존 캠페인/제휴/매물 HTTP 계약 테스트도 실행한다. 제휴 사진 선택·캠페인/매물 관리 모드 사진 필수·기존 증빙 검증 유지 확인.
- [ ] **커밋:** `feat(<key>): 광고 사진 변경과 재검수 감사 연결`.

## Task 4: 관리자 API·인증 미리보기·권한 통합

**Files:** `B/controller/AdminBmPhotoController.java`, `B/dto/BmPhotoRequests.java`, `BmPhotoResponses.java`; `backend/src/main/java/com/ssafy/ssabangpalbang/global/error/ErrorCode.java`; `BT/AdminBmPhotoHttpTest.java`, `AdminBmPhotoHttpPostgresTest.java`.

**Interfaces:** 기존 관리자 보안 체인을 사용하는 `/api/v1/admin/bm/{resource}/{targetId}/photos`의 GET/PUT, POST `/uploads`, POST `/uploads/{assetId}/complete`, DELETE `/uploads/{assetId}`, GET `/{assetId}/content`. canonical resource 3개만 허용한다. content는 인증 스트리밍, 업로드만 Signed PUT 응답을 반환한다.

- [ ] **RED 작성:** 실제 admin 쿠키+BM+CSRF 정상, 앱 JWT만/세션 없음 401, 다른 권한·CSRF 누락 403, 교차 대상 자산 404, 오래된 version 409, 초과 413·형식 415·미준비 503. `response.body`에 private key·다운로드 서명 URL·토큰이 없는지 검사한다. content는 안전한 사본 bytes와 `no-store`/`nosniff`, 성공 외 envelope 오류. 권한 회수 후 새 preview 요청 실패를 확인한다.
- [ ] **RED 확인:** `./gradlew test --tests '*AdminBmPhotoHttpTest'`; `./gradlew postgresTest --tests '*AdminBmPhotoHttpPostgresTest'`.
- [ ] **구현:** HTTP는 기존 ApiResponse/예외 매핑을 재사용한다. `BM_PHOTO_INVALID/NOT_FOUND/CONFLICT/TOO_LARGE/UNSUPPORTED/UNAVAILABLE` 오류를 명시적으로 분리한다. JSON DTO에 storage key/원본 다운로드 URL이 직렬화될 수 없게 별도 record로 제한한다. 실제 관리자 세션/권한 재확인 없는 static 파일 라우트·앱 피드 라우트는 만들지 않는다.
- [ ] **GREEN 확인:** 두 명령과 BE-071 보안 회귀. content 응답에 회원 원본·이전 미적용 revision 이미지를 노출하지 않는지 확인한다. 원격 실패가 DB/HTTP 성공으로 바뀌지 않는지 검사한다.
- [ ] **커밋:** `feat(<key>): 관리자 BM 사진 API와 비공개 미리보기`.

## Task 5: 관리자 공통 사진 편집기와 개발 미리보기

**Files:** `admin/src/features/bm/photos/{types.ts,photoDraft.ts,api.ts,useBmPhotos.ts,BmPhotoManager.tsx,BmPhotoPreviewPage.tsx,photoDraft.test.ts,api.test.ts,BmPhotoManager.test.tsx}`; 기존 `admin/src/api/client.ts`, `admin/src/routes.tsx`, `admin/README.md`. 필요한 DOM 테스트 환경 의존성을 설치하기 전 기존 Vitest 환경을 확인하고, 순수 모델/SSR 검증과 실제 브라우저 검증을 우선 사용한다.

**Interfaces:** `BmPhotoManager({target: TargetRef | null,onApplied:(result:PhotoSetResponse)=>void})`; `loadPhotos/preparePhoto/completePhoto/cancelPhoto/replacePhotos` Promise API, AbortSignal 지원. `putBmPhoto(upload:UploadResponse,file:File,{signal,onProgress}):Promise<void>`는 XMLHttpRequest로 개별 진행률/abort를 구현한다. query key `['admin','bm','photos',resource,id]`. `photoDraft.ts`: `addReadyPhoto`, `selectRepresentative`, `movePhoto`, `removePhoto`, `buildReplaceRequest`, 모두 immutable draft 반환. 적용 응답의 새 targetVersion을 부모에 전달한다.

- [ ] **RED 작성:** 최초 대표 선택·정렬 보존·대표 삭제 후 인접 남은 사진 선택·마지막 제거·20장 제한·부분 업로드 실패 사진 미적용·READY만 저장·새 version 전달·401 cache 삭제·409 자동 덮어쓰기 없음. 지연 응답 A→B 전환 테스트에서 `expect(currentDraft.target).toEqual(B)` 및 A의 사진/파일 URL이 남지 않는지 검증한다.
- [ ] **RED 확인:** admin `npm test -- src/features/bm/photos`; 컴포넌트가 없는 상태의 실패를 기록한다. 실제 브라우저 미리보기에서도 저장 전 기존 목록이 유지되는 검증을 준비한다.
- [ ] **구현:** Ant Design 기존 폼·토큰을 재사용한 업로드/진행률/미리보기/대표/이동 버튼/근거 입력/삭제/사진 적용/취소. 미저장 target는 안내, 처리 중 중복 적용 차단. 업로드 PUT은 제한된 외부 요청 헬퍼에 credentials omit 및 필요한 서명 헤더만 적용한다. 대상 변경/세션 만료/언마운트 시 abort·object URL 해제. 신규 미리보기 경로는 `import.meta.env.DEV`에서만 등록하고 기존 BM placeholder를 대체하지 않는다.
- [ ] **GREEN 확인:** admin `npm test`, `npm run typecheck`, `npm run build`. 실제 브라우저에서 키보드 순서 변경·부분 실패·세션 만료·좁은 화면을 확인하고 예시 데이터임을 표시한다. 운영 production bundle에는 미리보기 경로/가짜 로그인 우회가 없어야 한다.
- [ ] **커밋:** `feat(<key>): 관리자 공통 광고 사진 편집기`. FE-036 실제 폼에 끼우는 props·targetVersion 갱신 예제를 README에 남긴다. 전체 폼 연결 완료로 표시하지 않는다.

## Task 6: 앱 대표사진·상세 갤러리와 인수 문서

**Files:** `frontend/src/features/advertising/adPhotos.ts`, `adPhotos.test.mjs`, `AdPhotoGallery.tsx`, 기존 `SponsoredCard.tsx`, `adModel.ts`, `AdPreviewExperience.tsx`; FE-026 반영 후 `ListingDetailScene.tsx`, `listingModel.ts`, `listingModel.test.mjs`; `frontend/package.json`; `docs/API.md`, `docs/ERD.md`, `docs/requirements/BM-PHOTOS.md`(기술 추가사항, 신규 Jira 코드를 임의 부여하지 않음), `docs/review/BM-PHOTOS_VERIFICATION.md`.

**Interfaces:** `AdPhoto {id:string;url:string;expiresAt?:string}`, `normalizeAdPhotos(input:unknown,nowMs:number):readonly AdPhoto[]`, `AdPhotoGallery({photos,representativeId,accessibilityLabel})`; 기존 imageUri는 호환 fallback만, normalized 대표사진이 있으면 우선한다. 새 public endpoint/실데이터 source는 추가하지 않는다.

**FE-026 의존성:** 현재 미커밋 ListingDetailScene/모델 수정은 별도 보존한다. 최신 develop에 아직 없다면 갤러리/공통 카드만 독립 구현하고 FE-026 연결을 미완료로 기록한다. FE-026을 무단 푸시/병합하거나 전체 dirty diff를 복사하지 않는다. 승인된 FE-026 변경이 통합된 뒤 이 작업의 명시적 patch만 적용한다.

- [ ] **RED 작성:** HTTPS·userinfo 없음·URL 안전성·만료·중복/20장 정규화, 대표 시작 인덱스/이전·다음 경계/대상 변경 index 초기화, 빈 목록 null 렌더, 이미지 전부 실패 시 최소 대체 표시. 매물 상세는 현재 제거된 확인일/필터/단지 정보 버튼이 다시 생기지 않는 assertion, 지도 비분양·찜 광고 0 유지.
- [ ] **RED 확인:** frontend `node --test src/features/advertising/adPhotos.test.mjs`와 `npm run test:advertising`. UI는 실제 컴포넌트 브라우저 harness로 사진 0/1/20장·전부 실패·320px·글꼴 확대 검증을 준비한다.
- [ ] **구현:** 기존 카드 이미지 영역/테마를 유지하고 갤러리는 사진이 없으면 렌더하지 않는다. 사진마다 접근성 label·페이지 수·이동 버튼, 숨김 광고 기존 동작 유지. 개발 예시에만 합법적인 로컬 fixture를 쓰고 실제 광고 사진으로 주장하지 않는다. FE-026의 사전 조건이 충족되면 상세에 같은 갤러리를 연결한다. test:advertising에 새 순수 모델 테스트를 추가한다.
- [ ] **GREEN 확인:** frontend `npm run test:advertising`, `npm run typecheck`, 변경 TS/TSX ESLint; admin 전체 테스트/타입/빌드; backend `./gradlew test`, Docker 전용 `./gradlew postgresTest`. 실제 Gateway 권한이 준비된 경우에만 비운영 저장소에서 prepare→PUT→complete→인증 preview→replace→remove의 실파일 E2E를 수행하며, 미준비면 실패 원인과 대기 상태를 분리 기록한다.
- [ ] **문서·커밋:** API.md는 요청/응답/오류·쿠키/CSRF·비노출·미준비503, ERD는 최종 migration 번호·FK/불변 revision·과거 이력 보존, 요구사항은 네 단계 완료 구분, 검증 문서는 실행 명령/실제 결과/미검증 항목을 기록한다. `feat(<key>): 광고 사진 갤러리와 연동 계약 문서화`.

## 최종 인수·독립 리뷰

- [ ] 스펙 각 절→Task 1~6/인수 테스트를 대조하고 diff·새 dependency·migration 번호를 재확인한다.
- [ ] 직접 구현 후 새 독립 리뷰어가 전체 변경의 권한·동시성·저장소/메타데이터·UI 회귀를 검토한다. Important 이상 발견 시 수정·관련 RED/GREEN 재검증 후 결과를 기록한다.
- [ ] 보고에서 `공통 모듈 로컬 통과`, `INF-008 실연동`, `FE-036 실제 폼 연결`, `운영 공개(범위 밖)`를 따로 표시한다. 후행 미완료가 있으면 전체 기능 Done 또는 실사용 가능으로 주장하지 않는다.
- [ ] 커밋·최종 푸시·MR은 승인 범위대로 수행한다. 운영 배포·정책 확정·다른 담당자 상태 변경은 하지 않는다.

## 계획 자체 검토

- 스펙 1~4/13: 착수 경계·범위, 5~7: Task 1~3/5, 8~10: Task 2~4, 11: Task 6, 12: 각 RED/GREEN/인수, 14: 관리 모드 전환 테스트로 대응.
- Review Focus 다섯 항목은 각각 해당 Task의 명시된 테스트에 포함했다. 공유 TargetRef/TargetStamp/PhotoSetResponse와 resource 경로는 전 작업에 동일하게 사용한다.
- 아직 실행하지 않은 baseline·RED/GREEN·실저장소 E2E·migration 번호 확인은 체크하지 않았다. 번호 확정 전 SQL 경로만 의도적으로 실행 전 변수이며 제품 코드를 만들기 전에 확정해야 한다.
