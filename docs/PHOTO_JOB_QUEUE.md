# 사진 작업 큐 (BE-015 / S15P31F104-54)

현장 PHOTO 기록과 사진 초안을 AI 서버에서 단계별로 처리하는 작업 큐다.

| 단계 | 연결 대상 | 메시지 | 처리 |
|---|---|---|---|
| `QUALITY_CHECK` | 현장 기록(`field_record_id`) | schemaVersion 1 | AI-003 품질 점검 |
| `OBSERVATION` | 사진 초안(`draft_id`) | Kafka 없음, GPU 워커 폴링 | AI-004 사진 관찰문 (BE-076) |
| `ITEM_SUGGESTION` | 사진 초안(`draft_id`) | schemaVersion 2 또는 3 | AI-005 관찰문 → 후보 항목 연결 (BE-076). 3이면 1차(내 체크리스트)에서 못 찾은 관찰문만 2차로 전체 목록에서 찾는다. 전체 목록 후보는 사진으로 기록할 수 있는 항목(`evidenceTypes`에 `PHOTO`, v3 목록 300개 중 226개) 중 내 체크리스트에 없는 것 |

작업은 기록·초안 중 하나에만 연결한다(`ck_photo_job_target`). 분석 단계 계약·배포 순서는 `docs/contracts/be-076-photo-draft-apply-DRAFT.md` 4장(전체 목록 추천은 4-2장)을 따른다.
AI는 받은 schemaVersion 그대로 결과를 보낸다. 2차는 작업 시간 제한의 40%까지만 쓰고(제한 1초 전에는 끝냄), 넘기거나 실패하면 1차 결과만 보낸다. 단계별 소요 시간은 AI 로그 `Photo item suggestion timing`(`checklist_ms`·`catalog_ms`·`total_ms`)으로 본다.
STT 큐와 같은 신뢰성 규칙(아웃박스 발행, attempt 번호, 결과 멱등 처리, 워치독)을 따른다.

기본값은 꺼짐(`PHOTO_JOB_ENABLED=false`)이다. 꺼져 있으면 작업을 만들지 않고 스케줄러·Kafka 리스너·AI 워커도 뜨지 않는다.

## 흐름

```
PHOTO 기록 생성 ──(같은 트랜잭션)──▶ photo_job(PENDING) + photo_job_outbox
                                              │ 스케줄러(1s)
                                              ▼
                         field-visit.photo-job.request.v1 ──▶ AI 워커
                                                                 │ 사진 다운로드(media gateway, FIELD_PHOTO)
                                                                 │ 품질 판정(photo-quality-v1)
Backend 리스너 ◀── field-visit.photo-job.result.v1 ◀─────────────┘
   PROCESSING → COMPLETED(통과) | REVIEW_REQUIRED(재촬영 권장) | FAILED
```

- 사진 교체(PATCH): 같은 작업을 새 attempt로 다시 대기시키고 재시도 횟수를 초기화한다. 큐가 꺼져 있어도 대기열에 넣어 두므로 다시 켜면 처리된다.
- 기록 삭제: 진행 중·검토 필요 작업을 CANCELED로 바꾼다.
- 결과는 **현재 attemptNo와 같을 때만** 반영한다. 이전 attempt의 늦은 결과, 중복 결과, 취소·완료 후 결과는 무시한다.

## 상태

| 상태 | 의미 | 사용자 조작 |
|---|---|---|
| PENDING | 발행 대기 또는 워커 대기 | 취소 |
| PROCESSING | 워커가 처리 중 | 취소 |
| REVIEW_REQUIRED | 재촬영 권장. 사용자 선택 대기 | 그대로 사용(→ COMPLETED), 재촬영(→ CANCELED), 취소 |
| COMPLETED | 끝. `captionPolicy`가 캡션 단계(AI-004) 규칙 | 없음 |
| FAILED | 실패. `retryable=true`면 재시도 가능 | 재시도(최대 `PHOTO_JOB_MAX_USER_RETRIES`회) |
| CANCELED | 사용자 취소, 재촬영 선택, 기록 삭제 | 없음 |

품질이 낮다는 판정은 사진 내용 평가가 아니다. 사진은 그대로 개인 기록으로 저장된다.
`captionPolicy=UNCERTAIN_ONLY`이면 캡션은 확정 표현 없이 추정·판독 불가로만 써야 한다.

## 장애 처리

| 상황 | 처리 |
|---|---|
| Kafka 발행 실패 | 백오프 재시도(최대 `PHOTO_JOB_DISPATCH_MAX_ATTEMPTS`), 소진 시 FAILED(`KAFKA_DISPATCH_FAILED`, 재시도 가능) |
| 발행 후 워커가 시작 안 함 | `PHOTO_JOB_PENDING_TIMEOUT` 후 FAILED(`PHOTO_WORKER_UNAVAILABLE`, 재시도 가능) |
| 처리 시간 초과·워커 재시작 | `PHOTO_JOB_PROCESSING_TIMEOUT` 후 FAILED(`PHOTO_PROCESSING_TIMEOUT`, 재시도 가능) |
| 같은 요청 재전달 | AI는 Redis에 저장한 최종 결과를 다시 발행(재처리 없음) |
| 같은 attempt가 처리 중 반복 중단(OOM·재시작) | `PHOTO_JOB_MAX_DELIVERIES`(3)회를 넘으면 AI가 FAILED(`PHOTO_WORKER_RETRY_EXHAUSTED`, 재시도 가능)로 끝내고 다음 요청으로 넘어감 |
| 처리 시간 초과 | AI가 FAILED(`PHOTO_QUALITY_TIMEOUT`). 멈출 수 없는 스레드는 끝날 때까지 자리를 잡고 있어 새 작업이 쌓이지 않음 |
| AI 처리 오류 연속 5회 | 해당 레코드를 다시 읽고, AI `/health`의 `photoJobHealthy=false` |
| 계약 위반 결과 | 재시도 없이 `field-visit.photo-job.result.dlt.v1` |
| 계약 위반 요청 | AI가 `field-visit.photo-job.request.dlq.v1`로 보내고 커밋 |

한 건의 오류가 스케줄러 전체를 멈추지 않도록 건별로 예외를 잡는다.

## Kafka 메시지 (schemaVersion 1, key = jobId)

요청 `field-visit.photo-job.request.v1`

```json
{"schemaVersion":1,"jobId":"pjob-…","attemptNo":1,"stage":"QUALITY_CHECK",
 "photoFileId":300,"objectKey":"field-photo/…","contentType":"image/jpeg"}
```

결과 `field-visit.photo-job.result.v1`

```json
{"schemaVersion":1,"jobId":"pjob-…","attemptNo":1,"stage":"QUALITY_CHECK",
 "status":"PROCESSING","startedAt":"2026-10-22T20:00:00+09:00"}

{"schemaVersion":1,"jobId":"pjob-…","attemptNo":1,"stage":"QUALITY_CHECK",
 "status":"COMPLETED","completedAt":"…",
 "quality":{"verdict":"RETAKE_RECOMMENDED","issues":["BLURRY"],
            "captionPolicy":"UNCERTAIN_ONLY","criteriaVersion":"photo-quality-v1"}}

{"schemaVersion":1,"jobId":"pjob-…","attemptNo":1,"stage":"QUALITY_CHECK",
 "status":"FAILED","failCode":"PHOTO_DOWNLOAD_FAILED","failReason":"…",
 "retryable":true,"failedAt":"…"}
```

- 알 수 없는 필드는 거부한다. `verdict=OK`이면 `issues`는 비어 있어야 하고, 아니면 1개 이상이어야 한다.
- AI 실패 코드: `PHOTO_NOT_FOUND`, `IMAGE_TOO_LARGE`, `INVALID_IMAGE`, `EMPTY_IMAGE`, `UNSUPPORTED_MEDIA_TYPE`(재시도 불가), `PHOTO_DOWNLOAD_FAILED`, `PHOTO_QUALITY_TIMEOUT`, `PHOTO_PROCESSING_ERROR`, `PHOTO_WORKER_RETRY_EXHAUSTED`(재시도 가능).

## API (`/api/v1/studies/{studyId}/field-visit/records/{recordId}/photo-job`)

| 메서드 | 경로 | 권한 | 설명 |
|---|---|---|---|
| GET | `` | 원본 기록 조회 권한 | 상태·품질 결과·`canRetry`·`canCancel` |
| POST | `/retry` | 작성자 | 재시도. 진행 중이면 현재 상태 200 |
| POST | `/cancel` | 작성자 | 취소. 이미 취소면 멱등 200 |
| PUT | `/quality-decision` | 작성자 | `{"decision":"USE_AS_IS"|"RETAKE"}`. 같은 선택 재요청은 멱등 200 |

조작 API는 기록 수정과 같은 조건(진행 중인 임장 참여자, 리포트 생성 전)에서만 된다.

## DB

`V45__add_photo_job_tables.sql`: `photo_job`(기록·단계당 1건, `uk_photo_job_record_stage`), `photo_job_outbox`(`uk_photo_job_outbox_attempt`).
`V89__add_photo_draft_analysis.sql`: `photo_job.draft_id`(초안·단계당 1건, `uk_photo_job_draft_stage`)·`model_version`·`prompt_version`, `photo_job_outbox.request_payload`(분석 단계 추가 필드 JSON), `field_photo_draft_observation`(AI-004 관찰문).

## 설정

Backend(`ssabangpalbang.fieldvisit.photo-job.*`): `PHOTO_JOB_ENABLED`, `PHOTO_JOB_REQUEST_TOPIC`, `PHOTO_JOB_RESULT_TOPIC`,
`PHOTO_JOB_RESULT_DLT_TOPIC`, `PHOTO_JOB_BACKEND_CONSUMER_GROUP`, `PHOTO_JOB_PENDING_TIMEOUT`(5m),
`PHOTO_JOB_PROCESSING_TIMEOUT`(5m), `PHOTO_JOB_MAX_USER_RETRIES`(3) 등.
BE-076 분석(`ssabangpalbang.fieldvisit.photo-draft-analysis.*`): `PHOTO_DRAFT_ANALYSIS_ENABLED`(false), `PHOTO_DRAFT_ANALYSIS_MAX_CANDIDATES`(200). 결과 리스너는 전용 컨테이너 팩토리를 써서 STT 리스너의 DLT 설정에 영향을 주지 않는다.

AI: `PHOTO_JOB_ENABLED`, `PHOTO_JOB_REQUEST_TOPIC`, `PHOTO_JOB_RESULT_TOPIC`, `PHOTO_JOB_REQUEST_DLQ_TOPIC`,
`PHOTO_JOB_CONSUMER_GROUP`, `PHOTO_JOB_MAX_CONCURRENCY`(1 고정), `PHOTO_JOB_TIMEOUT_SECONDS`(60), `PHOTO_JOB_MAX_DELIVERIES`(3),
`PHOTO_JOB_REDIS_LEASE_SECONDS`(180), `MEDIA_GATEWAY_BASE_URL`·`MEDIA_GATEWAY_INTERNAL_TOKEN`(켜면 필수).
항목 추천(AI-005) 모델은 `PHOTO_SUGGESTION_AI_*`(없으면 `AI_*`)를 쓴다. Gemini 생각 강도는 코드 기본값이 `low`이고, `PHOTO_SUGGESTION_AI_THINKING_LEVEL`(`minimal`·`low`·`medium`·`high`, `default`면 보내지 않음)로 바꾼다.
기본 생각 강도에서는 1차가 모델 호출 한 번의 읽기 제한(`AI_READ_TIMEOUT` 20초)을 넘긴 적이 있어 `low`로 둔다(2026-11-06 실측: 관찰문 6개 기준 전체 22~31초 → 6~8초, 추천 결과 같음).

## 아직 없는 것

- 비식별(AI-002) 단계는 `stage` 값과 처리기를 추가해 이어 붙인다.
- 분석 단계(OBSERVATION·ITEM_SUGGESTION)는 백엔드만 준비됐다. AI 서버가 schemaVersion 2를 받게 배포한 뒤 `PHOTO_DRAFT_ANALYSIS_ENABLED=true`로 켠다. 전체 목록 추천(schemaVersion 3)은 AI가 2·3을 모두 받게 먼저 배포한 뒤 백엔드가 3으로 보낸다. 분석 단계에는 사용자 재시도 API가 없다(실패하면 초안이 READY + FAILED가 되고 직접 고른다).
- 앱 화면(재촬영 안내, 상태 표시)은 FE 작업에서 위 API를 호출한다.
- AI 워커는 STT처럼 한 번에 한 건씩 처리한다. 처리량을 늘리려면 토픽 파티션과 AI 컨슈머 수를 늘린다(백엔드가 만드는 토픽은 파티션 1개).
- PENDING 시간 제한은 발행 시점부터 잰다. 한꺼번에 사진이 몰려 대기열이 길어지면 늦게 처리된 작업이 먼저 FAILED가 될 수 있다(사용자 재시도 가능). 품질 점검은 건당 1초 안팎이라 기본 5분으로 두었다.
- 동시 처리 수·시간 제한 기본값은 CPU 품질 점검 기준이다. GPU 단계 추가 시 INF-001/QA-003 실측으로 다시 정한다.
