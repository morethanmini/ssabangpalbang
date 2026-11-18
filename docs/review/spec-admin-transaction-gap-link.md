---
title: '실거래 원본 보관·미매칭 수동 연결 API (ADMIN-BE-002)'
type: 'feature'
created: '2026-10-22'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-207'
context: ['docs/review/spec-apartment-merge.md (238, 작성 예정)', 'docs/BATCH_INGEST.md', 'docs/review/spec-transaction-sync-job.md', 'docs/review/spec-apartment-matcher.md', 'docs/review/spec-ingest-gap-reprocess.md', 'docs/review/spec-admin-apartment-registry.md', 'docs/API.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 매칭에 실패한 실거래는 `ingest_gap`에 PENDING으로 쌓이지만, 관리자가 이를 단지별로 보고 연결할 API가 없다. 성공한 거래는 정규화된 값만 남아 원문(지번·건축연도·단지명 표기 등)을 확인할 수 없고, 같은 dedup_key로 합쳐지기 전 원문들의 차이도 볼 수 없어 연결 근거가 부족하다. 연결하지 않을 거래(데이터 오류·대상 아님)를 계속 PENDING으로 두면 목록이 묻히는데, `IGNORED` 한 번으로는 다음 수집에서 같은 결손이 또 생긴다.

**Approach:** ① 실거래 수집 때 성공·실패 API 원문을 **내용이 다른 것만** 별도 테이블에 보관해 거래·결손과 연결한다. ② PENDING 실거래 결손을 aptSeq별로 묶어 동·기간·사유로 펼쳐 보는 조회 API를 만든다. ③ 단지 전체 또는 특정 동을 골라 수동 매칭 규칙을 저장하고, 적용 전 영향(복구될 결손 수, 기존 저장 거래 영향)을 미리 보여 준 뒤 161 재처리로 결손을 복구한다. ④ 개별 거래·단지(동) 단위 제외 규칙을 두어 정규 수집·재처리에서 같은 결손이 다시 생기지 않게 하고, 해제하면 다시 처리한다. 기존 저장 거래를 바꾸는 일은 226이 맡는다.

## Boundaries & Constraints

**Always:**
- **인증:** 223과 같은 방식(2026-10-22 결정). BE-071 전까지 `/api/v1/admin/**` permitAll, `admin.apartment-api.enabled` 스위치(로컬·테스트 `true`, 운영 기본 `false`, 꺼지면 404). 처리자 표기는 로그인 회원 id, 없으면 `ADMIN:0`.
- **원문 보관(`transaction_source_record`):** TransactionSyncJob이 받은 모든 항목(매칭 성공·결손·제외 모두)의 원문을 `content_hash`(정규화 JSON의 sha256) 기준으로 UPSERT한다. 새 내용이면 INSERT, 같은 내용이면 `last_seen_run_key`·`last_seen_at`·`seen_count`만 갱신한다. 연결 키: `dedup_key`(계산 가능할 때), `gap_key`, `lawd_code`, `deal_ym`. 원문 필드: 160 payload 전체 + `jibun`, `buildYear`. 서비스 키 등 요청 값은 넣지 않는다. Chunk 커밋과 같은 트랜잭션에서 쓴다.
- `AptTradeClient`·`AptTradeItem`에 `jibun`, `buildYear` 파싱을 추가한다(160 payload에도 포함).
- 원문이 없는 거래(이 기능 배포 전 저장분)는 조회 응답에 `sourceAvailable=false`로 표시하고, 원문이 있는 것처럼 보여 주지 않는다.
- **원문 보완 재수집:** `POST /api/v1/admin/transactions/recollect {lawdCodes, fromYm, toYm}`는 162/163 `IngestJobRunner`를 거쳐 지정 구·기간만 `transactionSyncJob`을 실행한다(새 optional identifying 파라미터 `lawdCodes`). 아파트 Job은 돌리지 않는다. 실행 중이면 409.
- **결손 묶음 조회:** PENDING 실거래 결손을 `payload.aptSeq` 기준으로 묶는다. 묶음마다 건수, 단지명 표기 목록, 시군구·법정동, 도로명·지번·건축연도(원문 기준), 동별·계약월별·사유별 건수, 후보 apartment id(159 `Unmatched.candidateIds` 합집합), 연결된 활성 수동 규칙, 이 aptSeq의 기존 저장 거래 수와 연결 단지 목록을 준다.
- **규칙 미리보기 `preview`:** 입력 `(aptSeq, aptDong, apartmentId)`. `aptDong=''`는 단지 전체. 반환:
  - `pendingGapsCovered`(이 규칙으로 다시 매칭될 PENDING 결손 수), `pendingGapsNotCovered`(같은 aptSeq지만 동이 달라 안 덮이는 수)
  - `existingTransactionsAffected`: 이 aptSeq(+동)으로 이미 저장된 거래 중 `apartment_id`가 다른 것의 수
  - `representable`·`blockReason`: 아래 규칙으로 판정
- **적용 가능 조건(`representable`):**
  - `existingTransactionsAffected > 0`이면 **적용 불가**(`EXISTING_TRANSACTIONS_AFFECTED`, 226 재매칭 경로 필요).
  - 분할 단지 차단은 하지 않는다(2026-10-22 사용자 결정: 분할 단지는 S15P31F104-238 단지 병합으로 먼저 하나로 합친다). 대신 그 aptSeq의 후보가 둘 이상이거나 저장 거래가 둘 이상의 아파트에 걸쳐 있으면 미리보기에 `splitComplexWarning=true`와 후보 id를 담아 "먼저 병합(238)"을 안내한다. 적용은 막지 않는다.
  - 동 규칙인데 그 동 결손이 0건이면 적용 불가(`NOTHING_TO_COVER`).
  - 대상 아파트가 없으면 404.
- **규칙 적용 `apply`:** `preview`를 서버에서 다시 계산해 적용 가능할 때만 규칙을 저장(같은 활성 규칙이 이미 같은 아파트로 있으면 그대로 반환, 다른 아파트면 409)하고, 이어서 161 `TransactionGapReprocessor.reprocess(byAptSeq(+동), "ADMIN:{id}")`를 실행해 결과(해결·여전히 실패·건너뜀)를 함께 반환한다. 규칙 저장과 재처리는 별도 트랜잭션이며, 재처리가 실패해도 규칙은 남고 다음 정기 실행이 처리한다(응답에 표시).
- **규칙 삭제:** 기존 `ApartmentMatchRuleDeletionService.delete(ruleId, "ADMIN:{id}")`(D2)를 그대로 노출한다. 응답에 떼어낸 거래 수를 담는다. 삭제 전 미리보기로 영향받는 저장 거래 수를 보여 준다.
- **제외 규칙(`ingest_exclusion_rule`):** 범위 `TRANSACTION`(gap_key 1개) 또는 `COMPLEX`(aptSeq + 선택 aptDong). 사유(필수 1~500자)·처리자·시각을 저장하고 소프트 삭제(`deleted_at`, `deleted_by`)한다.
  - 정규 수집(160)과 재처리(161)는 매칭 **전에** 제외 규칙을 확인한다. 제외된 거래는 저장하지도, 결손을 만들지도 않고 원장 `excluded_count`로 센다. 원문은 보관한다.
  - 제외 생성 시 범위 안의 PENDING 결손은 `IGNORED`(`resolved_by=ADMIN:{id}`, `exclusion_rule_id` 기록)로 바꾼다.
  - 범위 안에 이미 저장된 거래가 있으면 제외 생성 불가(`EXISTING_TRANSACTIONS_AFFECTED`, 226).
  - 제외 해제 시 그 규칙으로 IGNORED된 결손을 PENDING으로 되돌리고(같은 키 PENDING이 있으면 그쪽을 남김) 즉시 재처리한다.
- 원장 불변식이 `fetched = matched + gap + excluded`로 바뀐다. 164 정합성 점검 SQL I1을 함께 고친다.
- 동시 요청: 같은 `(aptSeq, aptDong)` 규칙 적용·제외 생성은 행 잠금 + 부분 UNIQUE로 한 번만 반영한다. 재처리는 161 `SKIP LOCKED`에 맡긴다.

**Ask First:**
- S15P31F104-238(단지 병합)이 머지되지 않은 상태에서 착수해야 할 때(207은 238 이후 착수가 원칙).
- 원문 보관 용량이 예상(전체 재적재 약 24만 행 + 이후 내용 변경분)보다 크게 늘 때.
- `jibun`·`buildYear`가 실제 응답에 없거나 필드 이름이 다를 때.
- 226이 먼저 머지돼 기존 저장 거래 변경 경로가 생겼을 때(`EXISTING_TRANSACTIONS_AFFECTED` 차단을 그 경로로 바꿀지).
- 마이그레이션 번호(223 V69, 238 V70, 이 스펙 V71)가 이미 쓰였을 때.

**Never:**
- 이미 저장된 거래의 `apartment_id`를 이 API로 바꾸지 않는다(226). 규칙 삭제(D2 기존 서비스)는 예외로 노출만 한다.
- `IGNORED` 상태만으로 영구 제외를 표현하지 않는다(제외 규칙 테이블이 기준).
- 동 규칙인데 동 정보가 없는 결손을 강제로 그 동에 연결하지 않는다.
- 원문에 서비스 키·관리자 세션 값을 저장하지 않는다. 원문 테이블을 삭제·덮어쓰기로 정리하지 않는다(보관 정책은 Deferred).
- 공공데이터 API를 조회 API 안에서 직접 부르지 않는다(재수집은 Job으로만).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 원문 신규 | 처음 보는 거래 | `transaction_source_record` 1행, `seen_count=1` | Chunk와 같은 트랜잭션 |
| 원문 반복 | 같은 내용 재수집 | 행 수 불변, `seen_count+1`, `last_seen_*` 갱신 | — |
| 원문 정정 | 같은 dedup_key, 가격만 다름 | 새 행 추가(같은 dedup_key 2행) | — |
| 쌍둥이 원문 | 같은 dedup_key로 합쳐지는 두 원문 | 두 원문 모두 보관 | — |
| 원문 없는 거래 | 배포 전 저장분 | `sourceAvailable=false` | — |
| 결손 묶음 조회 | aptSeq `X` PENDING 12건(동 101·102, 2개월) | 묶음 1개, 동·월·사유별 건수, 후보 id | — |
| 미리보기 정상 | `X`, 단지 전체, 저장 거래 0 | `pendingGapsCovered=12`, `representable=true` | — |
| 동 규칙 | `X`, `aptDong='101'` | 101동 결손만 covered, 102동은 notCovered | — |
| 적용 | 위 정상 | 규칙 1행, 결손 12건 RESOLVED, 실거래 12행 `MANUAL_RULE` | — |
| 적용 반복 | 같은 요청 두 번(동시 포함) | 규칙 1행, 결손 중복 처리 없음 | 부분 UNIQUE·SKIP LOCKED |
| 다른 아파트로 같은 규칙 | 활성 규칙 `X→A` 있는데 `X→B` | 409 | 삭제 후 다시 만들기 |
| 기존 거래 영향 | `X`로 저장된 거래 5건이 아파트 A, 규칙 대상 B | `existingTransactionsAffected=5`, 적용 409 | 226 필요 |
| 분할 단지 의심 | `X` 후보가 A·B 두 아파트 | 미리보기 `splitComplexWarning=true`+후보, 적용은 가능 | 238 병합 안내 |
| 동 없음 | 결손 aptDong 빈 값, 동 규칙 요청 | `NOTHING_TO_COVER` | — |
| 재처리 실패 | 규칙 저장 후 재처리 DB 오류 | 규칙 유지, 응답 `reprocess.failedWithError>0` | 다음 정기 실행이 처리 |
| 규칙 삭제 | 활성 규칙 삭제 | D2: 규칙 소프트 삭제, 붙어 있던 거래 떼어내 PENDING | 떼어낸 수 응답 |
| 개별 제외 | gap 1건 제외 | 결손 IGNORED(규칙 id), 다음 수집에서 결손 미생성, `excluded_count+1` | — |
| 단지 제외 | aptSeq `Y` 제외 | `Y` PENDING 전부 IGNORED, 이후 수집·재처리에서 미생성 | — |
| 저장 거래 있는 제외 | `Y`로 저장된 거래 있음 | 409 | 226 |
| 제외 해제 | 규칙 삭제 | 해당 IGNORED → PENDING, 즉시 재처리 | — |
| 재수집 | `recollect(11680, 202107~202112)` | 202 + runKey, 그 구·기간만 실거래 Job | 실행 중 409 |
| 스위치 꺼짐 | 운영 기본 | 모든 관리자 API 404 | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/resources/db/migration/V71__add_transaction_source_and_exclusion.sql` (신규) -- `transaction_source_record`(id, content_hash UNIQUE, dedup_key, gap_key, lawd_code, deal_ym, payload JSONB, first/last_seen_run_key, first/last_seen_at, seen_count; 인덱스 dedup_key, gap_key, (lawd_code, deal_ym)), `ingest_exclusion_rule`(id, scope CHECK `TRANSACTION|COMPLEX`, gap_key, apt_seq, apt_dong, reason, created_by, created_at, deleted_at, deleted_by; 활성 규칙 부분 UNIQUE), `transaction_ingest_task.excluded_count INT NOT NULL DEFAULT 0`(+ CHECK ≥0), `ingest_gap.exclusion_rule_id BIGINT`
- `.../apartment/dataload/client/AptTradeClient.java`, `dto/AptTradeItem.java` -- `jibun`, `buildYear`
- `.../batch/transaction/TransactionSyncProcessor.java`·`TransactionSyncWriter.java` -- 원문 UPSERT, 제외 판정(매칭 전), `excluded_count` 누적
- `.../batch/transaction/TransactionSyncJobConfig.java`·`TransactionPartitioner.java`·`TransactionSyncJobParametersValidator.java` -- optional `lawdCodes` 파라미터
- `.../batch/gap/TransactionGapReprocessor.java` -- 제외 판정 적용, scope에 `byAptSeqAndDong` 추가
- `.../batch/ledger/IngestTaskLedgerRepository.java` -- `excluded_count`
- `.../batch/run/IngestJobRunner.java` -- `startTransactionRecollect(lawdCodes, fromYm, toYm, trigger)`
- `.../batch/source/TransactionSourceRepository.java` (신규, JdbcTemplate)
- `.../batch/exclusion/IngestExclusionRuleRepository.java`·`IngestExclusionService.java` (신규)
- `.../apartment/admin/transaction/` (신규) -- `AdminTransactionGapController`, `AdminMatchRuleController`, `AdminExclusionController`, `AdminTransactionGapQueryService`, `AdminMatchRuleService`(preview/apply/delete 래핑), DTO
- `.../global/error/ErrorCode.java` -- `MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED`, `MATCH_RULE_NOTHING_TO_COVER`, `MATCH_RULE_CONFLICT`, `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED`
- `backend/src/main/resources/db/ops/batch_ingest_consistency_check.sql` -- I1에 `excluded_count` 반영, 원문 연결 점검 추가(저장 거래 중 원문 없는 것 수는 정보용)
- `.../demoseed/DemoSeedResetService.java`, `quality/Be033ErdV7ConstraintPostgresTest.java` -- 새 테이블·제약 반영
- 테스트 (신규): `TransactionSourceRecordPostgresTest`, `AdminMatchRulePreviewApplyPostgresTest`(정상·동 규칙·기존 영향·분할·반복·동시), `IngestExclusionPostgresTest`(생성·수집 미생성·해제 재처리·저장 거래 차단), `AdminTransactionGapQueryPostgresTest`, 컨트롤러 테스트(검증·404 스위치), `TransactionSyncJobPostgresTest` 보강(원문·제외·`lawdCodes`)
- `docs/API.md` -- 관리자 실거래 API 절, `docs/BATCH_INGEST.md` -- 원문 보관·제외 규칙·불변식 변경, `docs/ERD.md`
- (2026-10-26 추가) `.../apartment/admin/warning/SourceWarnings.java`·`SourceWarning.java` -- 결손 후보 경고(D5, 226과 공용)

## Contracts

- REST(관리자, 223과 같은 접두·스위치):
  - `GET /api/v1/admin/transaction-gaps/groups?districtCode=&reasonCode=&page=&size=` → 묶음 목록
  - `GET /api/v1/admin/transaction-gaps?aptSeq=&aptDong=&fromYm=&toYm=&reasonCode=&page=&size=` → 결손 목록(payload, 시도 키, 후보, 원문 id)
  - `GET /api/v1/admin/transaction-sources?dedupKey=|gapKey=` → 원문 목록(`sourceAvailable`)
  - `POST /api/v1/admin/match-rules/preview` `{aptSeq, aptDong, apartmentId}` → `{pendingGapsCovered, pendingGapsNotCovered, existingTransactionsAffected, representable, blockReason, splitComplexWarning, candidateApartmentIds}`
  - `POST /api/v1/admin/match-rules` 같은 body → 201 `{ruleId, reprocess: {targeted, resolved, stillFailed, skipped, failedWithError}}` / 409(`blockReason` 코드) / 404
  - `GET /api/v1/admin/match-rules?aptSeq=&includeDeleted=` → 규칙 목록
  - `POST /api/v1/admin/match-rules/{id}/delete-preview` → `{attachedTransactions}`; `DELETE /api/v1/admin/match-rules/{id}` → `{status, detachedTransactions}`
  - `POST /api/v1/admin/exclusions` `{scope, gapId | (aptSeq, aptDong?), reason}` → 201 `{exclusionId, ignoredGaps}` / 409
  - `GET /api/v1/admin/exclusions?includeDeleted=`; `DELETE /api/v1/admin/exclusions/{id}` → `{reopenedGaps, reprocess}`
  - `POST /api/v1/admin/transactions/recollect` `{lawdCodes, fromYm, toYm}` → 202 `{runKey}` / 409
- DB `V71`: 위 Code Map.
- 배치 계약 변경: `transactionSyncJob` optional `lawdCodes`(없으면 설정 전체), 원장 `excluded_count`, 불변식 `fetched = matched + gap + excluded`. 160 payload에 `jibun`, `buildYear` 추가.
- 226과의 계약: `existingTransactionsAffected > 0` 차단은 226의 기존 거래 재매칭 경로가 생기면 그 경로로 넘기는 지점이다.
- 레이어: backend-dev만(화면은 225).

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `V71`, ERD 매니페스트·데모 리셋
- [ ] [backend] `AptTradeClient`·`AptTradeItem` 필드 추가, 원문 저장소, 160 Writer·Processor 원문·제외 연결
- [ ] [backend] 제외 규칙 저장소·서비스, 160·161 제외 판정, 원장 `excluded_count`
- [ ] [backend] `lawdCodes` 파라미터, `IngestJobRunner.startTransactionRecollect`
- [ ] [backend] 결손 묶음 조회, 규칙 미리보기·적용·삭제, 제외 API, 재수집 API, ErrorCode
- [ ] [backend] 정합성 점검 SQL I1 수정
- [ ] [backend] 테스트 6종
- [ ] [docs] `docs/API.md`, `docs/BATCH_INGEST.md`, `docs/ERD.md`

**Acceptance Criteria:**
- Given 실거래 Job이 같은 Partition을 두 번 수집, then `transaction_source_record` 행 수는 첫 수집 항목 수와 같고 `seen_count=2`다. 가격만 바뀐 거래가 오면 그 dedup_key의 원문이 2행이 된다.
- Given aptSeq `X` PENDING 결손 12건(101동 7, 102동 5), when 묶음 조회, then 1개 묶음에 동별 7·5, 원문의 지번·건축연도가 있다.
- Given `X`로 저장된 거래 0건, when `preview(X,'',A)`, then `pendingGapsCovered=12, existingTransactionsAffected=0, representable=true`이고, `apply` 후 규칙 1행, 결손 12건 `RESOLVED/ADMIN:{id}`, 실거래 12행 `MANUAL_RULE`·`apartment_id=A`다.
- Given `preview(X,'101',A)`, then covered 7, notCovered 5다.
- Given `X`로 저장된 거래 5건이 아파트 B, when `apply(X,'',A)`, then 409 `MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED`이고 규칙·거래·결손 변화가 없다.
- Given 같은 `apply` 요청을 두 스레드가 동시에, then 활성 규칙 1행이고 결손은 각각 한 번만 RESOLVED된다.
- Given aptSeq `Y` 단지 제외 생성, then `Y` PENDING 결손이 모두 `IGNORED`(exclusion_rule_id 기록)이고, 다음 실거래 Job에서 `Y` 거래는 결손·저장 없이 `excluded_count`로만 세며 원장이 `fetched = matched + gap + excluded`를 만족한다.
- Given 위 제외를 해제, then 그 결손들이 PENDING으로 돌아오고 재처리 결과가 응답에 있다.
- Given `recollect([11680], 202107, 202112)`, then 202와 runKey, 원장에 11680 × 6개월 Partition만 생긴다.
- Given 스위치 꺼짐, when 어떤 관리자 실거래 API를 호출하면, then 404이고 데이터 변경이 없다.

## Spec Change Log
- 2026-10-26 사용자 결정(검토 후): D3 — 제외 해제 시 범위 안 `transaction_source_record`로 PENDING 결손을 다시 만들어 재처리(`recreatedFromSource`). D5 — 결손 묶음·목록에 후보 아파트별 주소·준공연도 차이 경고(226 경고 규칙 공용화). 재수집은 `tryLock` 409. 상세: `_workspace/2026-10-26-admin-review/fix-request.md`.
- 2026-10-26 기록(2026-10-23 구현 편차, 출처 `_workspace/2026-10-22-207/03_backend-dev_changes.md`):
  1. 재수집뿐 아니라 규칙 적용·삭제, 제외 생성·해제와 즉시 재처리도 `IngestJobRunner.runExclusive` 안에서 실행한다(적재 중 409 `ADMIN_TRANSACTION_INGEST_RUNNING`). Job은 시작 때 만든 매칭·제외 스냅샷으로 끝까지 수집하고, 수집 Writer와 재처리가 동시에 돌면 교착이 날 수 있기 때문이다(BATCH_INGEST 11.4·15.5). 조회·미리보기는 막지 않고 미리보기에 `ingestRunning`을 준다.
  2. 제외 판정은 Processor(매칭 전)에서 JobExecution마다 한 번 읽은 스냅샷으로 한다(재처리도 실행마다 1회).
  3. 쌍둥이 원문 보관을 위해 Reader 출력 타입을 `TradeReadItem(original, item)`으로 바꿨다(`TransactionSyncProcessor.process(AptTradeItem)`은 유지).
  4. RAW 결손 키는 기존 17필드(`TradeNormalizer.keyPayload`)로만 계산한다(`jibun`·`buildYear` 추가로 키가 바뀌지 않게).
  5. 후보 아파트 id는 새 컬럼 없이 `ingest_gap.reason_detail` 앞에 `candidateApartmentIds=1,2 `로 남긴다(223 형식 재사용, 1,000자에서 잘려도 남도록 앞). 207 배포 뒤 기록·재처리된 결손부터 있다.
  6. 원문의 `lawd_code`·`deal_ym`·run_key는 원장 행에서 가져온다(`INSERT … SELECT FROM transaction_ingest_task`). `seen_count`는 항목 단위다.
  7. V71 추가 제약: `ingest_gap.exclusion_rule_id` FK·부분 인덱스, CHECK(content_hash 형식, seen_count ≥ 1, 사유 1~500자, 처리자 형식, 삭제 일관성). 제외 규칙 `created_by`·`deleted_by`는 member id가 아니라 `ADMIN:{id}` 문자열(`ingest_gap.resolved_by`와 같음). `TRANSACTION` 규칙은 `gap_key`만 저장.
  8. 응답 확장(추가 필드만): 미리보기 `activeRule`·`ingestRunning`, `reprocess.status`(`COMPLETED`/`FAILED`/`NOT_RUN`)·`excluded`, 적용·제외 생성 `created`, 재수집 `jobExecutionId`·`lawdCodes`·기간.
  9. 상태 코드: 규칙 적용·제외 생성은 새로 만들면 201, 같은 규칙이 이미 있으면 200(`*_ALREADY_EXISTS`). `NOTHING_TO_COVER`도 409.
  10. `pendingGapsNotCovered`는 "다른 동"뿐 아니라 덮이지 않는 모든 결손(동 정보 없음, sggCd·umdCd 형식 오류, 제외 범위, 다른 동 규칙 우선, payload 읽기 실패)을 센다. covered는 재처리와 같은 코드로 판정한다.
  11. 단지 전체 규칙의 `existingTransactionsAffected`는 살아 있는 동 규칙이 따로 있는 동의 저장 거래를 뺀다(매처가 동 규칙을 먼저 쓴다).
  12. 재수집 구 코드는 `batch.ingest.lawd-codes` 안의 값만 받는다(400). Job 파라미터 검증은 형식만 본다. 재수집은 일반 수집과 같은 `transactionSyncJob`이라 마지막 재처리 Step까지 실행한다.
  13. 결손 묶음은 payload에 aptSeq가 있는 결손만 낸다(aptSeq 없는 RAW 결손은 목록·거래 제외로 다룬다).
  14. 제외 해제로 되돌린 결손의 `exclusion_rule_id`는 NULL로 비운다(같은 키 PENDING이 있어 되돌리지 못한 IGNORED 행은 유지).
  15. 규칙·제외 목록은 페이지 없이 전체. 정합성 점검에 I10·I11(살아 있는 제외 범위에 PENDING 결손·저장 거래 없음)과 정보 쿼리 INFO1(원문 없는 저장 거래 수, 위반 아님)을 더했다.
  16. 규칙 적용 트랜잭션은 대상 아파트를 `FOR SHARE`로 잠근다(병합과의 경쟁 방지, 병합도 `runExclusive`).
- 2026-10-26 구현(D3·D5·검토 반영, 출처 `_workspace/2026-10-26-admin-review/03_backend-dev-B_changes.md`):
  - D3: 제외 해제 트랜잭션에서 IGNORED 되돌리기 뒤 범위 안 `transaction_source_record`의 gap_key별 최신 원문 1건으로 PENDING 결손을 만든다(저장된 키, 이미 PENDING인 키, 소프트 삭제 뒤 스냅샷으로 다른 살아 있는 제외에 걸리는 키는 뺀다). 임시 사유는 형식 오류면 그 사유, 아니면 `APARTMENT_NOT_FOUND`(상세 "제외 규칙 해제로 원문에서 다시 만든 결손입니다(재처리 전).")이고 `task_type`·`task_id`는 NULL이다. 되돌린 결손과 함께 즉시 재처리하고, 재처리가 `FAILED`면 임시 사유가 남아 다음 정기 실행이 고친다. 응답 `recreatedFromSource`.
  - D5: 결손 묶음·목록에 `candidateWarnings[]`(`apartmentId, exists, apartmentName, address, completionYearMonth, warnings`)를 `candidateApartmentIds` 뒤에 붙인다. 묶음은 후보별 경고의 합집합, 목록은 결손 payload 기준이다. 경고 규칙은 226 `LinkWarnings`를 공용 `apartment/admin/warning/SourceWarnings`로 옮겨 쓴다(API 경고 이름은 그대로). 없는 후보 id(병합·이관으로 사라짐)는 `exists=false`.
  - 재수집 `startTransactionRecollect`는 `lock()` 대신 `tryLock()`이다. 잠금을 잡지 못하면(적재 실행·다른 관리자 변경·실행 등록 중) 기간 검증보다 먼저 바로 409 `ADMIN_TRANSACTION_INGEST_RUNNING`이고 runKey를 만들지 않는다. 다른 207 변경도 `runExclusive`라 같은 변경의 동시 요청·다른 관리자 변경 중에는 409다.
  - 재수집 실패는 원인별이다: 기간만 400 `field=fromYm`, 구 코드 400 `field=lawdCodes`, runKey 소진·Batch 등록 거절 409 `ADMIN_TRANSACTION_RECOLLECT_REJECTED`(`data.cause`), Job 미등록 500. 이전에는 모두 400 `field=fromYm`이었다.
  - 규칙 적용 409 `MATCH_RULE_CONFLICT`의 `data.relinkRequest`(RULE_UPDATE 요청 형태)는 226과 같은 키·생성 함수(`AdminMatchRuleService.relinkRequest`)를 쓴다.
- 2026-10-26 develop 병합 시 BE-071 반영 — 경로 `/api/v1/admin/apartment/**`, APARTMENT 권한, 임시 공개·스위치 제거, 마이그레이션 V41~V45 → V69~V73. 하위 경로 이름은 그대로(예: `/api/v1/admin/apartments` → `/api/v1/admin/apartment/apartments`). 행위자는 인증된 관리자(`AdminPrincipal`)의 관리자 계정 id(`admin_account.id`, 앱 회원 id 아님)이며 컬럼·CHECK 형식(숫자 id, `ADMIN:{id}`)은 그대로다. `AdminApartmentApiConfiguration`·`AdminApartmentApiProperties`·`admin.apartment-api.*`·스위치 테스트는 지우고, 경로 상수는 `AdminApartmentPaths`, 매핑 대조는 `AdminApartmentPathsTest`(모든 매핑이 APARTMENT 경로 묶음 안). 출처 `_workspace/2026-10-26-admin-review/08_backend-dev_admin-guard_changes.md`.
- 2026-10-27 사용자 승인(225 화면 요청): 결손 묶음 조회 `GET /transaction-gaps/groups`에 선택 쿼리 `aptSeq`(payload `aptSeq` 정확 일치, 목록 조회와 같은 검증 — trim, 빈 값은 필터 없음, 20자 초과 400 `COMMON_INVALID_REQUEST`)를 더했다. 다른 필터와 AND, 응답 형식·정렬·페이지는 그대로이고 없으면 빈 페이지. 출처 `_workspace/2026-10-27-225/03_backend-dev_changes.md`.

## Design Notes

- **원문을 내용 해시로 보관하는 이유:** 매일 최근 3개월을 다시 받으므로 매번 저장하면 하루 1만 건 이상씩 쌓인다. 내용이 같으면 마지막 관측만 갱신하고, 정정·쌍둥이처럼 내용이 다를 때만 새 행을 남겨 "합쳐지기 전 원문의 차이"를 볼 수 있게 한다.
- **기존 저장 거래 영향 시 차단:** Jira 계획(기존 저장 거래 변경은 226 경로 완성 전 비활성·보류)에 따른다. 규칙을 저장하면 다음 정기 수집(최근 3개월)이 그 범위의 저장 거래만 조용히 바꾸고 오래된 달은 그대로 남아 결과가 갈린다. 그래서 영향이 있으면 아예 적용하지 않는다.
- **분할 단지:** 로컬 DB에서 한 aptSeq가 두 아파트에 걸린 사례 4건(분양/임대·동별)이 있었다. 2026-10-22 사용자 결정으로 이런 단지는 238(단지 병합)에서 먼저 아파트 1개로 합치고, 207은 단지 전체 규칙 중심으로 쓴다. 병합 전 실수를 막기 위해 미리보기 경고만 둔다. 동 규칙은 일반 기능으로 남긴다.
- **제외를 매칭 전에 판정:** 제외 대상이 나중에 자동 매칭돼 저장되면 "제외"의 의미가 깨진다. 저장도 결손도 만들지 않고 건수만 세어 불변식을 유지한다. 원문은 남겨 해제 후 근거로 쓴다.
- **규칙 저장과 재처리 분리:** 재처리는 500건 묶음 트랜잭션(161)이라 한 트랜잭션에 넣을 수 없다. 규칙이 남아 있으면 정기 재처리 Step이 결국 처리하므로 안전하다.

## Verification

**Commands:**
- `cd backend && ./gradlew test` (관련 단위·컨트롤러)
- `cd backend && ./gradlew postgresTest --tests '*TransactionSource*' --tests '*AdminMatchRule*' --tests '*IngestExclusion*' --tests '*AdminTransactionGap*' --tests '*TransactionSyncJob*' --tests '*Be033ErdV7Constraint*'` -- Docker 필요
- (배치 164 완료 전 gradle 테스트 실행 시점은 사용자와 확인)

**Manual checks (if no CLI):**
- 로컬에서 실거래 Job을 구 1개·1개월로 돌려 원문·결손을 만든 뒤, 묶음 조회 → 미리보기 → 적용 → 결손 RESOLVED·거래 저장을 확인한다.

## Deferred

- 기존 저장 거래 재매칭(`EXISTING_TRANSACTIONS_AFFECTED` 해소) → 226.
- 원문 보관 기간·정리 정책 → 운영 후.
- 관리자 가드 적용 → BE-071 완료 후(223과 함께).
- 결손 묶음 조회 성능(payload JSONB 인덱스) → 결손 수 실측 후.
