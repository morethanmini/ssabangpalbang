---
title: 'ApartmentSyncJob 구현 (BATCH-002)'
type: 'feature'
created: '2026-10-20'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-158'
context: ['docs/review/spec-batch-ingest-schema.md', 'docs/BATCH_INGEST.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 아파트 기준정보는 `dataload` 프로필 `ApplicationRunner`로 한 번씩 수동 적재할 뿐이고, 실패를 `log.warn`으로만 남긴다. 그대로 반복 실행하면 두 가지가 깨진다. ① 공공데이터가 값을 비워 주면(세대수 `kaptdaCnt=0`, 상세정보 일시 실패 등) `updateMasterInfo`가 기존 값을 null로 덮어써 매 실행마다 데이터가 지워진다. ② API 클라이언트가 오류를 빈 결과로 바꿔 반환해, 장애가 "정상 0건"으로 보인다. 또한 `RestTemplate`에 타임아웃이 없어 응답 지연 시 무기한 멈춘다.

**Approach:** Spring Batch `ApartmentSyncJob`을 만든다. 시군구(lawd_code)별 Partition에서 단지목록 Reader → 기본·상세·좌표 Processor → `complex_code` 기준 JDBC UPSERT Writer로 처리하고, 실행 범위·건수는 `apartment_ingest_task`, 개별 실패는 `ingest_gap`에 남긴다. 기존 API 클라이언트를 프로필 없이 쓸 수 있게 바꾸고, 오류는 예외로 던지며, 타임아웃을 둔다.

## Boundaries & Constraints

**Always:**
- 157 스키마(V38)를 그대로 쓴다. 아파트 UPSERT 키는 `complex_code`이며 `apartment.id`를 바꾸지 않는다. API 목록에서 사라진 단지는 삭제하지 않는다.
- **값을 null로 덮어쓰지 않는다.** UPDATE 시 새 값이 null이면 기존 값을 유지한다(`COALESCE(EXCLUDED.x, apartment.x)`). 대상: `name`을 제외한 모든 기준정보 컬럼과 좌표.
- 값이 실제로 바뀐 경우에만 UPDATE하고(`WHERE ... IS DISTINCT FROM`), `updated_count`는 그때만 센다. `inserted`/`updated` 구분은 `RETURNING (xmax = 0)`.
- 좌표(카카오) 재조회는 **신규 단지, 기존 좌표 없음, 정규화한 주소가 바뀐 단지**에만 한다. 그 외에는 기존 좌표를 쓴다.
- 처리 단위: Partition = lawd_code 1개, 원장 1행. Partition은 순차 실행한다(공공데이터 호출 한도·지연 준수). `request-delay-ms`를 유지한다.
- 오류 분류:
  - 작업 실패(원장 `FAILED`, Gap 아님): 목록 조회 실패, 외부 API 타임아웃·5xx·네트워크 오류(재시도 3회 후), DB 오류.
  - 개별 실패(Gap, 작업은 계속): 기본정보 응답에 해당 단지 없음 → `BASIC_INFO_NOT_FOUND`; **신규 단지**의 좌표를 도로명·지번 주소 모두로 찾지 못함 → `GEOCODING_FAILED`.
  - 기존 단지의 좌표를 찾지 못하면 기존 좌표를 유지하고 나머지 필드는 갱신한다(Gap 아님).
  - 상세정보(주차) 없음은 실패가 아니다(해당 필드 null → 기존 값 유지).
- Gap 기록: `gap_key = complex_code`, `data_type = 'APARTMENT'`, `task_type = 'APARTMENT_INGEST'`. 같은 PENDING이 있으면 `ON CONFLICT ... DO UPDATE`로 `last_seen_at`·`payload`·`task_id`·`reason_*`만 갱신한다. UPSERT에 성공한 단지의 PENDING Gap은 같은 트랜잭션에서 `RESOLVED`, `resolved_by='BATCH'`로 바꾼다.
- 원장 카운터는 **마지막 실행 기준**이다. Partition 시작 시 0으로 초기화하고, 각 Chunk 커밋과 같은 트랜잭션에서 누적한다. `fetched = inserted + updated + 변경없음 + gap`.
- 외부 클라이언트 빈은 `@Qualifier`가 붙은 전용 HTTP 빈을 쓰고 connect/read 타임아웃을 설정값으로 둔다(기존 `HomeWeatherConfiguration` 방식).
- 기존 `dataload` 프로필 `ApartmentDataLoadService`는 이 스펙에서 지우지 않는다(제거는 163). 클라이언트가 예외를 던지게 바뀌어도 기존 서비스가 컴파일·동작하게 맞춘다.

**Ask First:**
- 157(V38·V39·batch 의존성)이 아직 머지되지 않았거나 스키마가 이 스펙과 다를 때.
- 공공데이터·카카오 응답 형식이 기존 클라이언트 파싱과 달라 DTO를 바꿔야 할 때.
- chunk 크기·타임아웃 기본값을 실측 결과로 바꾸고 싶을 때(설정값만 바꾸는 건 허용, 기본값 변경은 보고).
- 단지목록에 같은 `kaptCode`가 두 번 나오는 등 중복 원천 데이터를 만났을 때.

**Never:**
- 서비스 키·카카오 키를 로그·예외 메시지·원장 `last_error_message`·Gap payload에 남기지 않는다. `RestClientException.getMessage()`는 요청 URL(서비스 키 포함)이 들어갈 수 있으므로 그대로 기록하지 않는다.
- 외부 API 장애를 빈 목록·Gap으로 바꿔 Partition을 `DONE` 처리하지 않는다.
- `apartment` 행을 삭제하거나 `id`를 바꾸지 않는다. 좌표를 null로 덮어쓰지 않는다.
- 애플리케이션 기동 시 Job을 실행하지 않는다. 테스트에서 실제 외부 API를 호출하지 않는다.
- `@EnableBatchProcessing`을 쓰지 않는다. 매칭 Map(159)·실거래 Job(160)을 이 스펙에서 만들지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 신규 단지 | DB에 없는 kaptCode, 기본·좌표 정상 | INSERT, `inserted_count+1` | — |
| 변경 없음 | 모든 값 동일 | UPDATE 안 함, 카운터 변화 없음(변경없음) | — |
| 일부 변경 | 세대수만 바뀜 | UPDATE, `updated_count+1`, `id` 불변 | — |
| null 응답 | 기존 세대수 1,297, 새 응답 `kaptdaCnt=0`(→null) | 1,297 유지, 다른 값이 같으면 변경없음 | — |
| 상세 없음 | 주차 응답 없음 | 주차 기존 값 유지 | Gap 아님 |
| 주소 동일 | 기존 단지, 주소·좌표 있음 | 카카오 호출 0회 | — |
| 주소 변경 | 정규화 주소가 달라짐 | 카카오 재조회 후 좌표 갱신 | 찾지 못하면 기존 좌표 유지, Gap 아님 |
| 신규 좌표 실패 | 신규 단지, 도로명·지번 둘 다 결과 없음 | INSERT 안 함, Gap `GEOCODING_FAILED` | 작업 계속 |
| 기본정보 없음 | 해당 kaptCode의 기본정보 item 없음 | Gap `BASIC_INFO_NOT_FOUND` | 작업 계속 |
| 같은 실패 반복 | 같은 단지가 다음 실행에도 실패 | PENDING Gap 1행 유지, `last_seen_at` 갱신 | — |
| 실패 후 성공 | PENDING Gap 단지가 이번에 UPSERT 성공 | Gap `RESOLVED`, `resolved_by='BATCH'` | 같은 트랜잭션 |
| 목록 0건 | 정상 응답 `totalCount=0` | Partition `DONE`, 모든 카운터 0 | — |
| 목록 조회 실패 | 타임아웃·5xx·resultCode 오류 | Partition `FAILED`, `last_error_code='LIST_FETCH_FAILED'` | 다른 Partition은 계속 실행, Job은 FAILED |
| 단지 처리 중 장애 | 기본/좌표 호출 타임아웃이 재시도 3회 후에도 실패 | Partition `FAILED`, 커밋된 Chunk는 유지, `last_error_code='EXTERNAL_API_FAILED'` | 재실행은 162 |
| 경계 건수 | 목록 0/999/1,000/1,001건 | 모든 항목 처리, `fetched`가 목록 건수와 같음 | — |
| 중복 kaptCode | 목록에 같은 kaptCode 2번 | 1번만 처리, 2번째는 건너뜀(`fetched`에는 고유 건수) | 로그 경고 1회 |
| 키 노출 | 클라이언트 예외 메시지에 serviceKey 포함 | 원장·로그에는 오류 코드와 HTTP 상태·예외 클래스만 | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/apartment/dataload/DataLoadClientConfig.java` -- 프로필 제거, `@Qualifier("publicDataRestTemplate")` 빈에 connect/read 타임아웃(설정값) 적용
- `.../apartment/dataload/DataLoadProperties.java` -- `connectTimeout`(기본 5s), `readTimeout`(기본 15s) 추가
- `.../apartment/dataload/client/AptListClient.java`, `AptBasisInfoClient.java`, `KakaoGeocodingClient.java` -- 프로필 제거, Qualifier 주입, 오류 시 `ExternalApiException`(신규) 던짐. "데이터 없음"은 기존처럼 빈 결과/`Optional.empty()`. 예외 메시지에 URL 미포함
- `.../apartment/dataload/client/ExternalApiException.java` (신규) -- `errorCode`(`LIST_FETCH_FAILED`/`EXTERNAL_API_FAILED`), HTTP 상태, 안전한 메시지
- `.../apartment/dataload/ApartmentDataLoadService.java` -- 예외 변경에 맞춰 컴파일만 유지(동작 변경 최소)
- `backend/src/main/java/com/ssafy/ssabangpalbang/batch/BatchIngestProperties.java` (신규) -- `batch.ingest.lawd-codes`(서울 25개 구 기본값), `batch.ingest.apartment.chunk-size`(기본 1000), `retry-limit`(3)
- `.../batch/apartment/ApartmentSyncJobConfig.java` (신규) -- Job·Manager Step·Worker Step·Partitioner·순차 TaskExecutor·재시도 정책
- `.../batch/apartment/ApartmentLawdPartitioner.java` (신규) -- lawd_code별 ExecutionContext, 원장 행 `INSERT ... ON CONFLICT DO NOTHING`(PENDING)
- `.../batch/apartment/ApartmentListItemReader.java` (신규) -- `open`에서 목록 조회, kaptCode 중복 제거, `saveState=false`
- `.../batch/apartment/ApartmentSyncProcessor.java` (신규) -- 기본·상세·좌표 조합, 결과를 `Upsert` 또는 `Gap`으로 반환
- `.../batch/apartment/ApartmentSyncWriter.java` (신규) -- 다중 VALUES UPSERT + `RETURNING`, Gap 기록·자동 해결, 원장 카운터 누적(한 트랜잭션)
- `.../batch/apartment/ApartmentSyncItem.java` (신규) -- Processor 결과 sealed 타입
- `.../batch/ledger/IngestTaskLedgerRepository.java` (신규, JdbcTemplate) -- 원장 시작(RUNNING·카운터 0·job_execution_id·retry_count)·카운터 누적·종료(DONE/FAILED, 오류 1,000자 절단)
- `.../batch/ledger/ApartmentPartitionLedgerListener.java` (신규) -- `StepExecutionListener` before/after에서 원장 상태 전이
- `.../batch/gap/IngestGapRepository.java` (신규, JdbcTemplate) -- PENDING upsert, gap_key 기준 RESOLVED 처리 (161에서 재사용)
- `.../batch/support/ApartmentAddressNormalizer.java` (신규) -- 좌표 재조회 판단용 주소 정규화(공백·괄호 표기 정리)
- `backend/src/main/resources/application.yaml` -- `batch.ingest.*`, `dataload.connect-timeout`/`read-timeout`
- 테스트 (신규): `batch/apartment/ApartmentSyncProcessorTest`(H2·mock), `ApartmentSyncWriterPostgresTest`·`ApartmentSyncJobPostgresTest`(`@Tag("postgres")`, 클라이언트 mock), 각 클라이언트 오류 처리 단위 테스트

## Contracts

- REST: 변경 없음(수동 실행 API는 163).
- Kafka/내부 HTTP: 변경 없음.
- DB: 스키마 변경 없음(157 V38 사용). 데이터 계약:
  - `apartment`: UPSERT 컬럼 = `complex_code, name, address, district_code, district_name, dong_name, legal_dong_code, longitude, latitude, household_count, completion_year_month, parking_space_count, updated_at`. `name` 외에는 null이면 기존 값 유지.
  - `apartment_ingest_task`: `status` 전이 `PENDING → RUNNING → DONE | FAILED`. `last_error_code` ∈ `LIST_FETCH_FAILED`, `EXTERNAL_API_FAILED`, `DB_ERROR`, `UNKNOWN`.
  - `ingest_gap`: `data_type='APARTMENT'`, `reason_code` ∈ `BASIC_INFO_NOT_FOUND`, `GEOCODING_FAILED`. payload = `{kaptCode, kaptName, bjdCode, as2, as3, doroJuso, kaptAddr}`(키 없음).
- Job 계약: 이름 `apartmentSyncJob`, identifying 파라미터 `runKey`(`yyyyMMdd_NNN`). runKey 생성·실행 트리거는 163.
- 설정: `batch.ingest.lawd-codes`, `batch.ingest.apartment.chunk-size`(1000), `batch.ingest.apartment.retry-limit`(3), `dataload.connect-timeout`(5s), `dataload.read-timeout`(15s).
- 레이어: backend-dev만.

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `DataLoadClientConfig`, `DataLoadProperties`, 클라이언트 3개, `ExternalApiException` -- 프로필 제거·타임아웃·예외화·키 미노출
- [ ] [backend] `ApartmentDataLoadService` -- 예외 변경 대응(기존 dataload 동작 유지)
- [ ] [backend] `batch/ledger`, `batch/gap` -- JDBC 리포지토리와 Partition 원장 리스너
- [ ] [backend] `batch/apartment/*` -- Partitioner·Reader·Processor·Writer·JobConfig, 재시도(외부 API 오류 3회)
- [ ] [backend] `application.yaml` -- 설정 기본값
- [ ] [backend] 테스트 -- Processor 단위, Writer·Job Postgres 통합(클라이언트 mock), 클라이언트 오류 단위
- [ ] [docs] `docs/BATCH_INGEST.md` -- ApartmentSyncJob 흐름, 오류 코드, 좌표 재조회 조건, null 유지 규칙 추가

**Acceptance Criteria:**
- Given 빈 apartment와 lawd `11680` 목록 3건(정상), when Job을 실행하면, then apartment 3행 INSERT, 원장 `(runKey,'11680')`이 `DONE`·`fetched=3, inserted=3, updated=0, gap=0`이다.
- Given 같은 입력으로 새 runKey 재실행, when 실행하면, then `inserted=0, updated=0`, apartment `id`·`updated_at` 불변, 카카오 호출 0회다.
- Given 기존 단지 `household_count=1297`, 새 응답 `kaptdaCnt=0`, when 실행하면, then `household_count`는 1297이다.
- Given 신규 단지의 도로명·지번 좌표가 모두 없음, when 실행하면, then apartment 행이 없고 `ingest_gap(APARTMENT, kaptCode, GEOCODING_FAILED, PENDING)` 1행, 원장 `gap=1`이다. 같은 입력으로 다시 실행해도 PENDING은 1행이고 `last_seen_at`이 갱신된다.
- Given 위 PENDING Gap 단지의 좌표가 이번에는 찾아짐, when 실행하면, then INSERT되고 Gap은 `RESOLVED`, `resolved_by='BATCH'`, `resolved_at` NOT NULL이다.
- Given lawd `11680` 목록 조회가 타임아웃이고 `11650`은 정상, when 실행하면, then `11680` 원장 `FAILED`·`last_error_code='LIST_FETCH_FAILED'`, `11650`은 `DONE`, Job 상태는 `FAILED`이며 Gap은 생기지 않는다.
- Given 목록 0/999/1,000/1,001건(chunk 1000), when 실행하면, then 각각 `fetched`가 0/999/1,000/1,001이고 `fetched = inserted + updated + 변경없음 + gap`이다.
- Given 클라이언트가 serviceKey를 포함한 URL로 실패, when 원장을 조회하면, then `last_error_message`에 `serviceKey` 문자열이 없다.
- Given 애플리케이션을 기본 프로필로 기동, when 기동이 끝나면, then `batch_job_execution`에 행이 없다.

## Spec Change Log

- 2026-10-20 (리뷰 반영, 사용자 위임): ① "재시도 3회"는 첫 호출 포함 최대 3회 시도(`retry-limit=3`)로 확정하고,
  재시도 전 지수 백오프(`retry-backoff-ms`, 기본 1s → 2s)를 추가했다(429 재시도가 즉시 재발하지 않도록).
  ② 목록 항목에 `kaptCode`가 없으면 건너뛰지 않고 `INVALID_FIELD` 결손(`gap_key`는 `RAW:` 키)으로 남긴다.
  `fetched`는 중복만 뺀 목록 건수다. ③ `kaptName`이 빈 신규 단지는 `INVALID_FIELD` 결손, 기존 단지는 기존 이름을
  유지한다(PostgreSQL이 ON CONFLICT 전에 제안 행 NOT NULL을 검사해 Partition 전체가 `DB_ERROR`로 실패하던 문제).
  ④ 기본정보 API의 빈 본문은 결손이 아니라 장애(`EXTERNAL_API_FAILED`)로 본다. ⑤ 결손 재관측 시 `task_type`·
  `matcher_version`도 갱신한다(BATCH_INGEST 4절, 다형 참조 일관성).

## Design Notes

- **Chunk 1000 (2026-10-20 사용자 결정, 원래 설계값):** 프로세서가 단지당 외부 호출을 2~3회 하므로 Chunk 트랜잭션 동안 커넥션 1개를 수 분간 점유한다. Partition은 순차 실행이라 점유는 항상 1개이고, 실패 Partition은 `saveState=false`로 처음부터 재처리하므로 chunk 크기와 재처리량은 무관하다. 서울은 구당 최대 231건이라 Partition 1개 = Chunk 1개다. 163에서 API 서버 안에서 실행하기로 하면 설정값으로 낮춘다.
- **Writer를 JDBC로 쓰는 이유:** `ON CONFLICT ... DO UPDATE ... WHERE IS DISTINCT FROM ... RETURNING (xmax = 0)` 한 문장으로 INSERT/UPDATE/변경없음을 구분해야 카운터가 정확하다. JPA `save`로는 불가능하다.
- **Partition 재시작:** Reader는 `saveState=false`로 두어 실패한 Partition은 처음부터 다시 처리한다. UPSERT가 멱등이라 안전하고, 원장 카운터는 시작 시 초기화되어 "마지막 실행 기준"이 된다. 재시작 시나리오 검증은 162.
- **오류 분류 근거:** 기본정보 item 없음(정상 응답)은 데이터 문제라 Gap, 타임아웃·5xx는 일시 장애라 재시도 후 작업 실패. 일시 장애를 Gap으로 바꾸면 수천 건이 PENDING으로 쌓인다.
- **호출량:** 서울 25개 구 기준 목록 약 25회 + 기본·상세 약 6,800회(AptBasisInfoServiceV4 일 한도 10,000 이내) + 카카오는 주소 변경분만.
- 이전 프로젝트 기록(2026-08-09): 기존 3,381건 중 좌표 실패 7건(`한국감정원1`, `테스트` 등), 세대수 빈 318건은 `kaptdaCnt=0` 응답 때문.

## Verification

**Commands:**
- `cd backend && ./gradlew test` -- H2 단위 테스트·기존 회귀 통과
- `cd backend && ./gradlew postgresTest --tests '*ApartmentSync*'` -- Docker 필요. Writer·Job 통합 테스트 통과

**Manual checks (if no CLI):**
- 키가 있는 로컬에서 lawd 1개(예: `11680`)로 Job을 1회 실행해 원장·Gap·apartment 건수를 확인한다. 실행 경로가 163 전이라 테스트용 러너 또는 `JobLauncher` 직접 호출로 한다. 운영 DB에서는 실행하지 않는다.

## Deferred

- 같은 runKey 재시작, 고립 RUNNING 정리, 동시 실행 차단 → 162.
- runKey 생성, 수동/스케줄 실행 경로, 기존 `dataload` 러너 제거 → 163.
- 장기 미노출(목록에서 사라진) 단지 표시 정책 → 별도 논의.
- 좌표 재조회 주기 강제(예: 월 1회 전체 재검증) → 필요 시 별도.
