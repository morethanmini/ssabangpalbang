---
title: 'TransactionSyncJob 구현 (BATCH-004)'
type: 'feature'
created: '2026-10-20'
status: 'done'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-160'
context: ['docs/review/spec-batch-ingest-schema.md', 'docs/review/spec-apartment-sync-job.md', 'docs/review/spec-apartment-matcher.md', 'docs/BATCH_INGEST.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 실거래는 `dataload-tx` 프로필 러너가 `dealYearMonths` 설정값만큼 돌며 행 단위로 저장한다. 키에 거래금액이 들어 있어 정정 거래가 중복되고, 같은 키면 건너뛰어 해제가 반영되지 않는다. `AptTradeClient`는 오류를 빈 리스트로 바꿔 장애가 "0건"으로 보이고, `aptDong`·`cdealDay`·`umdNm`을 읽지 않아 새 dedup_key와 단지명 매칭에 필요한 값이 없다. 어느 지역·월을 처리했는지와 빠진 거래도 남지 않는다.

**Approach:** Spring Batch `TransactionSyncJob`을 만든다. `fromYm~toYm`을 받아 `lawd_code × 계약월` Partition을 순차 실행하고, Reader가 API 페이지를 모두 읽어 Processor가 정규화·새 dedup_key 계산·159 매처 호출을 하며, Writer가 `dedup_key` 기준 UPSERT(가격·해제·매칭 갱신)와 결손 기록·자동 해결·원장 누적을 한 트랜잭션에서 한다. `AptTradeClient`는 오류 시 예외를 던지고 빠진 필드를 파싱한다.

## Boundaries & Constraints

**Always:**
- Job `transactionSyncJob`, identifying 파라미터 `runKey`(`yyyyMMdd_NNN`), `fromYm`, `toYm`(`yyyyMM`). 검증: 형식, `fromYm ≤ toYm`, `toYm ≤ 현재 월(Asia/Seoul)`, `fromYm ≥ 200601`, 기간 ≤ `batch.ingest.transaction.max-months`(기본 240).
- Partition = `(lawd_code, deal_ym)` 1개 = `transaction_ingest_task` 1행. 이름은 `{lawdCode}_{dealYm}`으로 결정적이다. `SyncTaskExecutor`로 순차 실행한다.
- 매칭은 159 `ApartmentMatcher`만 쓴다. 스냅샷은 JobExecution마다 한 번 만들고(`@JobScope` 빈), `ExecutionContext`에 넣지 않는다.
- **dedup_key** = `aptSeq|계약일(yyyy-MM-dd)|전용면적|층|aptDong` (157 확정). 구성 규칙:
  - `aptSeq`·계약일(연·월·일)이 없으면 키를 만들지 않고 `INVALID_FIELD` 결손(`gap_key = RawGapKey`).
  - 전용면적: 원본을 `BigDecimal`로 읽어 소수 2자리 HALF_UP 문자열(예: `84.9612`→`84.96`). 157 확정값 그대로이며 2026-10-20 사용자 재확인(Design Notes ①).
  - 층: 정수로 읽어 문자열화(`-1` 허용). 동: trim, 없으면 빈 문자열.
- 값 정규화: 가격 = 쉼표·공백 제거 후 만원 정수, 전용면적 컬럼 = `NUMERIC(8,2)` HALF_UP, 해제 = `cdealType`이 비어 있지 않으면 `is_canceled=true`, `canceled_date` = `cdealDay`(`yy.MM.dd`) 파싱. 해제일 파싱 실패 시 `canceled_date=NULL`(결손 아님).
- 가격·면적·층 숫자 파싱 실패 → `PARSE_ERROR` 결손(가격을 NULL로 저장하지 않는다).
- Writer UPSERT: `INSERT ... ON CONFLICT (dedup_key) DO UPDATE SET apartment_id, price, is_canceled, canceled_date, apt_seq, apt_dong, match_method, matcher_version, updated_at=now() WHERE (해당 컬럼들) IS DISTINCT FROM (EXCLUDED 값) RETURNING (xmax = 0)`. `collected_at`은 유지한다. 재수집 때 매칭 결과(수동 규칙 등)가 바뀌면 `apartment_id`도 갱신한다.
- 같은 Chunk 안에 같은 dedup_key가 2건 이상이면 마지막 1건만 UPSERT한다(쌍둥이 거래 순번은 쓰지 않기로 한 결정). 합쳐진 건은 `matched`에는 포함하고 `inserted/updated`에는 넣지 않는다.
- 결손: `data_type='TRANSACTION'`, `task_type='TRANSACTION_INGEST'`, `gap_key = dedup_key`(계산 불가 시 `RawGapKey`), 사유 = 매처 `Unmatched.reasonCode()`(`APARTMENT_NOT_FOUND`, `AMBIGUOUS_MATCH`, `INVALID_FIELD`) 또는 `INVALID_FIELD`/`PARSE_ERROR`. UPSERT에 성공한 dedup_key의 PENDING 결손은 같은 트랜잭션에서 `RESOLVED`(BATCH).
- 원장: Partition 시작 시 RUNNING·카운터 0(마지막 실행 기준), Chunk 커밋과 같은 트랜잭션에서 `fetched/matched/inserted/updated/gap` 누적, 종료 시 `page_count`·DONE/FAILED. `fetched = matched + gap`.
- API: `numOfRows=1000`, 페이지를 끝까지 읽는다. 읽은 건수 ≠ `totalCount`이면 작업 실패. 정상 결과 없음(`totalCount=0` 또는 NODATA 코드)은 DONE·0건.
- 정리 전 실행 차단 장치는 두지 않는다(2026-10-20 사용자 결정). 재적재 순서(정리 SQL → Job)는 운영 절차(`docs/BATCH_INGEST.md`)로 지킨다.
- 외부 API 일시 장애는 158의 `externalApiRetryTemplate`(호출 단위, 기본 3회·백오프)로 재시도한다.

**Ask First:**
- 실제 응답의 `cdealDay`·`aptDong`·NODATA `resultCode` 형식이 스펙 가정과 다를 때.
- 159 매처 계약(`TradeMatchInput`·`MatchResult`)이 스펙과 다르게 구현돼 있을 때.
- 한 Partition 응답이 10,000건을 넘는 등 메모리 적재가 부담스러운 규모일 때.

**Never:**
- 외부 API 장애를 빈 결과로 바꿔 Partition을 DONE 처리하지 않는다.
- 같은 Chunk의 중복 키를 한 INSERT 문에 그대로 넣지 않는다(Postgres `ON CONFLICT ... cannot affect row a second time` 오류).
- 서비스 키를 로그·원장·결손 payload에 남기지 않는다. 예외 원본 메시지를 기록하지 않는다(158 방식).
- 매칭 실패 거래로 `apartment` 행을 만들지 않는다. 실거래마다 DB로 단지를 조회하지 않는다.
- 기존 `ApartmentTransactionDataLoadService`(`dataload-tx`)를 V38 이후 실행 경로로 쓰지 않는다(옛 키로 저장). 제거는 163.
- 기동 시 Job 실행, 테스트에서 실제 API 호출, `@EnableBatchProcessing` 사용을 하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 정상 수집 | 11680·202609, 237건 중 231 매칭, 6 미매칭 | 231 UPSERT, 결손 6, 원장 `DONE` 237/231/6 | — |
| 빈 월 | `totalCount=0` 또는 NODATA 코드 | `DONE`, 모든 카운터 0, `page_count=1` | — |
| 다중 페이지 | `totalCount=1350` | 2페이지 호출, `fetched=1350`, `page_count=2` | — |
| 페이지 누락 | 페이지를 다 읽었는데 1,000/1,350건 | Partition `FAILED` | `EXTERNAL_API_FAILED`, 결손 없음 |
| API 장애 | 타임아웃·5xx 3회 실패 | Partition `FAILED`, 다른 Partition 계속, Job `FAILED` | 원장 오류 코드·안전 메시지 |
| 한도·인증 오류 | resultCode `22`·`30` 등 | 재시도 없이 Partition `FAILED` | 원장 `EXTERNAL_API_FAILED` |
| 재수집 동일 | 같은 기간 새 runKey | `inserted=0, updated=0`, 행·`updated_at` 불변 | — |
| 가격 정정 | 같은 키, 가격 285000→280000 | 같은 행 가격 갱신, `updated=1`, 행 수 불변 | — |
| 해제 | 같은 키, `cdealType='O'`, `cdealDay='26.09.20'` | `is_canceled=true`, `canceled_date=2026-09-20`, `updated=1` | — |
| 해제일 이상 | `cdealType='O'`, `cdealDay='??'` | `is_canceled=true`, `canceled_date=NULL` | 결손 아님 |
| 매칭 변경 | 기존 행 apartment 10, 수동 규칙으로 20 | `apartment_id=20`, `match_method=MANUAL_RULE`, `updated=1` | — |
| 키 필수값 누락 | `aptSeq` 없음 또는 `dealDay` 없음 | `INVALID_FIELD` 결손, `gap_key='RAW:…'` | — |
| 숫자 파싱 실패 | `dealAmount='abc'` | `PARSE_ERROR` 결손, gap_key=dedup_key | 가격 NULL 저장 안 함 |
| 미매칭 | 매처 `APARTMENT_NOT_FOUND`/`AMBIGUOUS_MATCH` | 해당 사유 결손, PENDING 1행 | — |
| 결손 재발 | 같은 미매칭 거래 다음 실행 | PENDING 1행 유지, `last_seen_at` 갱신 | — |
| 결손 해소 | PENDING 결손 거래가 이번엔 매칭 | UPSERT + 결손 `RESOLVED`(BATCH) 같은 트랜잭션 | — |
| Chunk 내 중복 키 | 같은 키 2건 | UPSERT 1건, `matched`에 2 포함 | 오류 없음 |
| 면적 표기 차이 | `84.9600`과 `84.96` | 같은 키 | — |
| 면적 반올림 충돌 | 같은 aptSeq·날짜·층·동, 면적 `84.9612`와 `84.9588` | 같은 키 `…|84.96|…` → 1건으로 합쳐짐(수용한 한계) | 오류 없음 |
| 잘못된 기간 | `fromYm=202610, toYm=202601` 또는 미래 월 | Job 시작 거부 | `JobParametersInvalidException` |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/apartment/dataload/client/AptTradeClient.java` -- `@Profile` 제거, `fetch(lawdCode, dealYm): TradeFetchResult(items, totalCount, pageCount)` 추가(인스턴스 상태 `lastTotalCount` 제거), 오류 시 `ExternalApiException`, NODATA는 빈 결과, 건수 불일치 시 예외, `aptDong`·`cdealDay`·`umdNm` 파싱
- `.../apartment/dataload/dto/AptTradeItem.java` -- `aptDong`, `cancellationDay`, `legalDongName` 필드 추가
- `.../apartment/dataload/ApartmentTransactionDataLoadService.java` -- 새 클라이언트 API에 맞춰 컴파일만 유지(동작 변경 없음, 실행 금지 주석)
- `.../batch/BatchIngestProperties.java` -- `transaction.chunk-size`(1000), `retry-limit`(3), `retry-backoff-ms`, `max-months`(240)
- `.../batch/transaction/TransactionSyncJobConfig.java` (신규) -- Job·파라미터 검증·Manager/Worker Step·`@JobScope` 매처 빈
- `.../batch/transaction/TransactionPartitioner.java` (신규) -- `lawdCodes × [fromYm..toYm]`, 원장 PENDING 생성
- `.../batch/transaction/TradeItemReader.java` (신규, `@StepScope`) -- `open`에서 전체 페이지 조회(재시도), `page_count`를 StepExecutionContext에 기록, `saveState=false`
- `.../batch/transaction/TradeNormalizer.java` (신규) -- 정규화·dedup_key·해제일 파싱·필드 오류 분류
- `.../batch/transaction/TransactionSyncProcessor.java` (신규) -- 정규화 → `TradeMatchInput` → 매처 → `TransactionSyncItem`
- `.../batch/transaction/TransactionSyncItem.java` (신규) -- sealed: `Upsert(row, dedupKey)`, `Gap(PendingGap)`
- `.../batch/transaction/TransactionSyncWriter.java` (신규) -- Chunk 내 중복 키 합치기, 다중 VALUES UPSERT + `RETURNING`, 결손 upsert·해결, 원장 누적
- `.../batch/ledger/IngestTaskLedgerRepository.java` -- 실거래 원장 메서드(create/start/addCounts/finish+pageCount) 추가
- `.../batch/ledger/TransactionPartitionLedgerListener.java` (신규) -- 158 리스너와 같은 전이·오류 분류(공통 `classify` 재사용)
- `.../batch/gap/TransactionGapReason.java` -- 159가 만든 실거래 사유 enum 재사용(없으면 신규: `APARTMENT_NOT_FOUND`, `AMBIGUOUS_MATCH`, `INVALID_FIELD`, `PARSE_ERROR`)
- `application.yaml` -- `batch.ingest.transaction.*`
- 테스트 (신규): `TradeNormalizerTest`, `TransactionSyncProcessorTest`(H2 불필요), `AptTradeClientTest` 보강(XML 픽스처: 정상·NODATA·오류코드·다중 페이지·건수 불일치·새 필드), `TransactionSyncWriterPostgresTest`, `TransactionSyncJobPostgresTest`(클라이언트 mock), 모두 실제 API 호출 없음
- `docs/BATCH_INGEST.md` -- TransactionSyncJob 흐름·파라미터·오류 코드·"정리 SQL 후 실행" 운영 주의

## Contracts

- REST / Kafka: 변경 없음(실행 트리거는 163).
- DB: 스키마 변경 없음(V38 사용). 데이터 계약:
  - `apartment_transaction` UPSERT 컬럼: `apartment_id, deal_date, exclusive_area, price, floor, is_canceled, canceled_date, dedup_key, apt_seq, apt_dong, match_method, matcher_version, updated_at`(+ INSERT 시 `collected_at`).
  - `transaction_ingest_task`: `PENDING → RUNNING → DONE | FAILED`, `last_error_code` ∈ `EXTERNAL_API_FAILED`, `DB_ERROR`, `UNKNOWN`.
  - `ingest_gap` payload(실거래): `{sggCd, umdCd, umdNm, aptNm, aptSeq, aptDong, dealYear, dealMonth, dealDay, dealAmount, excluUseAr, floor, cdealType, cdealDay, roadNm, roadNmBonbun, roadNmBubun}`. 161 재처리가 이 payload만으로 다시 정규화·매칭할 수 있어야 한다.
- Job: `transactionSyncJob(runKey, fromYm, toYm)`. ApartmentSyncJob 성공 후 실행하는 순서 제어는 163.
- 레이어: backend-dev만.

## Tasks & Acceptance

**Execution:**
- [x] [backend] `AptTradeClient`, `AptTradeItem` -- 프로필 제거, 결과 객체, 예외화, NODATA, 건수 검증, 새 필드
- [x] [backend] `ApartmentTransactionDataLoadService` -- 컴파일 유지
- [x] [backend] `TradeNormalizer` -- dedup_key·단위·해제일·오류 분류
- [x] [backend] `IngestTaskLedgerRepository`, `TransactionPartitionLedgerListener` -- 실거래 원장
- [x] [backend] `batch/transaction/*` -- Partitioner·Reader·Processor·Writer·JobConfig
- [x] [backend] `BatchIngestProperties`, `application.yaml`
- [x] [backend] 테스트 -- 위 Code Map 목록, I/O 매트릭스 전 행
- [x] [docs] `docs/BATCH_INGEST.md`

**Acceptance Criteria:**
- Given 아파트 스냅샷과 11680·202609 mock 응답 237건(231 매칭·6 미매칭), when Job을 실행하면, then `apartment_transaction` 231행, `ingest_gap` PENDING 6행, 원장 `DONE`·`fetched=237, matched=231, gap=6, inserted=231, updated=0, page_count=1`이다.
- Given 위 상태에서 같은 응답으로 새 runKey 실행, then `inserted=0, updated=0`, 실거래 231행 그대로, PENDING 6행 그대로이고 `last_seen_at`이 갱신된다.
- Given 한 거래의 가격만 285000→280000, when 실행하면, then 행 수 불변, 그 행 `price=280000`, `updated=1`이다.
- Given 한 거래가 `cdealType='O'`, `cdealDay='26.09.20'`으로 다시 옴, then `is_canceled=true`, `canceled_date=2026-09-20`이다.
- Given 미매칭 거래에 맞는 수동 규칙을 추가하고 다시 실행, then 그 거래가 `MANUAL_RULE`로 저장되고 해당 결손이 `RESOLVED`, `resolved_by='BATCH'`다.
- Given `totalCount=1350`(1,000+350), then 2페이지를 읽고 `fetched=1350`, `page_count=2`다. 두 번째 페이지가 0건이면 Partition `FAILED`, 결손 0건이다.
- Given 11680은 타임아웃(재시도 소진), 11650은 정상, then 11680 원장 `FAILED`·`EXTERNAL_API_FAILED`·결손 0, 11650 `DONE`, Job `FAILED`, 원장 메시지에 `serviceKey`가 없다.
- Given 같은 Chunk에 같은 dedup_key 2건, then 예외 없이 1행만 저장되고 `matched=2, inserted=1`이다.
- Given `fromYm=202610, toYm=202601`, when 시작하면, then `JobParametersInvalidException`이다.

## Spec Change Log

- 2026-10-21 (리뷰 반영): ① 같은 dedup_key 거래가 여럿이면 응답 순서에 좌우되는 "마지막 1건" 대신, Partition 단위로 "해제되지 않은 거래 중 가격이 가장 큰 1건"을 고정 규칙으로 남긴다(TradeDuplicateResolver). 재수집 순서·Chunk 경계와 무관하게 결과가 같다. ② 실거래 목록 중복·정정 문구를 docs/API.md에 반영했다(재적재 이후 적용). ③ 미확인 가정(실제 응답 확인 전): cdealDay `yy.MM.dd`, NODATA resultCode `03`, aptDong 문자열(앞뒤 공백만 제거).

- 2026-10-21 (사용자 결정 D2, 164 검토 164-A·164-B): ① 이전에 저장된 거래가 재수집에서 단지 매칭에 실패하면(`APARTMENT_NOT_FOUND`·`AMBIGUOUS_MATCH`·매처의 `INVALID_FIELD`, 수동 규칙이 SQL로 지워진 경우·주소 변경 등) Writer가 같은 Chunk 트랜잭션에서 그 `dedup_key` 행을 삭제하고 같은 키로 PENDING 결손을 기록한다. `apartment_id`가 NOT NULL이라 미매칭 거래를 행으로 둘 수 없고, 같은 키가 저장 거래와 PENDING 결손에 동시에 남으면 불변식 5가 깨지기 때문이다. 원장에는 결손(`gap`)으로만 세고 삭제 카운터는 두지 않는다. 정규화 결손(`PARSE_ERROR`, RAW 키 `INVALID_FIELD`)은 행을 지우지 않는다. ② `TradeDuplicateResolver`는 정상 거래와 `dedup_key`가 같은 `PARSE_ERROR` 항목도 쌍둥이로 흡수한다(남는 1건으로 바꿔 `matched`로 센다, `fetched = matched + gap` 유지). Chunk 순서에 따라 RESOLVED·PENDING이 갈리고 재수집마다 거짓 RESOLVED 이력이 쌓이던 문제. 매트릭스 "숫자 파싱 실패"는 같은 키의 정상 거래가 없을 때의 동작이다.

## Design Notes

① **전용면적 키 표기(2026-10-20 사용자 결정: 소수 2자리):** 키의 면적은 157 확정대로 소수 2자리 반올림이다. 같은 단지·동·층·날짜에 반올림하면 같아지는 면적(예: 84.9612㎡·84.9588㎡) 거래가 둘 있으면 1건으로 합쳐지는 한계를 알고 수용했다. 이전 프로젝트 리뷰(`privateDocs/APARTMENT_BACKEND_CHECKLIST.md`)는 원본 정밀도를 권했으나 채택하지 않았다.

② **정리 전 실행 차단 없음(2026-10-20 사용자 결정):** 재적재 순서는 사람이 지킨다. 정리 SQL 전에 이 Job을 실행하면 옛 키 행과 새 키 행이 공존해 거래가 중복되므로, 운영·로컬 모두 정리 후 실행한다.

③ **Reader 전체 적재:** 한 Partition(구·월)은 서울 기준 수백~2천 건이라 메모리에 모두 올린다. 페이지를 다 읽은 뒤 건수를 검증해야 "일부만 읽고 DONE"을 막을 수 있다.

④ **apartment_id 갱신:** 재수집은 최신 매처·수동 규칙 결과를 반영해야 관리자 검수(207)가 의미가 있다. 따라서 매칭 결과가 바뀌면 FK도 갱신한다.

⑤ **호출량:** 서울 25개 구 × 월 수. 2021-07~2026-09 전체 재적재는 약 1,575 Partition, 페이지 2개 이상인 달을 포함해도 일 한도 10,000회 이내.

⑥ `cdealDay`는 국토부 응답에서 `yy.MM.dd`(예: `26.09.20`)로 오는 것으로 알려져 있으나 실제 응답으로 확인 전이다(Ask First).

## Verification

**Commands:**
- `cd backend && ./gradlew test` -- 단위·H2 테스트, 기존 회귀 통과
- `cd backend && ./gradlew postgresTest --tests '*TransactionSync*'` -- Docker 필요

**Manual checks (if no CLI):**
- 로컬 DB 복제본에서 정리 SQL을 먼저 실행한 뒤 lawd 1개·월 1개로 실행해 원장·결손·행 수를 확인한다. 운영 DB에서는 실행하지 않는다.

## Deferred

- 같은 runKey 재시작·고립 RUNNING·동시 실행 → 162.
- ApartmentSyncJob → TransactionSyncJob 순서 실행, runKey 생성, 수동/스케줄 트리거, BE-005 상태 전달, `dataload-tx` 제거 → 163.
- 결손 재처리 실행 경로 → 161.
- `match_method` NOT NULL 전환 → 재적재 완료 후.
- 전세·월세 실거래 → 범위 밖.
