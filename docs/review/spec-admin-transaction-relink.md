---
title: '기존 매칭 검수·재매칭 API (ADMIN-BE-003)'
type: 'feature'
created: '2026-10-23'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-226'
context: ['docs/review/spec-admin-transaction-gap-link.md', 'docs/review/spec-apartment-merge.md', 'docs/review/spec-apartment-matcher.md', 'docs/review/spec-ingest-gap-reprocess.md', 'docs/review/spec-ingest-job-restart.md', 'docs/BATCH_INGEST.md', 'docs/API.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 이미 저장된 실거래가 올바른 아파트에 붙어 있는지 확인할 방법이 없다. 잘못 붙은 단지를 고치려 해도 207은 저장 거래에 영향이 있으면 규칙 적용을 막고, 정기 수집은 최근 3개월만 다시 매칭하므로 과거 거래는 그대로 남는다. 부분일치(`NAME_PARTIAL`)는 후보가 하나라는 이유만으로 자동 확정돼 정상 거래로 노출된다(예: 원본 개포자이르네·언주로7길 6·2022년 ↔ 후보 개포자이아파트·개포로109길 69·2004년). 관리자 변경과 배치가 동시에 돌면 옛 스냅샷의 배치가 새 연결을 덮을 수 있다.

**Approach:** ① 저장 거래를 원문(207)·아파트 정보와 대조하는 검수 조회 API와, 연결 단위(aptSeq → 아파트) 검수 상태(미검수·확인·보류)를 만든다. ② 부분일치는 저장하지 않고 검토 필요 결손으로 보류하도록 159·160·161 공통 매처 정책을 바꾼다. ③ aptSeq(+동)·기간을 골라 저장 거래를 다시 연결하는 공통 재연결 엔진을 만들고, 수동 규칙 적용·수정·해제가 이 엔진으로 과거 거래와 PENDING 결손을 함께 처리하게 한다. ④ 모든 변경을 이력으로 남기고, ⑤ 배치·결손 재처리·관리자 변경을 같은 잠금으로 한 번에 하나만 실행한다.

## Boundaries & Constraints

**Always:**
- **인증:** 223과 같다(BE-071 전 permitAll + `admin.apartment-api.enabled`, 운영 기본 꺼짐).
- **부분일치 정책(159·160·161 공통):** 매처가 `NAME_PARTIAL` 단계에서 후보를 찾으면 `Matched`가 아니라 `Unmatched(REVIEW_REQUIRED, candidateIds)`를 돌려준다(후보 1개여도). 저장하지 않으므로 상세·지도·최근 거래·집계에 나타나지 않는다. 관리자가 확정하면 수동 규칙(`MANUAL_RULE`)으로 저장된다. `matcher_version`을 올린다(`match-v2`).
- **이름 일치(`NAME`)는 유지**하되 검수 목록에서 우선 대상으로 정렬한다.
- **배포 시 전환:** 이미 저장된 `match_method='NAME_PARTIAL'` 거래는 재연결 엔진으로 한 번 다시 판정해 `REVIEW_REQUIRED` 결손으로 옮긴다(행 삭제 + 결손, D2와 같은 방식). 운영 절차로 실행하고 이력을 남긴다.
- **검수 단위:** 연결 = `(apt_seq, apt_dong, apartment_id)`. `apt_dong=''`는 단지 전체. 상태 `UNREVIEWED`(기본)·`CONFIRMED`·`ON_HOLD`, 검수자·시각·메모. 확인 당시 근거(`matcher_version`, 활성 규칙 id, 그 aptSeq 원문 최대 id)를 함께 저장하고, 조회 때 현재 값과 다르면 `CONFIRMED`를 `STALE`로 보여 준다(재검수 필요).
- **검수 조회 필터:** 매칭 방식·버전, 원문 없음(`sourceAvailable=false`), 차이 경고(원문 지번·도로명 ↔ 아파트 주소 불일치, 원문 `buildYear` ↔ 아파트 준공연도 3년 이상 차이, 같은 도로명 키 후보 2개 이상), 검수 상태. 차이는 **경고**이며 오매칭 확정 건수로 집계하지 않는다.
- **재연결 엔진(공통 실행 경로):**
  - 입력: `aptSeq`, `aptDong`(`''`=전체), 기간(`fromYm`~`toYm`, 기본 전체), 목표(`ruleApply(apartmentId)` | `ruleUpdate(ruleId, apartmentId)` | `ruleRelease(ruleId)` | `rematch`(현재 규칙·매처로 재판정)), 사유(필수).
  - 미리보기: 범위 안 저장 거래의 변경 전·후 아파트별 건수, 결손이 될 거래 수, 함께 복구될 PENDING 결손 수, 원문이 없어 재판정할 수 없는 거래 수. 데이터 변경 없음.
  - 실행: 규칙 변경(저장·수정·소프트 삭제) → 범위 안 저장 거래를 현재 스냅샷으로 다시 판정 → 결과에 따라 `apartment_id`·`match_method`·`matcher_version` 갱신, 매칭 실패면 행 삭제 + PENDING 결손(D2와 같음) → 범위 안 PENDING 결손은 161 `reprocess`로 복구. 결과를 함께 반환한다.
  - 규칙 기반 판정(`MANUAL_RULE`)은 `apartment_transaction.apt_seq`·`apt_dong`만으로 한다(원문 불필요). 자동 매칭 단계까지 필요한 재판정은 원문(207)이 있어야 하며, 없으면 그 거래는 바꾸지 않고 `skippedNoSource`로 센다.
  - 범위 밖 거래는 바꾸지 않는다. 최근 수집 범위 밖 과거 거래도 처리한다.
  - 거래 500건 묶음 트랜잭션. 묶음 실패 시 그 묶음 롤백 후 중단하고 이력을 `PARTIAL`로 남긴다. 같은 이력의 재시도 API는 아직 처리 안 된 범위를 이어서 수렴시킨다(재연결은 "원하는 상태로 맞추기"라 재실행해도 안전).
- **207 연동:** 207의 규칙 적용이 `existingTransactionsAffected > 0`으로 막히면, 응답에 이 엔진의 미리보기 경로를 안내한다. 207의 단순 적용(저장 거래 영향 0)은 그대로 둔다.
- **규칙 해제:** 엔진의 `ruleRelease`가 D2 삭제 서비스를 쓴다. 떼어낸 거래는 PENDING 결손이 되고, 지운 규칙 표시 때문에 같은 아파트로 자동 매칭되지 않는다. 다른 유효 후보가 없으면 결손으로 남아 일반 조회에서 빠진다. 원문·이력은 보존한다.
- **변경 이력:** `transaction_relink_history`(작업 종류, 범위 JSON, 사유, 목표, 상태 `RUNNING|SUCCEEDED|PARTIAL|FAILED`, 건수 JSON, 처리자, 시작·종료)와 `transaction_relink_item`(이력 id, dedup_key, 변경 전·후 apartment_id, 결과 `RELINKED|DETACHED|UNCHANGED|SKIPPED_NO_SOURCE`). 규칙만 바뀌고 거래 갱신이 끝나지 않았으면 `SUCCEEDED`가 될 수 없다.
- **동시 실행 차단:** 162 `IngestJobRunner`의 잠금(238 `runExclusive`)을 이 엔진과 **207 규칙 적용·제외 생성/해제, 238 병합**에 모두 적용한다. 적재 Job·결손 재처리 Step·다른 관리자 변경이 실행 중이면 409. TransactionSyncJob은 시작 시 스냅샷을 만들고 끝날 때까지 잠금을 쥐므로, 옛 스냅샷 배치가 새 연결을 덮을 수 없다.
- 마이그레이션 V72.

**Ask First:**
- 207 구현이 이미 끝나 잠금 적용을 위해 207 코드를 고쳐야 할 때(고치는 것은 허용, 동작 변경은 보고).
- 배포 시점에 저장된 `NAME_PARTIAL` 거래가 수천 건 이상이라 전환이 오래 걸릴 때.
- 원문 없는 저장 거래가 많아 `rematch`가 의미 없을 때(재수집 207 `recollect` 먼저 필요).
- BE-071이 먼저 머지됐을 때(가드 적용 범위 확인).

**Never:**
- 부분일치 결과를 정상 거래로 저장·노출하지 않는다.
- 차이 경고를 "오매칭 N건"처럼 확정 수치로 집계·표시하지 않는다.
- 규칙만 바꾸고 기존 거래 갱신 없이 성공으로 응답하지 않는다.
- 선택 범위 밖 거래를 바꾸지 않는다.
- 원문·이력을 삭제하지 않는다.
- 배치·재처리·관리자 변경을 동시에 실행하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 부분일치 보류 | 개포자이르네 원문, 같은 법정동 후보 개포자이아파트 1개 | 저장 안 함, `REVIEW_REQUIRED` 결손(후보 id) | — |
| 같은 주소 다른 단지 | 개포주공6단지 원문, 같은 도로명 키에 6·7단지 | 이름으로 6단지 확정(`ROAD_ADDRESS`), 첫 후보 임의 선택 없음 | 이름도 같으면 `AMBIGUOUS_MATCH` |
| 배포 시 전환 | 저장된 `NAME_PARTIAL` 거래 20건 | 20건 삭제 + `REVIEW_REQUIRED` 결손, 이력 1건 | — |
| 검수 조회 | 필터 `matchMethod=NAME`, 경고 있음 | 연결 목록(원문·아파트 비교, 경고 종류) | 경고는 확정 아님 |
| 검수 확인 | 연결 `(X,'',A)` 확인 | `CONFIRMED`, 검수자·근거 저장 | — |
| 확인 무효화 | 확인 후 X 원문 추가 또는 규칙 변경 | 조회 시 `STALE` | — |
| 규칙 적용 + 과거 거래 | X 저장 거래 100건이 A, 규칙 X→B, 기간 전체 | 미리보기 A→B 100건, 실행 후 100건 B(`MANUAL_RULE`), PENDING 결손 복구 결과 포함 | — |
| 기간 제한 | 위와 같되 `fromYm=202401` | 2024-01 이후만 B, 이전은 A 그대로 | — |
| 동 범위 | `aptDong='101'` | 101동 거래만 변경 | — |
| 규칙 해제 | 활성 규칙 X→B 해제, 다른 후보 없음 | 붙어 있던 거래 삭제 + PENDING, 일반 조회에서 빠짐, 원문·이력 유지 | — |
| 원문 없음 | 범위 안 거래 중 원문 없는 5건, `rematch` | 5건 그대로, `skippedNoSource=5` | 재수집 안내 |
| 부분 실패 | 3번째 묶음 DB 오류 | 1·2묶음 커밋, 이력 `PARTIAL`, 재시도로 수렴 | 성공으로 표시 안 함 |
| 동시 실행 | TransactionSyncJob 실행 중 재연결 요청 | 409 | 변경 없음 |
| 207 동시 | 재연결 실행 중 207 규칙 적용 | 409 | — |
| 207 차단 안내 | 207 적용이 기존 영향으로 409 | 응답에 226 미리보기 경로 | — |
| 스위치 꺼짐 | 운영 기본 | 404 | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/resources/db/migration/V72__add_transaction_link_review_and_relink.sql` (신규) -- `transaction_link_review`(apt_seq, apt_dong, apartment_id, status CHECK, reviewed_by, reviewed_at, note, basis_matcher_version, basis_rule_id, basis_source_max_id; UNIQUE(apt_seq, apt_dong, apartment_id)), `transaction_relink_history`, `transaction_relink_item`(인덱스 history_id, dedup_key)
- `.../batch/matching/ApartmentMatcher.java`, `MatchResult`/`GapReasonCode` -- `NAME_PARTIAL` → `Unmatched(REVIEW_REQUIRED)`, `MATCHER_VERSION="match-v2"`
- `.../batch/transaction/*`, `.../batch/gap/TransactionGapReprocessor.java` -- 새 사유 처리(코드 공유로 자동 반영 확인)
- `.../apartment/admin/relink/` (신규) -- `TransactionRelinkEngine`(미리보기·실행·재시도, 500건 묶음, 이력), `TransactionRelinkController`, `TransactionReviewQueryService`(필터·경고 계산), `TransactionLinkReviewService`(상태·근거·STALE 판정), 리포지토리, DTO
- (2026-10-26) 경고 계산은 `.../apartment/admin/warning/SourceWarnings.java`·`SourceWarning.java`(옛 `relink/LinkWarnings`·`relink/domain/LinkWarning`, 207 D5와 공용). 그 밖에 구현에서 생긴 파일: `TransactionLinkController`, `TransactionRelinkHistoryService`, `RelinkJudge`, `RelinkCommand`
- `.../apartment/admin/transaction/AdminMatchRuleService.java`, `AdminExclusionService`(207) -- `runExclusive` 적용, 기존 영향 409 응답에 226 경로 안내
- `.../apartment/admin/merge/ApartmentMergeService.java`(238) -- `runExclusive` 사용 확인
- `.../batch/run/IngestJobRunner.java` -- 결손 재처리 Step·적재 Job·관리자 변경이 같은 잠금을 쓰는지 확인(필요 시 보강)
- `.../global/error/ErrorCode.java` -- `RELINK_INGEST_RUNNING`, `RELINK_SCOPE_INVALID`, `RELINK_HISTORY_NOT_RETRYABLE`
- `.../demoseed/DemoSeedResetService.java`, `quality/Be033ErdV7ConstraintPostgresTest.java`
- `docs/BATCH_INGEST.md` -- 부분일치 정책 변경, 재연결 엔진, 배포 시 전환 절차; `docs/API.md`; `docs/ERD.md`; 164 정합성 점검 SQL에 `NAME_PARTIAL` 저장 거래 0건 점검 추가
- 테스트 (신규): `ApartmentMatcherReviewRequiredTest`(개포자이르네·개포주공6/7), `TransactionRelinkEnginePostgresTest`(적용·기간·동·해제·원문 없음·부분 실패·재시도·범위 밖 불변), `TransactionLinkReviewPostgresTest`(확인·STALE), `TransactionReviewQueryPostgresTest`(필터·경고), `AdminChangeExclusivityTest`(배치·207·238·226 상호 409), 컨트롤러 테스트

## Contracts

- REST(관리자, 223과 같은 접두·스위치):
  - `GET /api/v1/admin/transaction-links?districtCode=&matchMethod=&matcherVersion=&reviewStatus=&warning=&sourceAvailable=&page=&size=` → 연결 목록 `{aptSeq, aptDong, apartment{id,name,address,completionYearMonth}, transactionCount, matchMethods, sourceSample{aptNm, roadAddress, jibun, buildYear}, warnings[], reviewStatus, reviewedBy, reviewedAt}`
  - `GET /api/v1/admin/transaction-links/{aptSeq}/transactions?aptDong=&apartmentId=&page=` → 저장 거래 + 원문
  - `PUT /api/v1/admin/transaction-links/review` `{aptSeq, aptDong, apartmentId, status, note}` → 200
  - `POST /api/v1/admin/relinks/preview` `{aptSeq, aptDong, fromYm?, toYm?, target: {type, apartmentId?, ruleId?}, reason}` → `{changes: [{fromApartmentId, toApartmentId, count}], detachCount, pendingRecoverable, skippedNoSource}`
  - `POST /api/v1/admin/relinks` 같은 body → 202/200 `{historyId, status, counts}` / 409
  - `POST /api/v1/admin/relinks/{historyId}/retry` → `{status, counts}` / 409
  - `GET /api/v1/admin/relinks?aptSeq=&status=` · `GET /api/v1/admin/relinks/{historyId}/items?page=` → 이력
- 매처 계약 변경: `NAME_PARTIAL`은 더 이상 `Matched`로 나오지 않는다. 결손 사유 `REVIEW_REQUIRED` 추가. `MatchMethod.NAME_PARTIAL`은 기존 행 호환·이력용으로 남긴다.
- DB `V72`: 위 Code Map.
- 207 계약 변경: 규칙 적용·제외 API가 실행 중 작업이 있으면 409. 기존 영향 409 응답에 `relinkPreviewPath` 추가.
- 레이어: backend-dev만(화면은 227).

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `V72`, ERD 매니페스트·데모 리셋
- [ ] [backend] 매처 정책 변경(`REVIEW_REQUIRED`, `match-v2`)과 160·161 반영 확인
- [ ] [backend] 재연결 엔진(미리보기·실행·재시도·이력)·검수 상태·검수 조회
- [ ] [backend] 207·238 변경 작업에 `runExclusive` 적용, 207 409 응답 안내
- [ ] [backend] 배포 시 `NAME_PARTIAL` 전환 실행 경로(엔진 `rematch` 범위 = `match_method='NAME_PARTIAL'`)
- [ ] [backend] 정합성 점검 SQL 항목 추가
- [ ] [backend] 테스트 6종
- [ ] [docs] `docs/BATCH_INGEST.md`, `docs/API.md`, `docs/ERD.md`

**Acceptance Criteria:**
- Given 원문 개포자이르네(언주로7길 6, 2022)와 같은 법정동 후보 개포자이아파트(개포로109길 69, 2004) 1개, when 매칭하면, then 저장되지 않고 `REVIEW_REQUIRED` 결손에 후보 id가 있으며, 검수 조회에서 두 주소·연도 차이가 경고로 보인다(오매칭 확정 수치 아님).
- Given 같은 도로명 키의 개포주공6·7단지와 6단지 원문, then 6단지로 매칭된다.
- Given X 저장 거래 100건(2021~2026)이 A, when 재연결 `ruleApply(B)` 기간 전체, then 미리보기 `A→B 100`, 실행 후 100건 모두 B·`MANUAL_RULE`, 이력 `SUCCEEDED`·항목 100건이다. 같은 요청에 `fromYm=202401`이면 2024-01 이전 거래는 A로 남는다.
- Given 활성 규칙 X→B를 `ruleRelease`, 다른 후보 없음, then 붙어 있던 거래가 실거래에서 빠지고 PENDING 결손이 되며, 아파트 B 상세·지도·최근 거래 조회에 나오지 않고, 원문과 이력은 남는다.
- Given 3묶음 중 3번째에서 오류, then 1·2묶음만 반영되고 이력 `PARTIAL`이며, 재시도 후 `SUCCEEDED`이고 중복 변경이 없다.
- Given TransactionSyncJob 실행 중, when 재연결·207 규칙 적용·238 병합을 요청하면, then 모두 409이고 변경이 없다.
- Given 연결 `(X,'',B)` 확인 후 X 원문 새 행 추가, when 검수 목록 조회, then 상태가 `STALE`이다.
- Given 저장된 `NAME_PARTIAL` 거래 20건, when 배포 시 전환을 실행하면, then 20건이 `REVIEW_REQUIRED` 결손으로 옮겨지고 정합성 점검의 "`NAME_PARTIAL` 저장 거래 0건"을 통과한다.

## Spec Change Log
- 2026-10-26 사용자 결정(검토 후): D2 — `RULE_APPLY`·`RULE_UPDATE`·`RULE_RELEASE`는 기간 선택 불가(400), 기간은 `REMATCH`만. D4 — 배포 시 NAME_PARTIAL 정리는 운영 생략(재적재 후 0건, I12로 확인), 문서 명시. AC1 경고 확인은 207 결손 화면(D5) 경로. 상세: `_workspace/2026-10-26-admin-review/fix-request.md`.
- 2026-10-26 기록(2026-10-23 구현 결정, 출처 `_workspace/2026-10-23-226/03_backend-dev_changes.md`):
  1. `IngestJobRunner.runExclusive`를 `lock()`에서 `tryLock()`으로 바꿨다. 관리자 변경(223·238·207·226)끼리, 그리고 Job 등록 순간에 겹친 관리자 변경도 기다리지 않고 409다. 같은 변경의 동시 중복 요청도 뒤 요청이 409다. 실행·재시작·파이프라인 등록은 여전히 `lock()`이라 관리자 변경이 끝날 때까지 기다린다.
  2. 부분일치 후보가 여러 개여도 `REVIEW_REQUIRED`다(이전 `AMBIGUOUS_MATCH`). 스펙 "후보 1개여도"를 부분일치 단계 전체에 적용.
  3. 배포 시 전환은 원문 없는 `NAME_PARTIAL` 거래도 저장 행 값으로 payload를 만들어 `REVIEW_REQUIRED` 결손(후보 = 붙어 있던 아파트)으로 옮긴다. 다음 재처리에서 `APARTMENT_NOT_FOUND`로 바뀌고 후보 id가 빠질 수 있다(BATCH_INGEST 16.7).
  4. `RULE_UPDATE` = 옛 규칙 소프트 삭제 + 새 규칙 INSERT(지운 규칙이 "옛 아파트로 자동 매칭하지 않음" 표시로 남게).
  5. `RULE_RELEASE`: 기간 불가(400), 규칙의 (aptSeq, 동)이 범위와 같아야 함(수정도 같음, 400). D2가 만든 결손 payload를 원문이 있으면 원문으로 바꾼 뒤 복구 단계(161)를 돌린다(다른 유효 후보가 있으면 다시 저장).
  6. 연결 동: 거래 동에 살아 있는 동 규칙이 있으면 그 동, 아니면 `''`. 검수 PUT은 목록과 같은 기준으로 연결이 있어야 하고 없으면 404 `TRANSACTION_LINK_NOT_FOUND`(추가 ErrorCode).
  7. 검수·이력의 apartment id에는 FK가 없고 병합 때 옮기지 않는다(238 참조 전수 테스트 허용 목록 3컬럼).
  8. 실행·재시도는 동기 실행이라 결과 상태와 관계없이 HTTP 200, 응답 `code`(`ADMIN_RELINK_SUCCESS`/`_PARTIAL`/`_FAILED`)로 구분한다(스펙 202/200).
  9. Contracts 밖 엔드포인트 추가: `GET /relinks/{historyId}`, 전환 미리보기·실행(`/relinks/name-partial-conversion[/preview]`).
  10. 재시도 대상은 `PARTIAL`·`FAILED`와 서버 중단으로 남은 `RUNNING`. `SUCCEEDED`만 409.
  11. 항목에 `UNCHANGED`·`SKIPPED_NO_SOURCE`도 기록한다. `RELINKED`는 아파트가 바뀐 경우만(방식·버전만 바뀌면 행은 갱신하되 `UNCHANGED`).
  12. 복구 범위는 payload의 aptSeq(+동)과 계약월이 기간 안인 PENDING 결손(`byGapIds`). 방금 떼어낸 결손도 포함돼 `retry_count`가 1 오를 수 있다.
  13. `sourceAvailable`: true는 연결의 모든 거래에 원문 있음, 필터 false는 원문 없는 거래가 하나라도 있음. `sourceMissingCount` 동반.
  14. `ADDRESS_MISMATCH`: 아파트에 지번 컬럼이 없어 원문 `jibun`은 비교하지 않는다. 도로명은 매처 스냅샷 도로명 키 후보(흡수 별칭 포함)에 그 아파트가 있는지로 보고, 원문 법정동 ≠ 아파트 법정동도 경고한다.
  15. 미리보기 응답 추가 필드: `targetTransactions`, `unchangedCount`, `detachReasons`, `ruleId`, `ingestRunning`.
  16. 207 제외 생성의 저장 거래 409에는 재연결 안내를 붙이지 않았다(제외는 재연결 목표가 아님).
- 2026-10-26 구현(D2·D4·검토 반영, 출처 `_workspace/2026-10-26-admin-review/03_backend-dev-B_changes.md`):
  - D2: `RelinkCommand.of`(미리보기·실행 공통)가 `RULE_APPLY`·`RULE_UPDATE`·`RULE_RELEASE`에 `fromYm`/`toYm`가 오면 400 `RELINK_SCOPE_INVALID`(`field`는 값이 온 쪽). 기간은 `REMATCH`만이고 "기간 밖은 그대로"도 `REMATCH`에만 해당한다.
  - D4: 코드는 그대로 둔다. 운영은 226 배포 뒤 재적재하므로 `NAME_PARTIAL` 저장 거래가 0건이라 16.6 전환을 생략하고 I12로 0건을 확인한다. 전환은 로컬·스위치가 켜진 환경에서만 실행한다(BATCH_INGEST 13.7·16.6).
  - 재시도 목표 확인: 재시도 전 목표 규칙·아파트가 아직 유효한지 본다. 무효(규칙 삭제 `RULE_DELETED`, 규칙 아파트 변경 `RULE_TARGET_CHANGED`, 병합·이관으로 목표 아파트 없음 `APARTMENT_NOT_FOUND`)면 거래를 바꾸지 않고 이력을 `FAILED`(`last_error=RELINK_TARGET_INVALID:{cause}`)로 끝낸 뒤 409 `RELINK_TARGET_INVALID`(`data: historyId, cause, reason`)를 던진다. 규칙을 아직 바꾸지 않은 이력은 실행 전 검사를 다시 하고 그 오류 코드를 cause로 쓴다. 해제·재판정·전환은 고정 목표가 없어 검사하지 않는다.
  - 기동 시 정리(`InterruptedExecutionRecovery`): 같은 잠금 안에서 `RUNNING` 재연결 이력을 끝낸다. 무엇이든 커밋했으면(`rule_changed`, `last_transaction_id>0`, `transactions_done`) `PARTIAL`, 아니면 `FAILED`이고 `last_error='INTERRUPTED'`는 공통이다(요청은 FAILED였으나 엔진의 "커밋했으면 PARTIAL" 정의에 맞춤, 둘 다 재시도 가능). `RecoveryResult.relinkHistories` 추가.
  - 해제 집계 대조: 미리보기 `ruleDetachCount`(= 실행 `counts.ruleDetached`)와 실행 `counts.recoveredTo`(이 이력의 `DETACHED` 항목 중 복구 뒤 다시 저장된 거래를 아파트별로 센 값, 복구 단계 뒤 DB에서 다시 셈)를 추가했다.
  - `MATCH_RULE_CONFLICT`의 `data` 키를 207과 같은 `relinkRequest`(RULE_UPDATE 요청 형태, `AdminMatchRuleService.relinkRequest`)로 통일하고 `suggestedTarget`을 없앴다. 오류 문구도 RULE_UPDATE 안내로 바꿨다.
  - 경고 계산 `LinkWarnings`/`LinkWarning`을 공용 `apartment/admin/warning/SourceWarnings`/`SourceWarning`으로 옮겼다(207 D5와 공유, API 경고 이름은 그대로).
  - 잠금: 재연결 미리보기 외 변경은 `runExclusive`(`tryLock`)라 적재 실행 중, 같은 재연결의 동시 요청, 다른 관리자 변경 중 모두 409 `RELINK_INGEST_RUNNING`이다.
- 2026-10-26 develop 병합 시 BE-071 반영 — 경로 `/api/v1/admin/apartment/**`, APARTMENT 권한, 임시 공개·스위치 제거, 마이그레이션 V41~V45 → V69~V73. 하위 경로 이름은 그대로(예: `/api/v1/admin/apartments` → `/api/v1/admin/apartment/apartments`). 행위자는 인증된 관리자(`AdminPrincipal`)의 관리자 계정 id(`admin_account.id`, 앱 회원 id 아님)이며 컬럼·CHECK 형식(숫자 id, `ADMIN:{id}`)은 그대로다. `AdminApartmentApiConfiguration`·`AdminApartmentApiProperties`·`admin.apartment-api.*`·스위치 테스트는 지우고, 경로 상수는 `AdminApartmentPaths`, 매핑 대조는 `AdminApartmentPathsTest`(모든 매핑이 APARTMENT 경로 묶음 안). 출처 `_workspace/2026-10-26-admin-review/08_backend-dev_admin-guard_changes.md`.

## Design Notes

- **부분일치를 "저장 후 숨김"이 아니라 "결손"으로 둔 이유:** 숨김 플래그를 두면 상세·지도·최근 거래·통계 등 모든 사용자 조회에 필터를 넣어야 하고, 하나라도 빠지면 노출된다. 결손으로 두면 `apartment_transaction`에 있는 것만 노출된다는 기존 규칙이 그대로 지켜진다. 관리자가 확정하면 수동 규칙으로 저장된다.
- **검수 단위를 연결로 둔 이유:** 거래는 수십만 건이라 거래 단위 검수는 불가능하다. 같은 aptSeq(+동)의 거래는 같은 근거로 붙으므로 연결 하나를 확인하면 그 거래 전체를 확인한 것으로 본다.
- **STALE 판정을 조회 때 하는 이유:** 원문 추가·규칙 변경·매처 버전 변경마다 검수 상태를 갱신하는 트리거를 두면 배치 경로 곳곳을 고쳐야 한다. 확인 당시 근거만 저장하고 비교해 보여 주면 된다.
- **같은 잠금을 모든 변경에 쓰는 이유:** TransactionSyncJob은 시작 시 스냅샷을 만든다. 실행 중 관리자가 규칙을 바꾸면 Job이 옛 스냅샷으로 같은 거래를 다시 판정해 D2 규칙(매칭 실패 시 행 삭제)으로 방금 연결한 거래를 지울 수 있다. 초기 운영은 단순하게 한 번에 하나만 실행한다(Jira 결정).
- **재시도 수렴:** 재연결은 "범위 안 거래를 현재 규칙·매처의 판정 결과로 맞춘다"는 작업이라, 같은 입력으로 다시 실행해도 이미 맞춰진 거래는 `UNCHANGED`다.

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests '*ApartmentMatcherReviewRequired*' --tests '*Relink*Controller*'`
- `cd backend && ./gradlew postgresTest --tests '*TransactionRelink*' --tests '*TransactionLinkReview*' --tests '*TransactionReviewQuery*' --tests '*AdminChangeExclusivity*' --tests '*Be033ErdV7Constraint*'` -- Docker 필요(Postgres 테스트 일괄 실행 시점은 사용자와 확인)

**Manual checks (if no CLI):**
- 로컬 복제본에서 aptSeq 하나를 A→B로 재연결(기간 전체) → 상세 화면 실거래·원장·이력 확인 → 규칙 해제 후 조회에서 빠지는지 확인.

## Deferred

- 거래 단위 검수 → 범위 밖.
- 재연결 비동기 실행·진행률(대량 범위) → 필요 시(현재는 aptSeq 단위라 동기 실행).
- 다중 인스턴스 동시 실행 제어 → 162 전제와 같이.
- BE-071 가드 적용 → 223·207·238과 함께.
