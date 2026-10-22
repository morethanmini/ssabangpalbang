---
title: '배치 적재 정합성·장애·재시작 통합 검증 (BATCH-008)'
type: 'chore'
created: '2026-10-21'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-164'
context: ['docs/review/spec-batch-ingest-schema.md', 'docs/review/spec-apartment-sync-job.md', 'docs/review/spec-apartment-matcher.md', 'docs/review/spec-transaction-sync-job.md', 'docs/review/spec-ingest-gap-reprocess.md', 'docs/review/spec-ingest-job-restart.md', 'docs/review/spec-ingest-run-schedule.md', 'docs/BATCH_INGEST.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 157~163은 각자 단위·통합 테스트를 갖지만, 파이프라인 전체(아파트 → 실거래 → 결손 재처리)를 장애·재시작·동시 실행 상황에서 한 번에 확인한 적이 없다. 서비스 데이터·작업 원장·결손 원장·Spring Batch 메타데이터 네 곳이 서로 맞는지 점검하는 수단도 없다. 매칭률·처리 시간·API 호출 수는 강남구 한 달 표본(82.5%)만 있고, 서울 전체 규모로 재적재해 본 적이 없다.

**Approach:** 새 기능 없이 세 가지를 만든다. ① 외부 API를 mock한 Postgres 통합 테스트로 전체 파이프라인의 정상·결손·장애·재시작·동시 실행 시나리오를 검증한다. ② 네 저장소의 불변식을 확인하는 정합성 점검 SQL을 만들어 테스트와 운영에서 같이 쓴다. ③ 로컬 DB 복제본에서 실제 공공데이터 API로 재적재 runbook을 리허설하고, 처리 시간·호출 수·매칭률·결손 분포를 실측해 검증 보고서를 남긴다.

## Boundaries & Constraints

**Always:**
- 기능 코드를 바꾸지 않는다. 검증 중 결함을 찾으면 해당 이슈(157~163)의 결함으로 보고하고, 이 스펙에서는 재현 테스트만 추가한다(수정은 사용자 승인 후).
- 정합성 불변식(점검 SQL 1개 쿼리당 1개, 위반 행을 반환하면 실패):
  1. 실거래 원장 `DONE` 행: `fetched_count = matched_count + gap_count`, `matched_count ≥ inserted_count + updated_count`.
  2. 아파트 원장 `DONE` 행: `fetched_count ≥ inserted_count + updated_count + gap_count`.
  3. 원장 `DONE`인 `(runKey, lawd[, dealYm])`의 마지막 Batch Step 실행은 `COMPLETED`, 원장 `FAILED`면 `FAILED`.
  4. `RUNNING` 원장은 실행 중인 JobExecution이 있을 때만 존재한다.
  5. PENDING 실거래 결손의 `gap_key`가 `apartment_transaction.dedup_key`에 있으면 안 된다(저장됐으면 RESOLVED여야 함).
  6. 같은 `(data_type, gap_key)`의 PENDING은 최대 1행(부분 UNIQUE가 보장하지만 점검에 포함).
  7. `apartment_transaction`의 모든 행은 `match_method`·`apt_seq`가 NOT NULL(재적재 이후 기준).
  8. `apartment_transaction.apartment_id`는 모두 존재하는 `apartment.id`(FK가 보장, 점검에 포함).
  9. `apartment.id` 집합은 재적재 전후로 줄지 않는다(리허설 전 스냅샷과 비교).
- 통합 테스트는 실제 API를 호출하지 않는다(XML·JSON 픽스처, mock 클라이언트).
- 실측 리허설은 **로컬 DB 복제본**에서만 한다. 운영 DB와 원본 로컬 DB(`ssabangpalbang-postgres` 기본 볼륨)는 건드리지 않는다.
- 보고서의 모든 수치는 실제 실행 결과에서 가져온다. 추정치를 결과처럼 쓰지 않는다(배치 규칙 `batch-ingest.md`).
- 보고서에 서비스 키·내부 토큰을 넣지 않는다.
- 실측 리허설의 실제 API 호출은 2026-10-21 사용자 허용. 키는 이전 프로젝트 `Desktop/sbpb/S15P11A701/infra/.env.local`의 `PUBLIC_DATA_SERVICE_KEY`·`KAKAO_REST_API_KEY`를 환경변수로만 주입한다(저장소·로그·보고서에 남기지 않음). 사용자가 다른 키를 주면 그 키를 쓴다.

**Ask First:**
- 실측 리허설 키를 이전 프로젝트 키 말고 다른 출처로 바꿔야 할 때.
- 리허설 범위를 서울 25개 구 × 전체 기간보다 줄이거나 늘릴 때(일일 호출 한도: 실거래 약 1,600회, 아파트 기본·상세 약 6,800회).
- 검증 중 결함을 찾아 기능 코드 수정이 필요할 때.
- 점검 불변식이 설계 의도와 다르게 깨지는데 원인이 스펙 해석 차이일 때.

**Never:**
- 운영 DB에서 리허설·점검 SQL의 쓰기 동작을 실행하지 않는다(점검 SQL은 SELECT만).
- 실패한 시나리오를 테스트 기대값을 바꿔 통과시키지 않는다.
- 측정하지 않은 수치를 보고서에 쓰지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 정상 최초 적재 | 빈 실거래, 아파트 표본 + 실거래 2개 구 × 2개월 픽스처 | 두 Job COMPLETED, 불변식 1~8 위반 0 | — |
| 237/231/6 | 1 Partition 237건 중 6건 미매칭 | 원장 237/231/6, 실거래 231, PENDING 6, 불변식 위반 0 | — |
| 반복 수집 | 같은 입력 새 runKey | 행·결손 수 불변, `inserted=updated=0`, 불변식 위반 0 | — |
| 최근 기간 재조회·정정·해제 | 두 번째 실행에서 가격 변경 1건·해제 1건 | 2행만 갱신, 행 수 불변 | — |
| 빈 월·다중 페이지 | `totalCount=0`, `1350` | DONE 0건, `page_count=2` | — |
| 복수 후보·필수값 오류 | AMBIGUOUS 1, INVALID_FIELD 1 | 각 사유 결손, RAW 키 규칙 준수 | — |
| API 타임아웃 | 1 Partition 재시도 소진 | 그 Partition만 FAILED, 결손 0, 불변식 3 만족 | — |
| DB 장애 | Writer에서 DB 예외 주입 | 그 Chunk 롤백, Partition FAILED, 부분 결손·카운터 없음 | — |
| 첫 Chunk 후 중단 → 재시작 | 1,350건 2번째 Chunk 실패 → `restart` | 1,350행 중복 없음, 원장 DONE·`retry_count=1` | — |
| 서버 재시작 | STARTED·RUNNING 시드 → 기동 정리 → `restart` | FAILED/INTERRUPTED 후 재시작 성공, 불변식 4 만족 | — |
| 동시 요청 | 파이프라인 실행 중 수동·스케줄 요청 | 409/건너뜀, JobExecution 1개 | — |
| 결손 복구 | 수동 규칙 추가 후 파이프라인 | 해당 결손 RESOLVED, 불변식 5 만족 | — |
| 재적재 리허설(실측) | 로컬 DB 복제본, runbook 순서, 서울 25개 구 × 202107~현재 월 | 두 Job·재처리 완료, 불변식 1~9 위반 0, 수치 보고서 | 실패 시 원인·재시작 결과 기록 |

</frozen-after-approval>

## Code Map

- `backend/src/test/java/com/ssafy/ssabangpalbang/batch/integration/IngestPipelineIntegrationPostgresTest.java` (신규, `@Tag("postgres")`) -- I/O 매트릭스 1~12행, 외부 클라이언트 mock, 시나리오마다 정합성 점검 실행
- `backend/src/test/java/com/ssafy/ssabangpalbang/batch/integration/IngestFixtures.java` (신규) -- 아파트·실거래 픽스처 빌더(237/231/6, 1,350건, 정정·해제 변형)
- `backend/src/test/resources/batch/fixtures/` (신규) -- XML·JSON 응답 픽스처(키 없음)
- `backend/src/main/resources/db/ops/batch_ingest_consistency_check.sql` (신규) -- 불변식 1~8 SELECT 쿼리(각 쿼리는 위반 행 반환). 운영·리허설에서 `psql -f`로 실행
- `backend/src/test/java/com/ssafy/ssabangpalbang/batch/integration/IngestConsistencyChecker.java` (신규) -- 위 SQL 파일을 읽어 실행하고 위반 행을 모아 단언
- `docs/review/BATCH_INGEST_VERIFICATION.md` (신규) -- 검증 보고서(테스트 결과, 리허설 절차·환경·수치, 발견 결함, 남은 운영 한계)
- `docs/BATCH_INGEST.md` -- 정합성 점검 SQL 사용법, 리허설 결과 요약 링크
- 기능 코드: 변경 없음

## Contracts

- REST / Kafka / DB 스키마: 변경 없음.
- 운영 산출물: `db/ops/batch_ingest_consistency_check.sql`(SELECT 전용, Flyway 경로 밖). 위반 0행이면 정상.
- 보고서 수치 항목(실측만): 아파트 Job 소요 시간·API 호출 수(목록·기본·상세·좌표)·INSERT/UPDATE/결손, 실거래 Job 소요 시간·Partition 수·페이지 수·fetched/matched/gap, 매칭 방식별 비율(MANUAL_RULE/ROAD_ADDRESS/NAME/NAME_PARTIAL), 결손 사유별 건수, 재처리 Step 소요 시간·해결 수, JVM 최대 힙 사용량, 불변식 결과, 재적재 전후 `apartment.id` 비교.
- 레이어: backend-dev(테스트·SQL) + 문서.

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `IngestFixtures`, 픽스처 파일
- [ ] [backend] `batch_ingest_consistency_check.sql`, `IngestConsistencyChecker`
- [ ] [backend] `IngestPipelineIntegrationPostgresTest` -- 매트릭스 1~12행
- [ ] [backend] 전체 회귀: `./gradlew test`, `./gradlew postgresTest`(기존 실거래 조회·아파트·챗봇 기준 시점 테스트 포함)
- [ ] [docs] 리허설 실행(157~163 머지 후) -- 로컬 DB 복제본 생성 → runbook(정리 SQL → 파이프라인 전체 기간 → 점검 SQL) → 수치 수집
- [ ] [docs] `BATCH_INGEST_VERIFICATION.md`, `BATCH_INGEST.md` 갱신

**Acceptance Criteria:**
- Given 매트릭스 1~12행 각 시나리오, when 통합 테스트를 실행하면, then 기대 결과가 나오고 각 시나리오 끝에서 정합성 점검 위반이 0행이다.
- Given 237/231/6 시나리오, then 원장 `fetched=237, matched=231, gap=6`, `apartment_transaction` 231행, PENDING 결손 6행, Batch Step `readCount = writeCount = 원장 fetched(237)`, 원장 `inserted+updated = 231`이다(2026-10-21 사용자 결정, Spec Change Log).
- Given 정합성 점검 SQL, when 의도적으로 불변식을 깬 데이터(예: DONE 원장 `fetched≠matched+gap`)에 실행하면, then 해당 쿼리가 위반 행을 반환한다(점검이 실제로 잡는지 확인).
- Given 로컬 DB 복제본 리허설, then 보고서에 위 Contracts 수치가 모두 실측값으로 있고, 불변식 1~9 위반 0행이며, 재적재 전후 `apartment.id` 집합이 줄지 않았다.
- Given 전체 회귀, then `./gradlew test`와 `./gradlew postgresTest`가 통과하고 실패가 있으면 보고서에 원인과 함께 기록한다.

## Spec Change Log

- 2026-10-21 (사용자 결정 D1, 164 검토 M4): 인수 조건 2의 "Batch Step `writeCount`와 원장 `inserted+updated` 합이 일치"를 "`readCount = writeCount = 원장 fetched(237)`, 원장 `inserted+updated = 231`"로 바꾼다. Processor가 결손도 거르지 않고 Writer로 넘기므로(BATCH_INGEST 10.1) `writeCount`는 `matched + gap`이고, 반복 수집이면 `inserted+updated`가 0이라 원래 문구는 현재 설계에서 성립할 수 없다. 코드는 바꾸지 않았다. 재현 테스트 `askFirstC`는 지우고 `m02`의 긍정 단언(`readCount`·`writeCount`=237, `filterCount`=0, `inserted+updated`=231)으로 옮겼다.
- 2026-10-21 (사용자 결정 D2·결함 수정, 164 검토 범위 밖 결함): 4절 발견 사항 164-A(PARSE_ERROR 쌍둥이)·164-B(저장 거래의 매칭 실패)·164-D(원장 종료 기록 실패 시 Job COMPLETED)는 157~163 결함으로 고쳤다(각 스펙 Spec Change Log, BATCH_INGEST 10.5·9.2·9.7·12.3). 재현 테스트(`askFirstA`·`B`·`D`)는 `@Disabled`를 풀고 정상 테스트(`fix164A`·`fix164B`·`fix164D`, `d2_…`)로 바꿨다. "기능 코드를 바꾸지 않는다"는 이 스펙의 범위 규칙이며, 수정은 사용자 승인으로 157~163 쪽에서 했다.
- 2026-10-22 (사용자 결정 U1, A안): 저장된 거래가 재수집에서 같은 키로 `PARSE_ERROR`만 오면 저장 행과 PENDING 결손(응답 깨짐 신호)을 모두 유지한다. Writer·Normalizer는 바꾸지 않았다. 점검 SQL 불변식 5(I5)는 `status = 'PENDING'`이고 `reason_code = 'PARSE_ERROR'`이며 같은 키 저장 행이 있는 경우만 위반에서 뺀다. 다음 수집에서 정상 값이 오면 기존 UPSERT 경로로 결손이 RESOLVED된다. 테스트: `IngestConsistencyCheckerPostgresTest` I5 2건, `IngestPipelineIntegrationPostgresTest.u1_…`. BATCH_INGEST 10.7·14.2.

## Design Notes

- **점검 SQL을 테스트와 운영이 같이 쓰는 이유:** 테스트에서만 확인하면 운영 데이터가 같은 규칙을 지키는지 알 수 없다. 같은 파일을 테스트(`IngestConsistencyChecker`)와 운영(`psql -f`)에서 실행해 기준을 하나로 둔다.
- **불변식 7(match_method NOT NULL):** 재적재 이후에만 성립한다. 리허설에서 이 점검이 0행이면 157 Deferred의 `match_method` NOT NULL 전환 마이그레이션을 진행할 근거가 된다.
- **리허설 DB:** 원본 로컬 DB를 덤프해 별도 컨테이너·DB 이름으로 복원한다. 원본 볼륨을 직접 쓰면 이전 상태로 되돌릴 수 없다.
- **API 호출량:** 서울 25개 구 기준 아파트 약 6,800회 + 좌표(신규·주소 변경분) + 실거래 약 1,600회(202107~202610, 다중 페이지 포함). 공공데이터 서비스별 일 한도 10,000회 안이지만, 같은 날 다른 개발·테스트 호출과 합쳐지지 않게 한다.
- **이 이슈의 테스트 실행 시점:** 다른 세션 요청(2026-10-21)으로 157~163 구현 중에는 gradle 테스트를 돌리지 않는다. 전체 회귀는 164에서 한 번에 실행한다.

## Verification

**Commands:**
- `cd backend && ./gradlew test` -- 전체 단위·H2 회귀
- `cd backend && ./gradlew postgresTest` -- 전체 Postgres 회귀(배치 통합 포함), Docker 필요
- `psql -f backend/src/main/resources/db/ops/batch_ingest_consistency_check.sql` -- 리허설 DB에서 위반 0행

**Manual checks (if no CLI):**
- 리허설: 복제본 DB에 대해 앱을 `BATCH_SCHEDULE_ENABLED=false`로 띄움 → 정리 SQL → `POST /internal/v1/batch/pipelines {fromYm: 202107, toYm: 현재 월}` → `/status`·원장·점검 SQL 확인 → 보고서 작성.

## Deferred

- `match_method` NOT NULL 전환 마이그레이션 → 리허설 불변식 7 통과 후 별도.
- 운영 재적재 실행 → 리허설 보고서 승인 후 운영 절차로.
- 장기 실행 모니터링(실패 알림·대시보드) → 필요 시.
- 매칭률 개선(추가 규칙) → 리허설 결과 보고 후 논의.
