---
title: '수동·스케줄 실행 및 갱신 상태 연결 (BATCH-007)'
type: 'feature'
created: '2026-10-21'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-163'
context: ['docs/review/spec-apartment-sync-job.md', 'docs/review/spec-transaction-sync-job.md', 'docs/review/spec-ingest-gap-reprocess.md', 'docs/review/spec-ingest-job-restart.md', 'docs/BATCH_INGEST.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 158~162로 Job과 재시작 기능은 생기지만, 실제로 Job을 실행하는 입구가 없다. 새 runKey를 만드는 곳, 아파트 → 실거래 순서로 돌리는 곳, 정기 실행, 사람이 손으로 돌리는 방법이 모두 없다. 기존 `dataload`/`dataload-tx` 프로필 적재기는 옛 dedup_key로 저장해 V38 이후에는 쓰면 안 되는데 그대로 남아 있다. BE-005(S15P31F104-22)가 화면에 보여 줄 "최신 거래일·수집 기간·마지막 성공 시각·결손" 정보도 꺼낼 곳이 없다.

**Approach:** 배치를 **백엔드 앱(`app` 컨테이너) 안에서** 실행한다(인스턴스 1개, 162 전제 유지). 새 runKey를 만들어 `apartmentSyncJob` → `transactionSyncJob`을 순서대로 실행하는 파이프라인을 만들고, 이를 ① 스케줄러(매일 새벽)와 ② 내부 토큰으로 보호한 `/internal/v1/batch` API가 같은 경로로 호출한다. 수집 상태를 조회하는 서비스를 BE-005에 제공하고, 옛 dataload 적재기를 지운다.

## Boundaries & Constraints

**Always:**
- 실행 위치: `app` 컨테이너 안. 별도 배치 컨테이너를 만들지 않는다(Design Notes ①). 스케줄은 `batch.schedule.enabled`(기본 `false`, 운영은 환경변수로 켬)로 켜고 끈다.
- 모든 실행은 162 `IngestJobRunner`를 거친다(같은 잠금·실행 중 검사). 이 스펙은 같은 클래스에 `startPipeline(fromYm, toYm, trigger)`를 추가한다.
- runKey: `yyyyMMdd_NNN`(Asia/Seoul 날짜). 그날 두 원장(`apartment_ingest_task`, `transaction_ingest_task`)과 Batch 메타(`batch_job_execution_params`의 runKey)에서 가장 큰 번호 + 1. 한 파이프라인 실행은 두 Job에 **같은 runKey**를 쓴다. 생성은 runner 잠금 안에서 한다.
- 파이프라인 순서: `apartmentSyncJob(runKey)` → 끝나면 `transactionSyncJob(runKey, fromYm, toYm)`.
  - 아파트 Job이 `COMPLETED`면 실거래 Job을 실행한다.
  - 아파트 Job이 일부 Partition만 실패해 `FAILED`여도 실거래 Job을 실행한다(Design Notes ②, 2026-10-21 승인). 실패한 구의 아파트는 이전 데이터로 매칭된다.
  - 아파트 Job이 시작조차 못 하면(`ALREADY_RUNNING`, `INVALID`, 예외) 실거래 Job을 실행하지 않는다.
- 정기 실행(2026-10-21 승인): 매일 04:00 KST(아파트·실거래 모두 매일), `fromYm` = 이번 달 − 2개월, `toYm` = 이번 달(최근 3개월). cron·개월 수는 `batch.schedule.cron`, `batch.schedule.recent-months`로 바꿀 수 있다.
- 수동 실행: `POST /internal/v1/batch/pipelines`(body `fromYm`, `toYm`), `POST /internal/v1/batch/jobs/{jobName}/restart`(body `runKey`), `GET /internal/v1/batch/status`. `Authorization: Bearer {BATCH_INTERNAL_TOKEN}`만 허용하고 사용자 Access Token은 받지 않는다(리포트 내부 API와 같은 방식). nginx는 `/internal`을 외부로 열지 않는다(현재 `/api/`만 프록시).
- 내부 API는 바로 응답한다(202 Accepted + runKey). 파이프라인은 별도 단일 스레드 실행기에서 돈다. 실행 중이면 409 `ALREADY_RUNNING`.
- 수집 상태 서비스 `IngestStatusQueryService`(BE-005용): 최신 거래일(`max(deal_date)`, 해제 제외), 수집 범위(DONE 원장의 최소~최대 `deal_ym`), 지역·월별 마지막 성공 시각(DONE 원장 `max(finished_at)`), 최근 실행 결과(runKey·상태·실패 Partition 수), PENDING 결손 수(사유별). 실패한 실행은 마지막 성공 시각을 바꾸지 않는다.
- 옛 적재기 삭제: `ApartmentDataLoadRunner`, `ApartmentDataLoadService`, `ApartmentTransactionDataLoadRunner`, `ApartmentTransactionDataLoadService`, `dataload`/`dataload-tx` 프로필 설정과 `DataLoadProperties`의 `sigungu-codes`·`deal-year-months`·`dry-run`. API 클라이언트와 공용 매퍼는 남긴다.
- 재적재 운영 절차(runbook)를 `docs/BATCH_INGEST.md`에 쓴다: 스케줄 끈 채 배포 → 정리 SQL → `POST /internal/v1/batch/pipelines`(전체 기간) → 확인 → 스케줄 켬.

**Ask First:**
- API 서버를 2대 이상으로 늘리는 계획이 생길 때(162 전제가 깨진다).
- 공공데이터 일일 호출 한도에 걸리는 것이 실측될 때(아파트 Job 매일 실행 시 약 6,800회).
- BE-005 담당자가 다른 상태 필드·형식을 요구할 때.
- `/internal` 경로가 nginx나 다른 프록시로 외부에 노출되는 것을 발견했을 때.

**Never:**
- 별도 배치 컨테이너를 같은 이미지로 띄우지 않는다(다른 스케줄러·Kafka 리스너가 2벌로 돈다).
- 기동 시 Job을 자동 실행하지 않는다(스케줄 시각에만, 또는 수동 호출로만).
- 내부 토큰·공공데이터 키를 로그·응답에 남기지 않는다. 토큰이 비어 있으면 내부 API는 모든 요청을 거절한다(기동은 막지 않음).
- 사용자용 REST API(`/api/v1/...`)를 이 스펙에서 만들지 않는다(화면 연결은 BE-005, 관리자 화면은 207).
- 정리 SQL을 코드·마이그레이션에서 자동 실행하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 정기 실행 | 2026-10-22 04:00, 스케줄 켬 | runKey `20261022_001`로 아파트 → 실거래(`202608~202610`) 실행 | — |
| 같은 날 두 번째 | 그날 `_001` 존재 | 새 runKey `20261022_002` | — |
| 실행 중 스케줄 | 이전 파이프라인이 아직 실행 중 | 이번 회차 건너뜀, 로그만 | — |
| 아파트 완료 | 아파트 `COMPLETED` | 실거래 실행 | — |
| 아파트 일부 실패 | 25개 구 중 1개 `FAILED`(Job `FAILED`) | 실거래 실행 | 로그에 아파트 실패 구 표시 |
| 아파트 시작 불가 | `ALREADY_RUNNING` 등 | 실거래 실행 안 함 | — |
| 수동 파이프라인 | 올바른 토큰, `fromYm=202107, toYm=202610` | 202 + runKey, 백그라운드 실행 | — |
| 토큰 없음·틀림 | Authorization 없음 또는 다른 값 | 401, 실행 없음 | 토큰 값 로그 금지 |
| 사용자 토큰 | 회원 Access Token | 401 | — |
| 내부 토큰 미설정 | `BATCH_INTERNAL_TOKEN` 빈 값 | 모든 내부 배치 요청 401, 앱은 정상 기동 | 경고 로그 1회 |
| 실행 중 수동 요청 | 파이프라인 실행 중 | 409 `ALREADY_RUNNING` | — |
| 잘못된 기간 | `fromYm=202613` | 400, 실행 없음 | — |
| 수동 재시작 | `POST .../transactionSyncJob/restart` runKey | 162 `restart` 결과를 그대로 응답(202/409/404) | — |
| 상태 조회 | 실행 이력 있음 | 최신 거래일·범위·지역월별 마지막 성공·최근 실행·결손 수 | — |
| 실패 후 상태 | 마지막 실행 실패 | 마지막 성공 시각은 이전 성공 값 유지 | — |
| 스케줄 꺼짐 | `batch.schedule.enabled=false` | 정기 실행 없음, 수동은 가능 | — |
| 옛 프로필 | `SPRING_PROFILES_ACTIVE=dataload` | 적재기 없음(빈 실행) | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/batch/run/IngestJobRunner.java` -- `startPipeline(fromYm, toYm, trigger)` 추가(162 잠금·검사 재사용), 아파트 → 실거래 순서 판단
- `.../batch/run/RunKeyGenerator.java` (신규) -- 두 원장 + `batch_job_execution_params`에서 그날 최대 번호 조회
- `.../batch/run/IngestPipelineExecutor.java` (신규) -- 단일 스레드 `TaskExecutor` 빈(수동 API 비동기 실행용)
- `.../batch/run/IngestScheduler.java` (신규) -- `@Scheduled(cron = "${batch.schedule.cron:0 0 4 * * *}", zone = "Asia/Seoul")`, `@ConditionalOnProperty(batch.schedule.enabled=true)`
- `.../batch/web/BatchInternalController.java` (신규) -- `/internal/v1/batch/pipelines`, `/jobs/{jobName}/restart`, `/status`
- `.../batch/web/BatchInternalAuthenticationFilter.java`, `.../batch/config/BatchInternalSecurityConfiguration.java` (신규) -- 리포트 내부 인증 필터와 같은 방식, `/internal/v1/batch/**`만 대상
- `.../batch/status/IngestStatusQueryService.java`, `IngestStatusResponse.java` (신규) -- BE-005용 조회
- `.../batch/BatchIngestProperties.java` -- `schedule.enabled`, `schedule.cron`, `schedule.recent-months`(3), `internal-token`
- 삭제: `.../apartment/dataload/ApartmentDataLoadRunner.java`, `ApartmentDataLoadService.java`, `ApartmentTransactionDataLoadRunner.java`, `ApartmentTransactionDataLoadService.java` 및 관련 테스트, `application-local.yaml`의 `dataload.sigungu-codes`·`deal-year-months`·`dry-run`
- `.../apartment/dataload/DataLoadProperties.java` -- 위 3개 속성 제거(요청 지연·타임아웃만 유지)
- `backend/src/main/resources/application.yaml`, `application-prod.yaml` -- `batch.schedule.*`, `batch.internal-token: ${BATCH_INTERNAL_TOKEN:}`
- `infra/docker-compose.prod.yml` -- `app`에 `BATCH_SCHEDULE_ENABLED`, `BATCH_INTERNAL_TOKEN`, `PUBLIC_DATA_SERVICE_KEY` 전달
- `infra/.env.prod.example` -- 위 변수 예시(값 없음)
- 테스트 (신규): `RunKeyGeneratorPostgresTest`, `IngestPipelinePostgresTest`(순서·아파트 일부 실패 시 실거래 실행·시작 불가 시 미실행, 외부 클라이언트 mock), `BatchInternalControllerTest`(401/202/409/400), `IngestStatusQueryServicePostgresTest`, `IngestSchedulerTest`(기간 계산·꺼짐)
- `docs/BATCH_INGEST.md` -- 실행 방법·스케줄·runbook·상태 필드, `docs/API.md` -- 내부 배치 API 절(내부 전용 표시)

## Contracts

- REST(내부 전용, `/internal`):
  - `POST /internal/v1/batch/pipelines` `{fromYm: "yyyyMM", toYm: "yyyyMM"}` → 202 `{runKey, status: "STARTED"}` / 409 `{status: "ALREADY_RUNNING"}` / 400 / 401
  - `POST /internal/v1/batch/jobs/{jobName}/restart` `{runKey}` → 202 / 409 `ALREADY_RUNNING`·`ALREADY_COMPLETED` / 404 `NOT_FOUND` / 400 `INVALID` / 401
  - `GET /internal/v1/batch/status` → 200 `IngestStatusResponse`
  - 응답은 프로젝트 공통 응답 래퍼를 따른다.
- `IngestStatusResponse`: `latestDealDate`(date, nullable), `coveredFromYm`·`coveredToYm`(string, nullable), `lastSuccessByLawdMonth`(list `{lawdCode, dealYm, finishedAt}` — 요청 파라미터로 lawdCode 필터), `latestRun`(`{runKey, apartmentStatus, transactionStatus, failedPartitions, startedAt, finishedAt}`, nullable), `pendingGaps`(map 사유→건수).
- 환경변수: `BATCH_SCHEDULE_ENABLED`(기본 false), `BATCH_SCHEDULE_CRON`, `BATCH_SCHEDULE_RECENT_MONTHS`, `BATCH_INTERNAL_TOKEN`, `PUBLIC_DATA_SERVICE_KEY`(기존), `KAKAO_REST_API_KEY`(기존).
- 삭제되는 실행 경로: `dataload`, `dataload-tx` 프로필.
- 레이어: backend-dev(+ infra 설정 파일). frontend/ai 변경 없음.

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `RunKeyGenerator`, `IngestJobRunner.startPipeline`, `IngestPipelineExecutor`
- [ ] [backend] `IngestScheduler` + 속성
- [ ] [backend] 내부 API 컨트롤러·인증 필터·보안 설정
- [ ] [backend] `IngestStatusQueryService`
- [ ] [backend] 옛 dataload 러너·서비스·설정 삭제(클라이언트 유지), 컴파일·테스트 정리
- [ ] [infra] `docker-compose.prod.yml`, `.env.prod.example` -- 환경변수 전달(값 없음)
- [ ] [backend] 테스트 5종
- [ ] [docs] `docs/BATCH_INGEST.md` runbook·상태 필드, `docs/API.md` 내부 배치 API

**Acceptance Criteria:**
- Given 그날 runKey가 없음, when 파이프라인을 시작하면, then runKey `yyyyMMdd_001`이고 두 Job의 JobParameters runKey가 같다. 같은 날 두 번째는 `_002`다.
- Given 아파트 Job 성공, then 실거래 Job이 같은 runKey로 실행된다. Given 아파트 Job이 1개 구만 실패, then 실거래 Job이 실행된다. Given 아파트 Job이 `ALREADY_RUNNING`, then 실거래 Job은 실행되지 않는다.
- Given 2026-10-22 04:00(KST), `recent-months=3`, when 스케줄이 돌면, then `fromYm=202608, toYm=202610`이다. 2027-01이면 `202611~202701`이다.
- Given 파이프라인 실행 중, when 스케줄 또는 `POST /pipelines`, then 새 실행이 없고 API는 409다.
- Given Authorization 없음·틀린 토큰·회원 Access Token, when 내부 배치 API를 호출하면, then 401이고 Job이 실행되지 않는다. `BATCH_INTERNAL_TOKEN`이 비어 있으면 올바른 형식의 요청도 401이다.
- Given 마지막 실행이 실패하고 그 전 실행이 성공, when 상태를 조회하면, then 지역·월별 마지막 성공 시각은 이전 성공 값이고 `latestRun`은 실패 정보를 담는다.
- Given 코드베이스, when 빌드하면, then `ApartmentDataLoadService`·`ApartmentTransactionDataLoadService`·두 Runner가 없고 `./gradlew test`가 통과한다.

## Spec Change Log

- 2026-10-21 (사용자 결정 D3, 163 검토 m4): 아파트 Job의 모든 Partition이 실패하면(완료된 아파트 Worker Step이 0개, Partition 단계 전에 Job이 실패한 경우 포함) 실거래 Job을 실행하지 않는다. 일부 Partition만 실패하면 지금처럼 실행한다(Design Notes ②). 키 누락·K-apt 전면 장애처럼 전체가 실패한 날 실거래 API 호출만 쓰지 않기 위해서다. 테스트: `IngestJobRunnerPipelineTest`(전체 실패·Partition 전 실패·일부 실패), `IngestPipelinePostgresTest`(모든 구 실패, Partitioner 실패).
- 2026-10-21 (163 검토 m1·m3·m5·m7 결함 수정, 결정 불필요): ① 파이프라인이 아파트·실거래 Job 종료를 기다리는 중 `jobExplorer` 조회가 실패하면 같은 간격으로 다시 조회한다(로그는 예외 클래스·SQLState만, 연속 실패 30회마다 1줄). ② `BATCH_SCHEDULE_CRON`이 빈 값이어도 기동이 실패하지 않도록 `IngestScheduler`가 `@Scheduled` placeholder 대신 정규화된 `batch.schedule.cron`(빈 값이면 `0 0 4 * * *`)으로 작업을 등록한다(`SchedulingConfigurer`). ③ 파이프라인 실행기가 등록을 거절하면(서버 종료 중) 아파트 Job도 등록하지 않고 `INVALID`(400)를 돌려준다. 이전에는 아파트 Job만 돈 채 `STARTED`였다. 실행기 등록을 아파트 Job 등록보다 먼저 한다. ④ `/status`의 `latestRun`은 실행 등록 순서가 아니라 가장 큰 runKey 기준이다(어제 runKey를 오늘 재시작해도 오늘 결과가 가려지지 않는다).

## Design Notes

① **배치를 app 컨테이너 안에서 실행하는 이유(2026-10-21 권장 변경):** 처음에는 별도 배치 컨테이너를 권장하려 했다. 그런데 이 백엔드는 하나의 Spring Boot 앱이라, 같은 이미지로 배치 컨테이너를 띄우면 기존 스케줄러 6개(`@Scheduled` 5개 + FCM 테스트 푸시 TaskScheduler: FCM 테스트 푸시, STT outbox 발송, STT 정리·감시, 스터디 일정 알림, 챗봇 답변 복구)와 Kafka STT 결과 리스너가 함께 2벌로 돈다. 일부는 끄는 속성이 없어 푸시·발송이 중복될 위험이 크다. 지금은 API 서버가 1대라 app 안에서 실행해도 162 전제(배치 인스턴스 1개)가 지켜진다. 나중에 API 서버를 늘리면 그때 배치 전용 진입점(별도 메인 클래스 또는 스케줄러·리스너 전부 비활성 프로필)을 만들어 분리한다.

② **아파트 일부 실패 시 실거래 실행(2026-10-21 승인):** 에픽은 "아파트 성공 후 실거래"다. 그러나 25개 구 중 1개 구가 K-apt 일시 장애로 실패했다고 그날 실거래 갱신 전체를 건너뛰면 데이터가 하루 늦어진다. 아파트는 구별로 커밋되므로 실패한 구도 이전 데이터가 그대로 있어 매칭은 정상 동작한다. 다만 신규 단지 반영이 하루 늦을 수 있다. 엄격하게 "아파트 완전 성공 시에만"으로 할 수도 있다.

③ **정기 실행 주기(2026-10-21 승인, 아파트도 매일):** 매일 04:00, 최근 3개월. 실거래 신고 기한(계약 후 30일)과 해제·정정 반영을 고려한 값이다. 아파트 Job이 매일 기본·상세 약 6,800회를 쓰므로(AptBasisInfoServiceV4 일 한도 10,000), 한도가 빠듯하면 아파트만 주 1회로 나누는 대안이 있다.

④ **내부 API 비동기:** 전체 기간 재적재는 수십 분이 걸리므로 요청 스레드에서 기다리지 않는다. 결과는 `/status`와 원장으로 확인한다.

⑤ **runKey를 두 Job이 공유:** 한 번의 파이프라인 실행을 원장 두 개에서 같은 키로 묶어 볼 수 있다. 각 Job의 JobInstance는 Job 이름이 달라 서로 겹치지 않는다.

## Verification

**Commands:**
- `cd backend && ./gradlew test` -- 단위·컨트롤러 테스트, 기존 회귀(옛 dataload 테스트 삭제 반영)
- `cd backend && ./gradlew postgresTest --tests '*RunKey*' --tests '*IngestPipeline*' --tests '*IngestStatus*'` -- Docker 필요

**Manual checks (if no CLI):**
- 로컬에서 `BATCH_INTERNAL_TOKEN`을 설정하고 `curl -X POST -H "Authorization: Bearer …" localhost:8080/internal/v1/batch/pipelines -d '{"fromYm":"202609","toYm":"202609"}'`로 실행 → `/status` 확인. 실제 키로 실행할 때는 lawd 1개로 줄인 설정을 쓴다. 운영 DB에서는 runbook 순서를 지킨다.

## Deferred

- 관리자 화면에서 실행·재시작 버튼 → 207(이 내부 API를 사용).
- BE-005 사용자 화면·챗봇 표시 → S15P31F104-22.
- 배치 전용 실행 진입점 분리 → API 서버를 늘릴 때.
- 아파트 Job 주기 분리(주 1회 등) → 호출 한도 실측 후.
- 실행 결과 알림(실패 시 메신저 등) → 필요 시.
