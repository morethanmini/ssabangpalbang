---
title: '분할 단지 병합 — K-apt 다중 단지코드를 아파트 1개로 (ADMIN-BE-004)'
type: 'feature'
created: '2026-10-22'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-238'
context: ['docs/review/spec-admin-apartment-registry.md', 'docs/review/spec-apartment-sync-job.md', 'docs/review/spec-apartment-matcher.md', 'docs/review/spec-admin-transaction-gap-link.md', 'docs/BATCH_INGEST.md', 'docs/ERD.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** K-apt는 한 물리 단지를 단지코드 여러 개로 나눠 등록하기도 한다(동별: 등촌우성101동/102동, 분양·임대: 오금현대백조/오금현대백조(임대), 천호삼성/천호삼성임대). ApartmentSyncJob은 단지코드 1개를 아파트 1행으로 저장하므로 우리 DB에도 여러 행이 생긴다. 국토부 실거래는 이런 단지를 aptSeq 하나로 주기 때문에, 단지 전체 수동 규칙을 걸면 한쪽에만 연결돼 다른 쪽 거래가 잘못 붙는다. 사용자에게도 같은 단지가 둘로 보인다(로컬 DB 사례 4건: `11500-49`, `11710-131`, `11740-171`, `11305-13`).

**Approach:** 관리자가 대표 아파트 1개와 흡수할 아파트 N개를 골라 병합한다. 한 트랜잭션에서 흡수 아파트를 참조하는 모든 행을 대표 `apartment.id`로 옮기고(UNIQUE 충돌은 정한 규칙으로 정리), 흡수 아파트 행을 지운다. 병합된 단지들의 단지코드는 **별칭 표**에 남겨, ApartmentSyncJob이 그 코드로 새 아파트를 만들지 않고 대표 아파트에 반영하며, 매처(159)와 중복 확인(223)이 흡수된 단지의 주소·이름으로도 대표 아파트를 찾게 한다.

## Boundaries & Constraints

**Always:**
- **인증:** 223과 같다(BE-071 전 permitAll + `admin.apartment-api.enabled` 스위치, 운영 기본 꺼짐).
- **병합 조건:** 대표·흡수 아파트가 모두 존재하고 서로 다르며 같은 시군구(`district_code`)여야 한다. 흡수 대상은 1~5개. `KAPT` 아파트를 `MANUAL` 대표에 흡수하는 것은 거부한다(223 전환을 먼저 한다). `MANUAL`은 어느 쪽에든 흡수할 수 있다. **임대 단지는 병합하지 않는다(2026-10-22 사용자 결정):** 대표·흡수 중 하나라도 이름에 `임대`가 들어 있으면 400 `APARTMENT_MERGE_RENTAL_NOT_ALLOWED`.
- **실행 중 배치 차단:** 병합은 162 `IngestJobRunner`의 잠금을 잡고 실행 중인 적재 Job이 있으면 409로 거절한다(병합 도중 동기화가 흡수 단지코드를 다시 INSERT하는 경쟁 방지).
- **참조 이전(한 트랜잭션):** 아래 테이블의 `apartment_id`를 흡수 → 대표로 바꾼다. 실패하면 전체 롤백.
  - 그대로 이전: `apartment_transaction`, `study`, `report`, `post`(nullable), `chatbot_conversation`, `apartment_rag_document`, `apartment_match_rule`(삭제된 규칙 포함), `apartment_kapt_link_decision`, `property_listing`(2026-10-27 develop V60 반영), FK 없는 `apartment_review_pending`(develop V68 반영)
  - `apartment_favorite`(UNIQUE `member_id, apartment_id`): 같은 회원이 대표도 찜했으면 흡수 쪽 행을 삭제, 아니면 이전
  - `apartment_image`(PK `apartment_id`): 대표에 이미지가 있으면 흡수 쪽 행을 삭제(객체 파일은 그대로), 없으면 이전
  - 이전 대상 목록은 구현 시 스키마의 `REFERENCES apartment` 전수와 대조하는 테스트로 고정한다(새 FK 테이블이 생기면 테스트가 실패해야 함).
- **별칭 표 `apartment_kapt_alias`:** 병합된 아파트의 모든 K-apt 단지코드를 1행씩 둔다(대표 자신의 코드 포함, `role` = `PRIMARY` | `ABSORBED`). 각 행은 그 단지코드의 마지막 K-apt 값 `name, address, legal_dong_code, household_count, parking_space_count`를 보관한다. 병합 시점에 현재 아파트 값으로 채운다. 흡수 아파트가 `MANUAL`이면 별칭 행을 만들지 않는다(K-apt 코드가 없음).
- **대표 아파트 값 정책:**
  - `name`, `address`, 좌표, 법정동, 준공연월: 대표 단지코드(`PRIMARY`)의 값.
  - `household_count`, `parking_space_count`: 별칭 행들의 합(값이 있는 것만 더함, 모두 NULL이면 NULL).
- **동기화(158 변경):**
  - 별칭 표에 있는 kaptCode는 `apartment`에 INSERT하지 않는다. 그 단지코드의 별칭 행 값을 갱신하고(158 null 유지 규칙 그대로), `PRIMARY`면 대표 아파트의 대표값도 기존 방식으로 갱신한다.
  - Partition 끝에 그 Partition에서 건드린 병합 아파트의 세대수·주차 합계를 다시 계산한다.
  - 흡수된 단지코드가 다음 동기화에서 새 아파트로 생기지 않는다.
- **매칭(159 변경):** 스냅샷 로더가 `ABSORBED` 별칭 행의 주소·이름도 대표 `apartment.id`의 후보로 인덱스에 넣는다(흡수된 단지 주소로 온 거래도 대표에 매칭).
- **중복 확인(223 변경):** 별칭 행의 이름·주소도 기존 단지 후보에 포함한다.
- **병합 이력 `apartment_merge_history`:** 대표 id, 흡수 id 목록, 흡수 아파트 스냅샷(JSON: 단지코드·이름·주소·좌표·세대수), 테이블별 이전·삭제 행 수, 처리자, 시각.
- **미리보기:** 테이블별 이전 행 수, 충돌로 삭제될 행 수(찜·이미지), 병합 후 세대수·주차 합계, 경고(대표가 MANUAL 등)를 반환한다. 실행 API는 서버에서 같은 계산을 다시 한다.
- **병합 후보 자동 추천(실행은 관리자):** 저장된 실거래에서 같은 `apt_seq`가 같은 시군구의 아파트 2개 이상에 연결된 경우를 후보로 보여 준다(aptSeq, 아파트 목록·각 거래 수). 이름에 `임대`가 들어간 아파트는 후보에서 뺀다. 자동 병합은 하지 않는다(매칭 오류로 생긴 다른 단지 쌍이 섞일 수 있음, 예: `11305-13` 미아벽산임대/벽산라이브파크).
- **병합은 되돌리지 않는다(2026-10-22 사용자 결정).** 이력에는 건수·스냅샷만 남기고 옮긴 행 id는 기록하지 않는다.
- 병합 후 캐시(아파트 상세 등)가 있으면 흡수·대표 아파트 항목을 비운다.

**Ask First:**
- 스키마 전수 대조에서 이 목록 밖의 `REFERENCES apartment` 테이블이 나올 때.
- 다른 시군구 단지를 병합해야 하는 사례가 나올 때.
- JSON 필드(리포트 결과, 챗봇 sources 등) 안에 `apartmentId`가 저장돼 있어 이전이 필요할 때.
- 마이그레이션 번호 V42가 이미 쓰였을 때(207은 V43으로 미룬다).

**Never:**
- 병합 되돌리기(분리)를 만들지 않는다. 자동 병합을 하지 않는다.
- 대표 아파트의 `id`·`complex_code`를 바꾸지 않는다.
- 일부 테이블만 이전된 상태로 커밋하지 않는다.
- 흡수 아파트의 단지코드를 별칭 없이 버리지 않는다(다음 동기화에서 다시 생긴다).
- 이미지 객체 파일을 삭제하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 동별 분할 병합 | 대표 2107(101동), 흡수 2108(102동), 같은 구 | 2108 참조 전부 2107로, 2108 행 삭제, 별칭 2행(PRIMARY·ABSORBED), 세대수 합 | 한 트랜잭션 |
| 찜 충돌 | 회원 7이 2107·2108 모두 찜 | 2108 찜 행 삭제, 2107 찜 1행 | 미리보기에 삭제 수 |
| 찜 이전 | 회원 8이 2108만 찜 | 2107로 이전 | — |
| 이미지 충돌 | 둘 다 이미지 | 2108 이미지 행 삭제(파일 유지) | — |
| 이미지 이전 | 2108만 이미지 | 2107로 이전 | — |
| 병합 후 동기화 | 다음 ApartmentSyncJob, 2108의 kaptCode 수신 | 새 행 없음, ABSORBED 별칭 값 갱신, 2107 세대수 합 재계산 | — |
| 병합 후 매칭 | 102동 도로명(화곡로68길 103) 거래 | 2107로 `ROAD_ADDRESS` 매칭 | — |
| 단지 전체 규칙 | 병합 후 `11500-49` 규칙 → 2107 | 101·102동 거래 모두 2107 | 207 |
| 다른 구 | 대표·흡수 `district_code` 다름 | 400 | 변경 없음 |
| 임대 포함 | 오금현대백조 + 오금현대백조(임대) | 400 `APARTMENT_MERGE_RENTAL_NOT_ALLOWED` | 변경 없음 |
| 후보 추천 | 저장 거래상 `11500-49`가 2107·2108에 연결 | 후보 1건(2107·2108, 거래 수), 임대 쌍은 제외 | 데이터 변경 없음 |
| KAPT → MANUAL 대표 | 대표 MANUAL, 흡수 KAPT | 400(223 전환 먼저) | — |
| MANUAL 흡수 | 대표 KAPT, 흡수 MANUAL | 참조 이전, 행 삭제, 별칭 행 없음 | — |
| 배치 실행 중 | 적재 Job 실행 중 | 409 | 변경 없음 |
| 중간 실패 | 이전 중 DB 오류 | 전체 롤백, 두 아파트·참조 그대로 | — |
| 반복 요청 | 같은 병합 두 번(동시 포함) | 첫 요청만 성공, 두 번째 404(흡수 대상 없음) 또는 409 | 행 잠금 |
| 미리보기 | 병합 전 | 테이블별 이전·삭제 수, 합계, 경고 | 데이터 변경 없음 |
| 세대수 NULL | 별칭 중 하나만 값 있음 | 그 값이 합계 | — |
| 스위치 꺼짐 | 운영 기본 | 404 | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/resources/db/migration/V70__add_apartment_merge.sql` (신규) -- `apartment_kapt_alias`(kapt_code PK, apartment_id FK, role CHECK `PRIMARY|ABSORBED`, name, address, legal_dong_code, household_count, parking_space_count, updated_at; 아파트당 PRIMARY 1개 부분 UNIQUE), `apartment_merge_history`(id, representative_apartment_id, absorbed_apartment_ids BIGINT[], absorbed_snapshot JSONB, moved_counts JSONB, deleted_counts JSONB, merged_by, merged_at)
- `.../apartment/admin/merge/` (신규) -- `AdminApartmentMergeController`(`/api/v1/admin/apartments/merge/preview`, `/merge`, `/merge-history`, `/merge-candidates`), `ApartmentMergeService`(검증·잠금·이전·별칭·합계·이력), `ApartmentReferenceMover`(테이블별 이전·충돌 규칙), `ApartmentKaptAliasRepository`, DTO
- `.../batch/apartment/ApartmentSyncProcessor.java`·`ApartmentSyncWriter.java`·`ApartmentSnapshotRepository.java` -- 별칭 kaptCode 처리(INSERT 금지·별칭 갱신·PRIMARY 대표 갱신), Partition 끝 합계 재계산
- `.../batch/matching/ApartmentMatchSnapshotLoader.java` -- ABSORBED 별칭 주소·이름을 대표 id 후보로 인덱스
- `.../apartment/admin/ApartmentDuplicateChecker.java`(223) -- 별칭 이름·주소 후보 포함
- `.../batch/run/IngestJobRunner.java` -- 병합용 `runExclusive(Supplier)`(잠금 + 실행 중 검사) 추가
- `.../global/error/ErrorCode.java` -- `APARTMENT_MERGE_DISTRICT_MISMATCH`, `APARTMENT_MERGE_KAPT_INTO_MANUAL`, `APARTMENT_MERGE_INVALID_TARGET`, `APARTMENT_MERGE_INGEST_RUNNING`, `APARTMENT_MERGE_RENTAL_NOT_ALLOWED`
- 캐시 사용처가 있으면 병합 후 무효화
- `.../demoseed/DemoSeedResetService.java`, `quality/Be033ErdV7ConstraintPostgresTest.java` -- 새 테이블·제약
- 테스트 (신규): `ApartmentReferenceCoveragePostgresTest`(스키마의 `REFERENCES apartment` 전수 = 이전 대상 목록), `ApartmentMergeServicePostgresTest`(정상·찜/이미지 충돌·MANUAL·다른 구·KAPT→MANUAL·롤백·동시), `ApartmentSyncAliasPostgresTest`(병합 후 동기화 새 행 없음·합계·PRIMARY 갱신), `ApartmentMatcherAliasTest`(흡수 주소 매칭), `AdminApartmentMergeControllerTest`
- `docs/API.md`, `docs/ERD.md`, `docs/BATCH_INGEST.md`(별칭·병합 후 동기화·매칭 절)

## Contracts

- REST(관리자, 223과 같은 접두·스위치):
  - `POST /api/v1/admin/apartments/merge/preview` `{representativeId, absorbedIds}` → `{moves: {table: count}, deletions: {apartment_favorite: n, apartment_image: n}, mergedHouseholdCount, mergedParkingSpaceCount, warnings: [..]}`
  - `POST /api/v1/admin/apartments/merge` 같은 body → 200 `{mergeHistoryId, representativeId, moves, deletions}` / 400 / 404 / 409
  - `GET /api/v1/admin/apartments/{id}/merge-history` → 이력 목록
  - `GET /api/v1/admin/apartments/merge-candidates?districtCode=` → `[{aptSeq, apartments: [{id, name, transactionCount}]}]`
  - `GET /api/v1/admin/apartments/{id}`(223) 응답에 `kaptAliases: [{kaptCode, role, name, address}]` 추가
- DB `V70`: 위 Code Map. 207은 V71.
- 배치 계약 변경: ApartmentSyncJob이 별칭 kaptCode를 아파트로 INSERT하지 않는다. 원장 카운터에서 별칭 갱신은 `updated`(값이 바뀐 경우)로 센다. 매처 스냅샷 쿼리 +1(별칭).
- 사용자 API 영향: 흡수 아파트 id는 사라진다(GET 시 404). 대표 아파트 상세의 세대수·주차는 합계.
- 레이어: backend-dev만(화면은 224 연계).

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `V70`, ERD 매니페스트·데모 리셋
- [ ] [backend] 참조 이전기·충돌 규칙·스키마 전수 대조 테스트
- [ ] [backend] 병합 서비스·미리보기·이력·API·ErrorCode, `IngestJobRunner.runExclusive`
- [ ] [backend] ApartmentSyncJob 별칭 처리·합계 재계산
- [ ] [backend] 매처 스냅샷·223 중복 확인 별칭 반영
- [ ] [backend] 테스트 5종
- [ ] [docs] `docs/API.md`, `docs/ERD.md`, `docs/BATCH_INGEST.md`

**Acceptance Criteria:**
- Given 2107(101동, 세대 300)과 2108(102동, 세대 200), 2108에 실거래 34·찜 3(그중 1명은 2107도 찜)·스터디 1·리포트 2·이미지 1(2107도 이미지 있음), when `merge(2107, [2108])`, then 실거래 34·스터디 1·리포트 2가 2107로 이전되고, 찜은 2건 이전·1건 삭제, 이미지 1건 삭제, 2108 행이 없고, 별칭 2행, 2107 `household_count=500`, 이력 1행이다.
- Given 위 병합 후, when ApartmentSyncJob을 실행하면, then 2108의 kaptCode로 새 아파트가 생기지 않고 ABSORBED 별칭 값이 갱신되며 2107 세대수는 두 별칭 값의 합이다.
- Given 위 병합 후, when `11500-49`·도로명 `화곡로68길 103` 거래를 매칭하면, then `Matched(2107, ROAD_ADDRESS)`다.
- Given 스키마의 `REFERENCES apartment` 테이블 목록, then 참조 이전기의 대상 목록과 같다(다르면 테스트 실패).
- Given 이전 도중 예외 주입, then 두 아파트와 모든 참조·별칭·이력이 병합 전과 같다.
- Given 적재 Job 실행 중, when 병합 요청, then 409이고 변경이 없다.
- Given 대표 MANUAL·흡수 KAPT, then 400이다. Given 다른 구, then 400이다. Given 둘 중 하나의 이름에 `임대`, then 400이다.
- Given 저장 거래상 `11500-49`가 2107·2108에, `11710-131`이 오금현대백조·오금현대백조(임대)에 연결, when 후보를 조회하면, then `11500-49`만 후보로 나온다.
- Given 같은 병합 요청 두 개를 동시에, then 한 번만 반영된다.

## Spec Change Log

- 2026-10-23 — 구현 후 Ask First 4건 사용자 결정(FK 없이 값으로 아파트 id를 담는 곳):
  1. `chatbot_message.sources_json`의 APARTMENT `sourceId`: 이전하지 않는다(옛 대화 출처는 404, 영향 작음).
  2. `apartment_rag_document`(`source_id`, `reindex_key` `APARTMENT:{id}`): 이번에 정리하지 않는다. 대표에 APARTMENT 문서가 2개 남는 문제는 AI 재색인 정책에 맡긴다(Deferred).
  3. 223 결손 `reason_detail`의 `candidateApartmentIds`: 이전하지 않는다(옛 기록).
  4. 진행 중인 리포트: 미리보기 경고만 둔다.
- 2026-10-26 사용자 결정(검토 후): D1 — 흡수 대상에 `MANUAL` 아파트 금지(400 `APARTMENT_MERGE_MANUAL_NOT_ALLOWED`). 병합은 K-apt 분할 등록 단지끼리만. 수동 단지는 223 "삭제·이관"으로 정리. 동시 요청·관리자 변경 중 응답은 `tryLock` 409. 상세: `_workspace/2026-10-26-admin-review/fix-request.md`.
- 2026-10-26 기록(2026-10-22 구현 편차, 출처 `_workspace/2026-10-22-238/03_backend-dev_changes.md`):
  - `apartment_kapt_alias.dong_name`(nullable) 추가: 매처 이름키 `ApartmentNameKey.of(name, dongName)`와 223 중복 확인이 동 이름 접두사를 떼려면 단지코드별 동 이름이 필요하다. 감사용 `created_at`도 추가.
  - 대표 세대수 합계 재계산은 Partition 끝이 아니라 Chunk 끝이다. 같은 Chunk 트랜잭션에서 별칭 갱신과 함께 커밋하고 매번 별칭 표 전체로 계산하므로 결과는 같고 Chunk 간 상태·재시작 처리가 필요 없다(BATCH_INGEST 8.10).
  - 연쇄 병합: 이전 병합의 대표를 흡수하면 그 별칭을 모두 새 대표로 옮기고 `ABSORBED`로 바꾼다(이전 대상 표에 `apartment_kapt_alias` 포함, 응답 `moves` 11개 고정 키, 새로 만드는 별칭은 세지 않음).
  - 그 밖: 이미지가 여러 흡수 아파트에만 있으면 최소 id 1건만 이전·나머지 삭제, 같은 회원 찜은 최소 찜 id만 유지, 이력 조회는 흡수 id로도 가능(이력 FK 없음), 404는 기존 `APARTMENT_NOT_FOUND`(`data.missingApartmentIds`), 후보 `districtCode` 생략 시 전체, 참조 이전 시 `updated_at`은 바꾸지 않음, 별칭 kaptCode로 223 전환·별개 확정하면 409.
- 2026-10-26 구현(D1·검토 반영, 출처 `_workspace/2026-10-26-admin-review/03_backend-dev-A_changes.md`):
  - 흡수 대상에 `MANUAL`이 있으면 400 `APARTMENT_MERGE_MANUAL_NOT_ALLOWED`(`data.manualApartmentIds`, `transferPath`). 검사 순서는 시군구 → MANUAL 흡수 → KAPT→MANUAL → 임대. I/O 매트릭스의 "MANUAL 흡수: 별칭 행 없음" 행과 2026-10-22 해석(흡수 대상이 모두 MANUAL이면 대표 PRIMARY 별칭 없음)은 더 이상 도달하지 않는다. 경고 `REPRESENTATIVE_MANUAL`·`ABSORBED_MANUAL`을 없앴고, 후보 추천은 `source='KAPT'`만 낸다.
  - 미리보기 경고 `UNFINISHED_RELINK`: 흡수 아파트를 목표로 한 미완료 재연결(`RUNNING`·`PARTIAL`·`FAILED`, 목표 JSON `apartmentId` 또는 이력 `rule_id` 규칙의 아파트)이 있으면 알린다. 병합 뒤 그 재시도는 226 재시도 목표 확인에서 409 `RELINK_TARGET_INVALID`로 끝난다.
  - 잠금: 병합은 `runExclusive`의 `tryLock`이다. 적재 실행 중뿐 아니라 같은 병합 동시 요청·다른 관리자 변경(223·207·226)이 잠금을 쥔 동안에도 바로 409 `APARTMENT_MERGE_INGEST_RUNNING`이다(먼저 끝난 병합 뒤 늦게 잠금을 잡은 요청이 404가 되는 경로가 아님).
  - V72 `transaction_link_review.apartment_id`, `transaction_relink_history`(목표 JSON), `transaction_relink_item.before/after_apartment_id`처럼 FK 없이 아파트 id를 값으로 담는 컬럼은 병합 때 옮기지 않는다(결정, 238 m1). 흡수 아파트의 검수는 현재 연결과 맞지 않아 보이지 않을 뿐이고 대표 연결은 다시 검수한다. 이력은 당시 기록으로 남긴다. `ApartmentReferenceCoveragePostgresTest`의 FK 없는 허용 목록이 이 결정을 고정한다(V73 이관 이력 2컬럼 포함).
- 2026-10-26 develop 병합 시 BE-071 반영 — 경로 `/api/v1/admin/apartment/**`, APARTMENT 권한, 임시 공개·스위치 제거, 마이그레이션 V41~V45 → V69~V73. 하위 경로 이름은 그대로(예: `/api/v1/admin/apartments` → `/api/v1/admin/apartment/apartments`). 행위자는 인증된 관리자(`AdminPrincipal`)의 관리자 계정 id(`admin_account.id`, 앱 회원 id 아님)이며 컬럼·CHECK 형식(숫자 id, `ADMIN:{id}`)은 그대로다. `AdminApartmentApiConfiguration`·`AdminApartmentApiProperties`·`admin.apartment-api.*`·스위치 테스트는 지우고, 경로 상수는 `AdminApartmentPaths`, 매핑 대조는 `AdminApartmentPathsTest`(모든 매핑이 APARTMENT 경로 묶음 안). 출처 `_workspace/2026-10-26-admin-review/08_backend-dev_admin-guard_changes.md`.
- 2026-10-27 develop 재병합 — develop V60 `property_listing`(FK `apartment_id`)과 V68 `apartment_review_pending`(FK 없는 `apartment_id`)을 병합·이관 참조 이전 대상에 추가(`ApartmentReferenceMover.PLAIN_TABLES`·`UNREFERENCED_TABLES`). `ApartmentReferenceCoveragePostgresTest`가 두 테이블을 잡아 실패해 반영. 마이그레이션은 develop V60·V66~V68과 겹치지 않게 V69~V73.

## Design Notes

- **흡수 행을 지우는 이유:** 흡수 아파트를 남겨 두고 "병합됨" 표시로 숨기면 검색·지도·상세·찜·스터디 등 모든 조회에 필터를 넣어야 한다. 참조를 모두 옮기고 행을 지우면 기존 조회는 그대로 대표 하나만 본다. 대신 흡수 id로 들어오는 옛 링크는 404가 된다(Deferred: 리다이렉트).
- **별칭 표에 PRIMARY도 두는 이유:** 세대수·주차 합계를 단지코드별 최신 값으로 다시 계산하려면 대표 단지코드의 값도 따로 있어야 한다. 대표 `apartment.household_count`는 합계라 원래 값을 덮기 때문이다.
- **같은 시군구만:** 실거래 Partition·매칭 인덱스가 시군구 기준이다. 다른 구 단지를 합치면 매칭 키(`lawd_code|…`)가 맞지 않는다.
- **배치 실행 중 차단:** 병합 도중 동기화가 흡수 단지코드를 처리하면 별칭이 아직 없어 새 행을 INSERT할 수 있다. 162 잠금을 같이 써서 둘이 겹치지 않게 한다.
- **임대 분리(2026-10-22 사용자 결정):** 임대 단지는 별개로 둔다. 임대 세대는 매매 실거래가 거의 없어 분양 단지에 단지 전체 규칙을 걸면 대부분 해결된다.
- **자동 병합 안 함:** 로컬 사례 4건 중 실제 병합 대상은 1건이고, 1건은 매칭 오류로 의심되는 다른 단지 쌍이다. 되돌리기가 없으므로 실행은 관리자 확인으로만 한다.

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests '*ApartmentMatcherAlias*' --tests '*AdminApartmentMergeController*'`
- `cd backend && ./gradlew postgresTest --tests '*ApartmentReferenceCoverage*' --tests '*ApartmentMergeService*' --tests '*ApartmentSyncAlias*' --tests '*Be033ErdV7Constraint*'` -- Docker 필요

**Manual checks (if no CLI):**
- 로컬 DB 복제본에서 등촌우성101동·102동을 병합 → 상세·찜·실거래 확인 → ApartmentSyncJob(강서구 `11500`) 실행 후 행이 다시 생기지 않는지 확인.

## Deferred

- 흡수 아파트 id로 들어오는 옛 링크 리다이렉트(이력 기반) → 필요 시.
- 병합 후 RAG 재색인 요청 → AI 쪽 재색인 정책에 맞춰(병합 후 대표에 APARTMENT 문서 2개가 남는 문제 포함, 2026-10-23 결정).
- 다른 시군구 병합 → 사례 확인 후.
- 화면(224 병합 UI) → FE 이슈.
