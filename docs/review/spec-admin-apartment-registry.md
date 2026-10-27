---
title: '아파트 기준정보 관리·수동 등록 API (ADMIN-BE-001)'
type: 'feature'
created: '2026-10-22'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-223'
context: ['docs/BATCH_INGEST.md', 'docs/review/spec-apartment-sync-job.md', 'docs/review/spec-apartment-matcher.md', '.claude/skills/ssbp-backend/references/batch-ingest.md', 'docs/API.md', 'docs/ERD.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** `apartment`에는 K-apt 단지목록에 있는 단지만 들어온다(ApartmentSyncJob, `complex_code` = kaptCode). K-apt에 없는 단지(소규모·주상복합 등)는 실거래가 있어도 연결할 아파트가 없어 `APARTMENT_NOT_FOUND` 결손으로 남는다. 관리자가 단지를 직접 등록할 방법이 없고, 등록하더라도 ① 이미 있는 단지와 중복되거나, ② K-apt 목록에는 있는데 기본정보·좌표 적재만 실패한 단지를 "미등재"로 착각해 중복 등록하거나, ③ 나중에 K-apt에 등재되면 동기화가 같은 단지를 새 행으로 또 만들 위험이 있다.

**Approach:** 관리자 전용 아파트 기준정보 API를 만든다. 등록 전 중복 확인(기존 단지 후보 + K-apt 적재 실패 단지 구분), 주소 지오코딩, 검증된 수동 등록(`complex_code = MANUAL-{UUID}`, 출처·근거·등록자 기록), 수동 단지 조회·수정을 제공한다. ApartmentSyncJob은 수동 단지를 건드리지 않고, 새 kaptCode가 수동 단지와 같아 보이면 바로 넣지 않고 결손으로 보류해 관리자가 **전환**(같은 `apartment.id`를 K-apt 단지로 바꿈) 또는 **별개 확정**을 고르게 한다.

## Boundaries & Constraints

**Always:**
- **인증 없이 먼저 구현(2026-10-22 사용자 결정):** BE-071(S15P31F104-211) 관리자 가드가 아직 없으므로 관리자 아파트 API는 인증 없이 누구나 호출할 수 있게 둔다(`/api/v1/admin/apartments/**` permitAll). 가드는 BE-071 완료 후 붙인다. 대신 `admin.apartment-api.enabled` 스위치(로컬·테스트 `true`, 운영 기본 `false`)가 꺼져 있으면 모든 관리자 아파트 API가 404를 돌려준다. `created_by`·`updated_by`·`resolved_by`는 로그인한 회원이 있으면 그 id, 없으면 NULL(`resolved_by`는 `ADMIN:0`)로 둔다.
- 수동 단지 `complex_code` = `MANUAL-{UUID v4}`. `apartment.source` = `MANUAL`. K-apt 단지는 `source = KAPT`(기존 행 기본값).
- 수동 등록 필수값: `name`, 도로명 또는 지번 주소 중 하나 이상(`address`), `legalDongCode`(10자리 숫자), `districtCode`(= `legalDongCode` 앞 5자리, 서버가 계산), `districtName`, `dongName`, `latitude`·`longitude`, `sourceNote`(등록 근거·출처 1~500자). 선택값 `householdCount`(≥1), `completionYearMonth`(`yyyy-MM`), `parkingSpaceCount`(≥0)는 모르면 **NULL**로 두고 0으로 채우지 않는다.
- 좌표 검증: 위도 33.0~38.7, 경도 124.5~131.9. 지오코딩 결과를 쓸 때는 결과의 법정동코드가 입력 `legalDongCode`와 같아야 한다.
- 중복 확인(`duplicate-check`)은 같은 시군구(`districtCode`) 안에서 159 키를 재사용한다.
  - 기존 단지 후보: `RoadAddressKey` 일치(`ROAD_ADDRESS`), `법정동|ApartmentNameKey` 일치(`NAME`), 같은 법정동 이름 포함 관계(`NAME_PARTIAL`, 양쪽 2자 이상). 후보는 K-apt·수동 단지 모두.
  - K-apt 적재 실패 단지: `ingest_gap`의 `data_type='APARTMENT'`, PENDING, 사유 `BASIC_INFO_NOT_FOUND`·`GEOCODING_FAILED` 중 payload(`kaptName`·`bjdCode`·`doroJuso`·`kaptAddr`)가 같은 키로 맞는 것.
  - 판정: K-apt 적재 실패 일치 → `KAPT_LOAD_FAILED`(수동 등록 대신 동기화 재시도 안내), 기존 후보 있음 → `DUPLICATE_SUSPECTED`, 둘 다 없음 → `NO_CANDIDATE`.
- 등록 API는 서버에서 같은 중복 확인을 다시 한다. `KAPT_LOAD_FAILED`면 **등록을 거부**한다. `DUPLICATE_SUSPECTED`면 요청에 `confirmDistinct=true`가 있을 때만 등록하고, 확인한 후보 id 목록을 근거와 함께 기록한다. 같은 주소라는 이유만으로 같은 단지로 확정하거나 합치지 않는다(개포주공6·7단지).
- 수정: `MANUAL` 단지만 수정할 수 있다. `KAPT` 단지는 동기화가 값을 덮으므로 관리자 API로 수정하지 않는다(409).
- 기록: `apartment.source`, `source_note`, `created_by`, `updated_by`(관리자 member id, FK 없음 — 데모 리셋 규칙). 생성·수정 시각은 기존 `created_at`·`updated_at`.
- **동기화 보호(158 변경):**
  - ApartmentSyncJob은 `source='MANUAL'` 행을 UPSERT 대상에 넣지 않는다(키가 `MANUAL-…`라 K-apt 목록과 겹치지 않지만 명시적으로 보장).
  - 처음 보는 kaptCode를 INSERT하기 전에, 같은 시군구 `MANUAL` 단지 중 도로명 키 또는 법정동+단지명 키가 같은 것이 있으면 INSERT하지 않고 아파트 결손 `MANUAL_DUPLICATE_SUSPECTED`(후보 apartment id를 `reason_detail`에)로 보류한다. 단, 그 kaptCode에 `DISTINCT` 결정이 있으면 정상 INSERT한다.
- **전환·별개 확정:**
  - 전환 `POST …/{manualId}/convert {kaptCode}`: 같은 트랜잭션에서 `apartment.complex_code = kaptCode`, `source = 'KAPT'`(`id` 불변), 결정 기록 `CONVERTED`, 해당 보류 결손 `RESOLVED`(`ADMIN:{id}`). 이후 동기화가 그 행을 K-apt 값으로 갱신한다(158 null 유지 규칙 그대로). 이미 그 kaptCode의 행이 있으면 409(병합은 범위 밖).
  - 별개 확정 `POST …/kapt-duplicates/{kaptCode}/distinct`: 결정 `DISTINCT` 기록, 결손 `RESOLVED`. 다음 동기화가 그 kaptCode를 새 단지로 INSERT한다.
- 새 결정 기록 테이블 `apartment_kapt_link_decision(kapt_code PK, decision CONVERTED|DISTINCT, apartment_id, decided_by, decided_at, note)`.
- 수동 단지는 일반 단지와 같은 `apartment` 행이므로 검색·지도·찜·스터디·실거래 매칭(159 스냅샷)에 그대로 쓰인다.

**Ask First:**
- BE-071이 먼저 머지돼 경로 접두·가드 방식이 이 스펙(`/api/v1/admin/...`)과 다를 때.
- `KAPT_LOAD_FAILED` 단지가 계속 실패해(예: 기본정보 영구 없음) 관리자가 수동 등록을 꼭 해야 하는 사례가 나올 때(지금은 거부만 한다).
- 전환 대상 kaptCode의 K-apt 행이 이미 있어 참조 병합이 필요할 때.
- 마이그레이션 번호 V41이 이미 쓰였을 때.

**Never:**
- 수동 단지·K-apt 단지를 삭제하지 않는다(찜·스터디·리포트·실거래 참조 보존). `apartment.id`를 바꾸지 않는다.
- 주소가 같다는 이유만으로 두 단지를 합치거나 자동 전환하지 않는다. 전환은 관리자 결정으로만 한다.
- `KAPT_LOAD_FAILED` 상태에서 수동 등록을 허용하지 않는다.
- 미확인 선택값을 0으로 저장하지 않는다.
- 카카오 키·관리자 세션 값을 로그·응답에 남기지 않는다.
- 실거래 미매칭 연결(207)·기존 매칭 검수(226)·화면(224)을 이 스펙에서 만들지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 신규 단지 등록 | 후보 없음, 필수값·좌표 정상 | 201, `complex_code=MANUAL-…`, `source=MANUAL`, `created_by` 기록 | — |
| 선택값 미확인 | 세대수·준공·주차 미입력 | 해당 컬럼 NULL | — |
| 세대수 0 | `householdCount=0` | 400 | 검증 오류 |
| 필수값 누락 | `sourceNote` 없음, `legalDongCode` 9자리 | 400 | 필드별 오류 |
| 좌표 범위 밖 | 위도 40.1 | 400 | — |
| 지오코딩 불일치 | 지오코딩 법정동 ≠ 입력 법정동 | 400 | — |
| 중복 의심 | 같은 도로명 키의 기존 단지 1개 | `duplicate-check` → `DUPLICATE_SUSPECTED`+후보, 등록 시 `confirmDistinct` 없으면 409 | — |
| 같은 주소 다른 단지 | 개포주공6단지 등록, 같은 주소 7단지 존재 | 후보로 보여 주되 `confirmDistinct=true`면 별도 단지로 등록 | 자동 병합 없음 |
| K-apt 적재 실패 단지 | PENDING `BASIC_INFO_NOT_FOUND` 결손과 같은 키 | `KAPT_LOAD_FAILED`, 등록 409 | 동기화 재시도 안내 |
| 수동 단지 수정 | `source=MANUAL`, 이름·좌표 변경 | 200, `updated_by` 기록 | — |
| K-apt 단지 수정 시도 | `source=KAPT` | 409 | — |
| 동기화가 수동 단지 보존 | 수동 단지 존재, ApartmentSyncJob 실행 | 수동 행 불변 | — |
| K-apt 신규 등재 의심 | 새 kaptCode가 수동 단지와 도로명 키 일치 | INSERT 안 함, 결손 `MANUAL_DUPLICATE_SUSPECTED` | Partition 계속 |
| 전환 | 관리자 `convert(manualId, kaptCode)` | 같은 id가 `complex_code=kaptCode`, `source=KAPT`, 결손 RESOLVED. 다음 동기화가 값 갱신 | 찜·스터디·실거래 참조 그대로 |
| 전환 충돌 | 그 kaptCode 행이 이미 있음 | 409 | 병합은 범위 밖 |
| 별개 확정 | 관리자 `distinct(kaptCode)` | 결정 기록, 다음 동기화가 새 행 INSERT | — |
| 인증 없이 호출 | 토큰 없음, 스위치 켜짐 | 정상 처리(BE-071 전 임시) | — |
| 스위치 꺼짐 | `admin.apartment-api.enabled=false` | 모든 관리자 아파트 API 404, 데이터 변경 없음 | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/resources/db/migration/V69__add_apartment_manual_registration.sql` (신규) -- `apartment`에 `source VARCHAR(10) NOT NULL DEFAULT 'KAPT'` CHECK(`KAPT`,`MANUAL`), `source_note VARCHAR(500)`, `created_by BIGINT`, `updated_by BIGINT`; CHECK(`source='MANUAL'` ⇔ `complex_code LIKE 'MANUAL-%'`); `apartment_kapt_link_decision` 생성; 인덱스 `(district_code, source)`
- `backend/src/main/java/com/ssafy/ssabangpalbang/apartment/admin/` (신규 패키지)
  - `AdminApartmentController.java` -- 아래 Contracts 엔드포인트
  - `AdminApartmentService.java` -- 등록·수정·조회, 서버측 중복 재확인, 전환·별개 확정(트랜잭션)
  - `ApartmentDuplicateChecker.java` -- 159 `RoadAddressKey`·`ApartmentNameKey` 재사용, 기존 단지 후보 + K-apt 적재 실패 결손 조회
  - `AdminGeocodingService.java` -- `KakaoGeocodingClient` 확장 호출(후보 여러 개 + 법정동코드 `b_code`)
  - `dto/` -- 등록·수정 요청, 중복 확인 요청·응답, 지오코딩 응답, 상세·목록 응답, 전환 요청
  - `ApartmentKaptLinkDecisionRepository.java` (JdbcTemplate)
- `.../apartment/dataload/client/KakaoGeocodingClient.java` -- `findCandidates(address, limit)` 추가(기존 `find` 유지)
- `.../batch/apartment/ApartmentSyncProcessor.java`·`ApartmentSnapshotRepository.java` -- 신규 kaptCode의 수동 단지 중복 보류, `DISTINCT` 결정 조회, `source='MANUAL'` 제외
- `.../batch/apartment/ApartmentSyncWriter.java` -- UPSERT `WHERE`에 `source='KAPT'` 조건(수동 행 보호 명시)
- `.../batch/gap/ApartmentGapReason.java` -- `MANUAL_DUPLICATE_SUSPECTED` 추가
- `.../global/error/ErrorCode.java` -- `APARTMENT_DUPLICATE_SUSPECTED`, `APARTMENT_KAPT_LOAD_FAILED`, `APARTMENT_SOURCE_READ_ONLY`, `APARTMENT_KAPT_CODE_CONFLICT`, `APARTMENT_COORDINATE_INVALID`, `APARTMENT_LEGAL_DONG_MISMATCH`
- `.../demoseed/DemoSeedResetService.java` -- `apartment_kapt_link_decision`을 보존 목록에 추가(배치 테이블과 같은 규칙)
- `backend/src/test/.../quality/Be033ErdV7ConstraintPostgresTest.java` -- 새 CHECK·UNIQUE·PK 매니페스트 갱신
- 테스트 (신규): `ApartmentDuplicateCheckerTest`(개포주공6·7, NAME_PARTIAL, K-apt 실패 결손 일치), `AdminApartmentServicePostgresTest`(등록·수정·전환·별개·충돌·참조 보존), `AdminApartmentControllerTest`(검증 오류·401/403), `ApartmentSyncManualProtectionPostgresTest`(수동 행 불변·보류 결손·DISTINCT 후 INSERT·전환 후 갱신)
- `docs/API.md` -- 관리자 아파트 API 절, `docs/ERD.md` -- 새 컬럼·테이블, `docs/BATCH_INGEST.md` -- 수동 단지 보호·보류·전환 절
- (2026-10-26 추가) `backend/src/main/resources/db/migration/V73__add_apartment_transfer_history.sql` -- 수동 단지 삭제·이관 이력
- (2026-10-26 추가) `.../apartment/admin/transfer/` -- `AdminApartmentTransferController`, `ApartmentTransferService`(계획·엔진 단계·참조 이전·삭제), `ApartmentTransferRepository`, DTO
- (2026-10-26 추가) `.../apartment/admin/ManualMatchingImpactCalculator.java`, `MatchingImpactRepository.java` -- PATCH·등록·중복 확인 `matchingWarning`
- (2026-10-26 추가) `.../apartment/admin/AdminApartmentApiConfiguration.java` -- 관리자 경로 단일 목록 `ADMIN_API_PATH_PATTERNS`, prod 강제 꺼짐

## Contracts

- REST(관리자 전용, 경로 접두는 BE-071에 맞춤 — Ask First):
  - `GET /api/v1/admin/apartments?keyword=&districtCode=&source=KAPT|MANUAL&page=&size=` → 목록(`id, complexCode, name, address, districtName, dongName, source, householdCount, updatedAt`)
  - `GET /api/v1/admin/apartments/{id}` → 상세 + `source, sourceNote, createdBy, updatedBy, createdAt, updatedAt, kaptLinkDecision(nullable)`
  - `POST /api/v1/admin/apartments/duplicate-check` `{name, address, legalDongCode}` → `{verdict: NO_CANDIDATE|DUPLICATE_SUSPECTED|KAPT_LOAD_FAILED, candidates: [{apartmentId, name, address, source, matchedBy}], kaptLoadFailures: [{kaptCode, kaptName, reasonCode, gapId}]}`
  - `POST /api/v1/admin/apartments/geocode` `{address}` → `{candidates: [{roadAddress, jibunAddress, legalDongCode, latitude, longitude}]}`(최대 5)
  - `POST /api/v1/admin/apartments` `{name, address, legalDongCode, districtName, dongName, latitude, longitude, householdCount?, completionYearMonth?, parkingSpaceCount?, sourceNote, confirmDistinct?, confirmedCandidateIds?}` → 201 상세 / 400 / 409(`APARTMENT_DUPLICATE_SUSPECTED`+후보, `APARTMENT_KAPT_LOAD_FAILED`)
  - `PATCH /api/v1/admin/apartments/{id}` (MANUAL만) → 200 / 409 `APARTMENT_SOURCE_READ_ONLY`
  - `GET /api/v1/admin/apartments/kapt-duplicates` → 보류 결손 목록 `{gapId, kaptCode, kaptName, address, candidateApartmentIds, lastSeenAt}`
  - `POST /api/v1/admin/apartments/{manualId}/convert` `{kaptCode}` → 200 / 409 `APARTMENT_KAPT_CODE_CONFLICT`
  - `POST /api/v1/admin/apartments/kapt-duplicates/{kaptCode}/distinct` `{note?}` → 200
  - 응답은 공통 응답 래퍼. 오류 코드는 `ErrorCode`에 추가.
- DB `V69`: 위 Code Map. 기존 3,381행은 `source='KAPT'`, 새 컬럼 NULL.
- 배치 계약 변경: 아파트 결손 사유 `MANUAL_DUPLICATE_SUSPECTED`(payload는 기존 아파트 결손과 같음, `reason_detail`에 후보 id). ApartmentSyncJob 카운터: 보류 건은 `gap`.
- 207과의 계약: 207의 수동 연결 대상은 이 API로 만든 단지(또는 기존 단지)의 `apartment.id`다.
- 레이어: backend-dev만(화면은 224).

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `V69` 마이그레이션, ERD 매니페스트 테스트·데모 리셋 보존 목록 갱신
- [ ] [backend] `ApartmentDuplicateChecker`, `AdminGeocodingService`(+ `KakaoGeocodingClient.findCandidates`)
- [ ] [backend] `AdminApartmentService`·Controller·DTO·ErrorCode, 보안 설정 permitAll + `admin.apartment-api.enabled` 스위치(application-local `true`, application-prod 기본 `false`)
- [ ] [backend] ApartmentSyncJob 수동 단지 보호·중복 보류·DISTINCT 반영
- [ ] [backend] 테스트 4종
- [ ] [docs] `docs/API.md`, `docs/ERD.md`, `docs/BATCH_INGEST.md`

**Acceptance Criteria:**
- Given 후보 없는 주소와 정상 필수값, when 등록하면, then 201이고 `complex_code`가 `MANUAL-`+UUID, `source=MANUAL`, `created_by`가 요청 관리자 id, 미입력 선택값은 NULL이다.
- Given 같은 도로명 키의 기존 단지(개포주공7단지)가 있고 개포주공6단지를 등록, when `confirmDistinct` 없이 요청하면 409+후보, `confirmDistinct=true`면 201이고 두 단지가 별개 행이다.
- Given PENDING `BASIC_INFO_NOT_FOUND` 아파트 결손(kaptName·도로명이 입력과 같은 키), when `duplicate-check`를 하면 `KAPT_LOAD_FAILED`이고, 등록은 `confirmDistinct=true`여도 409다.
- Given `source=KAPT` 단지, when `PATCH`하면 409다.
- Given 수동 단지 1건과 찜·스터디·실거래 참조, when ApartmentSyncJob을 실행하면, then 수동 행의 모든 값과 참조가 그대로다.
- Given 새 kaptCode가 수동 단지와 도로명 키 일치, when ApartmentSyncJob을 실행하면, then 그 kaptCode 행은 INSERT되지 않고 `MANUAL_DUPLICATE_SUSPECTED` PENDING 결손 1건이 생긴다.
- Given 위 보류 상태에서 `convert(manualId, kaptCode)`, then 같은 `apartment.id`의 `complex_code=kaptCode`, `source=KAPT`, 결손 `RESOLVED/ADMIN:{id}`이고, 다음 ApartmentSyncJob 후 그 행이 K-apt 값으로 갱신되며 찜·스터디·실거래 행 수가 변하지 않는다.
- Given 보류 상태에서 `distinct(kaptCode)`, then 다음 ApartmentSyncJob이 그 kaptCode를 새 행으로 INSERT하고 수동 단지는 그대로다.
- Given 스위치 켜짐·토큰 없음, when 등록하면, then 201이고 `created_by`는 NULL이다. Given 스위치 꺼짐, when 어떤 관리자 아파트 API를 호출하면, then 404이고 데이터 변경이 없다.

## Spec Change Log
- 2026-10-26 사용자 결정(검토 후): D1 — 수동 단지 정리는 신규 "삭제·이관"(`/apartments/{manualId}/transfer`, aptSeq별 수동 규칙 + 226 재연결 전체 기간 + 238 참조 이전 + 행 삭제)으로 한다. 수동 단지 PATCH·`confirmDistinct` 등록은 영향받는 저장 거래 수 경고. 등록·전환·별개 확정·이관은 `runExclusive`. 카카오 약칭 주소 정규화(High 버그). 상세: `_workspace/2026-10-26-admin-review/fix-request.md`.
- 2026-10-26 기록(2026-10-22 구현 편차, 출처 `_workspace/2026-10-22-223/03_backend-dev_changes.md`):
  1. JPA `Apartment` 엔티티는 V69 컬럼을 매핑하지 않는다(H2 `@Sql CREATE TABLE apartment` 테스트 4개 보호). 관리자 API는 JdbcTemplate(`AdminApartmentRepository`)로만 새 컬럼을 다루고, 다른 JPA INSERT는 DB 기본값 `source='KAPT'`.
  2. ErrorCode 2개 추가: `APARTMENT_KAPT_DUPLICATE_NOT_FOUND`(404, 전환·별개 확정 대상 보류 결손 없음), `APARTMENT_GEOCODING_UNAVAILABLE`(503, 카카오 실패).
  3. 전환·별개 확정은 PENDING `MANUAL_DUPLICATE_SUSPECTED` 결손이 있어야 한다(없으면 404). 오타 kaptCode 전환 방지. 전환 대상 수동 단지가 결손 후보 목록에 있어야 하지는 않다.
  4. 법정동 검증: 등록·수정 시 서버가 주소를 카카오로 다시 검색해 결과 중 하나의 `b_code`가 `legalDongCode`와 같아야 한다(400). 결과 없음은 수동 좌표로 보고 통과, 카카오 실패는 503(로컬에 키가 없으면 등록 503).
  5. 확인 후보 기록은 별도 컬럼 없이 `source_note` 끝에 `[중복 확인] …apartmentId=…`를 덧붙인다(합쳐 500자 초과면 400). `confirmedCandidateIds`는 서버가 다시 찾은 후보를 모두 포함해야 한다(늘면 409).
  6. PATCH는 전체 교체 의미다(생략한 선택값·`sourceNote`는 NULL). 수정 시 중복 재확인은 하지 않는다.
  7. convert 요청에 선택 `note` 추가(결정 테이블 `note`, 하위 호환).
  8. DISTINCT 결정의 `apartment_id`는 NULL(CONVERTED만 NOT NULL, CHECK). 같은 kaptCode 결정은 마지막 결정으로 덮는다.
  9. K-apt 적재 실패 결손 일치와 동기화 보류는 정확 키(도로명·법정동+단지명)만 쓴다. 그 kaptCode 행이 이미 있으면 제외.
  10. 컨트롤러 테스트의 401/403: 가드가 없어 403은 없다. 잘못된 토큰 401만 검증, 권한 테스트는 BE-071(Deferred).
  11. 같은 시군구 수동 등록은 `pg_advisory_xact_lock(hashtext('admin-apartment-register:'||districtCode))`로 직렬화.
- 2026-10-26 구현 편차(D1·B 반영, 출처 `_workspace/2026-10-26-admin-review/03_backend-dev-A_changes.md`):
  - 이관 이력은 새 표 V73 `apartment_transfer_history`(수동·대상 id FK 없음)에 남긴다. `apartment_merge_history`는 사유·재연결 단계 컬럼이 없고 병합 이력 API에 섞이므로 쓰지 않았다. 재연결이 끝나지 않아 수동 단지를 지우지 않으면 이관 이력 행은 없다(재연결 이력만 남음).
  - 이관은 한 트랜잭션이 아니다. 226 엔진이 묶음마다 커밋하므로 규칙·재연결 단계는 각자 커밋하고, 참조 이전·수동 행 삭제·이력만 한 트랜잭션이다. 실행 전에 모든 단계를 엔진 미리보기로 검사(규칙 충돌 사전 차단)하고, 단계가 `SUCCEEDED`가 아니면 멈춰 HTTP 200 `status=PARTIAL|FAILED`(`ADMIN_APARTMENT_TRANSFER_INCOMPLETE`)를 돌려준다. 재실행은 남은 거래만 다시 계획한다.
  - 단지 전체 규칙(`aptDong=''`)이 동을 덮는다. 동 없는 거래가 있거나 단지 전체 규칙이 수동 단지를 가리키면 단지 전체 단계만 두고, 규칙 없는 동은 따로 만들지 않는다. 단지 전체 규칙은 같은 aptSeq의 다른 아파트 거래도 옮길 수 있어 미리보기 경고 `OTHER_APARTMENT_TRANSACTIONS_MOVED`로 알린다.
  - `RULE_UPDATE`가 남긴 소프트 삭제 규칙(수동 단지 가리킴)도 238 규칙대로 대상 아파트로 옮긴다(FK 때문에 그대로는 수동 행을 지울 수 없음). 그 키의 살아 있는 규칙을 나중에 해제하면 대상에 자동 매칭되지 않으므로 경고 `DELETED_MATCH_RULE_MOVED`.
  - PATCH 미리보기 엔드포인트는 만들지 않았다. 매칭 영향 경고 `matchingWarning`은 PATCH 응답, `confirmDistinct` 등록 응답, 중복 확인(`DUPLICATE_SUSPECTED`) 응답에 붙는다(0건·`NO_CANDIDATE`면 null). 계산은 159 매처로 변경 전·후 스냅샷을 만들어 자동 매칭 저장 거래의 최근 원문을 다시 매칭한다(원문 없는 거래는 이 단지 거래만 키 변경으로 센다, 중복 확인은 법정동 최빈 `dong_name` 사용).
  - 등록·전환·별개 확정·이관의 잠금 실패 409는 신규 `ADMIN_APARTMENT_INGEST_RUNNING`(207 `ADMIN_TRANSACTION_INGEST_RUNNING`과 같은 형식). `tryLock`이라 적재 실행 중뿐 아니라 다른 관리자 변경이 잠금을 쥔 동안에도 409다. 전환·별개 확정은 `existsByComplexCode` 409를 보류 결손 404보다 먼저 검사한다.
  - 이관 대상은 같은 시군구의 다른 아파트면 K-apt·수동 모두 허용하고, 이름의 `임대`는 막지 않는다(병합 규칙 미적용).
  - `RoadAddressKey` 시도 약칭·`특별자치도` 제거 후에도 `MATCHER_VERSION`(`match-v2`)은 올리지 않는다(오케스트레이터 결정). K-apt 정식 시도 주소의 키는 바뀌지 않고 약칭 주소의 잘못된 키만 고쳐지며, 올리면 모든 CONFIRMED 검수가 STALE이 되기 때문이다.
- 2026-10-26 공통 보안(Agent C): `prod` 프로필이면 `admin.apartment-api.enabled`가 `true`여도(환경변수 `ADMIN_APARTMENT_API_ENABLED`는 설정 파일보다 우선) `AdminApartmentApiConfiguration`이 강제로 끄고 경고 로그를 1회 남긴다. 스위치 인터셉터와 보안 체인 permitAll은 `AdminApartmentApiConfiguration.ADMIN_API_PATH_PATTERNS` 하나를 함께 쓰고, `AdminApartmentApiConfigurationTest`가 관리자 컨트롤러 매핑 전부(이관 경로 포함)가 그 목록에 들어 있는지 확인한다.
- 2026-10-26 round1: N1 — 이관 시 M을 가리키던 지운 규칙은 대상에 옮기지 않고 삭제·이력 기록(`manual_snapshot.discardedMatchRules`, `deleted_counts.apartment_match_rule`, 스키마 변경 없음). 위 "`RULE_UPDATE`가 남긴 소프트 삭제 규칙도 대상으로 옮긴다"·경고 `DELETED_MATCH_RULE_MOVED`를 대신하며, 이관 미리보기 경고는 `DELETED_MATCH_RULES_DISCARDED`(건수 = `deletions.apartment_match_rule`). 238 병합은 그대로 지운 규칙도 옮긴다.
- 2026-10-26 develop 병합 시 BE-071 반영 — 경로 `/api/v1/admin/apartment/**`, APARTMENT 권한, 임시 공개·스위치 제거, 마이그레이션 V41~V45 → V69~V73. 하위 경로 이름은 그대로(예: `/api/v1/admin/apartments` → `/api/v1/admin/apartment/apartments`). 행위자는 인증된 관리자(`AdminPrincipal`)의 관리자 계정 id(`admin_account.id`, 앱 회원 id 아님)이며 컬럼·CHECK 형식(숫자 id, `ADMIN:{id}`)은 그대로다. `AdminApartmentApiConfiguration`·`AdminApartmentApiProperties`·`admin.apartment-api.*`·스위치 테스트는 지우고, 경로 상수는 `AdminApartmentPaths`, 매핑 대조는 `AdminApartmentPathsTest`(모든 매핑이 APARTMENT 경로 묶음 안). 출처 `_workspace/2026-10-26-admin-review/08_backend-dev_admin-guard_changes.md`.

## Design Notes

- **`MANUAL-{UUID}`:** Jira 결정(2026-10-21). aptSeq와 독립이라 한 aptSeq가 여러 단지로 나뉘는 경우(로컬 DB 4건)에도 식별자가 겹치지 않는다. 실거래 연결은 207의 수동 매칭 규칙(aptSeq → apartment.id)이 맡는다.
- **K-apt 적재 실패 구분:** K-apt 목록에는 있는데 기본정보·좌표만 실패한 단지는 158이 `ingest_gap(APARTMENT)`에 kaptCode·이름·주소와 함께 남긴다. 이 결손과 키가 맞으면 "미등재"가 아니므로 수동 등록을 막고 동기화 재시도를 안내한다. 공공데이터 API를 실시간으로 부르지 않아 호출 한도를 쓰지 않는다.
- **전환을 complex_code 교체로 하는 이유:** 찜·스터디·리포트·실거래·이미지·RAG·수동 규칙이 모두 `apartment.id`를 참조한다. id를 유지한 채 식별 키만 K-apt 코드로 바꾸면 참조를 옮길 필요가 없다. 동기화가 이미 같은 kaptCode로 별도 행을 만든 경우는 참조 병합이 필요해 범위 밖으로 둔다. 이 스펙은 새 kaptCode INSERT 전에 보류하므로 그런 경우가 새로 생기지 않는다.
- **K-apt 단지 수정 금지:** 관리자가 고쳐도 다음 동기화가 다시 덮는다. 고쳐야 하면 K-apt 원천 문제이거나 별도 "관리자 덮어쓰기" 기능이 필요하다(Deferred).
- **좌표 범위:** 대한민국 육지·도서 범위의 느슨한 경계. 정밀 검증은 지오코딩 법정동 일치로 한다.

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests '*ApartmentDuplicateChecker*' --tests '*AdminApartmentController*'`
- `cd backend && ./gradlew postgresTest --tests '*AdminApartmentService*' --tests '*ApartmentSyncManualProtection*' --tests '*Be033ErdV7Constraint*'` -- Docker 필요
- (다른 세션 요청에 따라 배치 164 완료 전에는 gradle 테스트 실행 시점을 사용자와 확인한다)

**Manual checks (if no CLI):**
- 로컬에서 관리자 세션으로 미등재 단지 1건을 지오코딩 → 중복 확인 → 등록하고, ApartmentSyncJob(구 1개) 실행 후 행이 그대로인지 확인한다.

## Deferred

- 기본정보가 영구히 없는 K-apt 단지의 수동 등록 허용(`KAPT_LOAD_FAILED` 예외) → 사례 확인 후.
- 이미 존재하는 K-apt 행과 수동 단지의 참조 병합 → 필요 시.
- K-apt 단지 일부 필드 관리자 덮어쓰기 → 필요 시.
- 수동 단지 비활성화(노출 중지) → 필요 시.
- **BE-071 관리자 가드 적용**(permitAll 제거, 회원·모바일 토큰 거부, 401/403 테스트, `created_by`를 관리자 id로) → BE-071 완료 후 필수. 그 전에는 운영 스위치를 켜지 않는다.
- 관리자 감사 로그 테이블 통합 → BE-071 감사 이력 방식에 맞춰.
