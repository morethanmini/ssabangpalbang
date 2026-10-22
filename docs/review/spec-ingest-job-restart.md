---
title: '작업 실패·재실행 구현 (BATCH-006)'
type: 'feature'
created: '2026-10-21'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-162'
context: ['docs/review/spec-batch-ingest-schema.md', 'docs/review/spec-apartment-sync-job.md', 'docs/review/spec-transaction-sync-job.md', 'docs/review/spec-ingest-gap-reprocess.md', 'docs/BATCH_INGEST.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 158·160 Job은 Partition 단위로 실패를 기록하지만, 실패한 실행을 이어서 다시 돌리는 방법이 없다. 서버가 처리 중에 죽으면 Spring Batch 실행 기록은 `STARTED`, 원장은 `RUNNING`으로 남아 같은 runKey로 다시 실행할 수 없다(`JobExecutionAlreadyRunningException`). 같은 Job이나 두 Job이 동시에 실행되는 것도 막혀 있지 않아, 아파트 동기화 도중 실거래 Job이 반쯤 갱신된 아파트로 매칭할 수 있다.

**Approach:** ① 같은 runKey로 실패한 실행을 **재시작**하는 서비스를 만든다. 완료된 Partition은 Spring Batch가 건너뛰고 실패·미실행 Partition만 처음부터 다시 처리한다. ② 애플리케이션 기동 시 남아 있는 미완료 실행과 RUNNING 원장을 `FAILED`로 정리해 재시작할 수 있게 한다. ③ 적재 Job(아파트·실거래)은 한 번에 하나만 실행되도록 막는다. ④ 재시작해도 데이터·결손·카운터가 부풀지 않음을 테스트로 확인한다. 새 runKey 생성·정기 실행은 163에서 한다.

## Boundaries & Constraints

**Always:**
- 완료 Partition 건너뛰기의 판단은 Spring Batch 재시작에 맡긴다(같은 JobParameters = 같은 JobInstance). 원장을 보고 따로 건너뛰는 로직을 만들지 않는다.
- 재시작 서비스 `restart(jobName, runKey)`:
  - 그 runKey의 JobInstance가 없으면 `NOT_FOUND`.
  - 마지막 실행이 `COMPLETED`면 재시작하지 않고 `ALREADY_COMPLETED`(새 runKey로 실행하라는 뜻)를 돌려준다.
  - 마지막 실행이 `FAILED`·`STOPPED`면 같은 JobParameters로 재시작한다(`transactionSyncJob`은 `fromYm`·`toYm`도 이전 값 그대로).
  - 마지막 실행이 아직 실행 중이면 `ALREADY_RUNNING`.
- 재시작된 Partition의 원장은 158·160 리스너 규칙대로 `retry_count+1`, 카운터 0부터 다시 센다(마지막 실행 기준). 완료 Partition의 원장(`DONE`)은 손대지 않는다.
- **기동 시 정리:** `ApplicationReadyEvent`에서 `apartmentSyncJob`·`transactionSyncJob`의 `STARTING`·`STARTED`·`STOPPING` 실행과 그 Step 실행을 `FAILED`(종료 시각 기록, ExitStatus `FAILED` + 설명 `interrupted by restart`)로 바꾸고, 같은 runKey의 `RUNNING` 원장을 `FAILED`, `last_error_code='INTERRUPTED'`로 바꾼다. 정리한 건수를 로그로 남긴다.
- **동시 실행 차단:** 두 적재 Job은 합쳐서 한 번에 하나만 실행한다. 실행·재시작 진입점(`IngestJobRunner`)이 JVM 안 잠금을 잡은 상태에서 `JobExplorer.findRunningJobExecutions`로 두 Job 중 실행 중인 것이 있는지 보고, 있으면 `ALREADY_RUNNING`으로 거절한다.
- 이 스펙의 정리·차단은 **배치를 실행하는 애플리케이션 인스턴스가 하나**라는 전제다(현재 운영 compose 기준). 이 전제를 문서에 적는다.
- 결과는 `RunResult(status, jobExecutionId, message)`로 돌려준다. `status` ∈ `STARTED`, `ALREADY_RUNNING`, `ALREADY_COMPLETED`, `NOT_FOUND`, `INVALID`.

**Ask First:**
- 배치를 실행하는 인스턴스가 둘 이상이 될 수 있다는 결정이 163에서 나올 때(기동 시 정리와 JVM 잠금이 안전하지 않다. DB 잠금 테이블 등이 필요).
- Spring Batch 재시작이 Partition 이름을 다시 만들지 않아 완료 Partition을 다시 실행하는 것이 확인될 때(Partitioner 수정 필요).
- 161 재처리 Step의 재시작 동작(완료 후 재시작 시 다시 실행되는지)이 기대와 다를 때.

**Never:**
- 원장 상태만 바꿔서 `COMPLETED` JobInstance를 다시 돌리려 하지 않는다(Spring Batch가 거부한다. 새 runKey로 실행한다).
- 기동 시 정리에서 `COMPLETED`·`FAILED` 실행이나 `DONE` 원장을 바꾸지 않는다. 다른 Job 이름의 실행을 건드리지 않는다.
- 재시작 때 이미 커밋된 실거래·아파트 행을 지우지 않는다(UPSERT 멱등성에 맡긴다).
- 새 runKey 생성, 스케줄러, REST/관리자 실행 API를 이 스펙에서 만들지 않는다(163).
- `@EnableBatchProcessing`을 쓰지 않는다. 테스트에서 실제 외부 API를 호출하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 일부 실패 후 재시작 | 실거래 Job 4 Partition: DONE, DONE, FAILED, PENDING(미실행) | 재시작 시 FAILED·PENDING 2개만 실행, DONE 2개 원장 불변 | — |
| 첫 Chunk 후 장애 | 1,350건 Partition, 2번째 Chunk에서 장애 → 재시작 | 1,350행(중복 없음), 원장 `fetched=1350, matched=1350`, `retry_count=1`, 카운터는 재시작 실행 기준(`inserted=350`) | — |
| 결손 포함 재시작 | 실패 Partition에 미매칭 6건 | 재시작 후 PENDING 결손 6행(중복 없음), 원장 `gap=6` | — |
| 완료된 runKey | 마지막 실행 `COMPLETED` | 실행 안 함, `ALREADY_COMPLETED` | — |
| 없는 runKey | 기록 없음 | `NOT_FOUND` | — |
| 서버 강제 종료 | 실행 `STARTED`, 원장 `RUNNING`인 채로 재기동 | 기동 시 실행 `FAILED`, 원장 `FAILED/INTERRUPTED`, 그 뒤 `restart` 가능 | — |
| 기동 시 정상 데이터 | `COMPLETED` 실행, `DONE` 원장 | 변경 없음 | — |
| 같은 Job 동시 | 실거래 Job 실행 중 같은/다른 runKey로 시작·재시작 | `ALREADY_RUNNING`, 새 실행 없음 | — |
| 두 Job 동시 | 아파트 Job 실행 중 실거래 Job 시작 | `ALREADY_RUNNING` | — |
| 동시 요청 경쟁 | 두 스레드가 동시에 재시작 요청 | 한쪽만 `STARTED`, 다른 쪽 `ALREADY_RUNNING` | JVM 잠금 |
| 재처리 Step | 실거래 Job이 Partition 성공·재처리 Step 실패 후 재시작 | Partition은 건너뛰고 재처리 Step만 다시 실행 | — |
| 잘못된 Job 이름 | `restart("foo", …)` | `INVALID` | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/batch/run/IngestJobRunner.java` (신규) -- `restart(jobName, runKey): RunResult`, 동시 실행 검사(JVM `ReentrantLock` + `JobExplorer`). 163이 `startNew(...)`를 여기에 추가한다
- `.../batch/run/RunResult.java`, `RunStatus.java` (신규)
- `.../batch/run/IngestJobNames.java` (신규) -- 두 Job 이름 상수 목록(158·160 상수 참조)
- `.../batch/run/InterruptedExecutionRecovery.java` (신규) -- `ApplicationReadyEvent` 리스너. `JobExplorer`·`JobRepository`로 미완료 실행·Step 실행을 FAILED 처리, 원장 정리
- `.../batch/ledger/IngestTaskLedgerRepository.java` -- `failRunningTasks(runKey, errorCode, message)`(아파트·실거래 원장 모두) 추가
- `.../batch/transaction/TransactionPartitioner.java`, `.../batch/apartment/ApartmentLawdPartitioner.java` -- 재시작 시 Partition 이름이 같게 유지되는지 확인(변경 필요 시만 수정)
- 테스트 (신규, `@Tag("postgres")`, 외부 클라이언트 mock):
  - `IngestJobRestartPostgresTest` -- 일부 실패 재시작, 첫 Chunk 후 장애 재시작, 결손 포함, ALREADY_COMPLETED/NOT_FOUND/INVALID, 재처리 Step 재시작
  - `InterruptedExecutionRecoveryPostgresTest` -- STARTED 실행·RUNNING 원장 시드 → 리스너 실행 → FAILED/INTERRUPTED, 그 뒤 restart 성공, 정상 데이터 불변
  - `IngestJobRunnerConcurrencyTest` -- 실행 중 거절, 두 스레드 경쟁
- `docs/BATCH_INGEST.md` -- 재시작 절차, 기동 시 정리, 단일 인스턴스 전제, 카운터 의미(마지막 실행 기준) 재확인

## Contracts

- REST / Kafka: 변경 없음(실행 API는 163).
- DB: 스키마 변경 없음. 데이터 계약:
  - 원장 `last_error_code`에 `INTERRUPTED` 추가(서버 중단으로 정리됨).
  - Spring Batch 메타: 정리 대상 실행의 `status=FAILED`, `exit_code=FAILED`, `exit_message`에 `interrupted by restart`, `end_time` 기록.
- 서비스 계약(163이 사용): `IngestJobRunner.restart(String jobName, String runKey): RunResult`. 163은 같은 클래스에 새 실행(`startNew`)을 추가하고 같은 잠금·검사를 쓴다.
- 레이어: backend-dev만.

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `batch/run/*` -- 재시작 서비스, 결과 타입, 동시 실행 검사
- [ ] [backend] `InterruptedExecutionRecovery` + `IngestTaskLedgerRepository.failRunningTasks`
- [ ] [backend] Partitioner 재시작 동작 확인(필요 시 수정)
- [ ] [backend] 테스트 3종
- [ ] [docs] `docs/BATCH_INGEST.md` -- 재시작·정리·전제

**Acceptance Criteria:**
- Given 실거래 Job(runKey `20261021_001`) 4 Partition 중 3번째가 API 오류로 FAILED(4번째는 실행됨·DONE) 상태, when mock을 정상으로 바꾸고 `restart("transactionSyncJob","20261021_001")`, then `STARTED`이고 3번째 Partition만 다시 실행되며 1·2·4번째 원장의 `updated_at`·카운터가 바뀌지 않고, 3번째 원장은 `DONE`·`retry_count=1`이다.
- Given 1,350건 Partition이 2번째 Chunk 쓰기에서 실패, when 재시작, then `apartment_transaction`에 그 Partition 거래 1,350행이 중복 없이 있고, 원장은 `fetched=1350, matched=1350, inserted=350, updated=0, retry_count=1`이다.
- Given 마지막 실행이 COMPLETED인 runKey, when `restart`, then `ALREADY_COMPLETED`이고 새 JobExecution이 생기지 않는다.
- Given `batch_job_execution` status `STARTED` 1건과 같은 runKey `RUNNING` 원장 2건, when `ApplicationReadyEvent`를 발생시키면, then 실행·Step 실행이 `FAILED`, 원장 2건이 `FAILED`·`last_error_code='INTERRUPTED'`이고, 이어서 `restart`가 `STARTED`를 돌려준다.
- Given 같은 DB에 `COMPLETED` 실행·`DONE` 원장만 있음, when 기동 정리를 실행하면, then 아무 행도 바뀌지 않는다.
- Given `apartmentSyncJob` 실행 중(테스트용 지연 mock), when 다른 스레드가 `restart("transactionSyncJob", …)`, then `ALREADY_RUNNING`이다.
- Given 두 스레드가 같은 FAILED runKey로 동시에 `restart`, then 결과 하나는 `STARTED`, 하나는 `ALREADY_RUNNING`이고 JobExecution은 1개만 늘어난다.

## Spec Change Log

- 2026-10-21 (164 검토 164-D 결함 수정): Worker Step 종료 때 원장 `DONE`/`FAILED` 기록이 DB 오류로 실패하면 리스너(`ApartmentPartitionLedgerListener`·`TransactionPartitionLedgerListener`)가 StepExecution을 `FAILED`로 바꾸고 예외를 실패 목록에 넣은 뒤 원장을 `FAILED`·`DB_ERROR`로 한 번 더 기록해 본다. 이전에는 ExitStatus만 FAILED라 BatchStatus가 COMPLETED로 남아 Job이 COMPLETED(재시작 `ALREADY_COMPLETED`)가 되고 원장은 RUNNING으로 고착됐다. Spring Batch 5.2.6 `AbstractStep`은 afterStep 뒤 StepExecution을 저장하므로 바꾼 상태가 남고, Manager Step·Job이 FAILED가 되어 같은 runKey로 재시작해 복구된다(`IngestPipelineIntegrationPostgresTest.fix164D_…`).

## Design Notes

- **카운터가 "마지막 실행 기준"인 결과:** 재시작한 Partition은 처음부터 다시 읽지만, 앞선 실행에서 커밋된 행은 이미 있으므로 이번 실행에서는 변경없음으로 센다. 그래서 위 예시에서 `inserted=350`이다. "이 runKey가 실제로 넣은 행 수"가 아니라 "마지막 실행이 한 일"이다. 158에서 정한 의미 그대로이며 문서에 예시로 남긴다.
- **기동 시 정리의 전제:** 인스턴스가 하나면 기동 시점에 실행 중인 배치는 있을 수 없으므로, 남아 있는 `STARTED`는 모두 중단된 것이다. 시간 기준(예: 30분 이상 갱신 없음)은 아파트 Job의 긴 Chunk(1000, 수 분)와 겹쳐 오판할 수 있어 쓰지 않는다.
- **JVM 잠금 + JobExplorer:** `findRunningJobExecutions`만으로는 두 요청이 동시에 "실행 중 없음"을 보고 둘 다 시작할 수 있다. 검사부터 실행 등록까지를 같은 잠금 안에서 한다. 단일 인스턴스 전제라 DB 잠금은 두지 않는다.
- **두 Job 상호 배제 이유:** 실거래 Job은 시작할 때 아파트 스냅샷을 만든다. 아파트 Job이 도는 중이면 반쯤 갱신된 아파트로 매칭한다.

## Verification

**Commands:**
- `cd backend && ./gradlew test` -- 기존 회귀 통과
- `cd backend && ./gradlew postgresTest --tests '*IngestJobRestart*' --tests '*InterruptedExecution*' --tests '*IngestJobRunner*'` -- Docker 필요

**Manual checks (if no CLI):**
- 로컬에서 실거래 Job을 2개월 범위로 실행하다 프로세스를 강제 종료하고 재기동해, 로그의 정리 건수와 `restart` 후 원장·행 수를 확인한다.

## Deferred

- 새 runKey 생성, 수동·스케줄 실행, 두 Job 순서 실행, 실행 REST API → 163.
- 다중 인스턴스 대응(DB 잠금, 시간 기준 고립 판정) → 인스턴스 구성이 바뀔 때.
- Job 중지(stop) 명령 → 필요 시.
