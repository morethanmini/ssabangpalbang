---
title: '결손 기록·재처리 구현 (BATCH-005)'
type: 'feature'
created: '2026-10-21'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-161'
context: ['docs/review/spec-batch-ingest-schema.md', 'docs/review/spec-apartment-sync-job.md', 'docs/review/spec-apartment-matcher.md', 'docs/review/spec-transaction-sync-job.md', 'docs/BATCH_INGEST.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 158·160은 실패한 거래·단지를 `ingest_gap`에 PENDING으로 남기지만, 남긴 결손을 다시 처리할 방법이 없다. 관리자가 수동 매칭 규칙(207)을 추가하거나 매칭 규칙(159)이 개선돼도, 해당 월을 다시 수집하기 전까지는 결손이 그대로 남는다. 다시 수집하려면 공공데이터 API를 또 불러야 하고, 오래된 월은 정기 수집 범위(최근 N개월)에 들어가지 않아 영영 해결되지 않는다.

**Approach:** 실거래 결손을 저장된 payload만으로 다시 정규화·매칭해 성공한 건은 실거래 UPSERT와 결손 `RESOLVED`를 한 트랜잭션에서 처리하는 재처리 서비스를 만든다. 이 서비스는 ① TransactionSyncJob의 마지막 Step으로 자동 실행되고, ② 관리자 화면(207)이 특정 결손·단지만 골라 호출할 수 있다. 정규 수집 Job은 두 개 그대로 둔다.

## Boundaries & Constraints

**Always:**
- 재처리 대상은 `data_type='TRANSACTION'`이고 `status='PENDING'`인 결손이다. 사유는 가리지 않는다(정규화·매칭 규칙이 바뀌었을 수 있다). `RESOLVED`·`IGNORED`는 건드리지 않는다.
- 아파트 결손(`data_type='APARTMENT'`)은 재처리하지 않는다. payload에 기본정보·좌표가 없어 API를 다시 불러야 하므로, 다음 ApartmentSyncJob이 성공하면 158의 자동 해결로 닫힌다.
- 공공데이터 API를 호출하지 않는다. 입력은 결손 `payload`뿐이며, 160 payload 계약(`sggCd, umdCd, umdNm, aptNm, aptSeq, aptDong, dealYear, dealMonth, dealDay, dealAmount, excluUseAr, floor, cdealType, cdealDay, roadNm, roadNmBonbun, roadNmBubun`)을 그대로 읽는다.
- 정규화·dedup_key·매칭·UPSERT는 160·159와 **같은 코드**를 쓴다(`TradeNormalizer`, `ApartmentMatcher`, 160 Writer의 UPSERT). 재처리 전용으로 규칙을 복제하지 않는다.
- 매처 스냅샷은 재처리 실행마다 새로 만든다(최신 아파트·수동 규칙 반영).
- 성공한 결손: 실거래 UPSERT와 해당 결손 행(**id 기준**)의 `status='RESOLVED'`, `resolved_at=now()`, `resolved_by`를 **같은 트랜잭션**에서 처리한다. `resolved_by`는 자동 실행이면 `BATCH`, 관리자 호출이면 `ADMIN:{memberId}`.
- 여전히 실패한 결손: `status`는 PENDING 유지, `retry_count+1`, `last_retried_at=now()`, `reason_code`·`reason_detail`·`matcher_version`을 이번 결과로 갱신한다(예: `APARTMENT_NOT_FOUND` → `AMBIGUOUS_MATCH`).
- 처리 단위는 결손 500건씩 한 트랜잭션이다. 대상 행을 `SELECT ... FOR UPDATE SKIP LOCKED`로 잠가, 동시에 돈 다른 재처리·수집이 같은 결손을 이중 처리하지 않게 한다.
- DB 오류가 나면 그 묶음을 롤백하고 **재처리를 멈춘다**(이어서 다음 묶음을 처리하지 않는다). 매칭 실패는 오류가 아니다.
- 자동 실행: TransactionSyncJob의 Partition Step이 모두 성공한 뒤 `transactionGapReprocessStep`(Tasklet)이 실행된다. 이 Step이 실패하면 Job은 `FAILED`이고 이미 커밋된 묶음은 유지된다.
- 결과 집계(`처리 대상/해결/여전히 실패/건너뜀`)를 반환하고 로그와 StepExecution(`writeCount` 등)에 남긴다. 별도 원장 테이블은 만들지 않는다.

**Ask First:**
- 160 Writer의 UPSERT가 재사용할 수 없는 형태(Writer 내부 private 등)로 구현돼 있어 분리가 필요할 때(분리 자체는 허용, 동작 변경은 보고).
- payload 필드가 160 계약과 다르게 저장돼 있을 때.
- 결손 수가 수만 건이라 TransactionSyncJob 마지막 Step 시간이 크게 늘 때.

**Never:**
- 재처리에서 공공데이터 API를 호출하지 않는다. 새 수집 Job(세 번째 Job)을 만들지 않는다.
- UPSERT 없이 결손만 RESOLVED로 바꾸지 않는다. UPSERT 실패 후 RESOLVED가 남으면 안 된다.
- 결손 행을 삭제하지 않는다(해결 이력 보존). IGNORED를 자동으로 되살리지 않는다.
- 매칭 실패 거래로 `apartment` 행을 만들지 않는다.
- 관리자 화면·REST API를 이 스펙에서 만들지 않는다(207). 서비스 메서드만 제공한다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 수동 규칙 추가 후 | `APARTMENT_NOT_FOUND` 결손 + 그 aptSeq 수동 규칙 | 실거래 1행 UPSERT(`MANUAL_RULE`), 결손 `RESOLVED` | 같은 트랜잭션 |
| 여전히 미매칭 | 규칙 변화 없음 | PENDING 유지, `retry_count 0→1`, `last_retried_at` 갱신 | — |
| 사유 변경 | 재매칭 결과 후보 2개 | PENDING, `reason_code=AMBIGUOUS_MATCH`로 갱신 | — |
| 필드 결손 | `INVALID_FIELD`(계약일 없음) | 다시 실패 → PENDING, `retry_count+1` | — |
| 이미 실거래 있음 | 같은 dedup_key 행이 수집으로 이미 저장됨 | UPSERT는 변경없음(또는 갱신), 결손 `RESOLVED` | — |
| RAW 키 결손 해소 | `gap_key='RAW:…'`, 정규화 규칙 수정 후 키 계산 가능 | 새 dedup_key로 UPSERT, 결손은 **id로** RESOLVED | — |
| RESOLVED/IGNORED | 대상 외 상태 | 건드리지 않음 | — |
| 아파트 결손 | `data_type='APARTMENT'` | 대상 아님 | — |
| UPSERT 실패 | 묶음 중 DB 오류 | 그 묶음 전체 롤백(실거래·결손 둘 다 원상), 재처리 중단 | 결과에 실패 보고, Step FAILED |
| RESOLVED 갱신 실패 | UPSERT 후 결손 UPDATE에서 오류 | 실거래 UPSERT도 롤백 | 위와 같음 |
| 동시 실행 | 재처리 2개가 같은 결손 집합을 동시에 | 각 결손은 한 번만 처리, 실거래·결손 중복 없음 | `SKIP LOCKED` |
| 관리자 부분 재처리 | `aptSeq='11680-4220'` 또는 결손 id 목록 | 해당 PENDING만 처리, `resolved_by='ADMIN:7'` | 없는 id는 건너뜀(건너뜀 수에 포함) |
| 자동 실행 위치 | TransactionSyncJob Partition 전부 성공 | 마지막에 재처리 Step 실행 | Partition 실패 시 Step 미실행 |
| 대상 0건 | PENDING 실거래 결손 없음 | 즉시 종료, 집계 0 | — |
| 같은 실행의 수집 결손 | 자동 실행(마지막 Step)에서, 이번 JobExecution의 `transaction_ingest_task`가 기록·재관측한 결손(`task_type='TRANSACTION_INGEST'`, `task_id`가 이번 실행 원장) | 대상에서 제외(`retry_count` 불변). 이전 실행·`task_id` NULL 결손은 처리. 관리자 호출은 제외 없음 | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/batch/gap/TransactionGapReprocessor.java` (신규, `@Service`) -- `ReprocessResult reprocess(ReprocessScope scope, String resolvedBy)`; 묶음 루프, `TransactionTemplate`로 묶음 트랜잭션
- `.../batch/gap/ReprocessScope.java` (신규) -- `all()`, `byAptSeq(String)`, `byGapIds(Collection<Long>)`
- `.../batch/gap/ReprocessResult.java` (신규) -- `targeted, resolved, stillFailed, skipped, failedWithError`
- `.../batch/gap/IngestGapRepository.java` -- `lockPendingTransactionGaps(scope, limit)`(`FOR UPDATE SKIP LOCKED`, id 순), `resolveById(ids, resolvedBy)`, `markRetried(id, reasonCode, detail, matcherVersion)` 추가
- `.../batch/gap/TradePayloadReader.java` (신규) -- payload JSON → `AptTradeItem`(160 계약 필드)
- `.../batch/transaction/TransactionUpsertRepository.java` -- 160 Writer의 UPSERT SQL을 공용 컴포넌트로 분리(이미 분리돼 있으면 재사용). Writer와 재처리 서비스가 함께 쓴다
- `.../batch/transaction/TransactionSyncJobConfig.java` -- Partition Step 뒤에 `transactionGapReprocessStep`(Tasklet → `reprocess(all(), "BATCH")`) 추가
- `.../batch/transaction/TransactionGapReprocessTasklet.java` (신규) -- 결과를 StepContribution(`incrementWriteCount` 등)·로그로 남김
- 테스트 (신규): `TransactionGapReprocessorPostgresTest`(`@Tag("postgres")`: 해결·재실패·사유 변경·RAW 키·원자성·SKIP LOCKED 동시성), `TradePayloadReaderTest`, `TransactionSyncJobPostgresTest` 보강(마지막 Step 실행·Partition 실패 시 미실행)
- `docs/BATCH_INGEST.md` -- 재처리 대상·실행 시점·원자성·동시성·payload 보관 범위

## Contracts

- REST / Kafka: 변경 없음(관리자 API는 207이 이 서비스를 호출).
- DB: 스키마 변경 없음(V38 `ingest_gap` 컬럼 사용: `retry_count`, `last_retried_at`, `resolved_at`, `resolved_by`, `reason_*`, `matcher_version`).
- 서비스 계약(207이 사용):
  - `TransactionGapReprocessor.reprocess(ReprocessScope scope, String resolvedBy): ReprocessResult`
  - `resolvedBy`는 `BATCH` 또는 `ADMIN:{memberId}`(V38 CHECK 형식). 그 외 값은 `IllegalArgumentException`.
- Job 계약 변경: `transactionSyncJob`에 마지막 Step `transactionGapReprocessStep` 추가. Job 파라미터는 그대로.
- payload 보관: 공공데이터 원문 필드만 담는다(개인정보·서비스 키 없음). RESOLVED·IGNORED 행도 이력으로 보관한다. 보관 기간 정리는 Deferred.
- 레이어: backend-dev만.

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `TransactionUpsertRepository` -- 160 Writer UPSERT 공용화(동작 불변, 160 테스트 통과 유지)
- [ ] [backend] `IngestGapRepository` -- 잠금 조회·id 해결·재시도 기록
- [ ] [backend] `TradePayloadReader`, `ReprocessScope`, `ReprocessResult`, `TransactionGapReprocessor`
- [ ] [backend] `TransactionGapReprocessTasklet`, `TransactionSyncJobConfig` -- 마지막 Step
- [ ] [backend] 테스트 -- I/O 매트릭스 전 행
- [ ] [docs] `docs/BATCH_INGEST.md` -- 재처리 절

**Acceptance Criteria:**
- Given 실거래 결손 PENDING 3건(aptSeq `X` 2건, `Y` 1건)과 `X`의 수동 규칙, when `reprocess(all(), "BATCH")`, then `X` 2건은 `apartment_transaction`에 `MANUAL_RULE`로 저장되고 결손 2건이 `RESOLVED/BATCH`, `Y` 1건은 PENDING·`retry_count=1`이며 결과는 `targeted=3, resolved=2, stillFailed=1`이다.
- Given 같은 입력으로 다시 `reprocess(all(), "BATCH")`, then `targeted=1`이고 실거래 행 수는 늘지 않는다.
- Given 결손 2건 묶음에서 두 번째 UPSERT가 DB 오류(테스트용 제약 위반 주입), then 두 결손 모두 PENDING, 실거래 0행 추가, 결과 `failedWithError>0`이다.
- Given 같은 PENDING 100건에 대해 두 스레드가 동시에 `reprocess(all(), …)`, then 결손 100건은 각각 한 번만 RESOLVED되고 실거래 dedup_key 중복이 없으며 두 결과의 `resolved` 합이 100이다.
- Given `reprocess(byAptSeq("X"), "ADMIN:7")`, then `X` 결손만 처리되고 `resolved_by='ADMIN:7'`이다.
- Given `resolvedBy="admin"`, then `IllegalArgumentException`이다.
- Given TransactionSyncJob의 한 Partition이 실패, then `transactionGapReprocessStep`은 실행되지 않는다. 모두 성공하면 실행되고 Job은 `COMPLETED`다.
- Given `data_type='APARTMENT'` PENDING 결손, then 재처리 후에도 그대로다.

## Spec Change Log

- 2026-10-21 (오케스트레이터 검토 반영, 사용자 지시): 자동 재처리(마지막 Step)는 같은 JobExecution의 수집 Partition이 기록·재관측한 결손을 제외한다. 몇 분 전 같은 스냅샷으로 평가한 결손을 다시 매칭해 매 실행 PENDING 전체의 `retry_count`가 오르고 UPDATE가 쌓이던 문제. `ReprocessScope.allExceptJobExecution(jobExecutionId)` 추가, 잠금 절은 `FOR UPDATE OF ingest_gap SKIP LOCKED`. 한계: Job 시작 뒤 커밋된 수동 규칙·아파트는 이번 실행의 수집 결손에 다음 실행에서 반영된다. 관리자 경로(207)는 그대로.

- 2026-10-21 (사용자 결정 D2): 관리자가 수동 규칙을 지우면(`ApartmentMatchRuleDeletionService`, 207이 호출) 그 규칙으로 붙어 있던 거래는 행을 지우고 PENDING 결손(`APARTMENT_NOT_FOUND`, `gap_key` = 저장돼 있던 `dedup_key`, `task_type`·`task_id` NULL)이 된다. payload는 저장된 행 값으로 다시 만든 160 계약 형식이다(단지명·도로명 없음, `sggCd`·`umdCd`는 붙어 있던 아파트의 법정동코드). 이 결손은 재처리 대상이며(`task_id` NULL이라 자동 재처리에서도 빠지지 않는다), 같은 키의 살아 있는 수동 규칙이 새로 생기면 같은 `dedup_key`로 다시 저장되고 RESOLVED된다. 규칙이 없으면 `APARTMENT_NOT_FOUND`로 남고 `retry_count`가 오른다. 원본 API 값으로 자동 매칭을 다시 해 보려면 그 월을 다시 수집한다. 재처리 대상·결과 규칙은 바뀌지 않는다. 예외(2026-10-22, 164 감사 N2): 붙어 있던 아파트의 `legal_dong_code`가 NULL(또는 10자리 숫자 아님)이면 payload에 `umdCd`가 없어, 같은 키 규칙을 다시 만들어도 매처 형식 검사에서 `INVALID_FIELD`로 남고 그 월을 다시 수집해야 풀린다(코드 변경 없음, BATCH_INGEST 9.7).

## Design Notes

- **왜 TransactionSyncJob 마지막 Step인가:** 에픽 결정("세 번째 수집 Job을 만들지 않는다")을 지키면서, 정기 실행 때마다 수동 규칙·매처 개선이 오래된 월의 결손에도 자동 반영되게 한다. 수집 범위(최근 N개월) 밖의 결손도 함께 닫힌다.
- **왜 id로 해결하나:** `INVALID_FIELD`·`PARSE_ERROR` 결손은 `gap_key`가 `RAW:` 해시라, 정규화가 고쳐져 새 dedup_key가 나오면 키가 달라진다. 키 기준으로 해결하면 이런 결손이 영영 닫히지 않는다.
- **묶음 500 + SKIP LOCKED:** 결손이 수만 건(미등록 단지 약 15%)이어도 한 트랜잭션이 길어지지 않고, 관리자 재처리와 자동 재처리가 겹쳐도 같은 행을 두 번 처리하지 않는다. 잠긴 행은 다른 실행이 처리 중이라 이번 실행에서는 건너뛴다.
- **DB 오류 시 중단:** Postgres는 트랜잭션 안에서 오류가 나면 그 트랜잭션을 더 쓸 수 없다. 묶음 단위로 롤백하고, 원인을 모른 채 다음 묶음을 계속하지 않는다.
- **비용:** API 호출이 없고 스냅샷(쿼리 2회) + 결손 수만큼 메모리 매칭이라, 결손 4만 건도 수십 초 수준으로 예상한다(실측은 164).

## Verification

**Commands:**
- `cd backend && ./gradlew test` -- 단위·기존 회귀(160 Writer 테스트 포함) 통과
- `cd backend && ./gradlew postgresTest --tests '*GapReprocess*' --tests '*TransactionSync*'` -- Docker 필요

**Manual checks (if no CLI):**
- 로컬 DB 복제본에서 미매칭 결손이 있는 상태로 수동 규칙 1건을 넣고 TransactionSyncJob을 1개월 범위로 실행해, 범위 밖 월의 같은 단지 결손까지 RESOLVED되는지 확인한다.

## Deferred

- 관리자 화면·재처리 REST API·IGNORED 처리 API → 207.
- 아파트 결손 재처리(API 재호출 필요) → 다음 ApartmentSyncJob 자동 해결로 대체. 별도 필요 시 논의.
- RESOLVED/IGNORED 결손 보관 기간 정리 → 운영 후 결정.
- 재처리 결과 운영 원장(실행 이력 테이블) → 필요 시 163/164.
