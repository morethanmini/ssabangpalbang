# 데이터베이스 ERD

DB 스키마의 기준은 `backend/src/main/resources/db/migration` 아래의 Flyway
마이그레이션이다. 이 문서는 기존 통합 ERD에 추가해야 하는 STT 비동기 처리 영역과
아파트·실거래 배치 적재 영역을 정리한다.

## STT 비동기 처리

- `V5__add_stt_job_tables.sql`: STT 작업과 요청 시도 이력
- `V14__add_stt_reliability_jobs.sql`: Kafka 발행 아웃박스와 음성 원본 삭제 재시도 작업

```mermaid
erDiagram
    MEMBER ||--o{ STT_JOB : "member_id"
    STUDY ||--o{ STT_JOB : "study_id"
    FIELD_SESSION ||--o{ STT_JOB : "session_id"
    FILE_META ||--o| STT_JOB : "audio_file_id"
    CHECKLIST_ITEM ||--o{ STT_JOB : "checklist_item_id"
    FIELD_RECORD o|--o| STT_JOB : "field_record_id"

    STT_JOB ||--o{ STT_JOB_ATTEMPT : "stt_job_id"
    MEMBER ||--o{ STT_JOB_ATTEMPT : "member_id"

    STT_JOB ||--o{ STT_DISPATCH_OUTBOX : "stt_job_id"
    FILE_META ||--o{ STT_DISPATCH_OUTBOX : "audio_file_id"
    FILE_META ||--o| STT_AUDIO_CLEANUP_JOB : "audio_file_id"

    STT_JOB {
        BIGINT id PK
        VARCHAR_50 stt_id UK
        BIGINT member_id FK
        BIGINT study_id FK
        BIGINT session_id FK
        BIGINT audio_file_id FK, UK
        BIGINT checklist_item_id FK
        BIGINT field_record_id FK, UK
        UUID initial_client_request_id
        VARCHAR_20 status
        VARCHAR_100 fail_code
        VARCHAR_500 fail_reason
        BOOLEAN retryable
        INT retry_count
        TIMESTAMPTZ requested_at
        TIMESTAMPTZ started_at
        TIMESTAMPTZ completed_at
        TIMESTAMPTZ last_dispatched_at
        INT dispatch_count
        BIGINT version
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    STT_JOB_ATTEMPT {
        BIGINT id PK
        BIGINT stt_job_id FK
        BIGINT member_id FK
        UUID client_request_id
        INT attempt_no
        VARCHAR_10 request_type
        VARCHAR_20 status
        VARCHAR_100 fail_code
        VARCHAR_500 fail_reason
        TIMESTAMPTZ requested_at
        TIMESTAMPTZ started_at
        TIMESTAMPTZ finished_at
    }

    STT_DISPATCH_OUTBOX {
        BIGINT id PK
        BIGINT stt_job_id FK
        VARCHAR_50 stt_id
        INT attempt_no
        BIGINT audio_file_id FK
        VARCHAR_500 object_key
        VARCHAR_100 content_type
        VARCHAR_20 language
        VARCHAR_20 status
        INT attempt_count
        TIMESTAMPTZ next_attempt_at
        VARCHAR_500 last_error
        TIMESTAMPTZ published_at
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    STT_AUDIO_CLEANUP_JOB {
        BIGINT id PK
        BIGINT audio_file_id FK, UK
        VARCHAR_500 object_key
        VARCHAR_20 status
        INT attempt_count
        TIMESTAMPTZ next_attempt_at
        VARCHAR_500 last_error
        TIMESTAMPTZ completed_at
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    MEMBER {
        BIGINT id PK
    }

    STUDY {
        BIGINT id PK
    }

    FIELD_SESSION {
        BIGINT id PK
    }

    FILE_META {
        BIGINT id PK
    }

    CHECKLIST_ITEM {
        BIGINT id PK
    }

    FIELD_RECORD {
        BIGINT id PK
    }
```

### V14 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `stt_dispatch_outbox` | FK | 자동 생성 | `stt_job_id -> stt_job.id` |
| `stt_dispatch_outbox` | FK | 자동 생성 | `audio_file_id -> file_meta.id` |
| `stt_dispatch_outbox` | UNIQUE | `uk_stt_dispatch_outbox_attempt` | `(stt_id, attempt_no)` |
| `stt_dispatch_outbox` | CHECK | `ck_stt_dispatch_outbox_attempt_no` | `attempt_no >= 1` |
| `stt_dispatch_outbox` | CHECK | `ck_stt_dispatch_outbox_attempt_count` | `attempt_count >= 0` |
| `stt_dispatch_outbox` | CHECK | `ck_stt_dispatch_outbox_status` | `status IN (PENDING, PUBLISHED, FAILED)` |
| `stt_dispatch_outbox` | INDEX | `idx_stt_dispatch_outbox_ready` | `(status, next_attempt_at, id)` |
| `stt_audio_cleanup_job` | FK | 자동 생성 | `audio_file_id -> file_meta.id` |
| `stt_audio_cleanup_job` | UNIQUE | `uk_stt_audio_cleanup_file` | `(audio_file_id)` |
| `stt_audio_cleanup_job` | CHECK | `ck_stt_audio_cleanup_attempt_count` | `attempt_count >= 0` |
| `stt_audio_cleanup_job` | CHECK | `ck_stt_audio_cleanup_status` | `status IN (PENDING, COMPLETED, FAILED)` |
| `stt_audio_cleanup_job` | INDEX | `idx_stt_audio_cleanup_ready` | `(status, next_attempt_at, id)` |

`stt_dispatch_outbox.(stt_id, attempt_no)`는
`stt_job.stt_id`와 `stt_job_attempt.attempt_no` 조합을 논리적으로 가리킨다.
두 테이블을 함께 참조하는 복합 FK는 두지 않고, 아웃박스의 UNIQUE 제약으로 같은
시도의 중복 발행 레코드를 방지한다.

### V14 적용 시 데이터 보정

- V14 적용 시 이미 `PENDING`인 STT 작업은 최신 `stt_job_attempt` 기준으로
  `stt_dispatch_outbox`에 등록한다.
- STT 작업이 `DONE`이고 `file_meta.upload_status = DELETED`인 음성 파일은
  `stt_audio_cleanup_job`에 등록해 실제 오브젝트 삭제를 재시도할 수 있게 한다.
- 두 보정 쿼리는 `ON CONFLICT DO NOTHING`을 사용하므로 동일 대상을 중복 생성하지
  않는다.
- 애플리케이션 시작 후 아웃박스는 `STT_RELIABILITY_ENABLED`와
  `STT_KAFKA_ENABLED`가, 삭제 작업은 `STT_RELIABILITY_ENABLED`와
  `MEDIA_GATEWAY_ENABLED`가 모두 활성화된 환경에서 처리된다.

### 마이그레이션 버전 변경 주의

STT 신뢰성 마이그레이션은 최초 브랜치 작업에서 `V12`로 추가됐다가 develop의
`V12`, `V13`과 합치면서 현재 `V14`로 변경됐다.

- 예전 STT용 `V12`를 적용하지 않은 환경은 현재 마이그레이션 순서대로 적용하면 된다.
- 예전 STT용 `V12`를 적용한 폐기 가능한 로컬 DB는 DB 또는 볼륨을 다시 생성한 뒤
  현재 `V1`~`V14`를 처음부터 적용한다.
- 예전 STT용 `V12`가 공유·보존 환경에 적용됐다면 애플리케이션을 바로 재기동하지
  않는다. `flyway_schema_history`와 두 신규 테이블의 존재 여부를 확인한 뒤 별도
  보정 절차를 합의해야 한다.
- `flyway repair`만 실행하면 이미 생성된 테이블과 현재 `V14`의 충돌을 해결하지
  못하므로 단독 대응으로 사용하지 않는다.

## 아파트·실거래 배치 적재

- `V38__add_batch_ingest_schema.sql`: 실거래 컬럼 추가, 작업 원장 2개, 결손 원장, 수동 매칭 규칙
- `V39__add_spring_batch_metadata.sql`: Spring Batch 5.2.6 메타데이터(`batch_*` 6개 테이블, 시퀀스 3개)
- `V40__add_apartment_match_rule_soft_delete.sql`: 수동 매칭 규칙 소프트 삭제(`deleted_at`, 살아 있는 규칙끼리만 부분 UNIQUE, 아래 "V40 수동 매칭 규칙 소프트 삭제")

키·단위·카운터·재적재 규칙은 [BATCH_INGEST.md](BATCH_INGEST.md)를 따른다.

```mermaid
erDiagram
    APARTMENT ||--o{ APARTMENT_TRANSACTION : "apartment_id"
    APARTMENT ||--o{ APARTMENT_MATCH_RULE : "apartment_id"

    APARTMENT_TRANSACTION {
        BIGINT id PK
        BIGINT apartment_id FK
        DATE deal_date
        NUMERIC_8_2 exclusive_area
        BIGINT price
        INT floor
        BOOLEAN is_canceled
        VARCHAR_200 dedup_key UK
        TIMESTAMPTZ collected_at
        VARCHAR_20 apt_seq "V38"
        VARCHAR_30 apt_dong "V38"
        DATE canceled_date "V38"
        VARCHAR_20 match_method "V38, NULL 허용"
        VARCHAR_20 matcher_version "V38"
        TIMESTAMPTZ updated_at "V38"
    }

    APARTMENT_INGEST_TASK {
        BIGINT id PK
        VARCHAR_12 run_key UK
        VARCHAR_5 lawd_code UK
        BIGINT job_execution_id "FK 없음"
        VARCHAR_10 status
        INT fetched_count
        INT inserted_count
        INT updated_count
        INT gap_count
        INT retry_count
        TIMESTAMPTZ started_at
        TIMESTAMPTZ finished_at
        VARCHAR_50 last_error_code
        VARCHAR_1000 last_error_message
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    TRANSACTION_INGEST_TASK {
        BIGINT id PK
        VARCHAR_12 run_key UK
        VARCHAR_5 lawd_code UK
        VARCHAR_6 deal_ym UK
        BIGINT job_execution_id "FK 없음"
        VARCHAR_10 status
        INT fetched_count
        INT matched_count
        INT inserted_count
        INT updated_count
        INT gap_count
        INT page_count
        INT retry_count
        TIMESTAMPTZ started_at
        TIMESTAMPTZ finished_at
        VARCHAR_50 last_error_code
        VARCHAR_1000 last_error_message
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    INGEST_GAP {
        BIGINT id PK
        VARCHAR_20 data_type
        VARCHAR_30 task_type
        BIGINT task_id "다형 참조, FK 없음"
        VARCHAR_200 gap_key
        JSONB payload
        VARCHAR_50 reason_code
        VARCHAR_1000 reason_detail
        VARCHAR_20 matcher_version
        VARCHAR_10 status
        INT retry_count
        TIMESTAMPTZ created_at
        TIMESTAMPTZ last_seen_at
        TIMESTAMPTZ last_retried_at
        TIMESTAMPTZ resolved_at
        VARCHAR_30 resolved_by
    }

    APARTMENT_MATCH_RULE {
        BIGINT id PK
        VARCHAR_20 apt_seq "살아 있는 규칙끼리 (apt_seq, apt_dong) 부분 UNIQUE"
        VARCHAR_30 apt_dong
        BIGINT apartment_id FK
        BIGINT created_by "member.id, FK 없음, NULL 허용"
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
        TIMESTAMPTZ deleted_at "V40 소프트 삭제, NULL이면 살아 있는 규칙"
    }

    APARTMENT {
        BIGINT id PK
    }
```

`transaction_ingest_task.job_execution_id`·`apartment_ingest_task.job_execution_id`는
`batch_job_execution.job_execution_id`를 논리적으로 가리키지만 FK를 두지 않는다. Batch 메타는
보존 기간 후 정리할 수 있고 업무 원장은 계속 남아야 하기 때문이다.

`apartment_match_rule.created_by`는 규칙을 만든 관리자 `member.id`를 담지만 FK를 두지 않는다.
데모 리셋(`TRUNCATE member CASCADE`)에 규칙이 함께 지워지지 않도록 하기 위해서이며,
`ingest_gap.resolved_by`(`ADMIN:{member_id}` 문자열)와 같은 방식이다. 데모 리셋은 `member`를
`RESTART IDENTITY`로 비우므로, 리셋 후 보존된 `created_by`와 `resolved_by`의 `ADMIN:n`은 재시딩된
다른 회원을 가리킬 수 있다(데모 환경 한정, 이 값을 신뢰하지 않는다). 데모 리셋
(`DemoSeedResetService`)은 `apartment_ingest_task`, `transaction_ingest_task`, `ingest_gap`,
`apartment_match_rule`을 보존한다. `batch_*` 메타는 비워져도 시퀀스가 초기화되지 않아 보존하지 않는다.

### V38 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_transaction` | CHECK | `ck_apartment_transaction_match_method` | `match_method IS NULL OR IN (MANUAL_RULE, ROAD_ADDRESS, NAME, NAME_PARTIAL)` |
| `apartment_transaction` | INDEX | `idx_apartment_transaction_apt_seq` | `(apt_seq)` |
| `apartment_ingest_task` | UNIQUE | `uk_apartment_ingest_task_run_lawd` | `(run_key, lawd_code)` |
| `apartment_ingest_task` | CHECK | `ck_apartment_ingest_task_run_key` | `run_key ~ '^[0-9]{8}_[0-9]{3}$'` |
| `apartment_ingest_task` | CHECK | `ck_apartment_ingest_task_lawd_code` | `lawd_code ~ '^[0-9]{5}$'` |
| `apartment_ingest_task` | CHECK | `ck_apartment_ingest_task_status` | `status IN (PENDING, RUNNING, DONE, FAILED)` |
| `apartment_ingest_task` | CHECK | `ck_apartment_ingest_task_counts` | 모든 카운터 `>= 0` |
| `transaction_ingest_task` | UNIQUE | `uk_transaction_ingest_task_run_lawd_ym` | `(run_key, lawd_code, deal_ym)` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_run_key` | `run_key ~ '^[0-9]{8}_[0-9]{3}$'` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_lawd_code` | `lawd_code ~ '^[0-9]{5}$'` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_deal_ym` | `deal_ym ~ '^[0-9]{4}(0[1-9]\|1[0-2])$'` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_status` | `status IN (PENDING, RUNNING, DONE, FAILED)` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_counts` | 모든 카운터 `>= 0` |
| `transaction_ingest_task` | INDEX | `idx_transaction_ingest_task_last_success` | `(lawd_code, deal_ym, status, finished_at DESC)` |
| `ingest_gap` | CHECK | `ck_ingest_gap_data_type` | `data_type IN (APARTMENT, TRANSACTION)` |
| `ingest_gap` | CHECK | `ck_ingest_gap_task_type` | `task_type IS NULL OR IN (APARTMENT_INGEST, TRANSACTION_INGEST, GAP_REPROCESS)` |
| `ingest_gap` | CHECK | `ck_ingest_gap_status` | `status IN (PENDING, RESOLVED, IGNORED)` |
| `ingest_gap` | CHECK | `ck_ingest_gap_resolved_by` | `resolved_by ~ '^(BATCH\|ADMIN:[0-9]+)$'` |
| `ingest_gap` | CHECK | `ck_ingest_gap_resolution` | `PENDING`이면 `resolved_at`·`resolved_by` NULL, 아니면 둘 다 NOT NULL |
| `ingest_gap` | UNIQUE INDEX | `uq_ingest_gap_pending` | `(data_type, gap_key) WHERE status = 'PENDING'` |
| `ingest_gap` | INDEX | `idx_ingest_gap_status_type_reason` | `(status, data_type, reason_code)` |
| `apartment_match_rule` | UNIQUE | `uk_apartment_match_rule_apt_seq_dong` | `(apt_seq, apt_dong)`. **V40에서 제거**(아래 부분 UNIQUE 인덱스로 대체) |
| `apartment_match_rule` | FK | `fk_apartment_match_rule_apartment` | `apartment_id -> apartment.id` |

### V40 수동 매칭 규칙 소프트 삭제

`V40__add_apartment_match_rule_soft_delete.sql`(2026-10-21 사용자 결정 D2). 관리자가 지운 규칙은 행을 남기고
`deleted_at`만 채운다. 매처는 살아 있는 규칙(`deleted_at IS NULL`)만 수동 매칭에 쓰고, 지운 규칙은 "그 aptSeq(+동)
거래를 그 아파트에 자동 매칭하지 않는다"는 표시로 쓴다([BATCH_INGEST.md](BATCH_INGEST.md) 9.2·9.7).

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_match_rule` | 컬럼 | `deleted_at` | `TIMESTAMPTZ` NULL 허용. 규칙 삭제 시각 |
| `apartment_match_rule` | UNIQUE INDEX | `uq_apartment_match_rule_active_apt_seq_dong` | `(apt_seq, apt_dong) WHERE deleted_at IS NULL`. 같은 키의 삭제된 규칙은 여러 개 쌓일 수 있다 |
| `apartment_match_rule` | UNIQUE 제거 | `uk_apartment_match_rule_apt_seq_dong` | V38 제약을 내렸다 |

기존 행은 모두 살아 있는 규칙으로 남는다(V38 UNIQUE를 지켜 온 데이터라 새 인덱스와 충돌하지 않는다).

### V38 적용 시 기존 데이터

- `apartment`는 변경하지 않는다. `apartment.id`를 참조하는 데이터도 그대로다.
- 기존 `apartment_transaction` 행은 유지되고 새 컬럼은 NULL, `updated_at`은 V38 적용 시각이다.
- 기존 행은 `aptDong`이 없어 새 `dedup_key`를 계산할 수 없으므로, 배포 후
  [BATCH_INGEST.md](BATCH_INGEST.md) 7절의 정리·전체 재적재 절차를 따른다. 정리 전에는 `TransactionSyncJob`을
  실행하지 않는다.
- 옛 `dataload-tx` 프로필 적재기는 163에서 제거됐다. 163 이전 버전을 V38 이후 DB에 띄워 그 프로필로 실행하면 안 된다
  (재적재 완료 후에도 금지). 옛 키(`sggCd|umdCd|aptSeq|날짜|면적|층|가격`)를 만들어 새 `dedup_key`와 겹치지 않으므로
  같은 거래가 중복 INSERT된다.
